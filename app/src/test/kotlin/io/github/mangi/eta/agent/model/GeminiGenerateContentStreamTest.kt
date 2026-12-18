package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.io.ByteArrayInputStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * `streamGenerateContent?alt=sse` 的纯 JVM 契约测试：只依赖 wire JSON 与 [ProviderEvent]，
 * 不触碰 Android 运行时，因此可以直接在 `:app:testDebugUnitTest` 里跑。
 */
class GeminiGenerateContentStreamTest {

    @Test
    fun textPartsStreamAsOneTextBlock() {
        val events = mutableListOf<ProviderEvent>()
        val assistant = read(
            sse(chunk(parts = TEXT_HELLO)) +
                sse(chunk(parts = TEXT_WORLD)) +
                sse(chunk(finishReason = "STOP")),
            events,
        )

        assertEquals(
            listOf(
                "start:TEXT:0::",
                "delta:TEXT:0:你好",
                "delta:TEXT:0:，世界",
                "end:TEXT:0:你好，世界:",
            ),
            events.map(::describe),
        )
        assertEquals("assistant", assistant.getString("role"))
        assertEquals("你好，世界", assistant.getString("content"))
        assertEquals("stop", assistant.getString("finish_reason"))
        assertFalse(assistant.has("reasoning_content"))
        assertFalse(assistant.has("tool_calls"))
        assertEquals(setOf("role", "content", "finish_reason"), assistant.keys().asSequence().toSet())
    }

    @Test
    fun thoughtPartsBecomeThinkingBlocksAndReasoningContent() {
        val events = mutableListOf<ProviderEvent>()
        val assistant = read(
            sse(chunk(parts = "{\"text\":\"先想一步\",\"thought\":true}")) +
                sse(chunk(parts = TEXT_ANSWER)) +
                sse(chunk(parts = "{\"text\":\"再想一步\",\"thought\":true}")) +
                sse(chunk(finishReason = "STOP")),
            events,
        )

        assertEquals(
            listOf(
                "start:THINKING:0::",
                "delta:THINKING:0:先想一步",
                "end:THINKING:0:先想一步:",
                "start:TEXT:1::",
                "delta:TEXT:1:答案",
                "end:TEXT:1:答案:",
                "start:THINKING:2::",
                "delta:THINKING:2:再想一步",
                "end:THINKING:2:再想一步:",
            ),
            events.map(::describe),
        )
        assertEquals("答案", assistant.getString("content"))
        assertEquals("先想一步再想一步", assistant.getString("reasoning_content"))
        assertEquals("stop", assistant.getString("finish_reason"))
    }

    @Test
    fun functionCallPartsProduceCompleteToolCallBlocks() {
        val events = mutableListOf<ProviderEvent>()
        val assistant = read(
            sse(chunk(parts = "{\"functionCall\":{\"name\":\"read_file\",\"args\":{\"path\":\"/tmp/a.txt\"}}}")) +
                sse(chunk(parts = "{\"functionCall\":{\"name\":\"list_dir\",\"args\":{}}}")) +
                sse(chunk(finishReason = "STOP")),
            events,
        )

        assertEquals(
            listOf(
                "start:TOOL_CALL:0:call_0_read_file:read_file",
                "delta:TOOL_CALL:0:{\"path\":\"/tmp/a.txt\"}",
                "end:TOOL_CALL:0:{\"path\":\"/tmp/a.txt\"}:call_0_read_file",
                "start:TOOL_CALL:1:call_1_list_dir:list_dir",
                "delta:TOOL_CALL:1:{}",
                "end:TOOL_CALL:1:{}:call_1_list_dir",
            ),
            events.map(::describe),
        )
        assertEquals("tool_calls", assistant.getString("finish_reason"))
        assertEquals("", assistant.getString("content"))
        val calls = AgentConversationCodec.parseToolCalls(assistant)
        assertEquals(listOf("call_0_read_file", "call_1_list_dir"), calls.map { it.id })
        assertEquals(listOf("read_file", "list_dir"), calls.map { it.name })
        assertEquals("{\"path\":\"/tmp/a.txt\"}", calls.first().argumentsJson)
        assertEquals(2, assistant.getJSONArray("tool_calls").length())
        assertEquals("function", assistant.getJSONArray("tool_calls").getJSONObject(0).getString("type"))
    }

    @Test
    fun usageMetadataMapsEveryGoogleCounter() {
        val events = mutableListOf<ProviderEvent>()
        read(
            sse(chunk(parts = TEXT_ANSWER, usage = "{\"promptTokenCount\":12,\"candidatesTokenCount\":3}")) +
                sse(chunk(finishReason = "STOP", usage = USAGE_FULL)),
            events,
        )

        val usage = events.filterIsInstance<ProviderEvent.Usage>().single().usage
        assertEquals(12, usage.inputTokens)
        assertEquals(9, usage.outputTokens)
        assertEquals(5, usage.reasoningTokens)
        assertEquals(4, usage.cachedTokens)
        assertEquals(24, usage.contextTokens)
        assertTrue(events.last() is ProviderEvent.Usage)
    }

    @Test
    fun unparsableLinesAreSkippedWithoutBreakingTheStream() {
        val events = mutableListOf<ProviderEvent>()
        val assistant = read(
            ": keep-alive\n\n" +
                "data: {oops\n\n" +
                "data: not-json-at-all\n\n" +
                sse(chunk(parts = TEXT_ANSWER)) +
                sse(chunk(finishReason = "STOP")),
            events,
        )

        assertEquals("答案", assistant.getString("content"))
        assertEquals("stop", assistant.getString("finish_reason"))
    }

    @Test
    fun maxTokensSurfacesOutputLimitAndKeepsUsage() {
        val events = mutableListOf<ProviderEvent>()
        val failure = assertFailure(
            "MODEL_OUTPUT_LIMIT",
            sse(chunk(parts = TEXT_ANSWER, finishReason = "MAX_TOKENS", usage = USAGE_FULL)),
            events,
        )
        assertFalse(failure.retryable)
        assertEquals(1, events.filterIsInstance<ProviderEvent.Usage>().size)
    }

    @Test
    fun safetyFinishBecomesContentFilterStop() {
        val assistant = read(sse(chunk(parts = TEXT_ANSWER, finishReason = "SAFETY")))
        assertEquals("content_filter", assistant.getString("finish_reason"))
        assertEquals(AssistantStopReason.CONTENT_FILTER, ProviderResponse(assistant).stopReason)
    }

    @Test
    fun promptFeedbackBlockReasonBecomesContentFilterStop() {
        val assistant = read(sse("{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}"))
        assertEquals("content_filter", assistant.getString("finish_reason"))
        assertEquals("", assistant.getString("content"))
        assertEquals(AssistantStopReason.CONTENT_FILTER, ProviderResponse(assistant).stopReason)
    }

    @Test
    fun missingFinishReasonIsIncompleteStream() {
        assertFailure("STREAM_INCOMPLETE", sse(chunk(parts = TEXT_ANSWER)))
    }

    @Test
    fun errorPayloadBecomesStreamFailure() {
        val failure = assertFailure(
            "PROVIDER_STREAM_ERROR",
            // 文案里不要带 quota/billing 之类关键词：isPermanent 会把它们判成不可重试。
            sse("{\"error\":{\"code\":429,\"status\":\"RESOURCE_EXHAUSTED\",\"message\":\"temporary\"}}"),
        )
        assertTrue(failure.retryable)
    }

    @Test
    fun unsupportedModalityIsReported() {
        assertFailure(
            "GEMINI_UNSUPPORTED_OUTPUT",
            sse(chunk(parts = "{\"inlineData\":{\"mimeType\":\"image/png\",\"data\":\"AAAA\"}}")) +
                sse(chunk(finishReason = "STOP")),
        )
    }

    @Test
    fun cancellationClosesTheReader() {
        val controller = AgentRunController()
        var closed = false
        val stream = object : ByteArrayInputStream((sse(chunk(parts = TEXT_ANSWER)) + sse(chunk(finishReason = "STOP"))).toByteArray()) {
            override fun close() {
                closed = true
                super.close()
            }
        }
        try {
            GeminiGenerateContentStream(onEvent = { controller.cancel() }).read(stream, controller)
            fail("取消必须传播")
        } catch (_: AgentRunCancelledException) {
            assertTrue(closed)
        }
    }

    private fun read(stream: String, events: MutableList<ProviderEvent> = mutableListOf()): JSONObject =
        GeminiGenerateContentStream(onEvent = events::add)
            .read(ByteArrayInputStream(stream.toByteArray()), AgentRunController())

    private fun assertFailure(
        code: String,
        stream: String,
        events: MutableList<ProviderEvent> = mutableListOf(),
    ): AgentModelFailure {
        try {
            read(stream, events)
            fail("预期失败：$code")
        } catch (failure: AgentModelFailure) {
            assertEquals(code, failure.code)
            return failure
        }
        error("不可达")
    }

    private fun describe(event: ProviderEvent): String = when (event) {
        is ProviderEvent.BlockStart -> "start:${event.kind}:${event.index}:${event.blockId.orEmpty()}:${event.name.orEmpty()}"
        is ProviderEvent.BlockDelta -> "delta:${event.kind}:${event.index}:${event.delta}"
        is ProviderEvent.BlockEnd -> "end:${event.kind}:${event.index}:${event.content}:${event.blockId.orEmpty()}"
        is ProviderEvent.Usage -> "usage:${event.usage.inputTokens}/${event.usage.outputTokens}"
        is ProviderEvent.Completed -> "completed:${event.reason}"
        else -> event::class.simpleName.orEmpty()
    }

    private fun sse(json: String): String = "data: $json\n\n"

    private fun chunk(parts: String = "", finishReason: String? = null, usage: String? = null): String {
        val buffer = StringBuilder()
        buffer.append("{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[").append(parts).append("]}")
        if (finishReason != null) buffer.append(",\"finishReason\":\"").append(finishReason).append('"')
        buffer.append("}]")
        if (usage != null) buffer.append(",\"usageMetadata\":").append(usage)
        return buffer.append('}').toString()
    }

    private companion object {
        const val TEXT_HELLO = "{\"text\":\"你好\"}"
        const val TEXT_WORLD = "{\"text\":\"，世界\"}"
        const val TEXT_ANSWER = "{\"text\":\"答案\"}"
        const val USAGE_FULL =
            "{\"promptTokenCount\":12,\"candidatesTokenCount\":9,\"thoughtsTokenCount\":5," +
                "\"cachedContentTokenCount\":4,\"totalTokenCount\":24}"
    }
}
