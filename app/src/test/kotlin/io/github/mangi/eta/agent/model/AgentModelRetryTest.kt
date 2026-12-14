package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentTokenUsage
import io.github.mangi.eta.agent.runtime.AgentRunController
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException

class AgentModelRetryTest {
    @Test
    fun retriesAreBoundedAndBackoffIsPerModelRound() {
        val delays = mutableListOf<Long>()
        val retry = AgentModelRetry { _, delay -> delays += delay }
        var calls = 0
        val failure = assertThrows(AgentModelFailure::class.java) {
            complete(retry, provider { _, _ -> calls++; throw SocketTimeoutException("timeout") })
        }
        assertEquals(9, calls)
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 8_000L, 8_000L, 8_000L, 8_000L, 8_000L), delays)
        assertTrue(failure.message.orEmpty().contains("已重试 8 次"))
        delays.clear()
        calls = 0
        val result = complete(retry, provider { _, _ ->
            if (calls++ == 0) throw IOException("connection reset")
            response()
        })
        assertEquals(2, result.round)
        assertEquals(listOf(2_000L), delays)
    }

    @Test
    fun cancellationDuringBackoffStopsBeforeAnotherRequest() {
        val controller = AgentRunController()
        var calls = 0
        assertThrows(AgentRunCancelledException::class.java) {
            complete(
                AgentModelRetry { control, _ -> control.cancel() },
                provider { _, _ -> calls++; throw SocketTimeoutException() },
                controller,
            )
        }
        assertEquals(1, calls)
    }

    @Test
    fun callbackFailuresAndHostedToolFailuresDoNotReplayProvider() {
        val noRetry = AgentModelRetry { _, _ -> fail("不应重试") }
        val callbackFailure = IOException("checkpoint write failed")
        val thrown = assertThrows(IOException::class.java) {
            complete(noRetry, provider { _, emit ->
                emit(ProviderEvent.RequestStarted)
                response()
            }, onProviderEvent = { _, _ -> throw callbackFailure })
        }
        assertSame(callbackFailure, thrown)
        assertThrows(AgentModelFailure::class.java) {
            complete(noRetry, provider { _, emit ->
                emit(ProviderEvent.HostedToolStarted("search-1", "web_search"))
                throw SocketTimeoutException()
            })
        }
    }

    @Test
    fun classifiesTransientFailuresWithoutRetryingPermanentFailures() {
        for (status in listOf(408, 429, 500, 502, 503, 504, 529)) {
            assertTrue(AgentModelFailure.http(status, "").retryable)
        }
        for (status in listOf(400, 401, 403, 404)) {
            assertFalse(AgentModelFailure.http(status, "").retryable)
        }
        assertFalse(AgentModelFailure.http(429, """{"error":{"code":"insufficient_quota"}}""").retryable)
        // TLS 与协议错误不再返回 null：返回 null 会让原始异常直穿到 RunFailed，
        // 用户只看到 `SSLException` 这类英文类名。见 AgentModelTransportFailureTest。
        assertEquals(
            "MODEL_TLS_TRUST_FAILED",
            AgentModelFailure.transport(SSLHandshakeException("certificate"))?.code,
        )
        assertNull(AgentModelFailure.transport(org.json.JSONException("invalid JSON")))
        assertTrue(AgentModelFailure.stream(JSONObject().put("type", "overloaded_error"), "过载").retryable)
        assertFalse(AgentModelFailure.stream(JSONObject().put("type", "authentication_error"), "认证失败").retryable)
        assertFalse(AgentModelFailure.http(503, "secret request text").message.orEmpty().contains("secret"))
    }

    @Test
    fun averageDurationAndUsageBelongOnlyToTheLatestSuccessfulAttempt() {
        var now = 0L
        var attempts = 0
        val events = mutableListOf<AgentEvent>()
        val retry = AgentModelRetry(nanoTime = { now }, waitBeforeRetry = { _, _ -> now += 8_000_000_000L })
        complete(retry, provider { _, emit ->
            emit(ProviderEvent.RequestStarted)
            emit(ProviderEvent.Usage(AgentTokenUsage(inputTokens = 120, contextTokens = 120)))
            if (attempts++ == 0) {
                now += 5_000_000_000L
                throw SocketTimeoutException()
            }
            now += 2_000_000_000L
            emit(ProviderEvent.Usage(AgentTokenUsage(outputTokens = 80)))
            response()
        }, onEvent = { events += it })
        val usage = events.filterIsInstance<AgentEvent.UsageReceived>().single()
        assertEquals(2, usage.round)
        assertEquals(2000L, usage.usage.requestDurationMs)
        assertEquals(120, usage.usage.inputTokens)
        assertEquals(80, usage.usage.outputTokens)
    }

    @Test
    fun totalBudgetIsAppliedToEachAttemptAndNeverResetsOnRetry() {
        var now = 0L
        val requestTimeouts = mutableListOf<Long?>()
        var calls = 0
        val retry = AgentModelRetry(
            policy = ModelRetryPolicy(maxAttempts = 4, baseDelayMs = 0, maxDelayMs = 0, totalBudgetMs = 1_000),
            nanoTime = { now },
            waitBeforeRetry = { _, _ -> },
        )
        val result = complete(retry, provider { request, _ ->
            requestTimeouts += request.callTimeoutMs
            if (calls++ == 0) {
                now += 700_000_000L
                throw SocketTimeoutException("attempt timed out")
            }
            response()
        })

        assertEquals(2, result.round)
        assertEquals(listOf(1_000L, 300L), requestTimeouts)
    }

    @Test
    fun exhaustedTotalBudgetStopsBeforeAnotherProviderRequest() {
        var now = 0L
        val timeouts = mutableListOf<Long?>()
        var calls = 0
        val retry = AgentModelRetry(
            policy = ModelRetryPolicy(maxAttempts = 4, baseDelayMs = 0, maxDelayMs = 0, totalBudgetMs = 1_000),
            nanoTime = { now },
            waitBeforeRetry = { _, _ -> },
        )
        val failure = assertThrows(AgentModelFailure::class.java) {
            complete(retry, provider { request, _ ->
                timeouts += request.callTimeoutMs
                calls++
                now += 1_000_000_000L
                throw SocketTimeoutException("attempt exhausted budget")
            })
        }

        assertEquals("MODEL_RETRY_BUDGET_EXHAUSTED", failure.code)
        assertEquals(1, calls)
        assertEquals(listOf(1_000L), timeouts)
        assertEquals(1, failure.attempts)
    }

    @Test
    fun perAttemptHttpTimeoutDoesNotChangeSharedClientsOrCompactionDefaults() {
        val timed = AgentHttpClient.modelClient(ProviderRequestPurpose.CHAT, 1_234L)
        assertEquals(1_234, timed.callTimeoutMillis)
        assertEquals(0, AgentHttpClient.modelClient(ProviderRequestPurpose.CHAT).callTimeoutMillis)
        assertEquals(300_000, AgentHttpClient.modelClient(ProviderRequestPurpose.COMPACTION).callTimeoutMillis)
        assertEquals(1_234, AgentHttpClient.modelClient(ProviderRequestPurpose.COMPACTION, 1_234L).callTimeoutMillis)
    }

    @Test
    fun configuredAttemptsIncludeInitialRequestAndZeroDisablesReplay() {
        for ((configured, expected) in listOf(0 to 1, 1 to 1, 3 to 3, 11 to 11, Int.MAX_VALUE to 11, -1 to 1)) {
            var calls = 0
            val events = mutableListOf<AgentEvent>()
            val retry = AgentModelRetry(ModelRetryPolicy(configured, 0L, 0L, 1_000L)) { _, _ -> }
            assertThrows(AgentModelFailure::class.java) {
                complete(retry, provider { _, _ -> calls++; throw SocketTimeoutException() }, onEvent = events::add)
            }
            assertEquals("configured=$configured", expected, calls)
            val scheduled = events.filterIsInstance<AgentEvent.ModelRetryScheduled>()
            assertEquals(expected - 1, scheduled.size)
            assertTrue(scheduled.all { it.maxAttempts == expected - 1 })
            assertEquals(expected - 1, scheduled.lastOrNull()?.attempt ?: 0)
        }
    }

    @Test
    fun permanentFailuresNeverConsumeReplayAllowance() {
        val failures = listOf(
            AgentModelFailure.http(400, ""), AgentModelFailure.http(401, ""),
            AgentModelFailure.http(403, ""), AgentModelFailure.http(422, ""),
            AgentModelFailure.http(429, """{"error":{"code":"insufficient_quota"}}"""),
        )
        for (failure in failures) {
            var calls = 0
            val retry = AgentModelRetry(ModelRetryPolicy(11, 0L, 0L, 1_000L)) { _, _ -> fail("unexpected replay") }
            val thrown = assertThrows(AgentModelFailure::class.java) {
                complete(retry, provider { _, _ -> calls++; throw failure })
            }
            assertEquals(1, calls)
            assertEquals(failure.code, thrown.code)
            assertEquals(1, thrown.attempts)
        }
    }

    @Test
    fun deadlineCancelsCredentialOrStreamResourcesWithoutCancellingParentRun() {
        val parent = AgentRunController()
        var calls = 0
        val blocking = object : AgentProviderClient by provider({ _, _ -> response() }) {
            override fun complete(request: ProviderRequest, runController: AgentRunController, onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                calls++
                val released = java.util.concurrent.CountDownLatch(1)
                val binding = runController.register(released::countDown)
                try {
                    assertTrue(released.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    runController.throwIfCancelled()
                    return response()
                } finally {
                    binding.close()
                }
            }
        }
        val retry = AgentModelRetry(ModelRetryPolicy(4, 0L, 0L, 1_000L))
        val failure = assertThrows(AgentModelFailure::class.java) { complete(retry, blocking, parent) }
        assertEquals("MODEL_RETRY_BUDGET_EXHAUSTED", failure.code)
        assertEquals(1, failure.attempts)
        assertEquals(1, calls)
        assertFalse(parent.isCancelled)
    }

    @Test
    fun shorterCompactionTimeoutIsRetainedWhenBudgetIsLonger() {
        assertEquals(300_000, AgentHttpClient.modelClient(ProviderRequestPurpose.COMPACTION, 900_000L).callTimeoutMillis)
    }

    private fun complete(
        retry: AgentModelRetry,
        provider: AgentProviderClient,
        controller: AgentRunController = AgentRunController(),
        onProviderEvent: (Int, ProviderEvent) -> Unit = { _, _ -> },
        onEvent: (AgentEvent) -> Unit = {},
    ) = retry.complete(
        initialRound = 1,
        initialRequest = ProviderRequest(
            AgentModelClient.ModelConfig(baseUrl = "https://example.invalid", apiKey = "test-key", model = "test-model", systemPrompt = ""),
            JSONArray(), JSONArray(),
        ),
        provider = provider,
        controller = controller,
        onEvent = onEvent,
        onProviderEvent = onProviderEvent,
        discardAttemptReasoning = {},
    )

    private fun response() = ProviderResponse(JSONObject().put("content", "完成").put("finish_reason", "stop"))

    private fun provider(action: (ProviderRequest, (ProviderEvent) -> Unit) -> ProviderResponse) =
        object : AgentProviderClient {
            override val id = "test"
            override val capabilities = ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS, true, true, true, false, false, false)
            override fun complete(
                request: ProviderRequest,
                runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit,
            ) = action(request, onEvent)
        }
}
