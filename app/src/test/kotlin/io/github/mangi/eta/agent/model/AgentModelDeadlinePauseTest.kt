package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentModelDeadlinePauseTest {
    @Test
    fun parentPauseGatesProviderEventsUntilResume() = pausedAttempt("resume")

    @Test
    fun cancellingPausedParentStopsChildWithoutAnotherAttempt() = pausedAttempt("cancel")

    @Test
    fun deadlineExpiresWhilePausedWithoutResumingOrCancellingParent() = pausedAttempt("expire")

    @Test
    fun parentCancellationIsVisibleBeforeSlowResourceReachesChildBridge() {
        val parent = AgentRunController()
        val slowCancelEntered = CountDownLatch(1)
        val releaseSlowCancel = CountDownLatch(1)
        val providerEntered = CountDownLatch(1)
        val allowDelta = CountDownLatch(1)
        val deltaEntered = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val delivered = AtomicInteger()
        val failure = AtomicReference<Throwable?>()
        // Register before the deadline bridge, to hold parent.cancel() between signalAll and bridge.
        val slowBinding = parent.register {
            slowCancelEntered.countDown()
            releaseSlowCancel.await(5, TimeUnit.SECONDS)
        }
        val provider = object : AgentProviderClient {
            override val id = "blocked-cancel-fixture"
            override val capabilities = ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS, true, true, true, false, false, false)
            override fun complete(request: ProviderRequest, runController: AgentRunController, onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                providerEntered.countDown()
                assertTrue(allowDelta.await(3, TimeUnit.SECONDS))
                deltaEntered.countDown()
                onEvent(ProviderEvent.BlockDelta(AssistantBlockKind.TEXT, 0, "must-not-arrive"))
                return ProviderResponse(JSONObject().put("content", "done").put("finish_reason", "stop"))
            }
        }
        val worker = thread(isDaemon = true, name = "model-parent-cancel-race") {
            try {
                AgentModelRetry(ModelRetryPolicy(3, 0L, 0L, 5_000L)).complete(
                    1, request(), provider, parent, {}, { _, _ -> delivered.incrementAndGet() }, {},
                )
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                finished.countDown()
            }
        }
        var cancelling: Thread? = null
        try {
            assertTrue(providerEntered.await(2, TimeUnit.SECONDS))
            parent.pause()
            allowDelta.countDown()
            assertTrue(deltaEntered.await(1, TimeUnit.SECONDS))
            assertFalse(finished.await(100, TimeUnit.MILLISECONDS))
            cancelling = thread(isDaemon = true, name = "slow-parent-canceller") { parent.cancel() }
            assertTrue(slowCancelEntered.await(1, TimeUnit.SECONDS))
            assertTrue("child waited for its cancel bridge", finished.await(1, TimeUnit.SECONDS))
            assertTrue(failure.get() is AgentRunCancelledException)
            assertEquals(0, delivered.get())
        } finally {
            releaseSlowCancel.countDown()
            allowDelta.countDown()
            parent.cancel()
            worker.join(2_000)
            cancelling?.join(2_000)
            slowBinding.close()
        }
        assertFalse(worker.isAlive)
    }

    @Test
    fun initialPauseStillExpiresWithinWholeCallBudget() = pausedBoundaryExpires(betweenAttempts = false)

    @Test
    fun pauseBetweenAttemptsStillExpiresWithinWholeCallBudget() = pausedBoundaryExpires(betweenAttempts = true)

    private fun request() = ProviderRequest(
        AgentModelClient.ModelConfig(baseUrl = "https://example.invalid", apiKey = "fixture", model = "model", systemPrompt = ""),
        JSONArray(), JSONArray(),
    )

    private fun pausedBoundaryExpires(betweenAttempts: Boolean) {
        val parent = AgentRunController()
        val workerStarted = CountDownLatch(1)
        val boundaryReached = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val calls = AtomicInteger()
        val failure = AtomicReference<Throwable?>()
        val provider = object : AgentProviderClient {
            override val id = "pause-boundary-fixture"
            override val capabilities = ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS, true, true, true, false, false, false)
            override fun complete(request: ProviderRequest, runController: AgentRunController, onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                calls.incrementAndGet()
                throw java.net.SocketTimeoutException("fixture retry")
            }
        }
        if (!betweenAttempts) parent.pause()
        val worker = thread(isDaemon = true, name = "model-pause-boundary-$betweenAttempts") {
            workerStarted.countDown()
            try {
                AgentModelRetry(ModelRetryPolicy(3, 0L, 0L, 1_000L)).complete(
                    1, request(), provider, parent, {}, { _, _ -> }, {
                        parent.pause()
                        boundaryReached.countDown()
                    },
                )
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                finished.countDown()
            }
        }
        try {
            assertTrue(workerStarted.await(1, TimeUnit.SECONDS))
            if (betweenAttempts) assertTrue(boundaryReached.await(1, TimeUnit.SECONDS))
            assertTrue("budget lost its timer at a paused boundary", finished.await(3, TimeUnit.SECONDS))
            assertEquals("MODEL_RETRY_BUDGET_EXHAUSTED", (failure.get() as? AgentModelFailure)?.code)
            assertEquals(if (betweenAttempts) 1 else 0, calls.get())
            assertFalse(parent.isCancelled)
        } finally {
            parent.cancel()
            worker.join(2_000)
        }
        assertFalse(worker.isAlive)
    }

    private fun pausedAttempt(action: String) {
        val parent = AgentRunController()
        val providerEntered = CountDownLatch(1)
        val allowDelta = CountDownLatch(1)
        val deltaEntered = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val calls = AtomicInteger()
        val delivered = AtomicInteger()
        val failure = AtomicReference<Throwable?>()
        val request = ProviderRequest(
            AgentModelClient.ModelConfig(baseUrl = "https://example.invalid", apiKey = "fixture", model = "model", systemPrompt = ""),
            JSONArray(), JSONArray(),
        )
        val provider = object : AgentProviderClient {
            override val id = "paused-fixture"
            override val capabilities = ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS, true, true, true, false, false, false)
            override fun complete(request: ProviderRequest, runController: AgentRunController, onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                calls.incrementAndGet()
                providerEntered.countDown()
                assertTrue(allowDelta.await(5, TimeUnit.SECONDS))
                deltaEntered.countDown()
                // Even a provider that emits without its own checkpoint must respect the parent gate.
                onEvent(ProviderEvent.BlockDelta(AssistantBlockKind.TEXT, 0, "delta"))
                return ProviderResponse(JSONObject().put("content", "done").put("finish_reason", "stop"))
            }
        }
        val retry = AgentModelRetry(ModelRetryPolicy(3, 0L, 0L, if (action == "expire") 1_000L else 5_000L))
        val worker = thread(name = "model-paused-$action", isDaemon = true) {
            try {
                retry.complete(1, request, provider, parent, {}, { _, _ -> delivered.incrementAndGet() }, {})
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                finished.countDown()
            }
        }
        try {
            assertTrue(providerEntered.await(2, TimeUnit.SECONDS))
            parent.pause()
            allowDelta.countDown()
            assertTrue(deltaEntered.await(1, TimeUnit.SECONDS))
            assertFalse("delta escaped parent pause", finished.await(100, TimeUnit.MILLISECONDS))
            assertEquals(0, delivered.get())
            when (action) {
                "resume" -> parent.resume()
                "cancel" -> parent.cancel()
                "expire" -> Unit
            }
            assertTrue("paused attempt did not terminate", finished.await(3, TimeUnit.SECONDS))
            assertEquals(1, calls.get())
            when (action) {
                "resume" -> {
                    assertNull(failure.get())
                    assertEquals(1, delivered.get())
                }
                "cancel" -> {
                    assertTrue(failure.get() is AgentRunCancelledException)
                    assertEquals(0, delivered.get())
                }
                "expire" -> {
                    assertEquals("MODEL_RETRY_BUDGET_EXHAUSTED", (failure.get() as? AgentModelFailure)?.code)
                    assertFalse(parent.isCancelled)
                    assertEquals(0, delivered.get())
                    val parentEntered = CountDownLatch(1)
                    val parentResumed = CountDownLatch(1)
                    val observer = thread(isDaemon = true, name = "parent-still-paused") {
                        parentEntered.countDown()
                        try { parent.throwIfCancelled() } finally { parentResumed.countDown() }
                    }
                    try {
                        assertTrue(parentEntered.await(1, TimeUnit.SECONDS))
                        assertFalse("child deadline resumed parent", parentResumed.await(100, TimeUnit.MILLISECONDS))
                        parent.resume()
                        assertTrue(parentResumed.await(1, TimeUnit.SECONDS))
                    } finally {
                        parent.resume()
                        observer.join(1_000)
                    }
                }
            }
        } finally {
            allowDelta.countDown()
            parent.cancel()
            worker.join(2_000)
        }
        assertFalse(worker.isAlive)
    }
}
