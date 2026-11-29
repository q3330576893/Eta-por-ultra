package io.github.mangi.eta.agent.display

/** Session ownership, independent of run leases and viewer visibility. Caller serializes access. */
internal class VirtualScreenWakeLockOwners(
    private val acquire: () -> Boolean,
    private val release: () -> Unit,
) {
    private val sessions = mutableSetOf<String>()
    private var enabled = false
    private var held = false

    @Synchronized
    fun opened(sessionId: String, keepScreenOn: Boolean) {
        sessions.add(sessionId)
        enabled = keepScreenOn
        reconcile()
    }

    @Synchronized
    fun closed(sessionId: String) {
        sessions.remove(sessionId)
        reconcile()
    }

    @Synchronized
    fun sync(keepScreenOn: Boolean) {
        enabled = keepScreenOn
        reconcile()
    }

    @Synchronized
    fun clear() {
        sessions.clear()
        reconcile()
    }

    @Synchronized
    fun activeOwners(): Set<String> = sessions.toSet()

    private fun reconcile() {
        val required = enabled && sessions.isNotEmpty()
        if (required && !held) held = acquire()
        if (!required && held) {
            held = false
            release()
        }
    }
}
