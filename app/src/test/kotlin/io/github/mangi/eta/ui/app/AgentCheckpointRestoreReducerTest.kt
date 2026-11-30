package io.github.mangi.eta.ui.app

import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentCheckpointRestoreReducerTest {
    private fun emptyState() = AgentChatHomeUiState(
        messages = emptyList(),
        input = "draft",
        isStreaming = false,
        thinkingEnabled = false,
    )

    private fun trace(runId: String, text: String, updatedAt: Long) =
        AgentCheckpointRestoreReducer.Trace(
            runId = runId,
            conversationId = "conversation",
            interrupted = false,
            events = listOf(
                AgentEvent.RunStarted(0, 0, 1, false),
                AgentEvent.AssistantBlockDelta(
                    0,
                    AgentEvent.AssistantBlockKind.TEXT,
                    0,
                    1,
                    text,
                ),
            ),
            updatedAt = updatedAt,
        )

    @Test
    fun projectAndCommitFoldMultipleRunsIntoOneConversationWrite() {
        val initial = emptyState()
        val batch = AgentCheckpointRestoreReducer.project(
            existing = mapOf("conversation" to initial),
            traces = listOf(trace("run-a", "alpha", 10L), trace("run-b", "beta", 20L)),
        )
        assertEquals(1, batch.projections.size)
        assertEquals(listOf("run-a", "run-b"), batch.projections.single().runIds)

        var live = mapOf("conversation" to initial)
        var writes = 0
        val accepted = AgentCheckpointRestoreReducer.commit(
            projections = batch.projections,
            current = live::get,
        ) { projections ->
            writes++
            live = live + projections.associate { it.conversationId to it.state }
        }

        assertEquals(1, accepted.size)
        assertEquals(1, writes)
        assertEquals(setOf("alpha", "beta"), live.getValue("conversation").messages
            .filterIsInstance<AgentMessageUi>().map { it.content }.toSet())
        assertEquals("draft", initial.input)

        assertTrue(AgentCheckpointRestoreReducer.commit(
            projections = batch.projections,
            current = live::get,
            write = { writes++ },
        ).isEmpty())
        assertEquals(1, writes)
    }

    @Test
    fun commitRejectsConcurrentMessageEditsButAcceptsDraftOnlyChanges() {
        val initial = emptyState()
        val projection = AgentCheckpointRestoreReducer.project(
            existing = mapOf("conversation" to initial),
            traces = listOf(trace("run", "restored", 10L)),
        ).projections

        val draftChanged = initial.copy(input = "typed while restoring")
        var writes = 0
        assertEquals(1, AgentCheckpointRestoreReducer.commit(
            projections = projection,
            current = { draftChanged },
            write = { writes++ },
        ).size)
        assertEquals(1, writes)

        assertFalse(AgentCheckpointRestoreReducer.commit(
            projections = projection,
            current = { initial.copy(isStreaming = true) },
            write = { writes++ },
        ).isNotEmpty())
        assertEquals(1, writes)

        val editedMessages = initial.messages + UserMessageUi("new-user-message", "concurrent edit")
        assertFalse(AgentCheckpointRestoreReducer.commit(
            projections = projection,
            current = { initial.copy(messages = editedMessages) },
            write = { writes++ },
        ).isNotEmpty())
        assertEquals(1, writes)
    }
}
