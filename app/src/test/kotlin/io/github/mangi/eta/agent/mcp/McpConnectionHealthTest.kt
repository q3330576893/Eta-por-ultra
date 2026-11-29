package io.github.mangi.eta.agent.mcp

import io.github.mangi.eta.data.model.McpAuthorizationType
import io.github.mangi.eta.data.model.McpProtocolMode
import io.github.mangi.eta.data.model.McpServerSetting
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

/** No Android runner: timestamps, stale bindings and concurrency are deterministic pure logic. */
class McpConnectionHealthTest {
    @Test fun phasesRetainStartEndAndDuration() {
        var time = 1_000L
        val journal = McpHealthJournal(clock = { time })
        val attempt = journal.begin("server", "key", McpHealthOperation.TEST)
        journal.stage("server", attempt.id, McpHealthStage.ENDPOINT, McpHealthStatus.RUNNING)
        time += 25
        journal.stage("server", attempt.id, McpHealthStage.ENDPOINT, McpHealthStatus.PASSED)
        time += 75
        journal.finish("server", attempt.id, McpHealthStatus.PASSED, protocolVersion = "2026-07-28", toolCount = 3)
        val result = journal.records.value.getValue("server").latest
        assertEquals(1_000L, result.startedAt)
        assertEquals(1_100L, result.endedAt)
        assertEquals(100L, result.durationMs)
        assertEquals(25L, result.phases.single().durationMs)
        assertEquals(3, result.toolCount)
    }

    @Test fun failureRetainsLastSuccessForSameConnection() {
        val journal = McpHealthJournal()
        val success = journal.begin("server", "key", McpHealthOperation.REFRESH)
        journal.finish("server", success.id, McpHealthStatus.PASSED, toolCount = 8)
        val failure = journal.begin("server", "key", McpHealthOperation.TEST)
        journal.stage("server", failure.id, McpHealthStage.TOOLS_LIST, McpHealthStatus.RUNNING)
        journal.finish("server", failure.id, McpHealthStatus.FAILED, McpFailureKind.TIMEOUT)
        val record = journal.records.value.getValue("server")
        assertEquals(8, record.lastSuccess?.toolCount)
        assertEquals(success.id, record.lastSuccess?.id)
        assertEquals(failure.id, record.lastFailure?.id)
        assertEquals(McpHealthStage.TOOLS_LIST, record.latest.failureStage)
    }

    @Test fun cancelIsTerminalAndRejectsLateSuccessAndProgress() {
        val journal = McpHealthJournal()
        val attempt = journal.begin("server", "key", McpHealthOperation.REFRESH)
        journal.stage("server", attempt.id, McpHealthStage.TOOLS_LIST, McpHealthStatus.RUNNING)
        journal.finish("server", attempt.id, McpHealthStatus.CANCELLED)
        val terminal = journal.records.value
        journal.finish("server", attempt.id, McpHealthStatus.PASSED, toolCount = 10)
        journal.stage("server", attempt.id, McpHealthStage.TOOLS_LIST, McpHealthStatus.PASSED)
        assertEquals(terminal, journal.records.value)
        assertNull(terminal.getValue("server").lastSuccess)
        assertTrue(terminal.getValue("server").latest.phases.all { it.status == McpHealthStatus.CANCELLED })
    }

    @Test fun cancelledAttemptDoesNotOverwriteItsRetry() {
        val journal = McpHealthJournal()
        val old = journal.begin("server", "key", McpHealthOperation.TEST)
        journal.finish("server", old.id, McpHealthStatus.CANCELLED)
        val retry = journal.begin("server", "key", McpHealthOperation.TEST)
        journal.finish("server", old.id, McpHealthStatus.FAILED, McpFailureKind.TIMEOUT)
        assertEquals(retry.id, journal.records.value.getValue("server").latest.id)
        assertTrue(journal.records.value.getValue("server").latest.running)
    }

    @Test fun changedConnectionMarksHistoricalResultStale() {
        val journal = McpHealthJournal()
        val attempt = journal.begin("server", "old-key", McpHealthOperation.TEST)
        journal.finish("server", attempt.id, McpHealthStatus.PASSED, toolCount = 7)
        journal.reconcile("server", "new-key")
        assertTrue(journal.records.value.getValue("server").stale)
        journal.begin("server", "new-key", McpHealthOperation.TEST)
        val record = journal.records.value.getValue("server")
        assertFalse(record.stale)
        assertNull(record.lastSuccess)
        assertNull(record.lastFailure)
    }

    @Test fun explicitCredentialInvalidationCannotBeUndoneByAbaFingerprint() {
        val journal = McpHealthJournal()
        val attempt = journal.begin("server", "same-key", McpHealthOperation.TEST)
        journal.finish("server", attempt.id, McpHealthStatus.PASSED)
        journal.invalidate("server")
        journal.reconcile("server", "same-key")
        assertTrue(journal.records.value.getValue("server").stale)
        journal.begin("server", "same-key", McpHealthOperation.TEST)
        assertNull(journal.records.value.getValue("server").lastSuccess)
    }

    @Test fun restoredRunningAttemptIsInterruptedAndNeverSuccessful() {
        val original = McpHealthJournal(clock = { 5L })
        val started = original.begin("server", "key", McpHealthOperation.TEST)
        original.stage("server", started.id, McpHealthStage.AUTHENTICATION, McpHealthStatus.RUNNING)
        val restored = McpHealthJournal(original.records.value, clock = { 20L })
        val record = restored.records.value.getValue("server")
        assertEquals(McpHealthStatus.INTERRUPTED, record.latest.status)
        assertEquals(20L, record.latest.endedAt)
        assertNull(record.lastSuccess)
        assertEquals(McpHealthStatus.INTERRUPTED, record.latest.phases.single().status)
    }

    @Test fun persistedSnapshotsRestoreSuccessFailureAndStaleness() {
        var saved = emptyMap<String, McpHealthRecord>()
        val journal = McpHealthJournal(persist = { saved = it })
        val success = journal.begin("server", "key", McpHealthOperation.TEST)
        journal.finish("server", success.id, McpHealthStatus.PASSED, toolCount = 4)
        val failure = journal.begin("server", "key", McpHealthOperation.REFRESH)
        journal.finish("server", failure.id, McpHealthStatus.FAILED, McpFailureKind.AUTHENTICATION)
        journal.invalidate("server")
        assertEquals(journal.records.value, McpHealthJournal(saved).records.value)
    }

    @Test fun concurrentStartsAllowExactlyOneAttemptForServer() {
        val journal = McpHealthJournal()
        val gate = CountDownLatch(1)
        val accepted = AtomicInteger()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = (0 until 4).map { pool.submit {
                gate.await()
                if (runCatching { journal.begin("server", "key", McpHealthOperation.TEST) }.isSuccess) accepted.incrementAndGet()
            } }
            gate.countDown()
            futures.forEach { it.get(3, TimeUnit.SECONDS) }
            assertEquals(1, accepted.get())
        } finally { pool.shutdownNow() }
    }

    @Test fun unrelatedServersNeverOverwriteOneAnother() {
        val journal = McpHealthJournal()
        val first = journal.begin("one", "key", McpHealthOperation.TEST)
        val second = journal.begin("two", "key", McpHealthOperation.TEST)
        journal.finish("one", first.id, McpHealthStatus.FAILED, McpFailureKind.AUTHENTICATION)
        journal.finish("two", second.id, McpHealthStatus.PASSED, toolCount = 0)
        assertEquals(McpHealthStatus.FAILED, journal.records.value.getValue("one").latest.status)
        assertEquals(0, journal.records.value.getValue("two").latest.toolCount)
        assertEquals(McpHealthStatus.PASSED, journal.records.value.getValue("two").latest.status)
    }

    @Test fun authenticationAndNetworkErrorsIdentifyTheirOwnPhase() {
        for ((kind, phase) in listOf(McpFailureKind.AUTHENTICATION to McpHealthStage.AUTHENTICATION,
            McpFailureKind.NETWORK_UNREACHABLE to McpHealthStage.ENDPOINT,
            McpFailureKind.TLS_FAILURE to McpHealthStage.ENDPOINT)) {
            val journal = McpHealthJournal()
            val attempt = journal.begin("server", "key", McpHealthOperation.TEST)
            journal.stage("server", attempt.id, McpHealthStage.TOOLS_LIST, McpHealthStatus.RUNNING)
            journal.finish("server", attempt.id, McpHealthStatus.FAILED, kind)
            assertEquals(phase, journal.records.value.getValue("server").latest.failureStage)
        }
    }

    @Test fun successfulFallbackDoesNotClaimAFailedFinalStage() {
        val journal = McpHealthJournal()
        val attempt = journal.begin("server", "key", McpHealthOperation.TEST)
        journal.stage("server", attempt.id, McpHealthStage.TOOLS_LIST, McpHealthStatus.FAILED)
        journal.stage("server", attempt.id, McpHealthStage.INITIALIZE, McpHealthStatus.PASSED)
        journal.stage("server", attempt.id, McpHealthStage.TOOLS_LIST, McpHealthStatus.PASSED)
        journal.finish("server", attempt.id, McpHealthStatus.PASSED, protocolVersion = "2025-08-01", toolCount = 1)
        assertNull(journal.records.value.getValue("server").latest.failureStage)
        assertEquals("2025-08-01", journal.records.value.getValue("server").latest.protocolVersion)
    }

    @Test fun protocolIsAllowlistedAndDurationNeverNegative() {
        var time = 50L
        val journal = McpHealthJournal(clock = { time })
        val attempt = journal.begin("server", "key", McpHealthOperation.TEST)
        time = 10L
        journal.finish("server", attempt.id, McpHealthStatus.PASSED, protocolVersion = "secret-response-token")
        assertEquals(0L, journal.records.value.getValue("server").latest.durationMs)
        assertNull(journal.records.value.getValue("server").latest.protocolVersion)
    }

    @Test fun connectionFingerprintTracksOnlyConnectionFields() {
        val server = McpServerSetting(id = "server", name = "Fixture", url = "https://example.test/mcp")
        val key = mcpHealthConnectionKey(server, "fixture-token")
        assertEquals(64, key.length)
        assertFalse(key.contains("fixture-token"))
        assertEquals(key, mcpHealthConnectionKey(server.copy(name = "Renamed", enabled = false), "fixture-token"))
        assertNotEquals(key, mcpHealthConnectionKey(server.copy(url = "https://other.test/mcp"), "fixture-token"))
        assertNotEquals(key, mcpHealthConnectionKey(server.copy(protocolMode = McpProtocolMode.LEGACY), "fixture-token"))
        assertNotEquals(key, mcpHealthConnectionKey(server.copy(authorizationType = McpAuthorizationType.QUERY_KEY), "fixture-token"))
        assertNotEquals(key, mcpHealthConnectionKey(server, "different-token"))
    }

    @Test fun resolvedLookupRetainsHistoryOnlyForItsActualConnection() {
        val journal = McpHealthJournal()
        val previous = journal.begin("server", "old-key", McpHealthOperation.TEST)
        journal.finish("server", previous.id, McpHealthStatus.PASSED, toolCount = 4)
        val same = journal.beginLookup("server", McpHealthOperation.REFRESH)
        journal.bindConnection("server", same.id, "old-key")
        assertEquals(previous.id, journal.records.value.getValue("server").lastSuccess?.id)
        journal.finish("server", same.id, McpHealthStatus.FAILED, McpFailureKind.NETWORK_UNREACHABLE)

        val changed = journal.beginLookup("server", McpHealthOperation.TEST)
        journal.bindConnection("server", changed.id, "new-key")
        val record = journal.records.value.getValue("server")
        assertEquals(changed.id, record.latest.id)
        assertEquals("new-key", record.latest.connectionKey)
        assertNull(record.lastSuccess)
        assertNull(record.lastFailure)
    }

    @Test fun cancelledLookupBindingDoesNotOverwriteNewGeneration() {
        val journal = McpHealthJournal()
        val old = journal.beginLookup("server", McpHealthOperation.TEST)
        journal.finish("server", old.id, McpHealthStatus.CANCELLED)
        val retry = journal.beginLookup("server", McpHealthOperation.REFRESH)
        journal.bindConnection("server", retry.id, "retry-key")
        val expected = journal.records.value
        journal.bindConnection("server", old.id, "old-key")
        journal.finish("server", old.id, McpHealthStatus.FAILED, McpFailureKind.NETWORK_UNREACHABLE)
        assertEquals(expected, journal.records.value)
    }

    @Test fun bindingLookupDoesNotClearConcurrentCredentialInvalidation() {
        val journal = McpHealthJournal()
        val previous = journal.begin("server", "same-key", McpHealthOperation.TEST)
        journal.finish("server", previous.id, McpHealthStatus.PASSED)
        val lookup = journal.beginLookup("server", McpHealthOperation.REFRESH)
        journal.invalidate("server")
        journal.bindConnection("server", lookup.id, "same-key")
        val record = journal.records.value.getValue("server")
        assertTrue(record.stale)
        assertNull(record.lastSuccess)
        assertTrue(record.latest.running)
    }

    @Test fun deletionPreventsLateCallbackFromResurrectingRecord() {
        val journal = McpHealthJournal()
        val attempt = journal.begin("server", "key", McpHealthOperation.TEST)
        journal.remove("server")
        journal.finish("server", attempt.id, McpHealthStatus.PASSED)
        assertTrue(journal.records.value.isEmpty())
    }
}
