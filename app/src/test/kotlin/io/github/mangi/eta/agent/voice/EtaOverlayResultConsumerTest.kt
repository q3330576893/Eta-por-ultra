package io.github.mangi.eta.agent.voice

import io.github.mangi.eta.agent.runtime.AgentRuntimeWire
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EtaOverlayResultConsumerTest {
    private val runId = "original-run"
    private val owner = "opaque-original-owner"
    private val reference = AgentRuntimeWire.RunResult(runId, false, "", contextSnapshotRef = runId)
    private val full = AgentRuntimeWire.RunResult(runId, true, "complete reply")

    @Test
    fun missingReferenceAndWrongRunKeepPointerAndOutboxWithoutAck() = runBlocking {
        for (resolved in listOf(null, reference, full.copy(runId = "another-run"))) {
            var pointer: String? = runId
            var outbox = true
            var commits = 0
            var acknowledgements = 0
            val consumer = EtaOverlayResultConsumer(
                resolve = { expectedRun, expectedOwner ->
                    assertEquals(runId, expectedRun)
                    assertEquals(owner, expectedOwner)
                    resolved
                },
                acknowledge = { acknowledgements++; outbox = false; true },
            )
            val outcome = consumer.consume(runId, owner, reference, { pointer == runId }) { commits++; true }
            if (outcome == EtaOverlayResultConsumer.Outcome.ACKNOWLEDGED) pointer = null
            assertEquals(EtaOverlayResultConsumer.Outcome.PENDING_RESULT, outcome)
            assertEquals(runId, pointer)
            assertTrue(outbox)
            assertEquals(0, commits)
            assertEquals(0, acknowledgements)
        }
    }

    @Test
    fun fullRestoreCommitsBeforeItsOnlyAck() = runBlocking {
        val order = mutableListOf<String>()
        var pointer: String? = runId
        var restored: AgentRuntimeWire.RunResult? = null
        var outbox = true
        val consumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> order += "resolve"; full },
            acknowledge = {
                order += "ack"
                assertEquals(full, restored)
                assertEquals(runId, pointer)
                outbox = false
                true
            },
        )
        val outcome = consumer.consume(runId, owner, reference, { pointer == runId }) {
            order += "commit"
            restored = it
            true
        }
        if (outcome == EtaOverlayResultConsumer.Outcome.ACKNOWLEDGED) pointer = null
        assertEquals(listOf("resolve", "commit", "ack"), order)
        assertEquals(EtaOverlayResultConsumer.Outcome.ACKNOWLEDGED, outcome)
        assertEquals(null, pointer)
        assertFalse(outbox)
    }

    @Test
    fun failedOrThrowingCommitNeverAcknowledges() = runBlocking {
        for (throws in listOf(false, true)) {
            var acknowledgements = 0
            val consumer = EtaOverlayResultConsumer(
                resolve = { _, _ -> full },
                acknowledge = { acknowledgements++; true },
            )
            val outcome = consumer.consume(runId, owner, reference, { true }) {
                if (throws) error("restore fixture failed")
                false
            }
            assertEquals(EtaOverlayResultConsumer.Outcome.COMMIT_FAILED, outcome)
            assertEquals(0, acknowledgements)
        }
    }

    @Test
    fun replacementWhileResolvingPreventsCommitAndAck() = runBlocking {
        var pointer = runId
        var commits = 0
        var acknowledgements = 0
        val consumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> pointer = "replacement"; full },
            acknowledge = { acknowledgements++; true },
        )
        assertEquals(EtaOverlayResultConsumer.Outcome.STALE,
            consumer.consume(runId, owner, reference, { pointer == runId }) { commits++; true })
        assertEquals("replacement", pointer)
        assertEquals(0, commits)
        assertEquals(0, acknowledgements)
    }

    @Test
    fun replacementDuringCommitPreventsAck() = runBlocking {
        var pointer = runId
        var acknowledgements = 0
        val consumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> full },
            acknowledge = { acknowledgements++; true },
        )
        assertEquals(EtaOverlayResultConsumer.Outcome.STALE,
            consumer.consume(runId, owner, full, { pointer == runId }) { pointer = "replacement"; true })
        assertEquals("replacement", pointer)
        assertEquals(0, acknowledgements)
    }

    @Test
    fun ackFailureCanBeRetriedAfterCommit() = runBlocking {
        var attempts = 0
        var committed = false
        val consumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> full },
            acknowledge = { assertTrue(committed); ++attempts == 2 },
        )
        assertEquals(EtaOverlayResultConsumer.Outcome.ACK_FAILED,
            consumer.consume(runId, owner, reference, { true }) { committed = true; true })
        assertEquals(EtaOverlayResultConsumer.Outcome.ACKNOWLEDGED,
            consumer.consume(runId, owner, full, { true }) { committed = true; true })
        assertEquals(2, attempts)
    }

    @Test
    fun missingOwnerDoesNotInventOneOrAttemptAck() = runBlocking {
        val consumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> error("must not reconstruct an owner") },
            acknowledge = { error("unresolved result must stay in outbox") },
        )
        assertEquals(EtaOverlayResultConsumer.Outcome.PENDING_RESULT,
            consumer.consume(runId, null, reference, { true }) { error("unresolved") })
    }

    @Test
    fun cancellationDuringRestorePropagatesWithoutAck() = runBlocking {
        var acknowledgements = 0
        val consumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> full },
            acknowledge = { acknowledgements++; true },
        )
        var cancelled = false
        try {
            consumer.consume(runId, owner, full, { true }) { throw CancellationException("detached") }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertEquals(0, acknowledgements)
    }
}
