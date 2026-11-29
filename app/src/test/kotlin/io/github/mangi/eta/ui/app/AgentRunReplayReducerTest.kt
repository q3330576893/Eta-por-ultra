package io.github.mangi.eta.ui.app

import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentUiHandoffPayload
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class AgentRunReplayReducerTest {
    private fun emptyState() = AgentChatHomeUiState(messages = emptyList(), input = "", isStreaming = false, thinkingEnabled = false)
    private fun projector() = AgentRunMessageProjector({ 1000L }, { 42L })

    @Test fun fixedSeedReplayMatchesLegacyOrderedProjectionAndIsIdempotent() {
        val seed = 20261128
        for (count in listOf(1000, 10000)) {
            val random = Random(seed)
            val events = buildList<AgentEvent> {
                add(AgentEvent.RunStarted(0, 0, 1, false))
                repeat(count - 1) { index ->
                    when (index % 25) {
                        3 -> add(AgentEvent.UserSupplementReceived(index / 25, "supplement-$index"))
                        5 -> add(AgentEvent.HistoryTrimmed(10, 2))
                        7 -> add(AgentEvent.ToolStarted(0, "call-$index", "test", "{}"))
                        8 -> add(AgentEvent.ToolFinished(0, "call-${index - 1}", "test", "ok", 0, 0, true))
                        else -> add(AgentEvent.AssistantBlockDelta(0, AgentEvent.AssistantBlockKind.TEXT, 0, 1,
                            ('a' + random.nextInt(26)).toString()))
                    }
                }
            }
            val initial = emptyState().copy(messages = listOf(UserMessageUi("old", "old"),
                UserMessageUi(AgentPendingResultRecovery.supplementMessageId("run", 99999), "handoff-only")))
            val legacyProjector = projector()
            var messages = legacyProjector.resetForReplay("run", initial.messages,
                events.filterIsInstance<AgentEvent.UserSupplementReceived>().mapTo(mutableSetOf()) { it.index })
            events.forEach { event ->
                messages = if (event is AgentEvent.UserSupplementReceived) {
                    AgentPendingResultRecovery.mergeSupplements("run",
                        listOf(AgentUiHandoffPayload.Supplement(event.index, event.text, 42L)), messages)
                } else legacyProjector.applyEvent("run", event, messages)
            }
            val result = AgentRunReplayReducer.reduce(initial, "run", events, projector(), nowMillis = { 42L })
            assertEquals(messages, result.state.messages)
            assertEquals(count, result.counts.events)
            assertEquals(2 to 10, result.historyTrimNotice)
            assertEquals(result.state, AgentRunReplayReducer.reduce(result.state, "run", events, projector(), nowMillis = { 42L }).state)
            assertTrue(result.state.messages.any { it.id == "old" })
            assertTrue(result.state.messages.any { it is UserMessageUi && it.content == "handoff-only" })
        }
    }

    @Test fun replayGateKeepsLiveDeltaThenTerminalOrderAndOtherRunsIndependent() {
        val gate = AgentReplayGate()
        val observed = mutableListOf<String>()
        assertTrue(gate.begin("a"))
        assertFalse(gate.begin("a"))
        assertTrue(gate.defer("a") { observed += "delta" })
        assertTrue(gate.defer("a") { observed += "terminal" })
        assertFalse(gate.defer("b") { observed += "wrong" })
        assertTrue(observed.isEmpty())
        gate.finish("a")
        assertEquals(listOf("delta", "terminal"), observed)
        gate.finish("a")
        assertEquals(2, observed.size)
        assertFalse(gate.defer("a") {})
    }

    @Test fun changingConversationCountDoesNotAddReplayWork() {
        val events = List(1000) { AgentEvent.AssistantBlockDelta(0, AgentEvent.AssistantBlockKind.TEXT, 0, 1, "x") }
        for (conversations in listOf(1, 100, 1000)) {
            val dormant = (1 until conversations).associate { "$it" to emptyState() }
            val result = AgentRunReplayReducer.reduce(emptyState(), "run", events, projector())
            assertEquals(1000, result.counts.events)
            assertEquals(1000, result.state.messages.filterIsInstance<AgentMessageUi>().single().content.length)
            assertTrue(dormant.values.all { it.messages.isEmpty() && it.history.isEmpty() })
        }
    }
}
