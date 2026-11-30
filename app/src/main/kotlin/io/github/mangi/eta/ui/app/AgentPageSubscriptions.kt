package io.github.mangi.eta.ui.app

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Owns only page projections, never runtime recovery, execution or persistence.
 * The Compose adapter follows the current page's STARTED lifecycle. Kept free of
 * Android dependencies so subscription cancellation and replay are JVM-testable.
 */
internal class AgentPageSubscriptions(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    private val registrations = LinkedHashMap<String, (Job?) -> Job>()
    private val jobs = LinkedHashMap<String, Job>()
    private var closed = false

    var started: Boolean = false
        private set

    val activeSubscriptions: Int
        get() = synchronized(this) { jobs.values.count { it.isActive } }

    val registeredKeys: Set<String>
        get() = synchronized(this) { registrations.keys.toSet() }

    var subscribeCount: Int = 0
        private set

    /** Replacing a key cancels and joins its previous collector before collecting again. */
    fun <T> register(key: String, flow: Flow<T>, onEach: suspend (T) -> Unit) {
        synchronized(this) {
            check(!closed) { "Page subscriptions are closed" }
            registrations[key] = { previous ->
                scope.launch(dispatcher) {
                    previous?.join()
                    synchronized(this@AgentPageSubscriptions) { subscribeCount += 1 }
                    flow.collect(onEach)
                }
            }
            val previous = jobs[key]
            previous?.cancel()
            if (started && scope.isActive) {
                jobs[key] = registrations.getValue(key).invoke(previous)
            }
        }
    }

    fun unregister(key: String) {
        synchronized(this) {
            registrations.remove(key)
            // Retain the cancelled job until a replacement/start can join its cleanup.
            jobs[key]?.cancel()
        }
    }

    fun onPageStarted() {
        synchronized(this) {
            if (closed || !scope.isActive) return
            started = true
            registrations.forEach { (key, start) ->
                val previous = jobs[key]
                if (previous?.isActive != true) jobs[key] = start(previous)
            }
        }
    }

    fun onPageStopped() {
        synchronized(this) {
            started = false
            jobs.values.forEach { it.cancel() }
        }
    }

    fun close() {
        synchronized(this) {
            closed = true
            onPageStopped()
            registrations.clear()
            jobs.clear()
        }
    }
}
