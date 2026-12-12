package io.github.mangi.eta.agent.model

import android.os.SystemClock

/**
 * 单次 Agent run 预算的四个维度。
 *
 * 预算是软上限：达到上限时主循环不直接杀掉，而是发事件并暂停，等用户选「继续 / 停止」。
 */
enum class BudgetDimension {
    ROUNDS,
    TOOL_CALLS,
    DURATION_MS,
    TOKENS,
}

/**
 * 预算默认上限，集中在这一处方便以后调整。
 *
 * 数值给得宽松，正常的长任务不会被误杀；这里只用来兜住模型反复调用工具、转不停的失控情况。
 */
data class AgentBudgetLimits(
    val maxRounds: Int = DEFAULT_MAX_ROUNDS,
    val maxToolCalls: Int = DEFAULT_MAX_TOOL_CALLS,
    val maxDurationMs: Long = DEFAULT_MAX_DURATION_MS,
    val maxTokens: Int = DEFAULT_MAX_TOKENS,
    /** 用到该比例时发一次临近提醒；同一段预算内只提醒一次。 */
    val reminderRatio: Float = DEFAULT_REMINDER_RATIO,
) {
    companion object {
        /** 兜底轮次上限：沿用旧主循环的安全网数值，正常任务远达不到。 */
        const val DEFAULT_MAX_ROUNDS = 400

        /** 单次运行允许的工具调用总次数。 */
        const val DEFAULT_MAX_TOOL_CALLS = 300

        /** 单次运行最长时长：15 分钟，覆盖多数多步骤任务。 */
        const val DEFAULT_MAX_DURATION_MS = 15 * 60 * 1_000L

        /** 单次运行累计 Token（输入 + 输出）上限。 */
        const val DEFAULT_MAX_TOKENS = 300_000

        /** 临近提醒阈值：用到 80% 提醒一次。 */
        const val DEFAULT_REMINDER_RATIO = 0.8f

        val defaults: AgentBudgetLimits = AgentBudgetLimits()
    }
}

/** 预算判定结果：超限 / 临近提醒 / 正常。 */
sealed interface BudgetEvaluation {
    /** 没超限；approaching 表示本段预算已经发过临近提醒。 */
    data class Within(val approaching: Boolean) : BudgetEvaluation

    /** 用到提醒阈值，本次评估只发这一次提醒。 */
    data class Approaching(val dimension: BudgetDimension, val ratio: Float) : BudgetEvaluation

    /** 已触及上限，需要暂停等用户选择。 */
    data class Exhausted(val dimension: BudgetDimension) : BudgetEvaluation
}

/**
 * 单次运行的预算计数器与判定逻辑。
 *
 * 时钟可注入；默认时钟走 [SystemClock.elapsedRealtime]，但取值被 try/catch 兜底，
 * 普通 JUnit（android.jar 未 mock）下退回 [System.nanoTime] 计时，构造阶段不碰时钟。
 * 点「继续」后调 [reset] 重新计数，提醒标记也一起复位，因此可以多次继续。
 */
internal class AgentRunBudget(
    private val limits: AgentBudgetLimits = AgentBudgetLimits.defaults,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    var round: Int = 0
        private set

    var toolCalls: Int = 0
        private set

    var durationMs: Long = 0
        private set

    /** 本段已用 Token（整次运行累计值扣掉本段起点基数后的差值）。 */
    val tokens: Int
        get() = (tokensCumulative - tokenBase).coerceAtLeast(0)

    /** 用量事件带来的整次运行累计 Token；对外只暴露与本段基数的差值。 */
    private var tokensCumulative = 0

    /** 本段开始时的累计 Token 基数；点继续 reset 后钉到当前累计值，下一段从 0 重新计。 */
    private var tokenBase = 0

    private var reminderEmitted = false

    /** 本段预算的起点：第一次计时时才读取，不在构造阶段触及时钟；null 表示本段还没开始计时。 */
    private var segmentStartedAt: Long? = null

    /** 本段预算内已过的轮次 +1；点继续后随 reset 从 0 重新计。 */
    fun recordRound() {
        round += 1
    }

    /** 记录本批工具调用条数。 */
    fun recordToolCalls(count: Int) {
        if (count > 0) toolCalls += count
    }

    /** 记录本段预算已经流逝的时长（毫秒，覆盖写入）。 */
    fun recordDuration(elapsedMs: Long) {
        durationMs = elapsedMs.coerceAtLeast(0)
    }

    /**
     * 按注入时钟刷新本段已流逝时长。起点在第一次调用时才落定，点继续后 [reset] 清空、
     * 下一段重新计时；时钟调用失败（普通 JUnit 未 mock SystemClock）退回 nanoTime 兜底。
     */
    fun tickDuration() {
        val now = safeNow()
        val started = segmentStartedAt ?: now
        segmentStartedAt = started
        durationMs = (now - started).coerceAtLeast(0)
    }

    private fun safeNow(): Long = try {
        clock()
    } catch (_: Throwable) {
        System.nanoTime() / 1_000_000L
    }

    /** 写入本次运行的累计输入 / 输出 Token；本段用量按与基数的差值计算，避免继续后整包累计值再次顶到上限。 */
    fun setTokens(cumulativeTokens: Int) {
        tokensCumulative = cumulativeTokens.coerceAtLeast(0)
    }

    /**
     * 判定当前预算状态。
     *
     * 先判超限；未超限时若已到提醒阈值且本段还没提醒过，返回 [BudgetEvaluation.Approaching]。
     */
    fun evaluate(): BudgetEvaluation {
        exhaustedDimension()?.let { return BudgetEvaluation.Exhausted(it) }
        if (!reminderEmitted) {
            approachingDimension()?.let { dimension ->
                reminderEmitted = true
                return BudgetEvaluation.Approaching(dimension, ratio(dimension))
            }
        }
        return BudgetEvaluation.Within(reminderEmitted)
    }

    /** 用户点「继续」：清零本段计数并重新允许提醒；Token 基数钉到当前累计值、时长起点作废，下一段重新计。 */
    fun reset() {
        round = 0
        toolCalls = 0
        durationMs = 0
        tokenBase = tokensCumulative
        reminderEmitted = false
        segmentStartedAt = null
    }

    private fun exhaustedDimension(): BudgetDimension? = when {
        round >= limits.maxRounds -> BudgetDimension.ROUNDS
        toolCalls >= limits.maxToolCalls -> BudgetDimension.TOOL_CALLS
        durationMs >= limits.maxDurationMs -> BudgetDimension.DURATION_MS
        tokens >= limits.maxTokens -> BudgetDimension.TOKENS
        else -> null
    }

    private fun approachingDimension(): BudgetDimension? = when {
        ratio(BudgetDimension.ROUNDS) >= limits.reminderRatio -> BudgetDimension.ROUNDS
        ratio(BudgetDimension.TOOL_CALLS) >= limits.reminderRatio -> BudgetDimension.TOOL_CALLS
        ratio(BudgetDimension.DURATION_MS) >= limits.reminderRatio -> BudgetDimension.DURATION_MS
        ratio(BudgetDimension.TOKENS) >= limits.reminderRatio -> BudgetDimension.TOKENS
        else -> null
    }

    private fun ratio(dimension: BudgetDimension): Float = when (dimension) {
        BudgetDimension.ROUNDS -> round.toFloat() / limits.maxRounds.coerceAtLeast(1)
        BudgetDimension.TOOL_CALLS -> toolCalls.toFloat() / limits.maxToolCalls.coerceAtLeast(1)
        BudgetDimension.DURATION_MS -> durationMs.toFloat() / limits.maxDurationMs.coerceAtLeast(1)
        BudgetDimension.TOKENS -> tokens.toFloat() / limits.maxTokens.coerceAtLeast(1)
    }
}
