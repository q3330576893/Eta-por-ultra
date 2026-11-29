package io.github.mangi.eta.agent.terminal

import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

internal fun shellQuote(value: String): String =
    "'" + value.replace("'", "'\\''") + "'"

internal data class OneShotShellResult(
    val exitCode: Int,
    val output: ByteArray,
    val stderr: ByteArray,
    val outputTruncated: Boolean = false,
    val stderrTruncated: Boolean = false,
)

internal const val SHELL_STDIN_FAILED_EXIT_CODE = -4

/** The process boundary is injectable; tests need neither Android nor a host shell. */
internal class OneShotShellExecutor(
    private val start: () -> Process?,
    private val terminateAndReap: (Process) -> Unit,
    private val reap: (Process) -> Unit,
    private val unregister: (Process) -> Unit,
    private val isClosing: () -> Boolean = { false },
) {
    fun execute(
        timeoutSeconds: Long,
        stdin: ByteArray? = null,
        maxOutputBytes: Int = Int.MAX_VALUE,
    ): OneShotShellResult {
        require(timeoutSeconds > 0) { "timeoutSeconds must be positive" }
        require(maxOutputBytes >= 0) { "maxOutputBytes must be non-negative" }
        val process = start() ?: return OneShotShellResult(
            if (isClosing()) -3 else -1,
            ByteArray(0),
            if (isClosing()) "操作已取消".toByteArray() else "进程启动失败".toByteArray(),
        )
        val readers = mutableListOf<Thread>()
        try {
            val output = ByteArrayOutputCollector()
            val stderr = ByteArrayOutputCollector()
            readers += thread(name = "agent-terminal-stdout", isDaemon = true) {
                process.inputStream.use { output.readFrom(it, maxOutputBytes) }
            }
            readers += thread(name = "agent-terminal-stderr", isDaemon = true) {
                process.errorStream.use { stderr.readFrom(it, minOf(maxOutputBytes, 64 * 1024)) }
            }
            val stdinFailed = AtomicBoolean(false)
            readers += thread(name = "agent-terminal-stdin", isDaemon = true) {
                try {
                    process.outputStream.use { out -> if (stdin != null) out.write(stdin) }
                } catch (_: IOException) {
                    stdinFailed.set(true)
                }
            }
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) terminateAndReap(process)
            readers.forEach { it.join(500) }
            val exitCode = when {
                isClosing() -> -3
                !finished -> -2
                else -> process.exitValue()
            }
            if (exitCode == 0 && stdin?.isNotEmpty() == true && stdinFailed.get()) {
                return OneShotShellResult(
                    SHELL_STDIN_FAILED_EXIT_CODE, output.bytes(), "命令输入传输失败".toByteArray(),
                    output.isTruncated(), stderr.isTruncated(),
                )
            }
            // Keep bounded stderr from the child even on timeout; the exit code carries the reason.
            val error = if (stderr.totalBytesRead() > 0 || exitCode >= 0) stderr.bytes() else when (exitCode) {
                -2 -> "命令执行超时".toByteArray()
                -3 -> "操作已取消".toByteArray()
                else -> ByteArray(0)
            }
            return OneShotShellResult(
                exitCode, output.bytes(), error, output.isTruncated(), stderr.isTruncated(),
            )
        } finally {
            // Interrupted waits (including runInterruptible cancellation) must not orphan a process.
            // Clear interruption only during bounded cleanup, and restore it before propagating.
            val interrupted = Thread.interrupted()
            try {
                try {
                    if (process.isAlive) terminateAndReap(process) else reap(process)
                } finally {
                    unregister(process)
                }
                readers.forEach { it.join(500) }
            } finally {
                if (interrupted) Thread.currentThread().interrupt()
            }
        }
    }
}
