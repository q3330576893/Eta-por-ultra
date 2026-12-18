package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.AgentTokenUsage
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Gemini Developer API `models/{model}:streamGenerateContent?alt=sse` 的增量读取器。
 *
 * 与 [GeminiInteractionsStream] 共用同一套上游契约，因此轮次循环和历史编解码不需要区分方言：
 * - 增量展示只通过 `BlockStart` / `BlockDelta` / `BlockEnd` 发布，块序号按到达顺序递增；
 * - 带 `thought: true` 的文本 part 归入 `THINKING` 块并累积到 `reasoning_content`，绝不混进正文；
 * - `functionCall` part 在 Developer API 里一次下发完整参数，因此就地构成
 *   `BlockStart` + `BlockDelta` + `BlockEnd` 的完整工具调用块，id 稳定为 `call_<块序号>_<函数名>`；
 * - `usageMetadata` 累积后以 `ProviderEvent.Usage` 发布一次；
 * - 返回的助手消息与 Interactions 同形：
 *   `{role:"assistant", content, finish_reason, reasoning_content?, tool_calls?:[{id,type,function:{name,arguments}}]}`。
 *
 * 该方言不下发 Interactions 的 step / 签名，所以这里不写 `_eta_gemini_steps`，
 * 历史回放走 `GeminiHistoryFormatter` 的纯文本投影。
 */
internal class GeminiGenerateContentStream(
    private val onEvent: (ProviderEvent) -> Unit,
) {
    private class Block(
        val kind: AssistantBlockKind,
        val index: Int,
        val content: StringBuilder = StringBuilder(),
    )

    private val text = StringBuilder()
    private val thought = StringBuilder()
    private val toolCalls = JSONArray()
    private var usage = AgentTokenUsage()
    private var nextIndex = 0
    private var visible: Block? = null
    private var assistant: JSONObject? = null
    private var receivedChars = 0L

    fun read(stream: InputStream, controller: AgentRunController): JSONObject {
        readProviderSse(stream, controller) { _, data -> accept(controller, data) }
        return assistant ?: throw AgentModelFailure.incompleteStream(INCOMPLETE_MESSAGE)
    }

    private fun accept(controller: AgentRunController, data: String): Boolean {
        receivedChars += data.length
        if (data.length > MAX_EVENT_CHARS || receivedChars > MAX_STREAM_CHARS) malformed()
        // Developer API 不发送 [DONE]；真遇到时按协议容错跳过，不当作正文。
        if (data == "[DONE]") return true
        val chunk = try {
            JSONObject(data)
        } catch (_: JSONException) {
            return true
        }
        chunk.optJSONObject("error")?.let { error ->
            throw AgentModelFailure.stream(error, "Gemini 流式响应返回错误。")
        }
        chunk.optJSONObject("usageMetadata")?.let(::mergeUsage)
        val candidates = chunk.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            // 没有候选时只可能是「只带用量」的收尾 chunk，或前置安全过滤拦下的请求。
            val blocked = chunk.optJSONObject("promptFeedback")?.opt("blockReason") as? String
            if (!blocked.isNullOrBlank()) {
                finish(controller, CONTENT_FILTER_REASON)
                return false
            }
            return true
        }
        for (position in 0 until candidates.length()) {
            val candidate = candidates.optJSONObject(position) ?: continue
            candidate.optJSONObject("content")?.optJSONArray("parts")?.let { parts ->
                for (part in 0 until parts.length()) {
                    val value = parts.optJSONObject(part) ?: continue
                    acceptPart(controller, value)
                }
            }
            val reason = candidate.opt("finishReason") as? String
            if (!reason.isNullOrBlank()) {
                finish(controller, finishReason(reason))
                return false
            }
        }
        return true
    }

    private fun acceptPart(controller: AgentRunController, part: JSONObject) {
        val call = part.optJSONObject("functionCall")
        if (call != null) {
            acceptCall(controller, call)
            return
        }
        val content = part.opt("text") as? String
        if (content == null) {
            // 空 part（例如只携带 thoughtSignature 的占位）忽略；其它模态明确报告不支持，避免静默丢内容。
            if (part.has("inlineData") || part.has("fileData") ||
                part.has("executableCode") || part.has("codeExecutionResult")
            ) {
                throw AgentModelFailure(
                    "GEMINI_UNSUPPORTED_OUTPUT", false,
                    "Gemini 返回了当前不支持的输出模态（图片/文件/代码执行）。",
                )
            }
            return
        }
        if (content.isEmpty()) return
        val thinking = part.opt("thought") as? Boolean ?: false
        if (thinking) thought.append(content) else text.append(content)
        appendVisible(controller, if (thinking) AssistantBlockKind.THINKING else AssistantBlockKind.TEXT, content)
    }

    private fun acceptCall(controller: AgentRunController, call: JSONObject) {
        val name = (call.opt("name") as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: malformed()
        val arguments = normalizeArguments(call)
        if (arguments.length > MAX_ARGUMENT_CHARS) malformed()
        if (nextIndex >= MAX_BLOCKS) malformed()
        val index = nextIndex++
        val id = "call_${index}_$name"
        emit(controller, ProviderEvent.BlockStart(AssistantBlockKind.TOOL_CALL, index, blockId = id, name = name))
        emit(controller, ProviderEvent.BlockDelta(AssistantBlockKind.TOOL_CALL, index, arguments))
        emit(
            controller,
            ProviderEvent.BlockEnd(
                AssistantBlockKind.TOOL_CALL, index,
                blockId = id, name = name, content = arguments,
            ),
        )
        toolCalls.put(
            JSONObject().put("id", id).put("type", "function")
                .put("function", JSONObject().put("name", name).put("arguments", arguments)),
        )
    }

    /** 同一类可见块连续到达时并入同一块，类型切换才切换块序号（思考与正文交错不会串块）。 */
    private fun appendVisible(controller: AgentRunController, kind: AssistantBlockKind, delta: String) {
        val current = visible
        val block = if (current != null && current.kind == kind) current else {
            current?.let { closeVisible(controller, it) }
            Block(kind, nextIndex++).also {
                if (nextIndex > MAX_BLOCKS) malformed()
                visible = it
                emit(controller, ProviderEvent.BlockStart(kind, it.index))
            }
        }
        block.content.append(delta)
        emit(controller, ProviderEvent.BlockDelta(kind, block.index, delta))
    }

    private fun closeVisible(controller: AgentRunController, block: Block) {
        emit(controller, ProviderEvent.BlockEnd(block.kind, block.index, content = block.content.toString()))
        if (visible === block) visible = null
    }

    private fun finish(controller: AgentRunController, reason: String) {
        visible?.let { closeVisible(controller, it) }
        // 用量可能先于终态到达；统一在收尾发布一次，保证展示层已有对应正文块。
        if (!usage.isEmpty) emit(controller, ProviderEvent.Usage(usage))
        if (reason == OUTPUT_LIMIT_REASON) {
            // 明确的截断终态不能当成功回答，也不该按网络中断自动重试。
            throw AgentModelFailure(
                "MODEL_OUTPUT_LIMIT", false,
                "Gemini 输出未完整生成，可能已达到输出上限；请调整输出上限或思考档位后重试。",
            )
        }
        val result = JSONObject().put("role", "assistant").put("content", text.toString())
            .put("finish_reason", reason)
        if (thought.isNotEmpty()) result.put("reasoning_content", thought.toString())
        if (toolCalls.length() > 0) result.put("tool_calls", toolCalls)
        assistant = result
    }

    /**
     * `finishReason` 映射到上游代价最小的 wire 值：
     * `STOP` 视有没有工具调用给出 `stop` / `tool_calls`；`MAX_TOKENS` 交给 `MODEL_OUTPUT_LIMIT`；
     * 安全类终态给出 `content_filter`，让 AgentLoop 丢弃半截内容并给出统一说明；
     * 其余未列举值（`OTHER` 等）保留已到达正文并按正常结束收尾，不把可用回答判成传输失败。
     */
    private fun finishReason(raw: String): String = when (raw.trim().uppercase()) {
        "MAX_TOKENS" -> OUTPUT_LIMIT_REASON
        in CONTENT_FILTER_REASONS -> CONTENT_FILTER_REASON
        else -> if (toolCalls.length() > 0) "tool_calls" else "stop"
    }

    private fun normalizeArguments(call: JSONObject): String = when (val raw = call.opt("args")) {
        null, JSONObject.NULL -> "{}"
        is JSONObject -> raw.toString()
        is String -> raw.takeIf { it.isNotBlank() } ?: "{}"
        else -> malformed()
    }

    private fun mergeUsage(raw: JSONObject) {
        fun token(key: String, previous: Int?): Int? {
            if (!raw.has(key)) return previous
            val value = raw.opt(key) as? Number ?: malformed()
            return value.toLong()
                .takeIf { it in 0..Int.MAX_VALUE.toLong() && it.toDouble() == value.toDouble() }
                ?.toInt() ?: malformed()
        }
        usage = AgentTokenUsage(
            contextTokens = token("totalTokenCount", usage.contextTokens),
            inputTokens = token("promptTokenCount", usage.inputTokens),
            outputTokens = token("candidatesTokenCount", usage.outputTokens),
            reasoningTokens = token("thoughtsTokenCount", usage.reasoningTokens),
            cachedTokens = token("cachedContentTokenCount", usage.cachedTokens),
        )
    }

    private fun emit(controller: AgentRunController, event: ProviderEvent) {
        controller.throwIfCancelled()
        onEvent(event)
    }

    private fun malformed(): Nothing =
        throw AgentModelFailure("GEMINI_STREAM_INVALID", false, "Gemini 流式响应格式无效或超过容量限制。")

    private companion object {
        const val INCOMPLETE_MESSAGE = "Gemini 响应提前结束，未收到完整终态。"
        const val OUTPUT_LIMIT_REASON = "max_tokens"
        const val CONTENT_FILTER_REASON = "content_filter"
        const val MAX_EVENT_CHARS = 2 * 1024 * 1024
        const val MAX_STREAM_CHARS = 16 * 1024 * 1024
        const val MAX_ARGUMENT_CHARS = 1024 * 1024
        const val MAX_BLOCKS = 4096
        val CONTENT_FILTER_REASONS = setOf(
            "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "IMAGE_SAFETY", "LANGUAGE",
        )
    }
}
