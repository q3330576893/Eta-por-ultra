package io.github.mangi.eta.agent.model

import com.sun.net.httpserver.HttpServer
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.model.ProviderTypes
import io.github.mangi.eta.data.model.ReasoningEffort
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `gemini_generate_content` 方言的端点拼接与传输层契约（纯 JVM，可离线运行）。 */
class GeminiGenerateContentProviderTest {

    @Test
    fun urlTargetsStreamingGenerateContentUnderVersionedBase() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-pro" +
                ":streamGenerateContent?alt=sse",
            ProviderUrls.geminiGenerateContentUrl(
                " https://generativelanguage.googleapis.com/v1beta/ ",
                "gemini-2.5-pro",
            ),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-pro:generateContent",
            ProviderUrls.geminiGenerateContentUrl(
                "https://generativelanguage.googleapis.com/v1beta",
                "gemini-2.5-pro",
                stream = false,
            ),
        )
    }

    @Test
    fun urlAddsVersionSegmentOnceAndNormalizesModelName() {
        assertEquals(
            "https://proxy.invalid/google/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
            ProviderUrls.geminiGenerateContentUrl("https://proxy.invalid/google", "gemini-2.5-flash"),
        )
        // 已带 `models/` 前缀时只保留一次；版本段与 models 段都不重复。
        assertEquals(
            "https://gateway.invalid/v1/models/gemini-2.5-flash:generateContent",
            ProviderUrls.geminiGenerateContentUrl(
                "https://gateway.invalid/v1/models",
                "models/gemini-2.5-flash",
                stream = false,
            ),
        )
        // 模型名按路径段编码：空格与斜杠都不能留裸字符。
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini%20test%2F1:generateContent",
            ProviderUrls.geminiGenerateContentUrl(
                "https://generativelanguage.googleapis.com/v1beta",
                " models/gemini test/1 ",
                stream = false,
            ),
        )
    }

    @Test
    fun sendsDeveloperApiRequestAndStreamsInteractionsShapedAssistant() {
        val requestUri = AtomicReference<String>()
        val requestBody = AtomicReference<String>()
        val apiKey = AtomicReference<String>()
        val authorization = AtomicReference<String>()
        val accept = AtomicReference<String>()
        val contentType = AtomicReference<String>()
        val events = mutableListOf<ProviderEvent>()
        withServer(200, textResponse("回答"), { uri, body, headers ->
            requestUri.set(uri)
            requestBody.set(body)
            apiKey.set(headers.getFirst("x-goog-api-key"))
            authorization.set(headers.getFirst("Authorization"))
            accept.set(headers.getFirst("Accept"))
            contentType.set(headers.getFirst("Content-Type"))
        }) { base ->
            val response = GeminiGenerateContentProvider.complete(
                ProviderRequest(
                    config().copy(baseUrl = base),
                    JSONArray().put(AgentConversationCodec.userTextMessage("问题")),
                    JSONArray(),
                ),
                AgentRunController(),
                events::add,
            )
            assertEquals("回答", response.assistantMessage.getString("content"))
            assertEquals(AssistantStopReason.END_TURN, response.stopReason)
        }
        assertEquals("test-key", apiKey.get())
        assertEquals(null, authorization.get())
        assertEquals("text/event-stream", accept.get())
        assertEquals("application/json; charset=utf-8", contentType.get())
        assertTrue(requestUri.get().endsWith("/models/gemini-3.8-flash:streamGenerateContent?alt=sse"))
        val body = JSONObject(requestBody.get())
        assertEquals("问题", body.getJSONArray("contents").getJSONObject(0)
            .getJSONArray("parts").getJSONObject(0).getString("text"))
        // 模型名只出现在 URL 里，不上送请求体。
        assertFalse(body.has("model"))
        assertTrue(events.contains(ProviderEvent.Completed("stop")))
        assertEquals(1, events.filterIsInstance<ProviderEvent.Usage>().size)
    }

    @Test
    fun httpErrorUsesSharedFailureClassification() {
        withServer(401, """{"error":{"status":"UNAUTHENTICATED","message":"private-error-fixture"}}""") { base ->
            try {
                GeminiGenerateContentProvider.complete(
                    ProviderRequest(
                        config().copy(baseUrl = base),
                        JSONArray().put(AgentConversationCodec.userTextMessage("问题")),
                        JSONArray(),
                    ),
                    AgentRunController(),
                )
                org.junit.Assert.fail("认证失败必须报告")
            } catch (failure: AgentModelFailure) {
                assertEquals("PROVIDER_AUTH_FAILED", failure.code)
                assertFalse(failure.retryable)
                assertFalse(failure.toString().contains("private-error-fixture"))
            }
        }
    }

    private fun config() = AgentModelClient.ModelConfig(
        baseUrl = "https://example.test/v1beta", apiKey = "test-key", model = "gemini-3.8-flash",
        providerType = ProviderTypes.GEMINI, systemPrompt = "", reasoningEffort = ReasoningEffort.DEFAULT,
    )

    private fun textResponse(text: String): String =
        "data: {\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"$text\"}]}}]}\n\n" +
            "data: {\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[]},\"finishReason\":\"STOP\"}]," +
            "\"usageMetadata\":{\"promptTokenCount\":7,\"candidatesTokenCount\":2,\"totalTokenCount\":9}}\n\n"

    private fun withServer(
        status: Int,
        response: String,
        onRequest: (String, String, com.sun.net.httpserver.Headers) -> Unit = { _, _, _ -> },
        block: (String) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newSingleThreadExecutor()
        server.executor = executor
        server.createContext("/v1beta/models") { exchange ->
            onRequest(
                exchange.requestURI.toString(),
                exchange.requestBody.use { it.readBytes().toString(Charsets.UTF_8) },
                exchange.requestHeaders,
            )
            val bytes = response.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}/v1beta")
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }
}
