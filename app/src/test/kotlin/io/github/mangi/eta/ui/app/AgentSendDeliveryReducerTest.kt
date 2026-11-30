package io.github.mangi.eta.ui.app

import io.github.mangi.eta.agent.runtime.AgentSupplementReceipt
import io.github.mangi.eta.agent.runtime.AgentSupplementStatus
import io.github.mangi.eta.ui.model.AgentSendDeliveryStatus
import io.github.mangi.eta.ui.model.AgentSendDeliveryUi
import io.github.mangi.eta.ui.model.AgentSendIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentSendDeliveryReducerTest {
    @Test
    fun receiptsForAnotherMessageDoNotChangeTheDelivery() {
        val current = delivery()
        for (status in AgentSupplementStatus.entries) {
            val foreign = receipt(status).copy(messageId = "another-message")
            assertSame("A $status receipt must belong to the original message", current, AgentSendDeliveryReducer.apply(current, foreign))
        }
    }

    @Test
    fun receiptsForAnotherConversationDoNotChangeTheDelivery() {
        val current = delivery()
        for (status in AgentSupplementStatus.entries) {
            val foreign = receipt(status).copy(conversationId = "another-conversation")
            assertSame("A $status receipt must belong to the original conversation", current, AgentSendDeliveryReducer.apply(current, foreign))
        }
    }

    @Test
    fun receiptsForAnotherRunDoNotChangeABoundDelivery() {
        val current = delivery()
        for (status in AgentSupplementStatus.entries) {
            for (runId in listOf("another-run", "")) {
                val foreign = receipt(status).copy(runId = runId)
                assertSame("A $status receipt must match the bound run, including a missing run ID", current, AgentSendDeliveryReducer.apply(current, foreign))
            }
        }
    }

    @Test
    fun anUnboundDeliveryBindsToTheFirstMatchingRuntimeReceipt() {
        val current = delivery().copy(runId = "")
        val received = receipt(AgentSupplementStatus.RECEIVED).copy(index = 17, reasonCode = "RUNTIME_ACK")

        val acknowledged = AgentSendDeliveryReducer.apply(current, received)

        assertEquals(current.copy(status = AgentSendDeliveryStatus.RECEIVED, runId = RunId, index = 17, detail = "RUNTIME_ACK"), acknowledged)
        assertSame(acknowledged, AgentSendDeliveryReducer.apply(acknowledged, received.copy(runId = "later-run")))
    }

    @Test
    fun receivedAcknowledgementSurvivesALateUnconfirmedQuery() {
        val acknowledged = AgentSendDeliveryReducer.apply(delivery(), receipt(AgentSupplementStatus.RECEIVED))
        val timeout = receipt(AgentSupplementStatus.UNCONFIRMED).copy(index = 0, reasonCode = "QUERY_TIMEOUT")

        assertSame("A late timeout must preserve acknowledged status, index and detail", acknowledged, AgentSendDeliveryReducer.apply(acknowledged, timeout))
    }

    @Test
    fun unconfirmedReceiptCanBeAcknowledgedAndThenAppliedToTheSameRun() {
        val original = delivery()
        val received = AgentSendDeliveryReducer.apply(original, receipt(AgentSupplementStatus.RECEIVED))
        val appliedReceipt = receipt(AgentSupplementStatus.APPLIED).copy(index = 22, reasonCode = "CONTEXT_APPENDED")
        val applied = AgentSendDeliveryReducer.apply(received, appliedReceipt)

        assertEquals(AgentSendDeliveryStatus.RECEIVED, received.status)
        assertEquals(original.copy(status = AgentSendDeliveryStatus.APPLIED, index = 22, detail = "CONTEXT_APPENDED"), applied)
        assertEquals(original.content, applied.content)
        assertEquals(original.intent, applied.intent)
    }

    @Test
    fun withdrawalAndFailureReceiptsCloseTheMatchingPendingDelivery() {
        val finalReceipts = listOf(
            AgentSupplementStatus.WITHDRAWN to AgentSendDeliveryStatus.WITHDRAWN,
            AgentSupplementStatus.FAILED to AgentSendDeliveryStatus.FAILED,
        )
        for (pendingStatus in listOf(AgentSendDeliveryStatus.UNCONFIRMED, AgentSendDeliveryStatus.RECEIVED)) {
            val pending = delivery().copy(status = pendingStatus)
            for ((runtimeStatus, expectedStatus) in finalReceipts) {
                val finalReceipt = receipt(runtimeStatus).copy(index = 19, reasonCode = "FINAL_RUNTIME_RESULT")
                assertEquals(pending.copy(status = expectedStatus, index = 19, detail = "FINAL_RUNTIME_RESULT"), AgentSendDeliveryReducer.apply(pending, finalReceipt))
            }
        }
    }

    @Test
    fun appliedTransferredWithdrawnAndFailedResultsRemainTerminalForEveryLateReceipt() {
        val terminalStatuses = listOf(
            AgentSendDeliveryStatus.APPLIED,
            AgentSendDeliveryStatus.PROMOTED_TO_NEW_RUN,
            AgentSendDeliveryStatus.WITHDRAWN,
            AgentSendDeliveryStatus.FAILED,
        )
        for (terminalStatus in terminalStatuses) {
            val terminal = delivery().copy(status = terminalStatus, index = 31, detail = "FINAL_RECEIPT")
            for (lateStatus in AgentSupplementStatus.entries) {
                val late = receipt(lateStatus).copy(index = 99, reasonCode = "LATE_EVENT")
                assertSame("$terminalStatus must survive a late $lateStatus receipt", terminal, AgentSendDeliveryReducer.apply(terminal, late))
            }
        }
    }

    @Test
    fun onlyExplicitFailureForAnEndedOrFinishingRunAllowsTransfer() {
        for (reason in TransferReasons) {
            val failed = receipt(AgentSupplementStatus.FAILED).copy(reasonCode = reason)
            assertTrue("An explicit $reason failure can start a new run", AgentSendDeliveryReducer.mayTransferToNewRun(failed, stoppedByUser = false))
            for (status in AgentSupplementStatus.entries.filter { it != AgentSupplementStatus.FAILED }) {
                assertFalse("$status with $reason must not start a duplicate run", AgentSendDeliveryReducer.mayTransferToNewRun(failed.copy(status = status), stoppedByUser = false))
            }
        }
    }

    @Test
    fun userStopAlwaysPreventsTransferEvenAfterAnExplicitRuntimeFailure() {
        for (reason in TransferReasons) {
            for (status in AgentSupplementStatus.entries) {
                val stopped = receipt(status).copy(reasonCode = reason)
                assertFalse("A user stop must prevent transfer for $status / $reason", AgentSendDeliveryReducer.mayTransferToNewRun(stopped, stoppedByUser = true))
            }
        }
    }

    @Test
    fun unrelatedOrMissingFailureReasonsDoNotStartANewRun() {
        for (reason in listOf("", "QUERY_TIMEOUT", "MESSAGE_ID_CONFLICT", "RUN_ACTIVE", "RUN_ENDED ")) {
            val failed = receipt(AgentSupplementStatus.FAILED).copy(reasonCode = reason)
            assertFalse("An unrelated failure reason must preserve the original delivery: $reason", AgentSendDeliveryReducer.mayTransferToNewRun(failed, stoppedByUser = false))
        }
    }

    @Test
    fun restoringAnOlderMessageAppendsItWithoutOverwritingNewUserInput() {
        val current = "  New input\nKeep this new paragraph   \n"
        val returned = "Original supplement\nSecond line"

        assertEquals("  New input\nKeep this new paragraph\nOriginal supplement\nSecond line", AgentSendDeliveryReducer.mergeDraft(current, returned))
    }

    @Test
    fun blankReturnedContentPreservesTheCurrentDraftExactly() {
        val current = "New input  \n"
        for (returned in listOf("", " \t\n")) {
            assertEquals(current, AgentSendDeliveryReducer.mergeDraft(current, returned))
        }
    }

    @Test
    fun anEmptyDraftRestoresTheOriginalMessageIncludingItsFormatting() {
        val returned = "  Original supplement\nSecond line  \n"
        for (current in listOf("", " \t\n")) {
            assertEquals(returned, AgentSendDeliveryReducer.mergeDraft(current, returned))
        }
    }

    private fun delivery() = AgentSendDeliveryUi(
        messageId = MessageId,
        conversationId = ConversationId,
        runId = RunId,
        intent = AgentSendIntent.APPEND_TO_NEXT_TURN,
        status = AgentSendDeliveryStatus.UNCONFIRMED,
        content = "Original supplement",
        index = 3,
        detail = "WAITING_FOR_RECEIPT",
    )

    private fun receipt(status: AgentSupplementStatus) = AgentSupplementReceipt(
        messageId = MessageId,
        conversationId = ConversationId,
        runId = RunId,
        status = status,
        index = 11,
        reasonCode = "RUNTIME_RECEIPT",
    )

    private companion object {
        const val MessageId = "supplement-17"
        const val ConversationId = "conversation-17"
        const val RunId = "run-17"
        val TransferReasons = listOf("NO_ACTIVE_RUN", "RUN_FINISHING", "RUN_ENDED", "RUN_CANCELLED")
    }
}
