package io.github.mangi.eta.agent.display

import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 空闲灵屏定时回收与会话快照恢复入口用例（ETA2-022，P2-B / P2-C）。
 *
 * - 到点的空闲屏会被 [VirtualScreenSession.reclaimIdleSessions] 回收；没到点不动。
 * - 表里没有屏时回收扫描不挂起（`reclaimScheduled()` 为 false），不空转耗电。
 * - 回收前留一份快照，[VirtualScreenSession.retainedSnapshot] 能读出来，供同一归属方再开屏时恢复。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36])
class VirtualScreenReclaimSessionTest {

    private val minuteMs = 60_000L

    @Before
    fun resetState() {
        VirtualScreenSession.resetReclaimSweepForTest()
    }

    private fun fixture(owner: String = "reclaim-${UUID.randomUUID()}"): Fixture {
        val process = FakeProcess()
        val session = VirtualScreenSession.Session(
            context = RuntimeEnvironment.getApplication(),
            owner = owner,
            process = process,
            input = process.outputStream.bufferedWriter(Charsets.UTF_8),
            output = process.inputStream.bufferedReader(Charsets.UTF_8),
            width = 720,
            height = 1280,
            allowOff = false,
            runId = null,
            resourceReleases = VirtualScreenSession.ResourceReleases(
                wakeLock = {},
                notification = {},
                executionLease = {},
            ),
            admissionEpoch = VirtualScreenSession.captureAdmission(),
        )
        return Fixture(owner, process, session)
    }

    @Test
    fun idleSessionPastTimeoutIsReclaimedAndSnapshotRetained() {
        val fixture = fixture()
        VirtualScreenSession.attachSession(fixture.session)
        val now = 60 * minuteMs
        fixture.session.lastActiveAtMs = now - 6 * minuteMs // 已过 5 分钟空闲阈值
        assertFalse(fixture.session.runLease.isActive())

        val reclaimed = VirtualScreenSession.reclaimIdleSessions(now, 5)
        assertEquals(listOf(fixture.owner), reclaimed)
        assertTrue(fixture.session.closed.get())
        assertFalse(VirtualScreenSession.isActive(fixture.owner))

        // 快照保留下来，恢复入口能读到。
        val snapshot = VirtualScreenSession.retainedSnapshot(fixture.owner)
        assertNotNull(snapshot)
        assertEquals(fixture.owner, snapshot?.owner)
    }

    @Test
    fun idleSessionWithinTimeoutIsKept() {
        val fixture = fixture()
        VirtualScreenSession.attachSession(fixture.session)
        val now = 60 * minuteMs
        fixture.session.lastActiveAtMs = now - 1 * minuteMs // 还在 5 分钟内

        val reclaimed = VirtualScreenSession.reclaimIdleSessions(now, 5)
        assertTrue(reclaimed.isEmpty())
        assertFalse(fixture.session.closed.get())
        assertTrue(VirtualScreenSession.isActive(fixture.owner))
        assertNull(VirtualScreenSession.retainedSnapshot(fixture.owner))
    }

    @Test
    fun sessionWithActiveLeaseIsNeverReclaimedEvenPastTimeout() {
        val fixture = fixture()
        VirtualScreenSession.attachSession(fixture.session)
        fixture.session.runLease.acquire("run-1")
        val now = 60 * minuteMs
        fixture.session.lastActiveAtMs = now - 30 * minuteMs

        val reclaimed = VirtualScreenSession.reclaimIdleSessions(now, 5)
        assertTrue(reclaimed.isEmpty())
        assertFalse(fixture.session.closed.get())
    }

    @Test
    fun noAttachedSessionDoesNotScheduleReclaim() {
        // 表里没有屏：回收扫描不挂起。
        assertFalse(VirtualScreenSession.reclaimScheduled())
    }

    private class Fixture(
        val owner: String,
        val process: FakeProcess,
        val session: VirtualScreenSession.Session,
    )

    private class FakeProcess : Process() {
        val output = ByteArrayOutputStream()
        private val alive = AtomicBoolean(true)

        override fun getInputStream(): InputStream = ByteArrayInputStream(byteArrayOf())
        override fun getOutputStream(): OutputStream = output
        override fun getErrorStream(): InputStream = ByteArrayInputStream(byteArrayOf())
        override fun isAlive(): Boolean = alive.get()
        override fun waitFor(): Int = 0
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = true
        override fun exitValue(): Int = 0
        override fun destroy() { alive.set(false) }
        override fun destroyForcibly(): Process { alive.set(false); return this }
    }
}
