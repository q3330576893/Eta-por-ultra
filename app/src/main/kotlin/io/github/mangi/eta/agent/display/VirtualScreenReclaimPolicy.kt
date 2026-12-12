package io.github.mangi.eta.agent.display

/**
 * 空闲灵屏回收判据（ETA2-022）。纯 JVM 逻辑，方便单测。
 *
 * 回收只关「没有活动租约 + 超过空闲时长」的屏；会话信息由 [VirtualScreenSession]
 * 留在 retained 快照里，后面再调用时可以恢复，不会把上下文一起丢掉。
 */
internal object VirtualScreenReclaimPolicy {
    /**
     * 设置里超时为 0 表示「永不自动回收」；这里只给纯代码兜底用，不读设置。
     */
    const val FALLBACK_TIMEOUT_MINUTES = 10

    /**
     * 这块空闲屏到点该不该回收。
     *
     * @param lastActiveAtMs 最近一次活动时间（毫秒，与 [nowMs] 同一时钟）
     * @param nowMs 当前时间（毫秒）
     * @param hasActiveRun 是否持有未释放的活动租约；有就一律不回收
     * @param timeoutMinutes 空闲超时（分钟）；0 表示永不回收，负数按兜底值算
     */
    fun shouldReclaim(
        lastActiveAtMs: Long,
        nowMs: Long,
        hasActiveRun: Boolean,
        timeoutMinutes: Int,
    ): Boolean {
        if (hasActiveRun) return false
        // 设置显式关掉回收：不动它。
        if (timeoutMinutes == 0) return false
        // 还没记录过活动时间：宁可留着，也不误删正在建立中的屏。
        if (lastActiveAtMs <= 0L) return false
        val timeout = if (timeoutMinutes > 0) timeoutMinutes else FALLBACK_TIMEOUT_MINUTES
        if (nowMs <= lastActiveAtMs) return false
        return nowMs - lastActiveAtMs >= timeout * 60_000L
    }
}
