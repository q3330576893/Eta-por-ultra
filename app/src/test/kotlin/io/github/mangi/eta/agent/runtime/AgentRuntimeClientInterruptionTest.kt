package io.github.mangi.eta.agent.runtime

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AgentRuntimeClientInterruptionTest {
    @Before
    fun clearInitialInterrupt() {
        Thread.interrupted()
    }

    @After
    fun clearInterrupt() {
        Thread.interrupted()
    }

    @Test
    fun transientObserverInterruptionDetachesWithoutSendingCancel() {
        var cancelCount = 0
        val result = interruptedRuntimeWait("origin-run", cancelOnInterrupt = false) { cancelCount++ }

        assertEquals(0, cancelCount)
        assertEquals("origin-run", result.runId)
        assertEquals("origin-run", result.contextSnapshotRef)
        assertFalse(result.ok)
        assertTrue(Thread.currentThread().isInterrupted)
    }

    @Test
    fun legacyWaitInterruptionStillSendsExactlyOneCancelForItsRun() {
        val cancelled = mutableListOf<String>()
        val result = interruptedRuntimeWait("legacy-run", cancelOnInterrupt = true) { cancelled += "legacy-run" }

        assertEquals(listOf("legacy-run"), cancelled)
        assertEquals("legacy-run", result.runId)
        assertEquals("legacy-run", result.contextSnapshotRef)
        assertTrue(Thread.currentThread().isInterrupted)
    }

    @Test
    fun failedCancelDeliveryKeepsInterruptedResultAndRunReference() {
        var attempts = 0
        val result = interruptedRuntimeWait("disconnected-run", cancelOnInterrupt = true) {
            attempts++
            throw IllegalStateException("disconnected fixture")
        }

        assertEquals(1, attempts)
        assertEquals("disconnected-run", result.contextSnapshotRef)
        assertFalse(result.ok)
        assertTrue(Thread.currentThread().isInterrupted)
    }
}
