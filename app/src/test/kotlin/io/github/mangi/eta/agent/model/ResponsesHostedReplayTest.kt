package io.github.mangi.eta.agent.model

import com.sun.net.httpserver.HttpServer
import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsesHostedReplayTest {
    @Test
    fun failedTerminalHostedCompletionPreventsRequestReplay() {
        for ((type, name) in listOf(
            "computer_call" to "计算机操作",
            "code_interpreter_call" to "代码执行",
            "web_search_call" to "网页搜索",
            "file_search_call" to "文件搜索",
            "image_generation_call" to "图像生成",
            "mcp_call" to "MCP 工具",
        )) {
            val item = hostedItem(type, "hosted_1", "completed")
            withSseServer(listOf(failedReply(JSONArray().put(item)), successReply())) { baseUrl, requests ->
                val events = RecordedEvents()
                val failure = assertThrows(AgentModelFailure::class.java) { complete(baseUrl, events) }

                assertNoReplay(failure, events, requests)
                assertEquals(ProviderEvent.HostedToolStarted("hosted_1", name),
                    events.provider.filterIsInstance<ProviderEvent.HostedToolStarted>().single())
                assertEquals(ProviderEvent.HostedToolFinished("hosted_1", name, true),
                    events.provider.filterIsInstance<ProviderEvent.HostedToolFinished>().single())
            }
        }
    }

    @Test
    fun failedDoneAliasAlsoRecordsHostedEvidenceBeforeThrowing() {
        val reply = failedReply(
            JSONArray().put(hostedItem("computer_call", "computer_done", "completed")),
            terminalType = "response.done",
        )
        withSseServer(listOf(reply, successReply())) { baseUrl, requests ->
            val events = RecordedEvents()
            val failure = assertThrows(AgentModelFailure::class.java) { complete(baseUrl, events) }

            assertNoReplay(failure, events, requests)
            assertEquals("computer_done",
                events.provider.filterIsInstance<ProviderEvent.HostedToolStarted>().single().id)
            assertTrue(events.provider.filterIsInstance<ProviderEvent.HostedToolFinished>().single().success)
        }
    }

    @Test
    fun uncertainHostedStatusPreventsReplayWithoutClaimingCompletion() {
        for (status in listOf("in_progress", "queued", "unknown", null)) {
            val item = hostedItem("code_interpreter_call", "code_uncertain", status)
            withSseServer(listOf(failedReply(JSONArray().put(item)), successReply())) { baseUrl, requests ->
                val events = RecordedEvents()
                val failure = assertThrows(AgentModelFailure::class.java) { complete(baseUrl, events) }

                assertNoReplay(failure, events, requests)
                assertEquals("code_uncertain",
                    events.provider.filterIsInstance<ProviderEvent.HostedToolStarted>().single().id)
                assertTrue(events.provider.none { it is ProviderEvent.HostedToolFinished })
            }
        }
    }

    @Test
    fun failedAndIncompleteHostedItemsDoNotClaimSuccessOrReplay() {
        for (status in listOf("failed", "incomplete")) {
            val item = hostedItem("computer_call", "computer_partial", status)
            withSseServer(listOf(failedReply(JSONArray().put(item)), successReply())) { baseUrl, requests ->
                val events = RecordedEvents()
                val failure = assertThrows(AgentModelFailure::class.java) { complete(baseUrl, events) }

                assertNoReplay(failure, events, requests)
                assertEquals(1, events.provider.filterIsInstance<ProviderEvent.HostedToolStarted>().size)
                val finished = events.provider.filterIsInstance<ProviderEvent.HostedToolFinished>().single()
                assertEquals("computer_partial", finished.id)
                assertFalse(finished.success)
            }
        }
    }

    @Test
    fun failedTerminalReusesStreamedHostedStartAndFinishIncludingFallbackId() {
        for (includeId in listOf(true, false)) for (alreadyFinished in listOf(true, false)) {
            val item = hostedItem("code_interpreter_call", if (includeId) "code_existing" else null, "completed")
            val fields = JSONObject().put("output_index", 0).put("item", item)
            val prefix = event("response.output_item.added", fields) +
                if (alreadyFinished) event("response.output_item.done", fields) else ""
            val reply = failedReply(JSONArray().put(item), prefix = prefix)
            withSseServer(listOf(reply, successReply())) { baseUrl, requests ->
                val events = RecordedEvents()
                val failure = assertThrows(AgentModelFailure::class.java) { complete(baseUrl, events) }

                assertNoReplay(failure, events, requests)
                val expectedId = if (includeId) "code_existing" else "item_0"
                assertEquals(ProviderEvent.HostedToolStarted(expectedId, "代码执行"),
                    events.provider.filterIsInstance<ProviderEvent.HostedToolStarted>().single())
                assertEquals(ProviderEvent.HostedToolFinished(expectedId, "代码执行", true),
                    events.provider.filterIsInstance<ProviderEvent.HostedToolFinished>().single())
            }
        }
    }

    @Test
    fun failedTerminalWithoutHostedEvidenceRetriesWithoutPublishingLocalCalls() {
        val output = JSONArray().put(messageItem("discarded"))
            .put(functionItem())
        withSseServer(listOf(failedReply(output), successReply())) { baseUrl, requests ->
            val events = RecordedEvents()
            val result = complete(baseUrl, events)

            assertEquals(2, requests.get())
            assertEquals(2, events.provider.count { it == ProviderEvent.RequestStarted })
            assertEquals(2, result.round)
            assertEquals("recovered", result.response.assistantMessage.getString("content"))
            assertFalse(result.response.assistantMessage.has("tool_calls"))
            val retry = events.agent.filterIsInstance<AgentEvent.ModelRetryScheduled>().single()
            assertEquals("PROVIDER_STREAM_ERROR", retry.reasonCode)
            assertEquals(1, events.waits)
            assertEquals(1, events.discarded)
            assertTrue(events.provider.none { it is ProviderEvent.HostedToolStarted || it is ProviderEvent.HostedToolFinished })
            assertTrue(events.provider.filterIsInstance<ProviderEvent.BlockStart>()
                .none { it.kind == AssistantBlockKind.TOOL_CALL })
            assertTrue(events.provider.filterIsInstance<ProviderEvent.BlockEnd>()
                .none { it.kind == AssistantBlockKind.TOOL_CALL })
            assertEquals(1, events.provider.filterIsInstance<ProviderEvent.Completed>().size)
        }
    }

    @Test
    fun http503WithoutHostedEvidenceStillRetries() {
        withSseServer(listOf(Reply(503, "temporary overload"), successReply())) { baseUrl, requests ->
            val events = RecordedEvents()
            val result = complete(baseUrl, events)

            assertEquals(2, requests.get())
            assertEquals(listOf(503, 200),
                events.provider.filterIsInstance<ProviderEvent.ResponseHeaders>().map { it.httpCode })
            assertEquals("HTTP_503",
                events.agent.filterIsInstance<AgentEvent.ModelRetryScheduled>().single().reasonCode)
            assertEquals(1, events.waits)
            assertEquals(1, events.discarded)
            assertEquals("recovered", result.response.assistantMessage.getString("content"))
            assertTrue(events.provider.none { it is ProviderEvent.HostedToolStarted || it is ProviderEvent.HostedToolFinished })
        }
    }

    @Test
    fun successfulHostedAndLocalFunctionOutputsKeepTheirExistingProtocol() {
        val hosted = hostedItem("code_interpreter_call", "code_success", "completed")
        val fields = JSONObject().put("output_index", 0).put("item", hosted)
        val output = JSONArray().put(hosted).put(messageItem("done")).put(functionItem())
        val body = event("response.output_item.added", fields) +
            event("response.output_item.done", fields) +
            event("response.completed", JSONObject().put("response",
                JSONObject().put("status", "completed").put("output", output)))
        withSseServer(listOf(Reply(200, body))) { baseUrl, requests ->
            val events = RecordedEvents()
            val result = complete(baseUrl, events)

            assertEquals(1, requests.get())
            assertEquals(1, result.round)
            assertEquals("done", result.response.assistantMessage.getString("content"))
            assertEquals("tool_calls", result.response.assistantMessage.getString("finish_reason"))
            val call = result.response.assistantMessage.getJSONArray("tool_calls").getJSONObject(0)
            assertEquals("local_call", call.getString("id"))
            assertEquals("local_mutation", call.getJSONObject("function").getString("name"))
            assertEquals("{\"value\":1}", call.getJSONObject("function").getString("arguments"))
            assertEquals(1, events.provider.filterIsInstance<ProviderEvent.HostedToolStarted>().size)
            assertEquals(ProviderEvent.HostedToolFinished("code_success", "代码执行", true),
                events.provider.filterIsInstance<ProviderEvent.HostedToolFinished>().single())
            assertEquals(1, events.provider.filterIsInstance<ProviderEvent.BlockStart>()
                .count { it.kind == AssistantBlockKind.TOOL_CALL })
            assertEquals(1, events.provider.filterIsInstance<ProviderEvent.BlockEnd>()
                .count { it.kind == AssistantBlockKind.TOOL_CALL })
            assertEquals(1, events.provider.filterIsInstance<ProviderEvent.Completed>().size)
            assertEquals(output.toString(),
                ResponsesEphemeralState.outputItems(result.response.assistantMessage)?.toString())
            assertTrue(events.agent.none { it is AgentEvent.ModelRetryScheduled })
            assertEquals(0, events.waits)
            assertEquals(0, events.discarded)
        }
    }

    @Test
    fun plainSuccessRemainsOneRequestWithoutHostedEvents() {
        withSseServer(listOf(successReply())) { baseUrl, requests ->
            val events = RecordedEvents()
            val result = complete(baseUrl, events)

            assertEquals(1, requests.get())
            assertEquals(1, result.round)
            assertEquals("recovered", result.response.assistantMessage.getString("content"))
            assertEquals("stop", result.response.assistantMessage.getString("finish_reason"))
            assertFalse(result.response.assistantMessage.has("tool_calls"))
            assertEquals(1, events.provider.filterIsInstance<ProviderEvent.Completed>().size)
            assertTrue(events.provider.none { it is ProviderEvent.HostedToolStarted || it is ProviderEvent.HostedToolFinished })
            assertTrue(events.agent.none { it is AgentEvent.ModelRetryScheduled })
            assertEquals(0, events.waits)
            assertEquals(0, events.discarded)
        }
    }

    private fun assertNoReplay(
        failure: AgentModelFailure,
        events: RecordedEvents,
        requests: AtomicInteger,
    ) {
        assertEquals(1, requests.get())
        assertEquals(1, failure.attempts)
        assertEquals("PROVIDER_STREAM_ERROR", failure.code)
        assertFalse(failure.retryable)
        // 过载分类仍可重试；只有已交付的 hosted 证据阻止本次请求重放。
        val original = failure.cause as AgentModelFailure
        assertEquals("PROVIDER_STREAM_ERROR", original.code)
        assertTrue(original.retryable)
        assertEquals(1, events.provider.count { it == ProviderEvent.RequestStarted })
        assertEquals(1, events.provider.filterIsInstance<ProviderEvent.ResponseHeaders>().size)
        assertTrue(events.provider.none { it is ProviderEvent.Completed })
        assertEquals(1, events.agent.filterIsInstance<AgentEvent.RoundStarted>().size)
        assertTrue(events.agent.none { it is AgentEvent.ModelRetryScheduled })
        assertEquals(0, events.waits)
        assertEquals(0, events.discarded)
    }

    private fun complete(baseUrl: String, events: RecordedEvents): AgentModelRetry.Result = AgentModelRetry(
        policy = ModelRetryPolicy(maxAttempts = 3, baseDelayMs = 0L, maxDelayMs = 0L, totalBudgetMs = 30_000L),
        waitBeforeRetry = { _, _ -> events.waits += 1 },
    ).complete(
        initialRound = 1,
        initialRequest = ProviderRequest(
            config = AgentModelClient.ModelConfig(
                providerSourceType = "custom",
                baseUrl = baseUrl,
                apiKey = "",
                model = "fixture-model",
                systemPrompt = "",
                openAiEndpointMode = OpenAiEndpointMode.RESPONSES,
            ),
            messages = JSONArray().put(JSONObject().put("role", "user").put("content", "fixture input")),
            tools = JSONArray(),
        ),
        provider = OpenAiResponsesProvider,
        controller = AgentRunController(),
        onEvent = events.agent::add,
        onProviderEvent = { _, event -> events.provider += event },
        discardAttemptReasoning = { events.discarded += 1 },
    )

    private fun failedReply(
        output: JSONArray,
        terminalType: String = "response.failed",
        prefix: String = "",
    ): Reply {
        val response = JSONObject()
            .put("status", "failed")
            .put("output", output)
            .put("error", JSONObject().put("type", "overloaded_error").put("message", "fixture overload"))
        return Reply(200, prefix + event(terminalType, JSONObject().put("response", response)))
    }

    private fun successReply(): Reply {
        val response = JSONObject().put("status", "completed")
            .put("output", JSONArray().put(messageItem("recovered")))
        return Reply(200, event("response.completed", JSONObject().put("response", response)))
    }

    private fun hostedItem(type: String, id: String?, status: String?) = JSONObject().put("type", type).apply {
        if (id != null) put("id", id)
        if (status != null) put("status", status)
    }

    private fun messageItem(text: String) = JSONObject().put("id", "message_1").put("type", "message")
        .put("content", JSONArray().put(JSONObject().put("type", "output_text").put("text", text)))

    private fun functionItem() = JSONObject().put("id", "local_item").put("type", "function_call")
        .put("call_id", "local_call").put("name", "local_mutation").put("arguments", "{\"value\":1}")

    private fun event(type: String, fields: JSONObject): String =
        "event: $type\ndata: ${JSONObject(fields.toString()).put("type", type)}\n\n"

    private fun withSseServer(replies: List<Reply>, block: (String, AtomicInteger) -> Unit) {
        val requests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newSingleThreadExecutor()
        server.executor = executor
        server.createContext("/responses") { exchange ->
            try {
                exchange.requestBody.use { it.readBytes() }
                val reply = replies.getOrElse(requests.getAndIncrement()) { replies.last() }
                val bytes = reply.body.toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "text/event-stream")
                exchange.sendResponseHeaders(reply.status, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            } finally {
                exchange.close()
            }
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}", requests)
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    private data class Reply(val status: Int, val body: String)

    private class RecordedEvents {
        val provider = mutableListOf<ProviderEvent>()
        val agent = mutableListOf<AgentEvent>()
        var waits = 0
        var discarded = 0
    }
}
