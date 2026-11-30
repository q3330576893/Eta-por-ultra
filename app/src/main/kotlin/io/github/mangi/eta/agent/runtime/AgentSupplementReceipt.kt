package io.github.mangi.eta.agent.runtime

enum class AgentSupplementStatus {
    RECEIVED,
    APPLIED,
    WITHDRAWN,
    FAILED,
    UNCONFIRMED,
}

/** APPLIED means appended to the next model context, not completion of its tools. */
data class AgentSupplementReceipt(
    val messageId: String,
    val conversationId: String,
    val runId: String,
    val status: AgentSupplementStatus,
    val index: Int = 0,
    val reasonCode: String = "",
)
