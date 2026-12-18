package io.github.mangi.eta.agent.browser

/**
 * 实时画面的抓帧节流器：决定「这一次循环要不要真的去 `WebView.draw(Canvas)`」。
 *
 * 三条规则同时生效，任何一条不满足就不抓帧：
 * 1. 首次抓帧直接放行（画面刚打开，总得先有一帧）；
 * 2. 画面有变化：距上一帧至少 [DEFAULT_MIN_INTERVAL_MS]；
 * 3. 画面没变化：只有距上一帧满 `idleRefreshMs` 才补一帧保活，避免聊天里长时间显示静止画面
 *    却被误以为卡死。
 *
 * 配额窗口是**滑动 60 秒**（区间 `(now - 60s, now]`）：[recordCapture] 记录真实抓帧的时间戳，
 * 查询时丢弃「与当前时间相差 ≥ 60000ms」的记录。所以时间戳相差正好 60 秒的旧帧已经过期，
 * 记者在 t=0..29s 连抓 30 帧后，t=60.1s 一定恢复满额。选滑动窗口而不是整分钟重置，是为了让
 * 任何一分钟内的帧数都不超过上限，不会出现「59 秒抓 30 帧、下一秒又抓 30 帧」的尖峰。
 *
 * 时间戳由调用方提供（`SystemClock.elapsedRealtime()` 或测试里的假时钟），本类不读系统时间，
 * 因此可以完全确定性地单测。时间戳应单调递增；万一时钟回拨，比较会按「已经过去了 0ms」处理，
 * 配额也不会因为回拨被释放。
 *
 * 线程：只在创建它的线程上调用；不自己加锁。
 */
internal class BrowserFrameThrottle(
    minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
    maxFramesPerMinute: Int = DEFAULT_MAX_FRAMES_PER_MINUTE,
    idleRefreshMs: Long = DEFAULT_IDLE_REFRESH_MS,
) {
    private val minInterval: Long = minIntervalMs.coerceAtLeast(0L)
    private val quotaPerWindow: Int = maxFramesPerMinute.coerceAtLeast(0)
    private val idleRefresh: Long = idleRefreshMs.coerceAtLeast(0L)

    /** 滑动窗口内的抓帧时间戳，按加入顺序排列，最早的在队首。 */
    private val recentCaptures = ArrayDeque<Long>()
    private var hasCapture = false
    private var lastCaptureAtMs = 0L

    /**
     * 问一次「现在这一帧要不要抓」。
     *
     * @param nowEpochMs 当前时间戳（毫秒），由调用方的单调时钟提供。
     * @param hasFrameChanged 与上一帧相比画面是否发生了变化（用 [BrowserFrameSignatures] 判断）。
     * @return true 表示应当抓帧并随后调用 [recordCapture]；false 表示这一轮跳过。
     */
    fun shouldCapture(nowEpochMs: Long, hasFrameChanged: Boolean): Boolean {
        pruneExpired(nowEpochMs)
        if (remainingQuotaInternal() <= 0) return false
        if (!hasCapture) return true
        val elapsedMs = (nowEpochMs - lastCaptureAtMs).coerceAtLeast(0L)
        return if (hasFrameChanged) {
            elapsedMs >= minInterval
        } else {
            elapsedMs >= idleRefresh
        }
    }

    /**
     * 记录一次真正发生的抓帧。
     *
     * 只有 `shouldCapture` 返回 true 且确实产出了帧时才调用；调用顺序决定配额，
     * 不要用「尝试抓帧」的时间戳冒充。
     */
    fun recordCapture(nowEpochMs: Long) {
        pruneExpired(nowEpochMs)
        recentCaptures.addLast(nowEpochMs)
        lastCaptureAtMs = nowEpochMs
        hasCapture = true
    }

    /** 清空全部状态；下一次 [shouldCapture] 重新按「首次抓帧」放行。 */
    fun reset() {
        recentCaptures.clear()
        hasCapture = false
        lastCaptureAtMs = 0L
    }

    /**
     * 当前窗口内还剩多少帧配额。
     *
     * 返回 0 时 [shouldCapture] 必然返回 false；窗口里最早的那条记录过期后配额自然回升。
     */
    fun remainingQuota(nowEpochMs: Long): Int {
        pruneExpired(nowEpochMs)
        return remainingQuotaInternal()
    }

    private fun remainingQuotaInternal(): Int =
        (quotaPerWindow - recentCaptures.size).coerceAtLeast(0)

    /** 丢掉与当前时间相差 ≥ 一个窗口的抓帧记录。 */
    private fun pruneExpired(nowEpochMs: Long) {
        while (recentCaptures.isNotEmpty() && nowEpochMs - recentCaptures.first() >= QUOTA_WINDOW_MS) {
            recentCaptures.removeFirst()
        }
    }

    companion object {
        /** 变化帧的最小间隔：500ms（约 2fps），再快对聊天窗口没有意义。 */
        const val DEFAULT_MIN_INTERVAL_MS: Long = 500L

        /** 任意 60 秒窗口内最多 30 帧。 */
        const val DEFAULT_MAX_FRAMES_PER_MINUTE: Int = 30

        /** 画面静止时的保活刷新间隔：2 秒一帧。 */
        const val DEFAULT_IDLE_REFRESH_MS: Long = 2_000L

        /** 配额窗口长度：60 秒，滑动统计。 */
        private const val QUOTA_WINDOW_MS: Long = 60_000L
    }
}
