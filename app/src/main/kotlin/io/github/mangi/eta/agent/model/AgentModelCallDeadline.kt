package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentRunController
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One complete-call deadline covers entry pauses, attempts, credential refresh and backoff. */
internal class AgentModelCallDeadline(parent: AgentRunController, timeoutMs: Long) : AutoCloseable {
    val controller = AgentRunController(pauseParent = parent)
    private val expired = AtomicBoolean(false)
    private val parentBinding = parent.register(controller::cancel)
    private val timeout = scheduler.schedule({
        expired.set(true)
        controller.cancel()
    }, timeoutMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)

    val isExpired: Boolean get() = expired.get()

    override fun close() {
        timeout.cancel(false)
        parentBinding.close()
    }

    private companion object {
        val scheduler = ScheduledThreadPoolExecutor(1) { command ->
            Thread(command, "EtaModelDeadline").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
    }
}
