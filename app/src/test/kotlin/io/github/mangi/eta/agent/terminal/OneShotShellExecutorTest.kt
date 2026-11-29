package io.github.mangi.eta.agent.terminal

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Deterministic JVM fixtures: no host shell, Android runtime or proot is executed. */
class OneShotShellExecutorTest {
    @Test fun preservesExitCodeAndSeparatesOutput() {
        val process = FakeProcess(stdout = "out".toByteArray(), stderr = "err".toByteArray(), exit = 23)
        val calls = CleanupCalls()
        val result = executor(process, calls).execute(1)
        assertEquals(23, result.exitCode)
        assertEquals("out", result.output.decodeToString())
        assertEquals("err", result.stderr.decodeToString())
        assertEquals(0, calls.terminated)
        assertEquals(1, calls.reaped)
        assertEquals(1, calls.unregistered)
    }

    @Test fun drainsBothStreamsAfterTheirStorageLimit() {
        val process = FakeProcess(stdout = ByteArray(100_000) { 65 }, stderr = ByteArray(100_000) { 66 })
        val result = executor(process).execute(1, maxOutputBytes = 7)
        assertEquals(7, result.output.size)
        assertEquals(7, result.stderr.size)
        assertTrue(result.outputTruncated)
        assertTrue(result.stderrTruncated)
        assertEquals(0, process.stdout.available())
        assertEquals(0, process.stderr.available())
    }

    @Test fun stderrHasIndependent64KiBCeiling() {
        val result = executor(FakeProcess(stderr = ByteArray(80_000) { 66 }))
            .execute(1, maxOutputBytes = 100_000)
        assertEquals(64 * 1024, result.stderr.size)
        assertTrue(result.stderrTruncated)
    }

    @Test fun zeroByteLimitStillDrainsAndReportsTruncation() {
        val process = FakeProcess(stdout = byteArrayOf(1), stderr = byteArrayOf(2))
        val result = executor(process).execute(1, maxOutputBytes = 0)
        assertEquals(0, result.output.size)
        assertEquals(0, result.stderr.size)
        assertTrue(result.outputTruncated)
        assertTrue(result.stderrTruncated)
        assertEquals(0, process.stdout.available())
    }

    @Test fun timeoutTerminatesAndPreservesBoundedChildDiagnostic() {
        val process = FakeProcess(stderr = "child diagnostic".toByteArray(), timeout = true)
        val calls = CleanupCalls()
        val result = executor(process, calls).execute(1)
        assertEquals(-2, result.exitCode)
        assertEquals("child diagnostic", result.stderr.decodeToString())
        assertEquals(1, calls.terminated)
        assertEquals(1, calls.unregistered)
        assertFalse(process.isAlive)
    }

    @Test fun interruptedWaitTerminatesBeforeUnregisteringAndPropagates() {
        val process = FakeProcess(interruptedWait = true)
        val calls = CleanupCalls()
        try {
            executor(process, calls).execute(1)
            fail("Expected InterruptedException")
        } catch (_: InterruptedException) {
            assertFalse(process.isAlive)
            assertEquals(1, calls.terminated)
            assertEquals(1, calls.unregistered)
        }
    }

    @Test fun failedStdinIsNotReportedAsSuccess() {
        val process = FakeProcess(brokenInput = true)
        val result = executor(process).execute(1, stdin = "input".toByteArray())
        assertEquals(SHELL_STDIN_FAILED_EXIT_CODE, result.exitCode)
    }

    @Test fun successfulInputIsDeliveredUnmodified() {
        val process = FakeProcess()
        val input = byteArrayOf(0, 10, 39, 34, -1)
        assertEquals(0, executor(process).execute(1, stdin = input).exitCode)
        assertTrue(input.contentEquals(process.received.toByteArray()))
    }

    @Test fun startFailureAndClosingHaveDistinctCodes() {
        fun missing(closing: Boolean) = OneShotShellExecutor(
            start = { null }, terminateAndReap = {}, reap = {}, unregister = {}, isClosing = { closing },
        ).execute(1)
        assertEquals(-1, missing(false).exitCode)
        assertEquals(-3, missing(true).exitCode)
        assertEquals(-3, executor(FakeProcess(), closing = true).execute(1).exitCode)
    }

    @Test fun invalidBoundsAreRejectedBeforeStartingAnything() {
        var starts = 0
        val subject = OneShotShellExecutor(
            start = { starts++; null }, terminateAndReap = {}, reap = {}, unregister = {},
        )
        listOf<() -> Unit>({ subject.execute(0) }, { subject.execute(1, maxOutputBytes = -1) }).forEach { run ->
            try { run(); fail("Expected IllegalArgumentException") } catch (_: IllegalArgumentException) { }
        }
        assertEquals(0, starts)
    }

    private class CleanupCalls(var terminated: Int = 0, var reaped: Int = 0, var unregistered: Int = 0)

    private fun executor(
        process: FakeProcess,
        calls: CleanupCalls = CleanupCalls(),
        closing: Boolean = false,
    ) = OneShotShellExecutor(
        start = { process },
        terminateAndReap = { calls.terminated++; it.destroy() },
        reap = { calls.reaped++ },
        unregister = { assertFalse(it.isAlive); calls.unregistered++ },
        isClosing = { closing },
    )

    private class FakeProcess(
        stdout: ByteArray = ByteArray(0),
        stderr: ByteArray = ByteArray(0),
        private val exit: Int = 0,
        private val timeout: Boolean = false,
        private val interruptedWait: Boolean = false,
        private val brokenInput: Boolean = false,
    ) : Process() {
        val stdout = ByteArrayInputStream(stdout)
        val stderr = ByteArrayInputStream(stderr)
        val received = ByteArrayOutputStream()
        @Volatile private var alive = true
        override fun getInputStream() = stdout
        override fun getErrorStream() = stderr
        override fun getOutputStream(): OutputStream = if (brokenInput) object : OutputStream() {
            override fun write(value: Int) { throw IOException("fixture closed pipe") }
        } else received
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
            if (interruptedWait) throw InterruptedException("fixture interruption")
            if (this.timeout) return false
            alive = false
            return true
        }
        override fun waitFor(): Int { alive = false; return exit }
        override fun exitValue(): Int {
            check(!alive)
            return exit
        }
        override fun isAlive() = alive
        override fun destroy() { alive = false }
    }
}
