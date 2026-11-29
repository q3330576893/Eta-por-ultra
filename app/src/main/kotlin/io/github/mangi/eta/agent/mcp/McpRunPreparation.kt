package io.github.mangi.eta.agent.mcp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive

/** Owns cancellation while preparation is waiting for the snapshot lock or a discovery call. */
internal suspend fun prepareMcpRunSnapshot(
    checkCancelled: () -> Unit,
    registerCancellation: (() -> Unit) -> AutoCloseable,
    onFailure: (Throwable) -> Unit,
): McpRunSnapshot = coroutineScope {
    val binding = registerCancellation { cancel("MCP run preparation cancelled") }
    try {
        checkCancelled()
        McpRunSnapshot.load(checkCancelled, registerCancellation)
    } catch (failure: Throwable) {
        checkCancelled()
        coroutineContext.ensureActive()
        if (failure is CancellationException) throw failure
        onFailure(failure)
        McpRunSnapshot.EMPTY
    } finally {
        binding.close()
    }
}
