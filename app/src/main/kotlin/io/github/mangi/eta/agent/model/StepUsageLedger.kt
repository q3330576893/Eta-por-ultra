package io.github.mangi.eta.agent.model

/**
 * 单步（一次模型调用）的用量快照。
 *
 * 与 [LiveTokenUsage] 的关系：`LiveTokenUsage` 记录的是一次 run 的累计水位，这里记录的是
 * 「按步骤切分」的明细，两者互不干扰，可同时存在。
 *
 * - [index] 步骤序号，从 1 开始递增，由 [StepUsageLedger.beginStep] 分配；
 * - [label] 步骤标签（阶段名、工具名、模型名等），由调用方给出；
 * - [inputTokens] 输入（prompt）token，含缓存命中部分；
 * - [cachedInputTokens] [inputTokens] 的子集，不重复计入 [totalTokens]；
 * - [outputTokens] 输出（completion）token；
 * - [estimated] 该步的 outputTokens 是否来自字符估算（真实用量到达后被覆盖为 false）。
 */
data class StepUsage(
    val index: Int,
    val label: String,
    val inputTokens: Long,
    val cachedInputTokens: Long,
    val outputTokens: Long,
    val estimated: Boolean,
) {
    /** 该步总量：`inputTokens + outputTokens`（[cachedInputTokens] 不重复计入）。 */
    val totalTokens: Long
        get() = saturatedAdd(inputTokens, outputTokens)
}

/**
 * 账本的整体汇总快照，[steps] 按插入（序号递增）顺序排列。
 *
 * 所有累加字段均为 [Long]，即各步单项之和，`totalTokens = inputTokens + outputTokens`。
 */
data class StepUsageSummary(
    val steps: List<StepUsage>,
    val inputTokens: Long,
    val cachedInputTokens: Long,
    val outputTokens: Long,
    val totalTokens: Long,
    val estimatedSteps: Int,
)

/**
 * 逐步骤用量账本（纯 Kotlin，所有公开方法 `@Synchronized`，线程安全）。
 *
 * 典型用法：模型调用开始时 [beginStep] 拿到序号，流式期间用 [recordEstimate] 更新估算，
 * 拿到上游 usage 后 [recordUsage] 写入真实值（自动覆盖估算），调用结束 [markCompleted]。
 *
 * 规则：
 * - 序号从 1 开始单调递增；[beginStep] 超过 [maxSteps]（容量）时丢弃最旧的一步。
 * - 所有入参负数按 0 处理；内部累加使用 [Long]，不会因 2^31 溢出。
 * - [recordEstimate] 按约 4 字符 = 1 token 向上取整写入 [StepUsage.outputTokens]，并把
 *   `estimated` 置 true；同一 index 的真实用量到达后以真实值为准并清掉 `estimated`，
 *   之后的估算不会再覆盖真实值。
 * - 未知 index（已被丢弃、或从未分配）的写入会被静默忽略，不会抛异常。
 */
class StepUsageLedger(private val maxSteps: Int = DEFAULT_MAX_STEPS) {

    /** 实际容量，至少保留一步，避免构造参数为 0 或负数时把刚落库的步骤立刻丢掉。 */
    private val capacity: Int = maxSteps.coerceAtLeast(1)
    private val steps = LinkedHashMap<Int, MutableStep>(capacity)
    private var nextIndex: Int = FIRST_STEP_INDEX

    /**
     * 开始新的一步并返回其序号（从 1 开始递增）。
     * 超过 [maxSteps] 时丢弃最旧的一步。
     */
    @Synchronized
    fun beginStep(label: String): Int {
        val index = nextIndex
        // 序号用尽后停在 Int.MAX_VALUE，避免回绕成负数破坏「从 1 递增」的语义。
        nextIndex = if (index == Int.MAX_VALUE) Int.MAX_VALUE else index + 1
        steps[index] = MutableStep(index = index, label = label)
        trimToCapacity()
        return index
    }

    /** 写入真实用量（Int 版本，内部先 toLong 再按非负收敛，委托给 Long 版本）。 */
    @Synchronized
    fun recordUsage(index: Int, inputTokens: Int, cachedInputTokens: Int, outputTokens: Int) {
        recordUsage(
            index = index,
            inputTokens = inputTokens.toLong(),
            cachedInputTokens = cachedInputTokens.toLong(),
            outputTokens = outputTokens.toLong(),
        )
    }

    /**
     * 写入真实用量并清除估算标记；真实值覆盖此前的估算值。
     * 未知 index 直接忽略。
     */
    @Synchronized
    fun recordUsage(index: Int, inputTokens: Long, cachedInputTokens: Long, outputTokens: Long) {
        val step = steps[index] ?: return
        step.inputTokens = inputTokens.coerceAtLeast(0L)
        step.cachedInputTokens = cachedInputTokens.coerceAtLeast(0L)
        step.outputTokens = outputTokens.coerceAtLeast(0L)
        step.hasReportedUsage = true
        step.estimated = false
    }

    /**
     * 按 [approximateChars] 估算该步输出：约 4 字符 = 1 token，向上取整 `(chars + 3) / 4`。
     *
     * 只在真实用量尚未到达时生效；真实用量写入之后调用本方法不会覆盖真实值。
     * 负数按 0 处理，未知 index 直接忽略。
     */
    @Synchronized
    fun recordEstimate(index: Int, approximateChars: Int) {
        val step = steps[index] ?: return
        if (step.hasReportedUsage) return
        step.outputTokens = estimateTokens(approximateChars)
        step.estimated = true
    }

    /** 标记该步已结束（用量保留，不会被清零）。未知 index 直接忽略。 */
    @Synchronized
    fun markCompleted(index: Int) {
        steps[index]?.completed = true
    }

    /** 该步是否已被 [markCompleted] 标记为结束。 */
    @Synchronized
    fun isCompleted(index: Int): Boolean = steps[index]?.completed == true

    /** 当前保留的步骤数量（不会超过 [maxSteps]）。 */
    @Synchronized
    fun stepCount(): Int = steps.size

    /**
     * 汇总所有保留步骤，返回不可变快照。
     * 各字段均为 [Long]，求和顺序与 [beginStep] 的序号顺序一致。
     */
    @Synchronized
    fun summary(): StepUsageSummary {
        val snapshot = ArrayList<StepUsage>(steps.size)
        var inputTokens = 0L
        var cachedInputTokens = 0L
        var outputTokens = 0L
        var totalTokens = 0L
        var estimatedSteps = 0
        for (step in steps.values) {
            val usage = step.snapshot()
            snapshot += usage
            inputTokens = saturatedAdd(inputTokens, usage.inputTokens)
            cachedInputTokens = saturatedAdd(cachedInputTokens, usage.cachedInputTokens)
            outputTokens = saturatedAdd(outputTokens, usage.outputTokens)
            totalTokens = saturatedAdd(totalTokens, usage.totalTokens)
            if (usage.estimated) estimatedSteps++
        }
        return StepUsageSummary(
            steps = snapshot,
            inputTokens = inputTokens,
            cachedInputTokens = cachedInputTokens,
            outputTokens = outputTokens,
            totalTokens = totalTokens,
            estimatedSteps = estimatedSteps,
        )
    }

    /** 清空账本并把序号复位到 1，用于开始新的统计周期。 */
    @Synchronized
    fun reset() {
        steps.clear()
        nextIndex = FIRST_STEP_INDEX
    }

    private fun trimToCapacity() {
        while (steps.size > capacity) {
            val oldest = steps.keys.iterator()
            if (!oldest.hasNext()) return
            oldest.next()
            oldest.remove()
        }
    }

    /** 内部可变状态；对外只通过 [StepUsage] 不可变快照暴露。 */
    private class MutableStep(val index: Int, val label: String) {
        var inputTokens: Long = 0L
        var cachedInputTokens: Long = 0L
        var outputTokens: Long = 0L
        var estimated: Boolean = false
        var completed: Boolean = false

        /** 是否已经收到过上游真实用量（收到后不再接受估算）。 */
        var hasReportedUsage: Boolean = false

        fun snapshot(): StepUsage = StepUsage(
            index = index,
            label = label,
            inputTokens = inputTokens,
            cachedInputTokens = cachedInputTokens,
            outputTokens = outputTokens,
            estimated = estimated,
        )
    }

    companion object {
        /** 默认最多保留的步骤数。 */
        const val DEFAULT_MAX_STEPS: Int = 200

        /** 首个步骤序号。 */
        const val FIRST_STEP_INDEX: Int = 1

        /** 约 4 字符 = 1 token。 */
        const val CHARS_PER_TOKEN: Int = 4

        /** 约 4 字符 = 1 token，向上取整；负数按 0。与 [LiveTokenUsageTracker.estimateTokens] 同口径。 */
        fun estimateTokens(approximateChars: Int): Long =
            (approximateChars.coerceAtLeast(0).toLong() + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN
    }
}

/** 饱和加法：只用于非负的 token 计数，溢出时停在 [Long.MAX_VALUE]。 */
private fun saturatedAdd(a: Long, b: Long): Long =
    if (b > Long.MAX_VALUE - a) Long.MAX_VALUE else a + b
