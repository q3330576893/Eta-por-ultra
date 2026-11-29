package io.github.mangi.eta.agent.voice

import io.github.mangi.eta.agent.runtime.AgentRuntimeWire
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** An outbox ACK is safe only after the complete, matching result has been committed by its owner. */
internal class EtaOverlayResultConsumer(
    private val resolve: suspend (runId: String, contextOwner: String) -> AgentRuntimeWire.RunResult?,
    private val acknowledge: suspend (runId: String) -> Boolean,
) {
    enum class Outcome { ACKNOWLEDGED, PENDING_RESULT, COMMIT_FAILED, ACK_FAILED, STALE }

    suspend fun consume(
        runId: String,
        contextOwner: String?,
        result: AgentRuntimeWire.RunResult?,
        isCurrent: suspend () -> Boolean,
        commit: suspend (AgentRuntimeWire.RunResult) -> Boolean,
    ): Outcome {
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) return Outcome.STALE
        // A reply for another run is never a reason to consume or acknowledge this run.
        if (result != null && result.runId != runId) return Outcome.PENDING_RESULT
        val full = if (result != null && result.contextSnapshotRef.isBlank()) {
            result
        } else {
            if (contextOwner.isNullOrBlank()) return Outcome.PENDING_RESULT
            try {
                resolve(runId, contextOwner)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) return Outcome.STALE
        if (full == null || full.runId != runId || full.contextSnapshotRef.isNotBlank()) {
            return Outcome.PENDING_RESULT
        }
        val committed = try {
            commit(full)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) return Outcome.STALE
        if (!committed) return Outcome.COMMIT_FAILED
        val acknowledged = try {
            acknowledge(runId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) return Outcome.STALE
        return if (acknowledged) Outcome.ACKNOWLEDGED else Outcome.ACK_FAILED
    }
}
