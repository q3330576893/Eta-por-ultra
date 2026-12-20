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

/**
 * 流式期间的逐步骤用量缓存。
 *
 * 聊天正文每来一个 token 都会换一个新的消息列表实例，`remember(messages)` 因此每次重组
 * 都要跑一遍 `mapNotNull { usage }` 并新建 N 个 [StepUsageRow]；而这一步真正的输入是
 * 「带用量的那些消息的 usage 实例」——正文在流式，usage 只在回合结束时才落地。
 * 这里按引用做一次零分配比较：没变就直接复用上一次的列表实例，下游 `remember(rows)`
 * 随之保持稳定，用量面板与输入栏不会每个增量都跟着换参数。
 */
internal class StepUsageRowsCache {
    private var usages: List<TokenUsageUi?> = emptyList()
    private var rows: List<StepUsageRow> = emptyList()

    fun rows(messages: List<AgentChatMessageUi>): List<StepUsageRow> {
        if (unchanged(messages)) return rows
        val collected = ArrayList<TokenUsageUi>(messages.size)
        for (message in messages) {
            val usage = (message as? AgentMessageUi)?.usage ?: continue
            collected += usage
        }
        usages = collected
        rows = stepUsageRows(collected)
        return rows
    }

    private fun unchanged(messages: List<AgentChatMessageUi>): Boolean {
        var index = 0
        for (message in messages) {
            val usage = (message as? AgentMessageUi)?.usage ?: continue
            if (index >= usages.size || usages[index] !== usage) return false
            index++
        }
        return index == usages.size
    }
}

internal const val DEFAULT_VISIBLE_STEPS = 8

/**
 * 整段会话的提示缓存效率。
 *
 * [promptTokens] 按供应商口径归一：OpenAI 的 `prompt_tokens` 已含缓存命中（输入 ≥ 缓存时
 * 视为包含口径，分母就是输入），Anthropic 的 `input_tokens` 只算未缓存部分（输入 < 缓存时
 * 视为不包含口径，分母是两者之和）；两种口径都成立，也都不会算出超过 100% 的命中率。
 */
@androidx.compose.runtime.Immutable
internal data class SessionCacheEfficiency(
    val promptTokens: Long,
    val cacheReadTokens: Long,
) {
    val uncachedTokens: Long get() = (promptTokens - cacheReadTokens).coerceAtLeast(0)

    /** 0–100；没有输入时返回 0，避免除零。 */
    val hitPercent: Int
        get() = if (promptTokens <= 0L) 0
        else ((cacheReadTokens * 100L) / promptTokens).toInt().coerceIn(0, 100)

    val hasCacheReads: Boolean get() = cacheReadTokens > 0L
}

/** 汇总缓存效率；一行输入都没有（例如全是本地工具步）时返回 null，面板不显示这一行。 */
internal fun sessionCacheEfficiency(rows: List<StepUsageRow>): SessionCacheEfficiency? {
    var prompt = 0L
    var cached = 0L
    for (row in rows) {
        val rowInput = row.inputTokens.coerceAtLeast(0)
        val rowCached = row.cachedInputTokens.coerceAtLeast(0)
        val rowPrompt = when {
            rowInput >= rowCached && rowInput > 0L -> rowInput
            rowInput > 0L && rowCached > 0L -> rowInput + rowCached
            else -> maxOf(rowInput, rowCached)
        }
        prompt = saturatingAdd(prompt, rowPrompt)
        cached = saturatingAdd(cached, rowCached)
    }
    if (prompt <= 0L) return null
    return SessionCacheEfficiency(promptTokens = prompt, cacheReadTokens = cached.coerceAtMost(prompt))
}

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
