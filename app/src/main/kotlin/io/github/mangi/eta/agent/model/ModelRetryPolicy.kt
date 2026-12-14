package io.github.mangi.eta.agent.model

/**
 * 一次模型请求的重试策略快照。
 *
 * 命名约定（**重试次数 ≠ 总尝试次数**）：
 * - [maxAttempts] 是**总尝试次数**，包含第一次请求；UI 里填 3 表示最多发 3 次请求。
 * - [maxRetries] 是对外展示的**自动重试次数**，恒等于 [effectiveMaxAttempts] - 1。
 * - [enabled] 是关闭开关：关掉之后本次 run 只请求 1 次（等价 `maxRetries = 0`）。
 *   历史配置里的 0 也按「只请求一次」处理，两种写法语义一致。
 *
 * 策略在 [AgentModelRetry] 构造时冻结成快照（[AgentModelRetry.policySnapshot]）：
 * 一次 run 进行到一半改设置，不会让已开始的重试预算或次数漂移。
 *
 * 时间维度：[totalBudgetMs] 覆盖本次 `complete` 的等待、退避与全部重试，**不因重试而重置**；
 * [retryDelayMs] 的单次等待永远不超过 [maxDelayMs]，也不会超过剩余预算。
 */
internal data class ModelRetryPolicy(
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    val baseDelayMs: Long = 2_000L,
    val maxDelayMs: Long = 8_000L,
    val totalBudgetMs: Long = DEFAULT_TOTAL_BUDGET_MS,
    /** 关闭后一次 run 只发一次请求：等价于 `maxRetries = 0`。 */
    val enabled: Boolean = true,
) {
    /** 冻结后的总尝试次数（含首次请求）；关闭或历史值 0 都收敛为 1。 */
    val effectiveMaxAttempts: Int
        get() = if (!enabled) 1 else maxAttempts.coerceIn(1, MAX_ATTEMPTS)

    /** 对外展示的自动重试次数：总尝试次数 - 1。 */
    val maxRetries: Int get() = effectiveMaxAttempts - 1

    /** 本次 run 是否可能发生至少一次重试。 */
    val retriesEnabled: Boolean get() = effectiveMaxAttempts > 1

    fun normalized(): ModelRetryPolicy {
        val base = baseDelayMs.coerceIn(0L, 60_000L)
        return copy(
            maxAttempts = maxAttempts.coerceIn(0, MAX_ATTEMPTS),
            baseDelayMs = base,
            maxDelayMs = maxDelayMs.coerceIn(base, 60_000L),
            totalBudgetMs = totalBudgetMs.takeIf { it > 0L }
                ?.coerceIn(1_000L, 3_600_000L) ?: DEFAULT_TOTAL_BUDGET_MS,
        )
    }

    /**
     * 第 [retry] 次重试前的退避时长：指数增长，单次不超过 [maxDelayMs]。
     *
     * @param retry 从 1 开始的重试序号（1 = 首次失败后的第一次等待）。
     */
    fun retryDelayMs(retry: Int): Long {
        val policy = normalized()
        val multiplier = 1L shl (retry - 1).coerceIn(0, 10)
        return (policy.baseDelayMs * multiplier).coerceAtMost(policy.maxDelayMs)
    }

    /** 用「自动重试次数」构造：`withRetryLimit(0)` = 只请求一次。 */
    fun withRetryLimit(maxRetries: Int): ModelRetryPolicy =
        copy(maxAttempts = attemptsForRetries(maxRetries))

    /**
     * 一次失败之后应该继续重试还是立刻停下（纯函数：不联网、不读时钟、不读设置）。
     *
     * 判定顺序固定，保证停下的原因总是最具体的那一条：
     * 副作用已提交 → 不可重试 → 关闭开关 → 次数用完 → 总时长用完 → 允许重试。
     *
     * @param attemptsUsed 已发出的请求次数（含首次）。
     * @param remainingBudgetMs 本次 `complete` 剩余的总时长预算。
     * @param hostedToolStarted 本轮是否已经上报过托管工具开始执行（重放会重复副作用）。
     */
    fun decide(
        failure: AgentModelFailure,
        attemptsUsed: Int,
        remainingBudgetMs: Long,
        hostedToolStarted: Boolean = false,
    ): RetryOutcome {
        val policy = normalized()
        val used = attemptsUsed.coerceAtLeast(1)
        if (hostedToolStarted) {
            return RetryOutcome.Exhausted(
                kind = RetryExhaustionKind.SIDE_EFFECT_COMMITTED,
                attempts = used,
                reason = "${failure.userMessage} 托管工具已经开始执行，重放会重复副作用，已停止重试。",
            )
        }
        if (!failure.retryable) {
            return RetryOutcome.Exhausted(
                kind = RetryExhaustionKind.NON_RETRYABLE,
                attempts = used,
                reason = failure.userMessage,
            )
        }
        if (!policy.enabled) {
            return RetryOutcome.Exhausted(
                kind = RetryExhaustionKind.DISABLED,
                attempts = used,
                reason = "${failure.userMessage} 自动重试已关闭（每次 run 只请求 1 次），未重试。",
            )
        }
        val retriesUsed = (used - 1).coerceAtLeast(0)
        if (retriesUsed >= policy.maxRetries) {
            return RetryOutcome.Exhausted(
                kind = RetryExhaustionKind.RETRY_COUNT,
                attempts = used,
                reason = "${failure.userMessage} 已重试 $retriesUsed 次仍未恢复，已保留此前完成的工具结果。",
            )
        }
        if (remainingBudgetMs <= 0L) {
            return RetryOutcome.Exhausted(
                kind = RetryExhaustionKind.TOTAL_BUDGET,
                attempts = used,
                reason = "${failure.userMessage} 总时长预算（${policy.totalBudgetMs}ms）已耗尽，不再重试。",
            )
        }
        val retry = retriesUsed + 1
        return RetryOutcome.Retry(
            retry = retry,
            delayMs = policy.retryDelayMs(retry).coerceAtMost(remainingBudgetMs),
            remainingBudgetMs = remainingBudgetMs,
        )
    }

    companion object {
        /** 默认总尝试次数：首次请求 + 8 次自动重试（与上游 4.0.1 的重试上限对齐）。 */
        const val DEFAULT_MAX_ATTEMPTS = 9
        const val MAX_ATTEMPTS = 11
        const val DEFAULT_TOTAL_BUDGET_MS = 1_214_000L

        /** 「自动重试次数」→「总尝试次数」的唯一换算入口：`attempts = retries + 1`。 */
        fun attemptsForRetries(maxRetries: Int): Int =
            (maxRetries.coerceIn(0, MAX_ATTEMPTS - 1)) + 1

        fun from(config: AgentModelClient.ModelConfig): ModelRetryPolicy = ModelRetryPolicy(
            maxAttempts = config.retryMaxAttempts,
            baseDelayMs = config.retryBaseDelayMs,
            maxDelayMs = config.retryMaxDelayMs,
            totalBudgetMs = config.retryTotalBudgetMs,
            enabled = config.retryEnabled,
        ).normalized()
    }
}

/** 重试判定结果：要么再试一次，要么带着可读原因停下。 */
internal sealed interface RetryOutcome {
    /**
     * 允许再发一次请求。
     *
     * @param retry 从 1 开始的重试序号。
     * @param delayMs 本次等待时长，已按单次上限与剩余预算裁剪。
     * @param remainingBudgetMs 判定时的剩余总预算。
     */
    data class Retry(
        val retry: Int,
        val delayMs: Long,
        val remainingBudgetMs: Long,
    ) : RetryOutcome

    /**
     * 立即停止重试。
     *
     * @param reason 直接给 UI / 日志读的完整原因（非空白）。
     * @param kind 机器可判定的停止类别，便于上层按类别做提示或埋点。
     * @param attempts 已经发生的请求次数。
     */
    data class Exhausted(
        val reason: String,
        val kind: RetryExhaustionKind,
        val attempts: Int,
    ) : RetryOutcome
}

/** 停止重试的类别；[AgentModelFailure.retryExhaustion] 会带上同一份判定。 */
internal enum class RetryExhaustionKind {
    /** 关闭开关生效，本次 run 只请求一次。 */
    DISABLED,

    /** 错误本身不可重试（400/401/403/422、额度耗尽、上下文超限等）。 */
    NON_RETRYABLE,

    /** 重试次数用完。 */
    RETRY_COUNT,

    /** 总时长预算耗尽。 */
    TOTAL_BUDGET,

    /** 本轮已提交副作用（托管工具已开始执行），重放会重复执行。 */
    SIDE_EFFECT_COMMITTED,
}
