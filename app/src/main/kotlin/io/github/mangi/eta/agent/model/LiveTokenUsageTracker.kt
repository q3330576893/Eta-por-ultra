package io.github.mangi.eta.agent.model

/**
 * 一次 run 的实时 token 用量快照（累计值）。
 *
 * 字段语义对齐上游 v4.0.2 `ui/model/SessionStatsProjection.kt` 的 `LiveTurnUsageUi.usage`
 * （`TokenUsageUi`）：
 * - [inputTokens] 对应 `TokenUsageUi.inputTokens`：累计输入（prompt）token，含缓存命中部分；
 * - [cachedInputTokens] 对应 `TokenUsageUi.cachedTokens`：`inputTokens` 的子集，不重复计入 [totalTokens]；
 * - [outputTokens] 对应 `TokenUsageUi.outputTokens`：累计输出（completion）token；
 * - [totalTokens] 为两者之和（`inputTokens + outputTokens`），是上游没有的派生字段。
 *
 * 上游的 contextTokens（最新水位，不是累计）、reasoningTokens、cacheWriteTokens 以及各项计时
 * 不属于这个精简模型；完整 UI 统计仍由 `TokenUsageUi` 持有。
 */
data class LiveTokenUsage(
    val inputTokens: Long,
    val cachedInputTokens: Long,
    val outputTokens: Long,
    val totalTokens: Long,
) {
    companion object {
        val ZERO = LiveTokenUsage(0L, 0L, 0L, 0L)
    }
}

/**
 * 一次 run 的实时 token 用量估算器（纯 Kotlin，线程安全）。
 *
 * 对应上游 `AgentLoop.TurnMetricsAccumulator` 的累计口径与 `SessionStatsFold.acceptLiveTurnUsage`
 * 的实时统计路径：每次 [update] 的入参是「本次新增」的用量，[LiveTokenUsage] 返回累计快照。
 *
 * 规则：
 * - 上游返回的 `promptTokens` / `completionTokens` 直接累加到对应字段；负数按 0 处理。
 * - 上游未返回 usage（两者均为 null）时，按 [approximateChars] 估算：约 4 字符 = 1 token，
 *   向上取整 `(chars + 3) / 4`；该整包估算计入 [LiveTokenUsage.outputTokens]。
 * - 只有一侧为 null 时，缺失的一侧用同一份字符估算补齐，已上报的一侧以服务端数字为准。
 * - 非 null 的 usage 存在时 [approximateChars] 不参与（不重复估算）。
 * - `cachedInputTokens` 由 [recordCachedInputTokens] 单独累加（它是 inputTokens 的子集，不计入总量）。
 */
class LiveTokenUsageTracker {

    private var inputTokens = 0L
    private var cachedInputTokens = 0L
    private var outputTokens = 0L

    /**
     * 记入一次增量并返回截至目前的累计快照。
     */
    @Synchronized
    fun update(promptTokens: Long?, completionTokens: Long?, approximateChars: Int): LiveTokenUsage {
        val estimated = estimateTokens(approximateChars)
        if (promptTokens == null && completionTokens == null) {
            outputTokens = addSaturating(outputTokens, estimated)
        } else {
            inputTokens = addSaturating(inputTokens, promptTokens?.coerceAtLeast(0L) ?: estimated)
            outputTokens = addSaturating(outputTokens, completionTokens?.coerceAtLeast(0L) ?: estimated)
        }
        return snapshotLocked()
    }

    /**
     * 单独记入缓存命中的 input token（对应 `TokenUsageUi.cachedTokens`）。
     * 负数按 0 处理；不改变 [LiveTokenUsage.totalTokens]。
     */
    @Synchronized
    fun recordCachedInputTokens(cachedTokens: Long): LiveTokenUsage {
        cachedInputTokens = addSaturating(cachedInputTokens, cachedTokens.coerceAtLeast(0L))
        return snapshotLocked()
    }

    /** 返回当前累计快照（不会暴露内部可变状态）。 */
    @Synchronized
    fun snapshot(): LiveTokenUsage = snapshotLocked()

    /** 当前累计快照的只读入口。 */
    val current: LiveTokenUsage
        get() = snapshot()

    /** 清零，用于开始新的 run（对应 `TurnMetricsAccumulator.reset()`）。 */
    @Synchronized
    fun reset() {
        inputTokens = 0L
        cachedInputTokens = 0L
        outputTokens = 0L
    }

    private fun snapshotLocked(): LiveTokenUsage = LiveTokenUsage(
        inputTokens = inputTokens,
        cachedInputTokens = cachedInputTokens,
        outputTokens = outputTokens,
        totalTokens = addSaturating(inputTokens, outputTokens),
    )

    companion object {
        const val CHARS_PER_TOKEN: Int = 4

        /** 约 4 字符 = 1 token，向上取整；负数按 0。 */
        fun estimateTokens(approximateChars: Int): Long =
            (approximateChars.coerceAtLeast(0).toLong() + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN

        private fun addSaturating(a: Long, b: Long): Long =
            if (b > Long.MAX_VALUE - a) Long.MAX_VALUE else a + b
    }
}
