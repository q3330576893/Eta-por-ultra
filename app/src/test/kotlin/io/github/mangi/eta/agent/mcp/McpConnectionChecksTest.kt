package io.github.mangi.eta.agent.mcp

import android.content.Context
import io.github.mangi.eta.data.repository.McpDiscoverySource
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Exercises the process-owned consumer, not only the journal's state transitions. */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class McpConnectionChecksTest {
    private lateinit var context: Context
    private lateinit var parent: CompletableJob
    private val releases = mutableListOf<CountDownLatch>()

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("eta_mcp_health_v1", Context.MODE_PRIVATE).edit().clear().commit()
        parent = SupervisorJob()
    }

    @After
    fun tearDown() {
        runBlocking {
            releases.forEach { it.countDown() }
            parent.cancel()
            awaitJobs()
        }
        context.getSharedPreferences("eta_mcp_health_v1", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun sourceLookupFailurePublishesAndPersistsVisibleTerminalWithoutRemoteDetails() = runBlocking {
        val checks = createChecks { throw IllegalStateException("synthetic-source-secret-and-url") }
        for (operation in McpHealthOperation.entries) {
            val serverId = "source-failure-${operation.name}"
            assertTrue(checks.start(serverId, operation))
            val record = withTimeout(5_000) {
                checks.records.first { it[serverId]?.latest?.status == McpHealthStatus.FAILED }.getValue(serverId)
            }
            awaitJobs()
            assertEquals(operation, record.latest.operation)
            assertNotNull(record.latest.endedAt)
            assertEquals(record.latest.id, record.lastFailure?.id)
            assertTrue(record.latest.phases.isEmpty())
            assertTrue(checks.emptyCatalogs.value.isEmpty())
        }
        val persisted = context.getSharedPreferences("eta_mcp_health_v1", Context.MODE_PRIVATE)
            .getString("records", "").orEmpty()
        assertFalse(persisted.contains("synthetic-source-secret-and-url"))
        val restored = createChecks { error("restoring records must not invoke the source") }
        assertEquals(checks.records.value, restored.records.value)
    }

    @Test
    fun sourceLookupIsDeduplicatedAndLateFailureDoesNotOverwriteRetry() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1).also { releases += it }
        val lookups = AtomicInteger()
        val checks = createChecks {
            if (lookups.incrementAndGet() == 1) {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                throw IllegalStateException("old-source-failure")
            }
            throw IllegalArgumentException("retry-source-failure")
        }
        assertTrue(checks.start("server", McpHealthOperation.TEST))
        check(entered.await(5, TimeUnit.SECONDS))
        val old = checks.records.value.getValue("server").latest
        assertTrue(old.running)
        assertFalse(checks.start("server", McpHealthOperation.REFRESH))
        checks.cancel("server")
        assertEquals(McpHealthStatus.CANCELLED, checks.records.value.getValue("server").latest.status)
        assertTrue(checks.start("server", McpHealthOperation.REFRESH))
        val retry = withTimeout(5_000) {
            checks.records.first { it["server"]?.latest?.status == McpHealthStatus.FAILED }.getValue("server")
        }
        assertNotEquals(old.id, retry.latest.id)
        release.countDown()
        awaitJobs()

        assertEquals(retry, checks.records.value.getValue("server"))
        assertEquals(2, lookups.get())
        assertTrue(checks.emptyCatalogs.value.isEmpty())
    }

    @Test
    fun cancelBeforeLazyBodyRunsPublishesTerminalAndDoesNotRemoveNewGeneration() {
        val dispatcher = QueuedDispatcher()
        val lookups = AtomicInteger()
        val checks = createChecks(dispatcher) {
            lookups.incrementAndGet()
            throw IllegalStateException("queued-source-failure")
        }
        try {
            assertTrue(checks.start("server", McpHealthOperation.TEST))
            val old = checks.records.value.getValue("server").latest
            assertTrue(old.running)
            checks.cancel("server")
            assertEquals(McpHealthStatus.CANCELLED, checks.records.value.getValue("server").latest.status)
            assertTrue(checks.start("server", McpHealthOperation.REFRESH))
            val retry = checks.records.value.getValue("server").latest
            assertNotEquals(old.id, retry.id)
            dispatcher.drain()

            assertEquals(1, lookups.get())
            assertEquals(retry.id, checks.records.value.getValue("server").latest.id)
            assertEquals(McpHealthStatus.FAILED, checks.records.value.getValue("server").latest.status)
            assertTrue(checks.start("server", McpHealthOperation.TEST))
            dispatcher.drain()
            assertEquals(2, lookups.get())
        } finally {
            dispatcher.drain()
        }
    }

    @Test
    fun alreadyCancelledProcessScopeDoesNotLeaveRunningAttemptOrActiveEntry() {
        parent.cancel()
        val checks = createChecks { error("a cancelled scope must not read the source") }
        assertTrue(checks.start("server", McpHealthOperation.TEST))
        val first = checks.records.value.getValue("server").latest
        assertEquals(McpHealthStatus.CANCELLED, first.status)
        assertTrue(checks.start("server", McpHealthOperation.REFRESH))
        assertNotEquals(first.id, checks.records.value.getValue("server").latest.id)
        assertEquals(McpHealthStatus.CANCELLED, checks.records.value.getValue("server").latest.status)
    }

    @Test
    fun failedSourceLookupRetainsPreviousSuccessfulAttempt() = runBlocking {
        val checks = createChecks { throw IllegalStateException("source-unavailable") }
        val previous = checks.journal.begin("server", "known-connection-key", McpHealthOperation.TEST)
        checks.journal.finish("server", previous.id, McpHealthStatus.PASSED, toolCount = 3)
        assertTrue(checks.start("server", McpHealthOperation.REFRESH))
        val record = withTimeout(5_000) {
            checks.records.first { it["server"]?.latest?.status == McpHealthStatus.FAILED }.getValue("server")
        }
        awaitJobs()
        assertEquals(previous.id, record.lastSuccess?.id)
        assertEquals(3, record.lastSuccess?.toolCount)
        assertEquals("known-connection-key", record.latest.connectionKey)
        assertEquals(record.latest.id, record.lastFailure?.id)
    }

    private fun createChecks(
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        source: suspend (String) -> McpDiscoverySource,
    ) = McpConnectionChecks(context, source, CoroutineScope(parent + dispatcher))

    private suspend fun awaitJobs() = withTimeout(5_000) { parent.children.toList().joinAll() }

    private class QueuedDispatcher : CoroutineDispatcher() {
        private val queue = ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.add(block) }
        fun drain() {
            while (true) (queue.poll() ?: return).run()
        }
    }
}
