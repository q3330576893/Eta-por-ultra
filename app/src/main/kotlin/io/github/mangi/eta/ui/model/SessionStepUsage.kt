package io.github.mangi.eta.ui.model

/**
 * 单步（单轮请求）的用量行。
 *
 * 计数一律用 [Long]：老的 `Int` 口径在 2^31 附近会翻负，而这里要按步累加到总量，
 * 一旦中途溢出，汇总值就再也纠不回来。
 */
@androidx.compose.runtime.Immutable
internal data class StepUsageRow(
    /** 从 1 起的步号，和消息顺序一致（第几条带用量的助手消息）。 */
    val index: Int,
    val inputTokens: Long,
    val cachedInputTokens: Long,
    val outputTokens: Long,
) {
    val totalTokens: Long get() = inputTokens + outputTokens
}

/** 多步汇总；[estimatedSteps] 目前恒为 0，真实用量到达后由调用方决定是否展示估算。 */
@androidx.compose.runtime.Immutable
internal data class StepUsageTotals(
    val steps: Int,
    val inputTokens: Long,
    val cachedInputTokens: Long,
    val outputTokens: Long,
) {
    val totalTokens: Long get() = inputTokens + outputTokens
    val hasUsage: Boolean get() = steps > 0
}

/**
 * 把逐条消息携带的 [TokenUsageUi] 投影成逐步骤用量。
 *
 * 只取真正有数字的行：流式首包可能只带 `contextTokens`，这种行不占步号，
 * 否则「第 1 步」会是一个空壳，用户看着像丢了一轮。
 */
internal fun stepUsageRows(usages: List<TokenUsageUi>): List<StepUsageRow> {
    val rows = ArrayList<StepUsageRow>(usages.size)
    for (usage in usages) {
        val input = usage.inputTokens
        val output = usage.outputTokens
        val cached = usage.cachedTokens
        if (input == null && output == null && cached == null) continue
        rows += StepUsageRow(
            index = rows.size + 1,
            inputTokens = (input ?: 0).coerceAtLeast(0).toLong(),
            cachedInputTokens = (cached ?: 0).coerceAtLeast(0).toLong(),
            outputTokens = (output ?: 0).coerceAtLeast(0).toLong(),
        )
    }
    return rows
}

/** 汇总逐步骤用量，按饱和加法累计，绝不因为单步异常值回绕成负数。 */
internal fun stepUsageTotals(rows: List<StepUsageRow>): StepUsageTotals {
    var input = 0L
    var cached = 0L
    var output = 0L
    for (row in rows) {
        input = saturatingAdd(input, row.inputTokens)
        cached = saturatingAdd(cached, row.cachedInputTokens)
        output = saturatingAdd(output, row.outputTokens)
    }
    return StepUsageTotals(rows.size, input, cached, output)
}

/** 只保留最近 [limit] 步，面板不会被上百行历史撑爆。 */
internal fun recentStepRows(rows: List<StepUsageRow>, limit: Int = DEFAULT_VISIBLE_STEPS): List<StepUsageRow> =
    if (limit <= 0 || rows.size <= limit) rows else rows.subList(rows.size - limit, rows.size)

internal const val DEFAULT_VISIBLE_STEPS = 8

/**
 * 与输入框旁 Token chip 同一套紧凑写法（3.6K / 102K / 1M），这里按 [Long] 口径。
 */
internal fun compactStepTokens(value: Long): String {
    val absolute = kotlin.math.abs(value)
    return when {
        absolute < 1_000L -> value.toString()
        absolute < 100_000L -> trimStepZero(value / 1_000.0) + "K"
        absolute < 1_000_000L -> ((absolute + 500L) / 1_000L).toString() + "K"
        else -> trimStepZero(value / 1_000_000.0) + "M"
    }
}

private fun trimStepZero(value: Double): String {
    val text = String.format(java.util.Locale.US, "%.1f", value)
    return if (text.endsWith(".0")) text.dropLast(2) else text
}

private fun saturatingAdd(left: Long, right: Long): Long {
    val sum = left + right
    // 同号相加却变号即溢出：夹到该符号的极值，保持单调性。
    return if (left > 0 && right > 0 && sum < 0) Long.MAX_VALUE
    else if (left < 0 && right < 0 && sum > 0) Long.MIN_VALUE
    else sum
}
