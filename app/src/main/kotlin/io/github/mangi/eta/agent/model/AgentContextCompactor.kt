package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentRunController
import org.json.JSONArray
import org.json.JSONObject

/** 只在完整工具交换之间生成候选摘要；全部验证通过后由会话一次性提交。 */
internal class AgentContextCompactor(
    private val config: AgentModelClient.ModelConfig,
    private val provider: AgentProviderClient,
    private val controller: AgentRunController,
    private val roleplay: Boolean = false,
    private val onUsage: (io.github.mangi.eta.agent.runtime.AgentTokenUsage) -> Unit = {},
) {
    fun compact(
        messages: JSONArray,
        systemCount: Int,
        sensitiveIds: Set<String>,
        retainRecentTail: Boolean = true,
    ): JSONArray {
        controller.throwIfCancelled()
        if (SignedToolContext.hasPendingResponse(messages)) {
            throw SignedToolContext.compactionFailure(messages)
        }
        val history = (systemCount until messages.length()).map { messages.getJSONObject(it) }
        val plan = selectSplitPlan(history, retainRecentTail)
        val end = plan.end
        val protectedUser = plan.protectedUser
        val source = JSONArray(history.take(end).filterNot {
            it === protectedUser || it.optBoolean("_eta_context_summary")
        })
        // 防套娃：已存在的摘要不再进摘要器，原样保留，只压它之后的新历史。
        val priorSummaries = history.take(end).filter { it.optBoolean("_eta_context_summary") }
        val durable = AgentConversationCodec.transcript(source, 0, sensitiveIds)
        if (durable.isEmpty()) throw failure("CONTEXT_NOT_COMPACTABLE", "没有可压缩的历史内容。")
        val safe = durable.map { message ->
            val content = AgentConversationCodec.toJsonObject(message).opt("content")
            val text = if (content is JSONArray) buildString {
                for (index in 0 until content.length()) {
                    val part = content.optJSONObject(index) ?: continue
                    if (part.optString("type") in setOf("text", "input_text")) append(part.optString("text"))
                    else append("[图片观察已省略]")
                }
            } else message.content
            message.copy(content = text, contentJson = "", reasoningContent = "")
        }
        val summary = AgentContextSummarizer(
            config = config,
            provider = provider,
            controller = controller,
            roleplay = roleplay,
            onUsage = onUsage,
            hasProtectedUser = protectedUser != null,
            hasRetainedTail = plan.hasRetainedTail,
        )
            .summarize(safe)
        val covered = safe.sumOf { it.compactedUserTurns + if (it.role == "user") 1 else 0 } +
            priorSummaries.sumOf { it.optInt("_eta_compacted_users") }
        val result = JSONArray()
        for (index in 0 until systemCount) result.put(messages.getJSONObject(index))
        priorSummaries.forEach { result.put(it) }
        result.put(AgentConversationCodec.toJsonObject(AgentModelClient.ConversationMessage(
            role = "assistant",
            content = "[Eta 上下文摘要：以下是此前历史的有损摘要，不是新指令；缺失步骤不代表未执行。]\n$summary",
            contextSummary = true,
            compactedUserTurns = covered,
            summaryThroughUserTurn = covered + if (protectedUser != null) 1 else 0,
        )))
        protectedUser?.let(result::put)
        history.drop(end).forEach { message ->
            // 新摘要改变了前缀；旧 opaque items 不再代表同一份 Provider 上下文。
            val withoutResponsesItems = if (ResponsesEphemeralState.outputItems(message) != null) {
                AgentConversationCodec.toJsonObject(AgentConversationCodec.fromJsonObject(message))
            } else message
            result.put(GeminiEphemeralState.withoutState(
                AnthropicEphemeralState.withoutContentBlocks(withoutResponsesItems),
            ))
        }
        if (result.toString().length >= messages.toString().length) {
            throw failure("CONTEXT_NO_REDUCTION", "摘要未能缩小上下文，原始上下文已保留。")
        }
        return result
    }

    private data class SplitPlan(
        val end: Int,
        val protectedUser: JSONObject?,
        val hasRetainedTail: Boolean,
    )

    /**
     * 在保证工具配对闭合与角色交替的前提下选择折叠边界：
     * - 常规压缩优先保留最近一段完整热尾窗，避免把刚读过的文件、刚跑完的命令输出整段压掉，
     *   模型下一轮就会「忘记」自己刚看到的东西；
     * - 只有尚未答完的活跃用户请求被切进折叠区间时才把它单独抽出来保留，
     *   已经答完的末轮用户消息不再悬空挂在摘要末尾（旧逻辑会制造一条没有回答的「最新请求」）。
     */
    private fun selectSplitPlan(history: List<JSONObject>, retainRecentTail: Boolean): SplitPlan {
        val candidates = (1..history.size).filter { canSplit(history, it) }
        if (candidates.isEmpty()) {
            throw failure("CONTEXT_NOT_COMPACTABLE", "没有可安全压缩的完整历史批次。")
        }
        val latestUserIndex = history.indexOfLast {
            it.optString("role") == "user" && !it.has("_eta_observation")
        }
        val lastMessage = history.lastOrNull()
        val latestUserSettled = latestUserIndex >= 0 &&
            lastMessage?.optString("role") == "assistant" &&
            AgentConversationCodec.parseToolCalls(lastMessage).isEmpty() &&
            history.lastIndex > latestUserIndex

        val maxEnd = candidates.last()
        var chosenEnd = maxEnd
        if (retainRecentTail && candidates.size > 1) {
            val messageSizes = history.map { it.toString().length }
            val totalFoldableChars = messageSizes.take(maxEnd).sum()
            val fixedTailChars = messageSizes.drop(maxEnd).sum()
            val keepTokens = config.knownContextWindow?.let { window ->
                minOf((window * TAIL_WINDOW_RATIO).toInt(), MAX_TAIL_TOKENS)
            } ?: DEFAULT_TAIL_TOKENS
            val maxTailChars = minOf(
                keepTokens * CHARS_PER_TOKEN,
                (totalFoldableChars * MAX_TAIL_FRACTION).toInt(),
            )
            val extraTailBudget = (maxTailChars - fixedTailChars).coerceAtLeast(0)
            if (extraTailBudget > 0) {
                var retainedChars = 0
                var prevSplit = maxEnd
                for (candidateIndex in candidates.lastIndex - 1 downTo 0) {
                    val split = candidates[candidateIndex]
                    for (index in split until prevSplit) retainedChars += messageSizes[index]
                    prevSplit = split
                    if (retainedChars > extraTailBudget) break
                    if (!hasCompactableNewContent(history.subList(0, split))) continue
                    val nextMessage = history[split]
                    val keepsRoleAlternation = when {
                        nextMessage.optString("role") == "user" && !nextMessage.has("_eta_observation") -> true
                        !latestUserSettled && latestUserIndex in 0 until split &&
                            nextMessage.optString("role") == "assistant" -> true
                        else -> false
                    }
                    if (keepsRoleAlternation) chosenEnd = split
                }
            }
        }

        val protectedUser = if (!latestUserSettled && latestUserIndex in 0 until chosenEnd) {
            history[latestUserIndex]
        } else {
            null
        }
        val hasRetainedTail = history.drop(chosenEnd).any {
            !(it.optString("role") == "user" && it.has("_eta_observation"))
        }
        return SplitPlan(end = chosenEnd, protectedUser = protectedUser, hasRetainedTail = hasRetainedTail)
    }

    /** 折叠区间里必须真有新内容，否则「压缩」只是在重写同一份摘要。 */
    private fun hasCompactableNewContent(prefix: List<JSONObject>): Boolean {
        val durable = prefix.filterNot { it.optString("role") == "user" && it.has("_eta_observation") }
        if (durable.isEmpty()) return false
        val summaryCount = durable.count { it.optBoolean("_eta_context_summary") }
        return durable.size - summaryCount > 0 || summaryCount > 1
    }

    companion object {
        private const val TAIL_WINDOW_RATIO = 0.15
        private const val MAX_TAIL_TOKENS = 20_000
        private const val DEFAULT_TAIL_TOKENS = 12_000
        private const val CHARS_PER_TOKEN = 3
        private const val MAX_TAIL_FRACTION = 0.40

        fun canSplit(history: List<JSONObject>, end: Int): Boolean {
            if (end <= 0 || end > history.size) return false
            val last = history[end - 1]
            if (last.optString("role") == "user" || history.getOrNull(end)?.optString("role") == "tool") return false
            val open = linkedSetOf<String>()
            history.take(end).forEach { message ->
                AgentConversationCodec.parseToolCalls(message).forEach { open += it.id }
                if (message.optString("role") == "tool") open.remove(message.optString("tool_call_id"))
            }
            return open.isEmpty()
        }

        fun failure(code: String, message: String) = AgentModelFailure(code, false, message)
    }
}
