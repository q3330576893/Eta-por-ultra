package io.github.mangi.eta.agent.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AgentSupplementLedgerTest {
    @Test
    fun duplicateSubmissionKeepsItsIndexAndAppliesOnlyOnce() {
        val ledger = AgentSupplementLedger("run", "conversation")
        val received = ledger.submit("message", "continue")
        assertEquals(AgentSupplementStatus.RECEIVED, received.status)
        assertEquals(received, ledger.submit("message", "continue"))
        val appended = mutableListOf<String>()
        val applied = ledger.applyNext { appended += it.text }!!.receipt
        assertEquals(AgentSupplementStatus.APPLIED, applied.status)
        assertEquals(applied, ledger.submit("message", "continue"))
        assertNull(ledger.applyNext { appended += it.text })
        assertEquals(listOf("continue"), appended)
    }

    @Test
    fun withdrawalPreventsContextAppendAndIsIdempotent() {
        val ledger = AgentSupplementLedger("run", "conversation")
        ledger.submit("message", "continue")
        val withdrawn = ledger.withdraw("message")!!
        assertEquals(AgentSupplementStatus.WITHDRAWN, withdrawn.status)
        assertEquals(withdrawn, ledger.withdraw("message"))
        assertEquals(withdrawn, ledger.submit("message", "continue"))
        assertNull(ledger.applyNext { error("withdrawn supplement was appended") })
    }

    @Test
    fun completionFailsPendingAndNeverChangesAppliedOrWithdrawn() {
        val ledger = AgentSupplementLedger("run", "conversation")
        ledger.submit("applied", "first")
        ledger.applyNext {}
        ledger.submit("withdrawn", "second")
        ledger.withdraw("withdrawn")
        ledger.submit("pending", "third")
        assertEquals(listOf("pending"), ledger.close("RUN_FINISHING").map { it.receipt.messageId })
        assertEquals(AgentSupplementStatus.APPLIED, ledger.query("applied")!!.status)
        assertEquals(AgentSupplementStatus.WITHDRAWN, ledger.query("withdrawn")!!.status)
        assertEquals("RUN_FINISHING", ledger.query("pending")!!.reasonCode)
        assertEquals(AgentSupplementStatus.FAILED, ledger.submit("late", "late").status)
        assertNull(ledger.applyNext { error("closed supplement was appended") })
    }

    @Test
    fun conflictingTextCannotReplaceOriginalBindingOrTerminalStatus() {
        val ledger = AgentSupplementLedger("run", "conversation")
        ledger.submit("message", "original")
        ledger.applyNext {}
        val conflict = ledger.submit("message", "replacement")
        assertEquals(AgentSupplementStatus.APPLIED, conflict.status)
        assertEquals("MESSAGE_ID_CONFLICT", conflict.reasonCode)
        assertEquals("original", ledger.applied().single().text)
        assertEquals("", ledger.query("message")!!.reasonCode)
    }

    @Test
    fun runsHaveIndependentQueuesAndIndexes() {
        val first = AgentSupplementLedger("first", "one")
        val second = AgentSupplementLedger("second", "two")
        first.submit("a", "first")
        first.submit("b", "second")
        val receipt = second.submit("a", "other")
        assertEquals(1, receipt.index)
        assertEquals("second", receipt.runId)
        assertEquals("two", receipt.conversationId)
        first.close("RUN_CANCELLED")
        assertTrue(second.hasPending())
        assertFalse(first.hasPending())
    }

    @Test
    fun withdrawalAndConsumptionChooseExactlyOneTerminalStatus() {
        repeat(30) {
            val ledger = AgentSupplementLedger("run", "conversation")
            ledger.submit("message", "continue")
            val start = CountDownLatch(1)
            val workers = Executors.newFixedThreadPool(2)
            val appends = java.util.concurrent.atomic.AtomicInteger()
            try {
                val consume = workers.submit { start.await(); ledger.applyNext { appends.incrementAndGet() } }
                val withdraw = workers.submit { start.await(); ledger.withdraw("message") }
                start.countDown()
                consume.get(2, TimeUnit.SECONDS)
                withdraw.get(2, TimeUnit.SECONDS)
                val terminal = ledger.query("message")!!.status
                assertTrue(terminal in setOf(AgentSupplementStatus.APPLIED, AgentSupplementStatus.WITHDRAWN))
                assertEquals(if (terminal == AgentSupplementStatus.APPLIED) 1 else 0, appends.get())
            } finally {
                workers.shutdownNow()
            }
        }
    }
}
