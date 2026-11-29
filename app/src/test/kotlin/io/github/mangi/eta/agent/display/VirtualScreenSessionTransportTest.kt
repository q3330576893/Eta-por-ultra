package io.github.mangi.eta.agent.display

import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Drives the Session used by execute(), including its real global request lock and cancel registry. */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36])
class VirtualScreenSessionTransportTest {
    private val fixtures = CopyOnWriteArrayList<Fixture>()
    private val pool = Executors.newFixedThreadPool(4) { task ->
        Thread(task, "eta-display-transport-fixture").apply { isDaemon = true }
    }

    @After
    fun tearDown() {
        // Emergency fixture release also prevents a failed assertion from leaving a blocked reader.
        fixtures.forEach { it.destroyGate?.countDown(); it.blocked?.release?.countDown() }
        fixtures.forEach { it.session.close() }
        fixtures.forEach { it.awaitClosed() }
        pool.shutdownNow()
        assertTrue(pool.awaitTermination(3, TimeUnit.SECONDS))
    }

    @Test
    fun blockedResponseDeadlineAbortsTransportWithoutWaitingForRequestLock() {
        val fixture = fixture(blocked = BlockingResponse())
        val response = pool.submit<Throwable?> {
            runCatching { fixture.session.exchange(request()) }.exceptionOrNull()
        }
        fixture.awaitRead()

        // The callback must return while exchange still owns the state lock.
        pool.submit { fixture.deadlines.fire() }.get(3, TimeUnit.SECONDS)
        assertNotNull(response.get(3, TimeUnit.SECONDS))
        fixture.awaitClosed()
        assertEquals(1, fixture.process.destroyCalls.get())
        assertEquals(1, fixture.releases.get())
        assertEquals(1, fixture.deadlines.cancelCalls.get())
        assertFalse(VirtualScreenSession.isActive(fixture.session.owner))
        assertNull(fixture.session.viewer.value.display)
    }

    @Test
    fun closeOwnerCancelsBlockedResponseThroughActualCancellationRegistry() {
        val fixture = fixture(blocked = BlockingResponse())
        val response = pool.submit<Throwable?> {
            runCatching { fixture.session.exchange(request()) }.exceptionOrNull()
        }
        fixture.awaitRead()

        pool.submit { VirtualScreenSession.closeOwner(fixture.session.owner) }.get(3, TimeUnit.SECONDS)
        assertNotNull(response.get(3, TimeUnit.SECONDS))
        fixture.awaitClosed()
        assertEquals(0, fixture.deadlines.fired.get())
        assertEquals(1, fixture.process.destroyCalls.get())
        assertEquals(1, fixture.releases.get())
        assertFalse(VirtualScreenSession.activeOwners().contains(fixture.session.owner))
    }

    @Test
    fun revokePermissionAbortsAllTransportsBeforeStateCleanup() {
        val blocked = fixture(blocked = BlockingResponse())
        val idle = fixture()
        val response = pool.submit<Throwable?> {
            runCatching { blocked.session.exchange(request()) }.exceptionOrNull()
        }
        blocked.awaitRead()

        pool.submit { VirtualScreenSession.revokePermission() }.get(3, TimeUnit.SECONDS)
        assertNotNull(response.get(3, TimeUnit.SECONDS))
        blocked.awaitClosed()
        idle.awaitClosed()
        assertEquals(1, blocked.process.destroyCalls.get())
        assertEquals(1, idle.process.destroyCalls.get())
        assertTrue(VirtualScreenSession.activeOwners().isEmpty())
        assertNull(VirtualScreenSession.state.value.display)
    }

    @Test
    fun lateOldDeadlineCannotRemoveOrRefocusSameOwnerReplacement() {
        val owner = "replacement-${UUID.randomUUID()}"
        val old = fixture(owner = owner)
        assertTrue(old.session.exchange(request()).getBoolean("ok"))
        val bystander = fixture()
        val replacement = fixture(owner = owner)
        assertEquals(owner, VirtualScreenSession.currentOwner())

        // Model a deadline already dequeued when cancel(false) raced with a successful response.
        old.deadlines.fire(evenIfCancelled = true)
        old.awaitClosed()
        old.session.close()
        assertEquals(owner, VirtualScreenSession.currentOwner())
        assertEquals(replacement.session.id, VirtualScreenSession.state.value.display?.sessionId)
        assertTrue(VirtualScreenSession.isActive(owner))
        assertTrue(VirtualScreenSession.isActive(bystander.session.owner))
        assertEquals(0, replacement.process.destroyCalls.get())

        // Removing the old target must not remove the replacement from the lock-free index.
        VirtualScreenSession.closeOwner(owner)
        replacement.awaitClosed()
        assertEquals(1, replacement.process.destroyCalls.get())
        assertTrue(VirtualScreenSession.isActive(bystander.session.owner))
    }

    @Test
    fun concurrentAndRepeatedCloseDestroyAndReleaseOnlyOnce() {
        val fixture = fixture()
        val start = CountDownLatch(1)
        val first = pool.submit { start.await(); fixture.session.close() }
        val second = pool.submit { start.await(); fixture.session.close() }
        start.countDown()
        first.get(3, TimeUnit.SECONDS)
        second.get(3, TimeUnit.SECONDS)
        fixture.session.abortTransport()
        fixture.session.close()
        VirtualScreenSession.closeOwner(fixture.session.owner)
        fixture.awaitClosed()
        assertEquals(1, fixture.process.destroyCalls.get())
        assertEquals(1, fixture.releases.get())
        assertFalse(VirtualScreenSession.isActive(fixture.session.owner))
    }

    @Test
    fun normalExchangesPreserveJsonLinesFlushAndResponseParsing() {
        val fixture = fixture(response = "helper diagnostic\n" + reply("first") + reply("second"))
        val first = JSONObject().put("action", "text").put("text", "中文\nfixture")
        val second = JSONObject().put("action", "key").put("button", "ENTER")
        var sent = 0
        assertEquals("first", fixture.session.exchange(first) { sent++ }.getString("value"))
        assertEquals("second", fixture.session.exchange(second) { sent++ }.getString("value"))
        assertEquals(2, sent)
        assertEquals(2, fixture.process.writes.flushes.get())
        assertEquals(
            first.toString() + System.lineSeparator() + second.toString() + System.lineSeparator(),
            fixture.process.writes.toString(Charsets.UTF_8.name()),
        )
        assertEquals(2, fixture.deadlines.cancelCalls.get())
        assertEquals(0, fixture.process.destroyCalls.get())
        assertEquals(0, fixture.releases.get())
        assertTrue(VirtualScreenSession.isActive(fixture.session.owner))
    }

    @Test
    fun invalidResponseKeepsTwentyLineLimitAndNextRequestSemantics() {
        val fixture = fixture(response = "diagnostic\n".repeat(20) + reply("next"))
        val failure = runCatching { fixture.session.exchange(request()) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals("DISPLAY_OUTPUT_INVALID", failure?.message)
        assertEquals("next", fixture.session.exchange(request()).getString("value"))
        assertEquals(2, fixture.deadlines.cancelCalls.get())
        assertEquals(0, fixture.process.destroyCalls.get())
    }

    @Test
    fun closedSessionRejectsRequestBeforeSchedulingOrWriting() {
        val fixture = fixture()
        fixture.session.close()
        val failure = runCatching { fixture.session.exchange(request()) }.exceptionOrNull()
        assertEquals("DISPLAY_GONE", failure?.message)
        assertEquals(0, fixture.deadlines.tasks.size)
        assertEquals(0, fixture.process.writes.size())
        fixture.awaitClosed()
        assertEquals(1, fixture.process.destroyCalls.get())
    }

    @Test
    fun cancellationAfterFlushDoesNotAcceptLateSuccessfulReply() {
        val fixture = fixture()
        val failure = runCatching {
            fixture.session.exchange(request()) { fixture.session.close() }
        }.exceptionOrNull()
        assertNotNull(failure)
        fixture.awaitClosed()
        assertEquals(1, fixture.process.destroyCalls.get())
        assertEquals(1, fixture.releases.get())
        assertEquals(1, fixture.deadlines.cancelCalls.get())
    }

    @Test
    fun blockedDestroyDoesNotBlockDeadlineThreadOrAnotherSessionTermination() {
        val destroyGate = CountDownLatch(1)
        val first = fixture(destroyGate = destroyGate)
        assertTrue(first.session.exchange(request()).getBoolean("ok"))
        val second = fixture(blocked = BlockingResponse())
        val response = pool.submit<Throwable?> {
            runCatching { second.session.exchange(request()) }.exceptionOrNull()
        }
        second.awaitRead()
        val timer = Executors.newSingleThreadExecutor { task ->
            Thread(task, "eta-display-single-deadline-fixture").apply { isDaemon = true }
        }
        try {
            // A's already-dequeued callback runs on the same timer thread as B's real callback.
            timer.submit { first.deadlines.fire(evenIfCancelled = true) }.get(3, TimeUnit.SECONDS)
            assertTrue(first.process.destroyEntered.await(3, TimeUnit.SECONDS))
            assertTrue(first.process.isAlive)
            assertEquals(1L, destroyGate.count)

            timer.submit { second.deadlines.fire() }.get(3, TimeUnit.SECONDS)
            assertNotNull(response.get(3, TimeUnit.SECONDS))
            second.awaitClosed()
            assertEquals(1, second.process.destroyCalls.get())
            assertEquals(1, second.releases.get())
            assertTrue("B must terminate while A.destroy is still blocked", first.process.isAlive)
            assertEquals(1L, destroyGate.count)

            first.session.abortTransport()
            first.session.close()
            first.deadlines.fire(evenIfCancelled = true)
            assertEquals(1, first.process.destroyCalls.get())
            destroyGate.countDown()
            first.awaitClosed()
            assertEquals(1, first.releases.get())
            assertEquals(0, first.process.forceCalls.get())
        } finally {
            destroyGate.countDown()
            timer.shutdownNow()
            assertTrue(timer.awaitTermination(3, TimeUnit.SECONDS))
        }
    }

    @Test
    fun destroyFailureUsesForcibleTerminationAndDoesNotRepeatCleanup() {
        val fixture = fixture(blocked = BlockingResponse(), destroyFails = true)
        val response = pool.submit<Throwable?> {
            runCatching { fixture.session.exchange(request()) }.exceptionOrNull()
        }
        fixture.awaitRead()
        pool.submit { fixture.deadlines.fire() }.get(3, TimeUnit.SECONDS)
        assertNotNull(response.get(3, TimeUnit.SECONDS))
        fixture.awaitClosed()
        fixture.session.close()
        fixture.session.abortTransport()
        fixture.deadlines.fire(evenIfCancelled = true)
        assertEquals(1, fixture.process.destroyCalls.get())
        assertEquals(1, fixture.process.forceCalls.get())
        assertEquals(1, fixture.wakeReleases.get())
        assertEquals(1, fixture.notificationReleases.get())
        assertEquals(1, fixture.releases.get())
    }

    @Test
    fun revocationRejectsLateCreateBeforeAttachAndKeepsClosedGateTokenInvalid() {
        val sentinel = fixture()
        val starting = CountDownLatch(1)
        val continueCreate = CountDownLatch(1)
        val late = AtomicReference<Fixture>()
        val creation = pool.submit<Throwable?> {
            runCatching {
                // This is execute's actual admission/lock scope, paused where Process.start may block.
                VirtualScreenSession.withSessionAdmission { epoch ->
                    starting.countDown()
                    check(continueCreate.await(10, TimeUnit.SECONDS)) { "fixture create was not released" }
                    val current = fixture(attach = false, admissionEpoch = epoch)
                    late.set(current)
                    VirtualScreenSession.attachSession(current.session)
                    current.session.exchange(request())
                }
            }.exceptionOrNull()
        }
        var revocation: Future<*>? = null
        try {
            assertTrue(starting.await(3, TimeUnit.SECONDS))
            revocation = pool.submit { VirtualScreenSession.revokePermission() }
            // The sentinel's actual abort starts only after the lock-free revocation epoch advanced.
            assertTrue(sentinel.process.destroyEntered.await(3, TimeUnit.SECONDS))
            val duringRevocation = VirtualScreenSession.captureAdmission()
            assertNull(duringRevocation)
            continueCreate.countDown()
            assertEquals("DISPLAY_CANCELLED", creation.get(3, TimeUnit.SECONDS)?.message)
            requireNotNull(revocation).get(3, TimeUnit.SECONDS)
            val rejected = requireNotNull(late.get())
            rejected.awaitClosed()
            assertEquals(0, rejected.process.writes.size())
            assertTrue(rejected.deadlines.tasks.isEmpty())
            assertFalse(VirtualScreenSession.isActive(rejected.session.owner))

            // Reopening the gate must not redeem a token captured while it was closed.
            val denied = fixture(attach = false, admissionEpoch = duringRevocation)
            assertEquals(
                "DISPLAY_CANCELLED",
                runCatching { VirtualScreenSession.attachSession(denied.session) }.exceptionOrNull()?.message,
            )
            denied.awaitClosed()
            assertEquals(0, denied.process.writes.size())
            val fresh = fixture()
            assertTrue(fresh.session.exchange(request()).getBoolean("ok"))
        } finally {
            continueCreate.countDown()
            runCatching { creation.get(3, TimeUnit.SECONDS) }
            runCatching { revocation?.get(3, TimeUnit.SECONDS) }
        }
    }

    @Test
    fun revocationAfterAttachRejectsExchangeBeforeSchedulingOrWriting() {
        val fixture = fixture(attach = false)
        val attached = CountDownLatch(1)
        val continueSend = CountDownLatch(1)
        val response = pool.submit<Throwable?> {
            runCatching {
                VirtualScreenSession.withSessionAdmission {
                    VirtualScreenSession.attachSession(fixture.session)
                    attached.countDown()
                    check(continueSend.await(10, TimeUnit.SECONDS)) { "fixture send was not released" }
                    fixture.session.exchange(request())
                }
            }.exceptionOrNull()
        }
        var revocation: Future<*>? = null
        try {
            assertTrue(attached.await(3, TimeUnit.SECONDS))
            revocation = pool.submit { VirtualScreenSession.revokePermission() }
            assertTrue(fixture.process.destroyEntered.await(3, TimeUnit.SECONDS))
            assertNull(VirtualScreenSession.captureAdmission())
            continueSend.countDown()
            assertEquals("DISPLAY_GONE", response.get(3, TimeUnit.SECONDS)?.message)
            requireNotNull(revocation).get(3, TimeUnit.SECONDS)
            fixture.awaitClosed()
            assertEquals(0, fixture.process.writes.size())
            assertTrue(fixture.deadlines.tasks.isEmpty())
            assertFalse(VirtualScreenSession.isActive(fixture.session.owner))
        } finally {
            continueSend.countDown()
            runCatching { response.get(3, TimeUnit.SECONDS) }
            runCatching { revocation?.get(3, TimeUnit.SECONDS) }
        }
    }

    @Test
    fun staleAdmissionRejectsExchangeEvenBeforeTransportIsMarkedClosed() {
        val fixture = fixture(attach = false)
        VirtualScreenSession.revokePermission()
        assertFalse(fixture.session.closed.get())
        val failure = runCatching { fixture.session.exchange(request()) }.exceptionOrNull()
        assertEquals("DISPLAY_CANCELLED", failure?.message)
        assertEquals(0, fixture.process.writes.size())
        assertTrue(fixture.deadlines.tasks.isEmpty())
        fixture.session.close()
        fixture.awaitClosed()
        assertEquals(1, fixture.process.destroyCalls.get())
    }

    @Test
    fun notificationReleaseFailureStillReleasesLeaseOnlyOnce() {
        val fixture = fixture(notificationReleaseFails = true)
        fixture.session.close()
        fixture.awaitClosed()
        VirtualScreenSession.closeOwner(fixture.session.owner)
        fixture.session.close()
        assertEquals(listOf("wake", "notification", "lease"), fixture.releaseOrder.toList())
        assertEquals(1, fixture.wakeReleases.get())
        assertEquals(1, fixture.notificationReleases.get())
        assertEquals(1, fixture.releases.get())
    }

    @Test
    fun wakeReleaseFailureStillAttemptsNotificationAndLease() {
        val fixture = fixture(wakeReleaseFails = true)
        fixture.session.close()
        fixture.awaitClosed()
        fixture.session.close()
        fixture.session.abortTransport()
        assertEquals(listOf("wake", "notification", "lease"), fixture.releaseOrder.toList())
        assertEquals(1, fixture.wakeReleases.get())
        assertEquals(1, fixture.notificationReleases.get())
        assertEquals(1, fixture.releases.get())
    }

    private fun request() = JSONObject().put("action", "probe")

    private fun reply(value: String) =
        "ETA_DISPLAY_RESULT:" + JSONObject().put("ok", true).put("value", value) + "\n"

    private fun fixture(
        owner: String = "transport-${UUID.randomUUID()}",
        blocked: BlockingResponse? = null,
        response: String = reply("fixture"),
        attach: Boolean = true,
        admissionEpoch: Long? = VirtualScreenSession.captureAdmission(),
        destroyGate: CountDownLatch? = null,
        destroyFails: Boolean = false,
        wakeReleaseFails: Boolean = false,
        notificationReleaseFails: Boolean = false,
    ): Fixture = Fixture(
        owner, blocked, response, admissionEpoch, destroyGate, destroyFails,
        wakeReleaseFails, notificationReleaseFails,
    ).also {
        fixtures += it
        if (attach) VirtualScreenSession.attachSession(it.session)
    }

    private class Fixture(
        owner: String,
        val blocked: BlockingResponse?,
        response: String,
        admissionEpoch: Long?,
        val destroyGate: CountDownLatch?,
        destroyFails: Boolean,
        wakeReleaseFails: Boolean,
        notificationReleaseFails: Boolean,
    ) {
        val deadlines = ManualDeadlines()
        val wakeReleases = AtomicInteger()
        val notificationReleases = AtomicInteger()
        val releases = AtomicInteger()
        val releaseOrder = CopyOnWriteArrayList<String>()
        private val released = CountDownLatch(1)
        val process = FixtureProcess(
            blocked ?: ByteArrayInputStream(response.toByteArray(Charsets.UTF_8)), destroyGate, destroyFails,
        ) { blocked?.release?.countDown() }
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
            deadlineScheduler = deadlines::schedule,
            resourceReleases = VirtualScreenSession.ResourceReleases(
                wakeLock = {
                    wakeReleases.incrementAndGet()
                    releaseOrder += "wake"
                    check(!wakeReleaseFails) { "fixture wake release failure" }
                },
                notification = {
                    notificationReleases.incrementAndGet()
                    releaseOrder += "notification"
                    check(!notificationReleaseFails) { "fixture notification release failure" }
                },
                executionLease = {
                    releases.incrementAndGet()
                    releaseOrder += "lease"
                    released.countDown()
                },
            ),
            admissionEpoch = admissionEpoch,
        ).apply {
            viewer.value = viewer.value.copy(display = VirtualDisplayInfo(id, owner, 4, 720, 1280))
        }

        fun awaitRead() {
            assertTrue("fixture must reach the real BufferedReader read", blocked!!.entered.await(3, TimeUnit.SECONDS))
        }

        fun awaitClosed() {
            assertTrue("Session cleanup must converge", released.await(3, TimeUnit.SECONDS))
            process.awaitTerminated()
        }
    }

    private class ManualDeadlines {
        class Task(val action: () -> Unit) { val cancelled = AtomicBoolean() }
        val tasks = CopyOnWriteArrayList<Task>()
        val cancelCalls = AtomicInteger()
        val fired = AtomicInteger()

        fun schedule(action: () -> Unit): AutoCloseable {
            val task = Task(action)
            tasks += task
            return AutoCloseable {
                if (task.cancelled.compareAndSet(false, true)) cancelCalls.incrementAndGet()
            }
        }

        fun fire(evenIfCancelled: Boolean = false) {
            val task = tasks.last()
            check(evenIfCancelled || !task.cancelled.get())
            fired.incrementAndGet()
            task.action()
        }
    }

    /** EOF is released by Process.destroy(), not by closing BufferedReader from another thread. */
    private class BlockingResponse : InputStream() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun read(): Int {
            entered.countDown()
            check(release.await(10, TimeUnit.SECONDS)) { "fixture response was not released" }
            return -1
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = if (length == 0) 0 else read()
    }

    private class CapturedWrites : ByteArrayOutputStream() {
        val flushes = AtomicInteger()
        override fun flush() { flushes.incrementAndGet(); super.flush() }
    }

    private class FixtureProcess(
        private val response: InputStream,
        private val destroyGate: CountDownLatch?,
        private val destroyFails: Boolean,
        private val onDestroy: () -> Unit,
    ) : Process() {
        val writes = CapturedWrites()
        val destroyCalls = AtomicInteger()
        val forceCalls = AtomicInteger()
        val destroyEntered = CountDownLatch(1)
        private val alive = AtomicBoolean(true)
        private val exited = CountDownLatch(1)

        override fun getInputStream(): InputStream = response
        override fun getOutputStream(): OutputStream = writes
        override fun getErrorStream(): InputStream = ByteArrayInputStream(byteArrayOf())
        override fun isAlive(): Boolean = alive.get()
        override fun waitFor(): Int { exited.await(); return 0 }
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = exited.await(timeout, unit)
        override fun exitValue(): Int {
            if (alive.get()) throw IllegalThreadStateException("fixture still running")
            return 0
        }
        override fun destroy() {
            destroyCalls.incrementAndGet()
            destroyEntered.countDown()
            if (destroyGate != null) {
                check(destroyGate.await(10, TimeUnit.SECONDS)) { "fixture destroy was not released" }
            }
            check(!destroyFails) { "fixture destroy failure" }
            finishTermination()
        }
        override fun destroyForcibly(): Process {
            forceCalls.incrementAndGet()
            finishTermination()
            return this
        }
        private fun finishTermination() {
            alive.set(false)
            onDestroy()
            exited.countDown()
        }
        fun awaitTerminated() {
            assertTrue("fixture Process termination must converge", exited.await(3, TimeUnit.SECONDS))
        }
    }
}
