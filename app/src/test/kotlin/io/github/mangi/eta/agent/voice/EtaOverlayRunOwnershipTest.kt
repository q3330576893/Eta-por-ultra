package io.github.mangi.eta.agent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EtaOverlayRunOwnershipTest {
    @Test fun closeAndBackHideWithoutCancellingOrChangingRun() {
        val owner = EtaOverlayRunOwnership()
        owner.bind("original")
        owner.show()
        repeat(3) { owner.hide() }
        assertFalse(owner.visible)
        assertEquals("original", owner.runId)
        owner.show()
        assertTrue(owner.visible)
        assertEquals("original", owner.runId)
    }

    @Test fun serviceDestructionDetachesObserverAndReleasesSurfaceOnce() {
        val owner = EtaOverlayRunOwnership()
        owner.bind("background")
        var detaches = 0
        var releases = 0
        repeat(2) { owner.detach({ detaches++ }, { releases++ }) }
        assertEquals(1, detaches)
        assertEquals(1, releases)
        assertEquals("background", owner.runId)
        assertFalse(owner.visible)
    }

    @Test fun explicitStopAndRepeatedStopSendOnlyOneCancellation() {
        val owner = EtaOverlayRunOwnership()
        owner.bind("run")
        var cancellations = 0
        assertTrue(owner.cancelOnce("run") { cancellations++ })
        owner.bind(null)
        assertFalse(owner.cancelOnce("run") { cancellations++ })
        owner.detach({}, {})
        assertEquals(1, cancellations)
    }

    @Test fun staleStopAndCompletionDoNotCancelReplacementRun() {
        val owner = EtaOverlayRunOwnership()
        owner.bind("old")
        owner.bind("new")
        var cancellations = 0
        assertFalse(owner.cancelOnce("old") { cancellations++ })
        assertEquals("new", owner.runId)
        assertTrue(owner.cancelOnce("new") { cancellations++ })
        assertEquals(1, cancellations)
    }

    @Test fun surfaceCleanupRunsEvenIfObserverDetachThrows() {
        val owner = EtaOverlayRunOwnership()
        var releases = 0
        runCatching { owner.detach({ error("detach fixture") }, { releases++ }) }
        owner.detach({}, { releases++ })
        assertEquals(1, releases)
    }
}
