package io.github.mangi.eta.agent.model

import android.os.SystemClock

import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.AgentTokenUsage
import io.github.mangi.eta.agent.roleplay.RoleplayRunContext
import io.github.mangi.eta.agent.subagent.AgentSubagentToolCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import org.json.JSONArray
import org.json.JSONObject

/** 一次工具观察允许携带的图片总字节的默认上限，超出部分丢弃最早的图，避免请求被模型侧 413 拒掉。 */
private const val MAX_OBSERVATION_IMAGE_BYTES = AgentObservationImageBudget.DEFAULT_BYTES

/**
 * 单次 run 里「上下文超限 → 强制压缩 → 重发」的恢复次数上限。
 *
 * 只兜上游已经拒绝的那一次请求：压一次还不够再压一次，两次仍超限说明摘要本身也塞不进
 * 窗口，继续循环只会空烧请求，此时把原始超限原因如实抛给用户。
 */
private const val MAX_OVERFLOW_RECOVERIES = 2

/**
 * 单次 Agent run 的纯编排循环。
 *
 * 一次 assistant 响应及其完整工具批次构成一个 turn；
 * steering 只在 turn 结束后注入，不能用取消网络或关闭工具资源来模拟。循环不限制模型思考的轮数，
 * 由模型自然结束、取消或错误终止。
 */
internal class AgentLoop(
    private val config: AgentModelClient.ModelConfig,
    private val messages: JSONArray,
    private val tools: JSONArray,
    private val provider: AgentProviderClient,
    private val toolExecutor: AgentModelClient.ToolExecutor,
    private val runController: AgentRunController,
    private val traceFormatter: AgentTraceFormatter,
    private val onEvent: (AgentEvent) -> Unit,
    private val toolsForRound: (() -> JSONArray)? = null,
    /** 远端（MCP）工具名：它们的参数 schema 属于第三方服务器，循环只转发不预检。 */
    private val remoteToolNames: Set<String> = emptySet(),
    private val modelRetry: AgentModelRetry = AgentModelRetry(ModelRetryPolicy.from(config)),
    private val sessionId: String = java.util.UUID.randomUUID().toString(),
    private val transcript: JSONArray = JSONArray(),
    private val systemCount: Int = 0,
    private val operationId: String = sessionId,
    private val onContextSnapshot: (AgentContextSnapshot) -> Unit = {},
    private val onTranscript: (List<AgentModelClient.ConversationMessage>) -> Unit = {},
    private val purpose: ProviderRequestPurpose = ProviderRequestPurpose.CHAT,
    private val roleplayContext: RoleplayRunContext? = null,
    initialSupplementIndex: Int = 0,
    private val visionRouter: AgentVisionRouter = AgentVisionRouter(operationId, config),
    /** 本轮运行内已通过 tool_search 解锁的延迟工具；跨轮保持，运行结束清空。 */
    private val unlockState: AgentToolUnlockState = AgentToolUnlockState(),
) {
    data class Result(
        val content: String,
        val reasoningContent: String,
        val sensitiveToolCallIds: Set<String>,
    )

    private data class ToolOutcome(
        val call: AgentModelClient.ToolCall,
        val result: AgentModelClient.ToolResult,
    )

    private var availableToolNames = emptySet<String>()
    private var toolCallValidator = AgentToolCallValidator(localToolsOnly(tools))
    private val accumulatedReasoning = StringBuilder()
    private val sensitiveToolCallIds = linkedSetOf<String>()
    private val toolBatchLock = Any()
    private var pendingToolImageMessage: JSONObject? = null
    /** 观察图片预算：接口回过 413 就收紧，避免每轮都先把大包发出去再被拒。 */
    private val observationImageBudget = AgentObservationImageBudget(MAX_OBSERVATION_IMAGE_BYTES)
    private val context = AgentContextSession(
        config, messages, systemCount, operationId, provider, runController,
        { sensitiveToolCallIds }, onEvent, onContextSnapshot, { transcript.length() },
        roleplay = roleplayContext != null,
    )
    private var supplementIndex = initialSupplementIndex

    /**
     * 每一轮定稿后的用量（每个 assistant 消息对应一轮请求）。
     *
     * 工具批次是这一轮响应之后才跑的，所以工具耗时只能在批次结束时再补发一次用量，
     * 覆盖到同一轮的消息上；这样「模型用时 / 工具调用用时 / TTFT」是同一轮口径，
     * 不会出现一个按条、一个按整轮累加的对不上。
     */
    private val usageByRound = HashMap<Int, AgentTokenUsage>()

    /** 本次 run 的用量累计：面板按「整轮任务」展示，所以各项都要跨请求累加。 */
    private class RunUsageTotals {
        var input = 0
        var output = 0
        var cached = 0
        var durationMs = 0L
        var firstTokenMs = 0L
        var requests = 0
        var toolMs = 0L
    }

    private val runTotals = RunUsageTotals()

    fun contextSnapshot(): AgentContextSnapshot? = context.snapshot()

    private fun appendMessage(message: JSONObject) {
        messages.put(message)
        transcript.put(message)
    }

    private var publishedTranscriptSize = 0

    private fun publishTranscript() {
        if (publishedTranscriptSize == transcript.length()) return
        onTranscript(AgentConversationCodec.transcript(transcript, 0, sensitiveToolCallIds))
        publishedTranscriptSize = transcript.length()
    }

    fun compactOnly(): Result {
        visionRouter.projectImagesInPlace(messages, operationId, runController)
        context.compact(force = true)
        return Result("", "", emptySet())
    }

    fun reasoningSnapshot(): String = accumulatedReasoning.toString().trim()

    fun sensitiveToolCallIdsSnapshot(): Set<String> = sensitiveToolCallIds.toSet()

    fun run(): Result {
        var round = 1
        var precedingTools: JSONArray? = null
        // 上下文窗口被撑爆的自动恢复次数：压缩成功就重发同一回合，不让用户手点「继续」。
        var overflowRecoveries = 0

        while (true) {
            runController.throwIfCancelled()
            if (purpose.allowsTools) appendPendingSteeringMessage()
            // Project before compaction and the parent provider: no image is sent to the primary route.
            visionRouter.projectImagesInPlace(messages, operationId, runController) { identity ->
                val label = "视觉模型：${identity.providerName} / ${identity.model}（provider=${identity.providerId}, entry=${identity.entryId}, run=${identity.parentRunId}）\n"
                val index = 1_000_000 + round
                onEvent(AgentEvent.AssistantBlockStart(round, AgentEvent.AssistantBlockKind.TEXT, index, "vision-$operationId-$round"))
                onEvent(AgentEvent.AssistantBlockDelta(round, AgentEvent.AssistantBlockKind.TEXT, index, label.length, label))
                onEvent(AgentEvent.AssistantBlockEnd(round, AgentEvent.AssistantBlockKind.TEXT, index, "vision-$operationId-$round", contentChars = label.length))
            }

            // 带签名的工具链沿用发出调用时的请求前缀，工具链完成后再刷新目录。
            val roundTools = if (SignedToolContext.hasPendingResponse(messages)) {
                precedingTools ?: tools
            } else if (purpose.allowsTools) {
                toolsForRound?.invoke() ?: tools
            } else {
                JSONArray()
            }
            precedingTools = roundTools
            availableToolNames = (0 until roundTools.length()).mapNotNullTo(mutableSetOf()) { index ->
                roundTools.optJSONObject(index)?.optJSONObject("function")?.optString("name")
            }
            toolCallValidator = AgentToolCallValidator(localToolsOnly(roundTools))
            publishTranscript()
            if (purpose.allowsTools) context.compact()
            val requestMessages = AssistantScreenContextProjection.project(
                roleplayContext?.projectMessages(messages) ?: messages,
            )
            var roundInputTokens: Int? = null
            val reasoningLengthBeforeRound = accumulatedReasoning.length
            var completedRound: AgentModelRetry.Result? = null
            // 托管工具一旦在服务端启动，重放同一回合会重复其副作用，因此这种回合只能如实失败。
            var hostedToolStartedThisRound = false
            try {
                completedRound = modelRetry.complete(
                    initialRound = round,
                    initialRequest = ProviderRequest(config, requestMessages, roundTools, sessionId, purpose),
                    provider = provider,
                    controller = runController,
                    onEvent = { event ->
                        if (event is AgentEvent.RoundStarted) roundInputTokens = null
                        val forwarded = if (event is AgentEvent.UsageReceived) {
                            accumulateRunTotals(event)
                        } else {
                            event
                        }
                        if (forwarded is AgentEvent.UsageReceived) {
                            synchronized(usageByRound) { usageByRound[forwarded.round] = forwarded.usage }
                        }
                        onEvent(forwarded)
                    },
                    onProviderEvent = { attemptRound, providerEvent ->
                        if (providerEvent is ProviderEvent.HostedToolStarted) hostedToolStartedThisRound = true
                        if (!purpose.allowsTools && (providerEvent is ProviderEvent.HostedToolStarted ||
                                providerEvent is ProviderEvent.SearchSuggestions ||
                                providerEvent is ProviderEvent.BlockStart && providerEvent.kind == AssistantBlockKind.TOOL_CALL)) {
                            throw AgentModelFailure("REPLY_REWRITE_TOOL_CALL", false, "改写回复时模型请求了工具，已停止；原回复未改变。")
                        }
                        if (providerEvent is ProviderEvent.Usage) {
                            roundInputTokens = providerEvent.contextInputTokens ?: roundInputTokens
                        }
                        if (providerEvent is ProviderEvent.BlockDelta &&
                            providerEvent.kind == AssistantBlockKind.THINKING
                        ) {
                            accumulatedReasoning.append(providerEvent.delta)
                        }
                        providerEvent.toAgentEvent(attemptRound)?.let(onEvent)
                    },
                    discardAttemptReasoning = { accumulatedReasoning.setLength(reasoningLengthBeforeRound) },
                ).also { response ->
                    rejectContentFilter(response.response)
                    if (purpose == ProviderRequestPurpose.CHAT) validateChatResponse(response.response)
                }
            } catch (failure: AgentModelFailure) {
                // 上游已经明确「上下文超限」时，直接把历史压掉再重发，不要把选择权丢给用户。
                if (failure.code != AgentModelFailure.CONTEXT_OVERFLOW ||
                    overflowRecoveries >= MAX_OVERFLOW_RECOVERIES ||
                    hostedToolStartedThisRound ||
                    !config.autoCompactionEnabled
                ) {
                    throw failure
                }
                overflowRecoveries++
                onEvent(AgentEvent.ContextCompaction(operationId, "recovering", null, reasonCode = "CONTEXT_OVERFLOW"))
                // 压缩本身失败时仍要报原始的超限原因，不能让用户看到一句无关的摘要错误。
                if (runCatching { context.compact(force = true) }.isFailure) throw failure
                continue
            } finally {
                // 同一回合的重试仍需原始观察；整个回合结束后才移除截图。
                discardPendingToolImageMessage()
            }
            val roundResult = completedRound ?: continue
            context.observeInputTokens(roundInputTokens)
            round = roundResult.round
            // 这次是靠丢图才发出去的：说明接口的请求体上限比当前预算低，后续按更小的预算裁剪。
            if (roundResult.imagesStrippedForSize) observationImageBudget.tighten()
            val providerResponse = roundResult.response

            runController.throwIfCancelled()
            val assistantMessage = providerResponse.assistantMessage
            val toolCalls = AgentConversationCodec.parseToolCalls(assistantMessage)
            if (!purpose.allowsTools && toolCalls.isNotEmpty()) {
                throw AgentModelFailure("REPLY_REWRITE_TOOL_CALL", false, "改写回复时模型请求了工具，已停止；原回复未改变。")
            }
            if (purpose == ProviderRequestPurpose.REPLY_REWRITE && providerResponse.stopReason != AssistantStopReason.END_TURN) {
                throw AgentModelFailure("REPLY_REWRITE_INCOMPLETE", false, "模型未返回完整的改写回复；原回复未改变。")
            }
            val assistantReasoning = assistantMessage.optString("reasoning_content")
            if (
                assistantReasoning.isNotBlank() &&
                accumulatedReasoning.length == reasoningLengthBeforeRound
            ) {
                accumulatedReasoning.append(assistantReasoning)
            }

            appendMessage(
                AgentConversationCodec.assistantHistoryMessage(
                    source = assistantMessage,
                    toolCalls = toolCalls,
                ).put("_eta_message_id", "assistant-$operationId-$round")
            )
            onEvent(
                AgentEvent.AssistantReceived(
                    round = round,
                    contentChars = assistantMessage.optString("content").length,
                    reasoningContent = assistantReasoning,
                    toolNames = toolCalls.map { it.name },
                )
            )

            if (toolCalls.isNotEmpty()) {
                val batchStartedAt = SystemClock.elapsedRealtime()
                val outcomes = executeToolBatch(round, toolCalls, providerResponse.stopReason)
                publishToolDuration(round, (SystemClock.elapsedRealtime() - batchStartedAt).coerceAtLeast(0))
                outcomes.forEach { outcome ->
                    appendMessage(AgentConversationCodec.toolResultMessage(outcome.call, outcome.result))
                }
                publishTranscript()
                appendToolImages(round, outcomes)
                publishTranscript()
                // 交互式方案询问：本轮干净收尾，等用户点选后再由下一轮继续。
                val awaitingQuestion = outcomes.firstOrNull { outcome ->
                    outcome.call.name == io.github.mangi.eta.agent.question.AgentUserQuestionToolCatalog.TOOL_NAME &&
                        !outcome.result.command.isNullOrBlank()
                }
                if (awaitingQuestion != null) {
                    if (purpose.allowsTools) context.compact(final = true)
                    val summary = assistantMessage.optString("content").trim().ifBlank {
                        io.github.mangi.eta.agent.question.UserQuestionToolExecutor.awaitingSelectionFallbackText(
                            awaitingQuestion.result.command!!,
                        )
                    }
                    onEvent(AgentEvent.RunFinished(round = round, contentChars = summary.length))
                    unlockState.clear()
                    return Result(
                        content = summary,
                        reasoningContent = reasoningSnapshot(),
                        sensitiveToolCallIds = sensitiveToolCallIds.toSet(),
                    )
                }
                round += 1
                continue
            }

            publishTranscript()

            // assistant 已自然结束时再检查 steering。这样补充消息不会丢掉刚完成的回答。
            if (purpose.allowsTools && appendPendingSteeringOrSeal()) {
                round += 1
                continue
            }

            val content = assistantMessage.optString("content").trim()
            if (content.isBlank() || content == "null") {
                val finishReason = assistantMessage.optString("finish_reason")
                error("模型接口第 $round 轮返回为空${finishReason.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()}")
            }

            publishTranscript()
            if (purpose.allowsTools) context.compact(final = true)
            onEvent(AgentEvent.RunFinished(round = round, contentChars = content.length))
            unlockState.clear()
            return Result(
                content = content,
                reasoningContent = reasoningSnapshot(),
                sensitiveToolCallIds = sensitiveToolCallIds.toSet(),
            )
        }
    }

    /**
     * 拒答或过滤会在流中途截断回复，半截正文、思考块和工具调用都不能进入上下文：
     * 带着被截断的签名块继续请求会被上游判定为改动了 thinking 块，同一会话随后每轮都会 400。
     * 因此不写入 history、不执行工具，直接结束本次运行，由用户改写请求或换模型。
     */
    private fun rejectContentFilter(response: ProviderResponse) {
        if (response.stopReason != AssistantStopReason.CONTENT_FILTER) return
        val explanation = response.assistantMessage.optJSONObject("stop_details")
            ?.let { details -> details.optString("explanation").takeUnless { details.isNull("explanation") } }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        throw AgentModelFailure(
            "MODEL_CONTENT_FILTER",
            false,
            buildString {
                append("模型服务商拦截了本次回复，未完成的内容已丢弃。")
                explanation?.let { append("服务商说明：").append(it) }
                append("请修改或删除触发拦截的请求后重试，或换用其他模型。")
            },
        )
    }

    private fun validateChatResponse(response: ProviderResponse) {
        val message = response.assistantMessage
        if (AgentConversationCodec.parseToolCalls(message).isNotEmpty()) return
        val content = message.optString("content").trim()
        if (content.isNotBlank() && content != "null") return
        throw when (response.stopReason) {
            AssistantStopReason.OUTPUT_LIMIT ->
                AgentModelFailure("MODEL_OUTPUT_LIMIT", false, "模型输出额度已耗尽但未生成正文，请检查输出上限或降低思考强度。")
            else -> AgentModelFailure("MODEL_EMPTY_RESPONSE", false, "模型未返回正文或工具调用，请检查服务商状态。")
        }
    }

    private fun appendPendingSteeringMessage(): Boolean = consumeSteeringMessage(sealIfEmpty = false)

    private fun appendPendingSteeringOrSeal(): Boolean = consumeSteeringMessage(sealIfEmpty = true)

    private fun consumeSteeringMessage(sealIfEmpty: Boolean): Boolean =
        runController.consumeSteeringMessage(sealIfEmpty) { supplement, messageId, index ->
            val message = if (messageId.isBlank()) steeringMessage(supplement) else {
                supplementIndex = maxOf(supplementIndex, index)
                AgentConversationCodec.userTextMessage(steeringPrompt(supplement))
                    .put("_eta_message_id", messageId)
            }
            appendMessage(message)
            context.userAppended()
        }

    private fun steeringPrompt(supplement: String): String =
        "用户补充指令：$supplement\n\n请基于当前任务上下文继续执行，不要从头重复已经完成或已经验证过的操作。"

    private fun steeringMessage(supplement: String): JSONObject =
        AgentConversationCodec.userTextMessage(steeringPrompt(supplement))
            .put("_eta_message_id", "user-$operationId-supplement-${++supplementIndex}")

    /** 过滤掉远端工具后的本地工具清单，用于参数预检；远端工具交给服务器自己判。 */
    private fun localToolsOnly(tools: JSONArray): JSONArray {
        if (remoteToolNames.isEmpty()) return tools
        val local = JSONArray()
        for (index in 0 until tools.length()) {
            val entry = tools.optJSONObject(index) ?: continue
            val name = entry.optJSONObject("function")?.optString("name").orEmpty()
            if (name.isBlank() || name !in remoteToolNames) local.put(entry)
        }
        return local
    }

    private fun executeToolBatch(
        round: Int,
        toolCalls: List<AgentModelClient.ToolCall>,
        stopReason: AssistantStopReason,
    ): List<ToolOutcome> {
        if (stopReason != AssistantStopReason.TOOL_USE) {
            return toolCalls.map { call ->
                when (stopReason) {
                    AssistantStopReason.OUTPUT_LIMIT -> rejectedToolOutcome(
                        round, call, "TRUNCATED_TOOL_CALL",
                        "模型输出达到长度上限，工具参数可能不完整；本次调用未执行，请重新提交完整参数。",
                    )
                    else -> rejectedToolOutcome(
                        round, call, "UNEXPECTED_TOOL_CALL",
                        "模型在 ${stopReason.name} 终止状态下返回了工具调用；本批调用未执行，请重新规划。",
                    )
                }
            }
        }

        val outcomes = mutableListOf<ToolOutcome>()
        var index = 0
        while (index < toolCalls.size) {
            val current = toolCalls[index]
            if (current.name == AgentSubagentToolCatalog.TOOL_NAME && current.name in availableToolNames) {
                val parallelBatch = mutableListOf<AgentModelClient.ToolCall>()
                while (
                    index < toolCalls.size &&
                    toolCalls[index].name == AgentSubagentToolCatalog.TOOL_NAME &&
                    toolCalls[index].name in availableToolNames
                ) {
                    parallelBatch += toolCalls[index].copy(round = round)
                    index += 1
                }
                if (parallelBatch.size == 1) {
                    outcomes += executeTool(round, parallelBatch.single())
                } else {
                    outcomes += executeParallelSubagents(round, parallelBatch)
                }
            } else {
                outcomes += executeTool(round, current.copy(round = round))
                index += 1
            }
        }
        return outcomes
    }

    private fun executeParallelSubagents(
        round: Int,
        calls: List<AgentModelClient.ToolCall>,
    ): List<ToolOutcome> {
        runController.throwIfCancelled()
        calls.forEach { toolCall ->
            synchronized(toolBatchLock) {
                onEvent(
                    AgentEvent.ToolStarted(
                        round = round,
                        toolCallId = toolCall.id,
                        name = toolCall.name,
                        argsPreview = traceFormatter.summarizeArguments(toolCall),
                        command = traceFormatter.displayCommand(toolCall),
                    ),
                )
            }
        }
        val outcomes = runBlocking(Dispatchers.IO) {
            supervisorScope {
                calls.map { toolCall ->
                    async {
                        val result = try {
                            redactedHistoryResult(toolCall) ?: toolExecutor.execute(toolCall)
                        } catch (throwable: Exception) {
                            if (runController.isCancelled) {
                                AgentModelClient.ToolResult(
                                    content = JSONObject()
                                        .put("ok", false)
                                        .put("code", "SUBAGENT_CANCELLED")
                                        .put("message", "已停止")
                                        .toString(),
                                )
                            } else {
                                AgentModelClient.ToolResult(
                                    content = JSONObject()
                                        .put("ok", false)
                                        .put("code", "TOOL_ERROR")
                                        .put("message", throwable.message ?: throwable.javaClass.simpleName)
                                        .toString(),
                                )
                            }
                        }
                        synchronized(toolBatchLock) {
                            if (result.sensitive || AgentSensitiveToolPolicy.isSensitive(toolCall.name)) {
                                sensitiveToolCallIds += toolCall.id
                            }
                            if (!runController.isCancelled) {
                                emitToolFinished(round, toolCall, result)
                            }
                        }
                        ToolOutcome(toolCall, result)
                    }
                }.awaitAll()
            }
        }
        runController.throwIfCancelled()
        return outcomes

    }

    private fun executeTool(
        round: Int,
        toolCall: AgentModelClient.ToolCall,
    ): ToolOutcome {
        runController.throwIfCancelled()
        val unlocked = unlockState.isUnlocked(toolCall.name)
        // 常驻目录里的工具、调用方显式附带的远端（MCP）工具、本轮已解锁的延迟工具放行；
        // 既不在本轮下发 schema 里、也没被 tool_search 解锁的调用才拦截。
        if (toolCall.name !in availableToolNames && toolCall.name !in remoteToolNames && !unlocked) {
            return rejectedToolOutcome(
                round = round,
                toolCall = toolCall,
                code = "TOOL_NOT_AVAILABLE",
                message = "工具未常驻下发；请先用 tool_search 检索该能力，再按返回的参数文档调用",
            )
        }
        val roundCall = if (toolCall.round == round) toolCall else toolCall.copy(round = round)
        // 远端（MCP）工具：参数 schema 属第三方服务器，循环只转发不预检。
        // 已解锁的本地延迟工具：延迟索引里能查到参数定义时仍做预检（必填项/类型/取值范围）；
        // 查不到定义的才放行交给执行侧处理。
        val deferredLocal = AgentToolDeferredIndex.lookup(toolCall.name, operationId)
        val needsPreflight = when {
            toolCall.name in remoteToolNames -> false
            unlocked -> deferredLocal != null
            else -> true
        }
        if (needsPreflight) {
            val validator = if (unlocked) {
                AgentToolCallValidator(
                    JSONArray().put(JSONObject().put("function", deferredLocal!!.schema)),
                )
            } else {
                toolCallValidator
            }
            validator.validate(roundCall)?.let { validationError ->
                return rejectedToolOutcome(
                    round = round,
                    toolCall = roundCall,
                    code = "INVALID_TOOL_ARGUMENTS",
                    message = validationError,
                )
            }
        }

        onEvent(
            AgentEvent.ToolStarted(
                round = round,
                toolCallId = roundCall.id,
                name = roundCall.name,
                argsPreview = traceFormatter.summarizeArguments(roundCall),
                command = traceFormatter.displayCommand(roundCall),
            )
        )

        val result = try {
            // 并发会话共用一块屏幕和一个终端环境：需要独占的工具在这里全局排队。
            redactedHistoryResult(roundCall) ?: AgentToolGate.withGate(toolCall.name) { toolExecutor.execute(roundCall) }

        } catch (throwable: Exception) {
            runController.throwIfCancelled()
            AgentModelClient.ToolResult(
                content = JSONObject()
                    .put("ok", false)
                    .put("code", "TOOL_ERROR")
                    .put("message", throwable.message ?: throwable.javaClass.simpleName)
                    .toString(),
            )
        }
        if (result.sensitive || AgentSensitiveToolPolicy.isSensitive(roundCall.name)) {
            sensitiveToolCallIds += roundCall.id
        }

        // tool_search 回执里出现过的工具，在本次运行后续轮次保持可调用。
        if (roundCall.name == AgentToolSearch.TOOL_NAME) {
            recordUnlockedFromSearch(result.content)
        }

        emitToolFinished(round, roundCall, result)
        return ToolOutcome(roundCall, result)
    }

    /** 解析 tool_search 回执，把命中工具名登记进本轮解锁集合；回执格式异常时静默忽略。 */
    private fun recordUnlockedFromSearch(content: String) {
        val receipt = runCatching { JSONObject(content) }.getOrNull() ?: return
        val matches = receipt.optJSONArray("matches") ?: return
        val names = (0 until matches.length()).mapNotNull { index ->
            matches.optJSONObject(index)?.optString("tool").takeUnless { it.isNullOrBlank() }
        }
        unlockState.unlockAll(names)
    }

    private fun rejectedToolOutcome(
        round: Int,
        toolCall: AgentModelClient.ToolCall,
        code: String,
        message: String,
    ): ToolOutcome {
        onEvent(
            AgentEvent.ToolStarted(
                round = round,
                toolCallId = toolCall.id,
                name = toolCall.name,
                argsPreview = traceFormatter.summarizeArguments(toolCall),
                command = traceFormatter.displayCommand(toolCall),
            )
        )
        val result = AgentModelClient.ToolResult(
            content = JSONObject()
                .put("ok", false)
                .put("code", code)
                .put("message", message)
                .toString(),
            sensitive = AgentSensitiveToolPolicy.isSensitive(toolCall.name),
        )
        if (result.sensitive) sensitiveToolCallIds += toolCall.id
        emitToolFinished(round, toolCall, result)
        return ToolOutcome(toolCall, result)
    }

    private fun emitToolFinished(
        round: Int,
        toolCall: AgentModelClient.ToolCall,
        result: AgentModelClient.ToolResult,
    ) {
        onEvent(
            AgentEvent.ToolFinished(
                round = round,
                toolCallId = toolCall.id,
                name = toolCall.name,
                resultSummary = traceFormatter.summarizeResult(toolCall.name, result),
                imageCount = result.images.size,
                imageBytes = result.images.sumOf { it.bytes },
                success = traceFormatter.isSuccessResult(result),
                command = result.command,
            )
        )
    }

    private fun appendToolImages(
        round: Int,
        outcomes: List<ToolOutcome>,
    ) {
        // 每个已完成结果立即落盘；图片观察仍统一放在完整工具批次之后。
        val imageOutcomes = outcomes.filter { outcome -> outcome.result.images.isNotEmpty() }
        if (imageOutcomes.isEmpty()) {
            return
        }

        // 工具截图是瞬时观察，不是会话资产。下一次思考消费后立即删除。
        discardPendingToolImageMessage()
        val images = imageOutcomes.flatMap { outcome -> outcome.result.images }
        // 一次观察的图片总字节有上限：模型侧 413 基本都是图片太多/太大，
        // 与其整轮失败，不如在这里先裁到预算内（保留最新的几张）。
        val budgetedImages = images.fitImageBudget(observationImageBudget.bytes)
        val droppedImages = images.size - budgetedImages.size
        val toolNames = imageOutcomes
            .map { outcome -> outcome.call.name }
            .distinct()
            .joinToString(", ")
        pendingToolImageMessage = AgentConversationCodec.userMessage(
            text = "Latest observation image(s) returned by tool(s): $toolNames." +
                if (droppedImages > 0) " ($droppedImages image(s) dropped to fit the request size budget)" else "",
            images = budgetedImages,
        ).put("_eta_observation", true).also(messages::put)

        imageOutcomes.forEach { outcome ->
            onEvent(
                AgentEvent.ToolImagesAttached(
                    round = round,
                    toolName = outcome.call.name,
                    imageCount = outcome.result.images.size,
                    imageBytes = outcome.result.images.sumOf { it.bytes },
                )
            )
        }
    }

    /**
     * 按总字节裁剪观察图片，保留靠后的（最新）几张；至少留一张，
     * 避免把“看屏幕”这个能力整个裁没。
     */
    private fun List<AgentModelClient.ModelImage>.fitImageBudget(maxBytes: Int): List<AgentModelClient.ModelImage> {
        if (sumOf { it.bytes } <= maxBytes) return this
        val kept = ArrayList<AgentModelClient.ModelImage>()
        var used = 0
        for (image in asReversed()) {
            if (kept.isNotEmpty() && used + image.bytes > maxBytes) break
            kept += image
            used += image.bytes
            if (used >= maxBytes) break
        }
        kept.reverse()
        return kept
    }

    private fun discardPendingToolImageMessage() {        val pending = pendingToolImageMessage ?: return
        pendingToolImageMessage = null
        for (index in messages.length() - 1 downTo 0) {
            if (messages.optJSONObject(index) === pending) {
                messages.remove(index)
                return
            }
        }
    }

    /**
     * 把一次请求的用量并进本 run 的累计，并把「整轮任务」口径的用量发出去。
     *
     * 面板上的输入 / 输出 / 缓存 / 模型用时 / 首 token 都是**整轮**口径（参考图也是这个量级），
     * 单次响应的数字放进同一个面板就会自相矛盾：模型用时是一次请求的，工具用时却是整轮的。
     */
    private fun accumulateRunTotals(event: AgentEvent.UsageReceived): AgentEvent.UsageReceived {
        val usage = event.usage
        val totals = synchronized(runTotals) {
            usage.inputTokens?.let { runTotals.input += it }
            usage.outputTokens?.let { runTotals.output += it }
            usage.cachedTokens?.let { runTotals.cached += it }
            usage.requestDurationMs?.let { runTotals.durationMs += it }
            usage.firstTokenMs?.let {
                runTotals.firstTokenMs += it
                runTotals.requests += 1
            }
            runTotals
        }
        return event.copy(
            usage = usage.copy(
                inputTokens = totals.input.takeIf { it > 0 },
                outputTokens = totals.output.takeIf { it > 0 },
                cachedTokens = totals.cached.takeIf { it > 0 },
                requestDurationMs = totals.durationMs.takeIf { it > 0 },
                firstTokenMs = totals.firstTokenMs.takeIf { it > 0 },
                requestCount = totals.requests.takeIf { it > 0 },
                toolDurationMs = totals.toolMs.takeIf { it > 0 },
            ),
        )
    }

    /**
     * 工具批次跑完后，把累计工具耗时补回这一轮的用量上。
     *
     * 定稿用量是在响应结束时发的，那时工具还没跑；不补这一次，面板上的「工具调用用时」
     * 要么没有，要么停在上一轮的数值。
     */
    private fun publishToolDuration(round: Int, elapsedMs: Long) {
        val total = synchronized(runTotals) {
            runTotals.toolMs += elapsedMs.coerceAtLeast(0)
            runTotals.toolMs
        }
        val base = synchronized(usageByRound) { usageByRound[round] } ?: return
        val updated = base.copy(toolDurationMs = total)
        synchronized(usageByRound) { usageByRound[round] = updated }
        onEvent(AgentEvent.UsageReceived(round, updated))
    }

    /**
     * 给一次响应的用量补上「上下文构成」估算。
     *
     * 只有拿到服务端用量时才做（否则面板没有实测总量可对照）；
     * 工具目录用 run 开始时发布的那份，避免每轮重建 190KB 的 MCP schema。
     */
    private fun AgentTokenUsage.withContextComposition(): AgentTokenUsage {
        val estimate = AgentContextComposition.estimate(messages, systemCount, tools)
        if (estimate.isEmpty) return this
        return copy(
            systemPromptTokens = estimate.systemPromptTokens,
            toolDefinitionTokens = estimate.toolDefinitionTokens,
            conversationTokens = estimate.conversationTokens,
        )
    }

    private fun ProviderEvent.toAgentEvent(round: Int): AgentEvent? =
        when (this) {
            ProviderEvent.RequestStarted -> AgentEvent.ProviderRequestStarted(round)
            is ProviderEvent.ResponseHeaders -> AgentEvent.ProviderResponseStarted(round, httpCode)
            is ProviderEvent.BlockStart -> AgentEvent.AssistantBlockStart(
                round = round,
                kind = kind.toRuntimeKind(),
                index = index,
                blockId = blockId,
                name = name,
            )
            is ProviderEvent.BlockDelta -> AgentEvent.AssistantBlockDelta(
                round = round,
                kind = kind.toRuntimeKind(),
                index = index,
                deltaChars = delta.length,
                delta = delta,
            )
            is ProviderEvent.BlockEnd -> AgentEvent.AssistantBlockEnd(
                round = round,
                kind = kind.toRuntimeKind(),
                index = index,
                blockId = blockId,
                name = name,
                contentChars = content.length,
                replacementContent = content.takeIf { replaceContent },
            )
            is ProviderEvent.Usage -> AgentEvent.UsageReceived(round = round, usage = usage.withContextComposition())
            is ProviderEvent.HostedToolStarted -> AgentEvent.HostedToolStarted(
                round = round,
                toolCallId = id,
                name = name,
            )
            is ProviderEvent.HostedToolFinished -> AgentEvent.HostedToolFinished(
                round = round,
                toolCallId = id,
                name = name,
                success = success,
            )
            is ProviderEvent.SearchSuggestions -> AgentEvent.SearchSuggestions(round, index, html)
            is ProviderEvent.Completed -> null
        }

    private fun AssistantBlockKind.toRuntimeKind(): AgentEvent.AssistantBlockKind =
        when (this) {
            AssistantBlockKind.TEXT -> AgentEvent.AssistantBlockKind.TEXT
            AssistantBlockKind.THINKING -> AgentEvent.AssistantBlockKind.THINKING
            AssistantBlockKind.TOOL_CALL -> AgentEvent.AssistantBlockKind.TOOL_CALL
        }

    /**
     * 脱敏历史里的工具调用只剩一个版本化标记（见 [SensitiveHistoryProjection]）。
     * 这类记录是历史，不是本轮的真实调用：即使模型把它当参数回显，也绝不能真的执行。
     */
    private fun redactedHistoryResult(call: AgentModelClient.ToolCall): AgentModelClient.ToolResult? {
        if (!SensitiveHistoryProjection.isArgumentsMarker(call.argumentsJson)) return null
        return AgentModelClient.ToolResult(
            content = org.json.JSONObject()
                .put("ok", false)
                .put("code", "PRIVATE_HISTORY_REDACTED")
                .put(
                    "message",
                    "该调用来自脱敏的历史记录，参数与结果没有写入持久会话，因此不能执行。" +
                        "如需继续，请用当前参数重新调用 ${call.name}。",
                )
                .toString(),
            sensitive = true,
        )
    }
}
