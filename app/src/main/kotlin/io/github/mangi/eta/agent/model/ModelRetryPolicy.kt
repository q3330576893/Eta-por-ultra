package io.github.mangi.eta.agent.model

/** Immutable, per-run policy. Attempts include the first request; zero disables replay. */
internal data class ModelRetryPolicy(
    val maxAttempts: Int = 4,
    val baseDelayMs: Long = 2_000L,
    val maxDelayMs: Long = 8_000L,
    val totalBudgetMs: Long = DEFAULT_TOTAL_BUDGET_MS,
) {
    val maxRetries: Int get() = (maxAttempts.coerceIn(0, MAX_ATTEMPTS) - 1).coerceAtLeast(0)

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

    fun retryDelayMs(retry: Int): Long {
        val policy = normalized()
        val multiplier = 1L shl (retry - 1).coerceIn(0, 10)
        return (policy.baseDelayMs * multiplier).coerceAtMost(policy.maxDelayMs)
    }

    companion object {
        const val MAX_ATTEMPTS = 11
        const val DEFAULT_TOTAL_BUDGET_MS = 1_214_000L

        fun from(config: AgentModelClient.ModelConfig): ModelRetryPolicy = ModelRetryPolicy(
            maxAttempts = config.retryMaxAttempts,
            baseDelayMs = config.retryBaseDelayMs,
            maxDelayMs = config.retryMaxDelayMs,
            totalBudgetMs = config.retryTotalBudgetMs,
        ).normalized()
    }
}
