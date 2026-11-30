package io.github.mangi.eta.ui.app

import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentUiHandoffPayload
import io.github.mangi.eta.ui.model.AgentChatHomeUiState

/** Offline projection only: no Compose, map copies, draft writes, summaries or persistence. */
internal object AgentRunReplayReducer {
    data class Counts(val events: Int, val messageChanges: Int)
    data class Result(
        val state: AgentChatHomeUiState,
        val historyTrimNotice: Pair<Int, Int>?,
        val counts: Counts,
    )

    fun reduce(
        state: AgentChatHomeUiState,
        runId: String,
        events: List<AgentEvent>,
        projector: AgentRunMessageProjector = AgentRunMessageProjector(),
        initialTrimNotice: Pair<Int, Int>? = null,
        nowMillis: () -> Long = System::currentTimeMillis,
    ): Result {
        val appliedSupplements = events.filterIsInstance<AgentEvent.UserSupplementReceived>().filter {
            (it.runId.isBlank() || it.runId == runId) &&
                (it.status == io.github.mangi.eta.agent.runtime.AgentSupplementStatus.APPLIED ||
                    (it.messageId.isBlank() && it.status == io.github.mangi.eta.agent.runtime.AgentSupplementStatus.RECEIVED))
        }
        var messages = projector.resetForReplay(runId, state.messages,
            appliedSupplements.mapTo(mutableSetOf()) { it.index },
            appliedSupplements.mapNotNullTo(mutableSetOf()) { it.messageId.takeIf(String::isNotBlank) })
        var usage = state.lastModelUsage
        var trim = initialTrimNotice
        var changes = 0
        events.forEach { event ->
            when (event) {
                is AgentEvent.RunStarted -> trim = null
                is AgentEvent.HistoryTrimmed -> trim = event.omittedUserRounds to event.omittedMessages
                is AgentEvent.UsageReceived -> event.usage.toUi().takeUnless { it.isEmpty }?.let { usage = it }
                is AgentEvent.ContextCompaction -> if (event.phase == AgentEvent.ContextCompaction.PHASE_COMPLETED) {
                    usage = usage?.copy(contextTokens = null)
                }
                else -> Unit
            }
            val next = if (event is AgentEvent.UserSupplementReceived) {
                if (event in appliedSupplements) AgentPendingResultRecovery.mergeSupplements(runId,
                    listOf(AgentUiHandoffPayload.Supplement(event.index, event.text, nowMillis(), messageId = event.messageId)), messages)
                else messages
            } else projector.applyEvent(runId, event, messages)
            if (next !== messages) changes++
            messages = next
        }
        return Result(state.copy(messages = messages, lastModelUsage = usage), trim, Counts(events.size, changes))
    }
}

/** Per-run FIFO gate: live events/results arriving during replay retain callback order. Main-thread confined. */
internal class AgentReplayGate {
    private val pending = mutableMapOf<String, MutableList<() -> Unit>>()
    fun begin(runId: String): Boolean {
        if (runId in pending) return false
        pending[runId] = mutableListOf()
        return true
    }
    fun defer(runId: String, action: () -> Unit): Boolean {
        val queue = pending[runId] ?: return false
        queue += action
        return true
    }
    fun finish(runId: String) {
        pending.remove(runId)?.forEach { it() }
    }
}
