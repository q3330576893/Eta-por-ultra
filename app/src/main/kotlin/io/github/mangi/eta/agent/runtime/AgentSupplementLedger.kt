package io.github.mangi.eta.agent.runtime

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * One run's supplement queue and immutable terminal receipts. The session supplies its own lock
 * so submitting, appending context, withdrawal and completion share the same ordering boundary.
 */
internal class AgentSupplementLedger(
    val runId: String,
    val conversationId: String,
    private val lock: ReentrantLock = ReentrantLock(),
) {
    data class Entry(
        val text: String,
        val receipt: AgentSupplementReceipt,
        val createdAt: Long = System.currentTimeMillis(),
    )

    private val entries = linkedMapOf<String, Entry>()
    private var nextIndex = 1
    private var closedReason = ""

    fun submit(messageId: String, text: String, rejectionReason: String = ""): AgentSupplementReceipt = lock.withLock {
        entries[messageId]?.let { existing ->
            return if (existing.text == text) existing.receipt
            else existing.receipt.copy(reasonCode = "MESSAGE_ID_CONFLICT")
        }
        val reason = when {
            messageId.isBlank() -> "INVALID_MESSAGE_ID"
            text.isBlank() -> "EMPTY_TEXT"
            rejectionReason.isNotEmpty() -> rejectionReason
            else -> closedReason
        }
        val receipt = AgentSupplementReceipt(
            messageId = messageId,
            conversationId = conversationId,
            runId = runId,
            status = if (reason.isEmpty()) AgentSupplementStatus.RECEIVED else AgentSupplementStatus.FAILED,
            index = if (reason.isEmpty()) nextIndex++ else 0,
            reasonCode = reason,
        )
        entries[messageId] = Entry(text, receipt)
        receipt
    }

    fun query(messageId: String): AgentSupplementReceipt? = lock.withLock {
        entries[messageId]?.receipt
    }

    fun withdraw(messageId: String): AgentSupplementReceipt? = lock.withLock {
        val entry = entries[messageId] ?: return null
        if (entry.receipt.status != AgentSupplementStatus.RECEIVED) return entry.receipt
        entry.receipt.copy(status = AgentSupplementStatus.WITHDRAWN).also {
            entries[messageId] = entry.copy(receipt = it)
        }
    }

    /** The append callback must perform only the actual, synchronous context append. */
    fun applyNext(append: (Entry) -> Unit): Entry? = lock.withLock {
        if (closedReason.isNotEmpty()) return null
        val entry = entries.values.firstOrNull { it.receipt.status == AgentSupplementStatus.RECEIVED }
            ?: return null
        append(entry)
        val applied = entry.copy(receipt = entry.receipt.copy(status = AgentSupplementStatus.APPLIED))
        entries[entry.receipt.messageId] = applied
        applied
    }

    val sealReason: String
        get() = lock.withLock { closedReason }

    fun hasPending(): Boolean = lock.withLock {
        entries.values.any { it.receipt.status == AgentSupplementStatus.RECEIVED }
    }

    fun close(reasonCode: String): List<Entry> = lock.withLock {
        require(reasonCode.isNotBlank())
        if (closedReason.isEmpty()) closedReason = reasonCode
        entries.values.filter { it.receipt.status == AgentSupplementStatus.RECEIVED }.map { entry ->
            entry.copy(receipt = entry.receipt.copy(
                status = AgentSupplementStatus.FAILED,
                reasonCode = closedReason,
            )).also { entries[entry.receipt.messageId] = it }
        }
    }

    fun applied(): List<Entry> = lock.withLock {
        entries.values.filter { it.receipt.status == AgentSupplementStatus.APPLIED }
    }

    /** Reserve legacy handoff indexes without rebinding previous runs' message IDs. */
    fun reserveAfter(index: Int) = lock.withLock {
        nextIndex = maxOf(nextIndex, index + 1)
    }
}
