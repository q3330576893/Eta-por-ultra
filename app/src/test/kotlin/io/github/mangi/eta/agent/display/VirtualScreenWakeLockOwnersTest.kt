package io.github.mangi.eta.agent.display

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class VirtualScreenWakeLockOwnersTest {
    private class Fixture {
        var acquisitions = 0
        var releases = 0
        val owners = VirtualScreenWakeLockOwners({ acquisitions++; true }, { releases++ })
    }

    @Test fun lastSessionClosesForEveryTerminalReason() {
        listOf("success", "failure", "cancel", "timeout", "directClose", "processExit").forEach { reason ->
            val f = Fixture()
            f.owners.opened(reason, true)
            f.owners.closed(reason)
            f.owners.closed(reason)
            assertEquals(reason, 1, f.acquisitions)
            assertEquals(reason, 1, f.releases)
            assertTrue(f.owners.activeOwners().isEmpty())
        }
    }

    @Test fun twoSessionsKeepLockUntilLastOwnerCloses() {
        val f = Fixture()
        f.owners.opened("a", true)
        f.owners.opened("b", true)
        f.owners.closed("a")
        assertEquals(0, f.releases)
        f.owners.closed("b")
        assertEquals(1, f.acquisitions)
        assertEquals(1, f.releases)
    }

    @Test fun retainedRunAndHiddenViewerPreserveSessionOwnership() {
        val f = Fixture()
        val lease = VirtualScreenRunLease("run1")
        f.owners.opened("retained", true)
        assertTrue(lease.release("run1", retain = true))
        // Viewer closing only releases its watch profile; there is no session-close event.
        assertEquals(setOf("retained"), f.owners.activeOwners())
        assertEquals(0, f.releases)
        assertTrue(lease.acquire("run2"))
        assertFalse(lease.release("run1", retain = false))
        assertEquals(0, f.releases)
        assertTrue(lease.release("run2", retain = false))
        f.owners.closed("retained")
        assertEquals(1, f.releases)
    }

    @Test fun settingsDisableReleasesImmediatelyAndEnableNeedsAnOwner() {
        val f = Fixture()
        f.owners.sync(true)
        assertEquals(0, f.acquisitions)
        f.owners.opened("a", true)
        f.owners.sync(false)
        f.owners.sync(false)
        assertEquals(1, f.releases)
        f.owners.sync(true)
        assertEquals(2, f.acquisitions)
        f.owners.closed("a")
        f.owners.sync(true)
        assertEquals(2, f.acquisitions)
        assertEquals(2, f.releases)
    }

    @Test fun staleSameOwnerSessionCannotReleaseReplacementSession() {
        val f = Fixture()
        f.owners.opened("owner-old-session", true)
        f.owners.opened("owner-new-session", true)
        f.owners.closed("owner-old-session")
        assertEquals(0, f.releases)
        assertEquals(setOf("owner-new-session"), f.owners.activeOwners())
        f.owners.closed("owner-new-session")
        assertEquals(1, f.releases)
    }

    @Test fun revokeClearsAllOwnersExactlyOnce() {
        val f = Fixture()
        f.owners.opened("a", true)
        f.owners.opened("b", true)
        f.owners.clear()
        f.owners.closed("a")
        f.owners.closed("b")
        f.owners.clear()
        assertEquals(1, f.releases)
    }

    @Test fun acquisitionFailureCanBeRetriedWithoutLosingOwner() {
        var attempts = 0
        var releases = 0
        val owners = VirtualScreenWakeLockOwners({ ++attempts > 1 }, { releases++ })
        owners.opened("a", true)
        owners.sync(true)
        owners.closed("a")
        assertEquals(2, attempts)
        assertEquals(1, releases)
    }

    @Test fun concurrentCloseAndReplacementLeaveOnlyTheNewOwner() {
        val f = Fixture()
        f.owners.opened("old", true)
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val first = pool.submit { start.await(); f.owners.closed("old") }
            val second = pool.submit { start.await(); f.owners.opened("new", true) }
            start.countDown()
            first.get(5, TimeUnit.SECONDS)
            second.get(5, TimeUnit.SECONDS)
            assertEquals(setOf("new"), f.owners.activeOwners())
            assertEquals(1, f.acquisitions - f.releases)
            f.owners.closed("new")
            assertEquals(f.acquisitions, f.releases)
        } finally { pool.shutdownNow() }
    }
}
