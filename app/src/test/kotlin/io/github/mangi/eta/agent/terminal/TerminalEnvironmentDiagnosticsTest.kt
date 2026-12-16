package io.github.mangi.eta.agent.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalEnvironmentDiagnosticsTest {

    @Test
    fun linuxNotReadyWhenEnvironmentIsNotInstalled() {
        assertEquals(
            TerminalEnvironmentIssue.LINUX_NOT_READY,
            diagnose("", exitCode = 1, linuxReady = false, rootAvailable = true),
        )
        assertEquals(
            TerminalEnvironmentIssue.LINUX_NOT_READY,
            diagnose("ETA_LINUX_ENVIRONMENT_NOT_READY", 127, linuxReady = true, rootAvailable = true),
        )
    }

    @Test
    fun rootRequiredWhenRootIsUnavailable() {
        assertEquals(
            TerminalEnvironmentIssue.ROOT_REQUIRED,
            diagnose("", exitCode = 1, linuxReady = true, rootAvailable = false),
        )
        assertEquals(
            TerminalEnvironmentIssue.ROOT_REQUIRED,
            diagnose("root required: permission denied", 1, linuxReady = true, rootAvailable = true),
        )
    }

    @Test
    fun busyboxMissingFromTypicalStderr() {
        assertEquals(
            TerminalEnvironmentIssue.BUSYBOX_MISSING,
            diagnose("busybox: not found", exitCode = 127, linuxReady = true, rootAvailable = true),
        )
        assertEquals(
            TerminalEnvironmentIssue.BUSYBOX_MISSING,
            diagnose("sh: busybox: not found", 127, linuxReady = true, rootAvailable = true),
        )
        assertEquals(
            TerminalEnvironmentIssue.BUSYBOX_MISSING,
            diagnose("ETA_LINUX_BUSYBOX_MISSING", 127, linuxReady = true, rootAvailable = true),
        )
    }

    @Test
    fun sharedMountFailedFromTypicalStderr() {
        assertEquals(
            TerminalEnvironmentIssue.SHARED_MOUNT_FAILED,
            diagnose("mount: permission denied", exitCode = 125, linuxReady = true, rootAvailable = true),
        )
        assertEquals(
            TerminalEnvironmentIssue.SHARED_MOUNT_FAILED,
            diagnose("ETA_LINUX_MOUNT_FAILED:workspace_mount", 125, linuxReady = true, rootAvailable = true),
        )
        assertEquals(
            TerminalEnvironmentIssue.SHARED_MOUNT_FAILED,
            diagnose("failed to mount /data/local/tmp/eta", 1, linuxReady = true, rootAvailable = true),
        )
    }

    @Test
    fun prootUnavailableFromTypicalStderr() {
        assertEquals(
            TerminalEnvironmentIssue.PROOT_UNAVAILABLE,
            diagnose("proot: Permission denied", exitCode = 1, linuxReady = true, rootAvailable = true),
        )
        assertEquals(
            TerminalEnvironmentIssue.PROOT_UNAVAILABLE,
            diagnose("proot: No such file or directory", 1, linuxReady = true, rootAvailable = true),
        )
        assertEquals(
            TerminalEnvironmentIssue.PROOT_UNAVAILABLE,
            diagnose("ETA_PROOT_UNAVAILABLE", 127, linuxReady = true, rootAvailable = true),
        )
    }

    @Test
    fun exitZeroIsSuccessAndNeverAnIssue() {
        assertNull(diagnose("busybox: not found", exitCode = 0, linuxReady = false, rootAvailable = false))
        assertNull(diagnose("", exitCode = 0, linuxReady = true, rootAvailable = true))
    }

    @Test
    fun nullExitCodeIsSafe() {
        assertNull(diagnose("", exitCode = null, linuxReady = true, rootAvailable = true))
        assertEquals(
            TerminalEnvironmentIssue.BUSYBOX_MISSING,
            diagnose("busybox: not found", null, linuxReady = true, rootAvailable = true),
        )
        assertEquals(
            TerminalEnvironmentIssue.LINUX_NOT_READY,
            diagnose("", exitCode = null, linuxReady = false, rootAvailable = true),
        )
    }

    @Test
    fun unknownOrBlankStderrReturnsNull() {
        assertNull(diagnose("", exitCode = 1, linuxReady = true, rootAvailable = true))
        assertNull(diagnose("   ", exitCode = 1, linuxReady = true, rootAvailable = true))
        assertNull(diagnose("some unrelated command error", exitCode = 1, linuxReady = true, rootAvailable = true))
    }

    @Test
    fun messageIsChineseAndGivesNextStepForEveryIssue() {
        val messages = TerminalEnvironmentIssue.entries.map { it.message() }
        assertEquals(TerminalEnvironmentIssue.entries.size, messages.toSet().size)
        TerminalEnvironmentIssue.entries.forEachIndexed { index, issue ->
            val message = messages[index]
            assertTrue(message.isNotBlank())
            assertTrue(message.any { it.code in 0x4E00..0x9FFF })
            assertTrue(message.contains("请"))
            assertFalse(message.contains("null"))
            assertNotNull(issue)
        }
    }
}
