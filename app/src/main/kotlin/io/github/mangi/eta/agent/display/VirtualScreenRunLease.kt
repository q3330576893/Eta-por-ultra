package io.github.mangi.eta.agent.display

import java.util.concurrent.atomic.AtomicReference

/** Prevent a delayed cancellation from destroying the next turn's retained display. */
internal class VirtualScreenRunLease(runId: String? = null) {
    private val run = AtomicReference(runId)
    fun acquire(runId: String): Boolean = run.compareAndSet(null, runId) || run.get() == runId
    fun release(runId: String, retain: Boolean): Boolean = run.compareAndSet(runId, if (retain) null else CLOSED)
    fun retireIdle(): Boolean = run.compareAndSet(null, CLOSED)
    /** 当前是否有未释放的活动租约：回收空闲屏时必须跳过带租约的会话。 */
    fun isActive(): Boolean = run.get() != null && run.get() != CLOSED
    private companion object { const val CLOSED = "<closed>" }
}
