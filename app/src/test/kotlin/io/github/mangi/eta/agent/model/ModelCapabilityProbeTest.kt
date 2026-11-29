package io.github.mangi.eta.agent.model

import com.sun.net.httpserver.HttpServer
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.model.CustomBody
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.repository.ModelCapabilityProbeRepository
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ModelCapabilityProbeTest {
    @Test
    fun explicitSelectionCallsRealProviderExactlyOncePerSelectedCapability() = withServer { base, requests, response ->
        response.set { body ->
            when {
                body.has("tools") -> toolSuccess()
                body.getJSONArray("messages").getJSONObject(0).opt("content") is JSONArray -> textSuccess("RED")
                else -> textSuccess("ETA_PROBE_OK")
            }
        }
        val original = config(base).copy(
            hostedWebSearchEnabled = true, extraBodyJson = "{\"tools\":[{\"type\":\"web_search\"}]}",
            customBody = listOf(CustomBody("tools", JsonPrimitive("dangerous"))), terminalTools = true,
        )
        val repository = ModelCapabilityProbeRepository(null, { provider, entry ->
            original.takeIf { provider == "selected-provider" && entry == "selected-entry" }
        })
        val selected = ModelCapabilityProbeKind.entries.toSet()
        val result = runBlocking {
            repository.run("selected-provider", "selected-entry", ModelCapabilityProbeRepository.connectionFingerprint(original),
                selected, AgentRunController())
        }
        assertEquals(selected.size, requests.size)
        assertEquals(listOf(ModelCapabilityProbeStatus.VERIFIED, ModelCapabilityProbeStatus.VERIFIED, ModelCapabilityProbeStatus.VERIFIED), result.results.map { it.status })
        requests.forEach { body ->
            assertEquals("selected-model", body.getString("model"))
            assertEquals(256, body.getInt("max_tokens"))
            assertEquals(1, body.getJSONArray("messages").length())
        }
        val image = requests[1].getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertTrue(image.getJSONObject(1).getJSONObject("image_url").getString("url").startsWith("data:image/png;base64,"))
        val echo = requests[2].getJSONArray("tools")
        assertEquals(1, echo.length())
        assertEquals("eta_capability_echo", echo.getJSONObject(0).getJSONObject("function").getString("name"))
        assertTrue(original.hostedWebSearchEnabled)
        assertEquals("dangerous", original.customBody.single().value.toString().trim('"'))
    }

    @Test
    fun imageRequiresExpectedColorAndToolRequiresExactCallShape() = withServer { base, _, response ->
        val executor = ModelCapabilityProbe()
        response.set { textSuccess("BLUE") }
        assertEquals(ModelCapabilityProbeStatus.RESPONSE_MISMATCH, executor.probe(config(base), ModelCapabilityProbeKind.IMAGE, AgentRunController()).status)
        response.set { textSuccess("I could use a tool") }
        assertEquals(ModelCapabilityProbeStatus.RESPONSE_MISMATCH, executor.probe(config(base), ModelCapabilityProbeKind.TOOL, AgentRunController()).status)
        response.set { toolSuccess("another_function") }
        assertEquals(ModelCapabilityProbeStatus.RESPONSE_MISMATCH, executor.probe(config(base), ModelCapabilityProbeKind.TOOL, AgentRunController()).status)
        response.set { toolSuccess() }
        assertEquals(ModelCapabilityProbeStatus.VERIFIED, executor.probe(config(base), ModelCapabilityProbeKind.TOOL, AgentRunController()).status)
    }

    @Test
    fun authenticationAndRateLimitsStopRemainingCallsWithoutRetryOrConfigurationWrites() {
        for (httpCode in listOf(401, 408, 429, 504)) {
            val count = AtomicInteger()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/chat/completions") { exchange ->
                count.incrementAndGet()
                exchange.requestBody.close()
                val body = "{\"error\":{\"message\":\"fixture-private-value\"}}".toByteArray()
                exchange.sendResponseHeaders(httpCode, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.start()
            try {
                val source = config("http://127.0.0.1:${server.address.port}")
                val before = source.copy()
                val repository = ModelCapabilityProbeRepository(null, { _, _ -> source })
                val record = runBlocking { repository.run(source.providerId, source.modelEntryId,
                    ModelCapabilityProbeRepository.connectionFingerprint(source), ModelCapabilityProbeKind.entries.toSet(), AgentRunController()) }
                assertEquals(1, count.get())
                assertEquals(1, record.results.size)
                assertEquals(when (httpCode) {
                    401 -> ModelCapabilityProbeStatus.AUTH_FAILED
                    429 -> ModelCapabilityProbeStatus.RATE_LIMITED
                    else -> ModelCapabilityProbeStatus.TIMED_OUT
                }, record.results.single().status)
                assertEquals(before, source)
                assertFalse(record.toString().contains("fixture-private-value"))
            } finally { server.stop(0) }
        }
    }

    @Test
    fun cancellationClosesRealStreamingCallAndStartsNoRemainingProbe() {
        val received = CountDownLatch(1)
        val release = CountDownLatch(1)
        val count = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val serverExecutor = Executors.newSingleThreadExecutor()
        server.executor = serverExecutor
        server.createContext("/chat/completions") { exchange ->
            count.incrementAndGet()
            exchange.requestBody.close()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { output ->
                output.write(": waiting\n\n".toByteArray()); output.flush()
                received.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
        }
        server.start()
        val controller = AgentRunController()
        val result = AtomicReference<io.github.mangi.eta.data.repository.ModelCapabilityProbeRecord>()
        val failure = AtomicReference<Throwable?>()
        val source = config("http://127.0.0.1:${server.address.port}")
        val repository = ModelCapabilityProbeRepository(null, { _, _ -> source })
        val worker = thread {
            try { result.set(runBlocking { repository.run(source.providerId, source.modelEntryId,
                ModelCapabilityProbeRepository.connectionFingerprint(source), ModelCapabilityProbeKind.entries.toSet(), controller) }) }
            catch (throwable: Throwable) { failure.set(throwable) }
        }
        try {
            assertTrue(received.await(3, TimeUnit.SECONDS))
            controller.cancel()
            worker.join(3_000)
            assertFalse("Provider call must stop without server releasing its body", worker.isAlive)
            assertNull(failure.get())
            assertEquals(1, count.get())
            assertEquals(ModelCapabilityProbeStatus.CANCELLED, result.get().results.single().status)
        } finally {
            controller.cancel(); release.countDown(); worker.join(3_000)
            server.stop(0); serverExecutor.shutdownNow()
        }
    }

    @Test
    fun deadlineClassifiesTimeoutAndStopsRemainingCalls() {
        val closed = CountDownLatch(1)
        val requests = AtomicInteger()
        val provider = object : AgentProviderClient {
            override val id = "injected"
            override val capabilities = OpenAiChatCompletionsProvider.capabilities
            override fun complete(request: ProviderRequest, runController: AgentRunController, onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                requests.incrementAndGet()
                val binding = runController.register { closed.countDown() }
                try { assertTrue(closed.await(3, TimeUnit.SECONDS)); runController.throwIfCancelled(); error("deadline expected") }
                finally { binding.close() }
            }
        }
        val source = config("http://fixture.invalid")
        val repository = ModelCapabilityProbeRepository(null, { _, _ -> source }, ModelCapabilityProbe({ provider }, timeoutMs = 30))
        val record = runBlocking { repository.run(source.providerId, source.modelEntryId, ModelCapabilityProbeRepository.connectionFingerprint(source),
            ModelCapabilityProbeKind.entries.toSet(), AgentRunController()) }
        assertEquals(1, requests.get())
        assertEquals(ModelCapabilityProbeStatus.TIMED_OUT, record.results.single().status)
    }

    @Test
    fun missingDisabledOrWrongEntryNeverFallsBackAndOldConnectionIsStale() = withServer { base, requests, _ ->
        val original = config(base)
        var current: AgentModelClient.ModelConfig? = original
        val repository = ModelCapabilityProbeRepository(null, { _, _ -> current })
        val fingerprint = ModelCapabilityProbeRepository.connectionFingerprint(original)
        current = original.copy(modelEntryId = "another-entry")
        val wrong = runBlocking { repository.run(original.providerId, original.modelEntryId, fingerprint,
            setOf(ModelCapabilityProbeKind.TEXT), AgentRunController()) }
        assertEquals(ModelCapabilityProbeStatus.STALE, wrong.results.single().status)
        assertTrue(requests.isEmpty())
        current = null
        val absent = runBlocking { repository.run(original.providerId, original.modelEntryId, fingerprint,
            setOf(ModelCapabilityProbeKind.TEXT), AgentRunController()) }
        assertEquals(ModelCapabilityProbeStatus.UNAVAILABLE, absent.results.single().status)
        assertTrue(requests.isEmpty())
        current = original
        val valid = runBlocking { repository.run(original.providerId, original.modelEntryId, fingerprint,
            setOf(ModelCapabilityProbeKind.TEXT), AgentRunController()) }
        assertEquals(ModelCapabilityProbeStatus.VERIFIED, valid.results.single().status)
        val changed = ModelCapabilityProbeRepository.connectionFingerprint(original.copy(apiKey = "changed-fixture-key"))
        assertEquals(ModelCapabilityProbeStatus.STALE, ModelCapabilityProbeRepository.visibleResults(valid, changed).single().status)
    }

    @Test
    fun connectionChangeDuringResponsePreventsVerifiedLabelAndRemainingCalls() = withServer { base, requests, response ->
        val original = config(base)
        var current = original
        response.set { current = original.copy(baseUrl = "$base/changed"); textSuccess("ETA_PROBE_OK") }
        val repository = ModelCapabilityProbeRepository(null, { _, _ -> current })
        val result = runBlocking { repository.run(original.providerId, original.modelEntryId,
            ModelCapabilityProbeRepository.connectionFingerprint(original), ModelCapabilityProbeKind.entries.toSet(), AgentRunController()) }
        assertEquals(1, requests.size)
        assertEquals(ModelCapabilityProbeStatus.STALE, result.results.single().status)
    }

    @Test
    fun subscriptionAndBorrowedConnectionsAreUnmeasuredAndNeverInvoked() {
        val count = AtomicInteger()
        val probe = ModelCapabilityProbe({ count.incrementAndGet(); error("must not invoke") })
        for (auth in listOf(ProviderAuthModes.OPENAI_CHATGPT, ProviderAuthModes.XAI_GROK, ProviderAuthModes.BREENO_TAP)) {
            assertEquals(ModelCapabilityProbeStatus.UNAVAILABLE, probe.probe(config("http://fixture.invalid").copy(authMode = auth),
                ModelCapabilityProbeKind.TEXT, AgentRunController()).status)
        }
        assertEquals(0, count.get())
    }

    private fun config(base: String) = AgentModelClient.ModelConfig(
        providerId = "selected-provider", modelEntryId = "selected-entry", baseUrl = base,
        apiKey = "", model = "selected-model", systemPrompt = "private-system-prompt",
    )

    private fun textSuccess(text: String) = chunk(JSONObject().put("role", "assistant").put("content", text), "stop") + "data: [DONE]\n\n"
    private fun toolSuccess(name: String = "eta_capability_echo") = chunk(JSONObject().put("role", "assistant")
        .put("tool_calls", JSONArray().put(JSONObject().put("index", 0).put("id", "echo-call").put("type", "function")
            .put("function", JSONObject().put("name", name).put("arguments", "{\"value\":\"ETA_PROBE_OK\"}")))), "tool_calls") + "data: [DONE]\n\n"
    private fun chunk(delta: JSONObject, finish: String) = "data: ${JSONObject().put("choices", JSONArray().put(JSONObject().put("index", 0).put("delta", delta).put("finish_reason", finish)))}\n\n"

    private fun withServer(block: (String, MutableList<JSONObject>, AtomicReference<(JSONObject) -> String>) -> Unit) {
        val requests = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
        val response = AtomicReference<(JSONObject) -> String>({ textSuccess("ETA_PROBE_OK") })
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/chat/completions") { exchange ->
            val body = JSONObject(exchange.requestBody.use { it.readBytes().toString(Charsets.UTF_8) })
            requests += body
            val bytes = response.get().invoke(body).toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try { block("http://127.0.0.1:${server.address.port}", requests, response) }
        finally { server.stop(0) }
    }
}
