package io.github.mangi.eta.ui.app

import io.github.mangi.eta.agent.runtime.AgentSupplementReceipt
import io.github.mangi.eta.agent.runtime.AgentSupplementStatus
import io.github.mangi.eta.ui.model.AgentSendDeliveryStatus
import io.github.mangi.eta.ui.model.AgentSendDeliveryUi

/** Receipt ordering is independent of transport response/event ordering. */
internal object AgentSendDeliveryReducer {
    fun apply(current: AgentSendDeliveryUi, receipt: AgentSupplementReceipt): AgentSendDeliveryUi {
        if (current.messageId != receipt.messageId || current.conversationId != receipt.conversationId ||
            (current.runId.isNotBlank() && current.runId != receipt.runId)) return current
        if (current.status in terminal) return current
        // A timed-out query cannot invalidate an acknowledged runtime receipt.
        if (current.status == AgentSendDeliveryStatus.RECEIVED && receipt.status == AgentSupplementStatus.UNCONFIRMED) return current
        val next = when (receipt.status) {
            AgentSupplementStatus.RECEIVED -> AgentSendDeliveryStatus.RECEIVED
            AgentSupplementStatus.APPLIED -> AgentSendDeliveryStatus.APPLIED
            AgentSupplementStatus.WITHDRAWN -> AgentSendDeliveryStatus.WITHDRAWN
            AgentSupplementStatus.FAILED -> AgentSendDeliveryStatus.FAILED
            AgentSupplementStatus.UNCONFIRMED -> AgentSendDeliveryStatus.UNCONFIRMED
        }
        return current.copy(status = next, runId = receipt.runId, index = receipt.index, detail = receipt.reasonCode)
    }

    fun mayTransferToNewRun(receipt: AgentSupplementReceipt, stoppedByUser: Boolean): Boolean =
        !stoppedByUser && receipt.status == AgentSupplementStatus.FAILED && receipt.reasonCode in setOf(
            "NO_ACTIVE_RUN", "RUN_FINISHING", "RUN_ENDED", "RUN_CANCELLED",
        )

    fun mergeDraft(current: String, returned: String): String = when {
        returned.isBlank() -> current
        current.isBlank() -> returned
        else -> current.trimEnd() + "\n" + returned
    }

    private val terminal = setOf(AgentSendDeliveryStatus.APPLIED, AgentSendDeliveryStatus.PROMOTED_TO_NEW_RUN,
        AgentSendDeliveryStatus.WITHDRAWN, AgentSendDeliveryStatus.FAILED)
}
