package io.github.mangi.eta.agent.model

import android.content.SharedPreferences
import io.github.mangi.eta.config.Prefs

/** Only this store owns the retry preference keys. Read once when constructing a run config. */
internal object ModelRetryPolicyStore {
    private const val KEY_ATTEMPTS = "model_retry_max_attempts"
    private const val KEY_BASE = "model_retry_base_delay_ms"
    private const val KEY_MAX = "model_retry_max_delay_ms"
    private const val KEY_BUDGET = "model_retry_total_budget_ms"

    /** 关闭开关（默认开）。与次数分开存：数值输入保留，关掉后一次 run 仍只请求一次。 */
    private const val KEY_ENABLED = "model_retry_enabled"

    fun load(): ModelRetryPolicy = load(Prefs.localAgentPreferences())

    fun save(policy: ModelRetryPolicy): Boolean = save(policy, Prefs.localAgentPreferences())

    internal fun load(preferences: SharedPreferences?): ModelRetryPolicy = runCatching {
        if (preferences == null) return ModelRetryPolicy()
        val defaults = ModelRetryPolicy()
        ModelRetryPolicy(
            maxAttempts = preferences.getInt(KEY_ATTEMPTS, defaults.maxAttempts),
            baseDelayMs = preferences.getLong(KEY_BASE, defaults.baseDelayMs),
            maxDelayMs = preferences.getLong(KEY_MAX, defaults.maxDelayMs),
            totalBudgetMs = preferences.getLong(KEY_BUDGET, defaults.totalBudgetMs),
            enabled = preferences.getBoolean(KEY_ENABLED, defaults.enabled),
        ).normalized()
    }.getOrElse { ModelRetryPolicy() }

    internal fun save(policy: ModelRetryPolicy, preferences: SharedPreferences?): Boolean = runCatching {
        val normalized = policy.normalized()
        preferences?.edit()
            ?.putInt(KEY_ATTEMPTS, normalized.maxAttempts)
            ?.putLong(KEY_BASE, normalized.baseDelayMs)
            ?.putLong(KEY_MAX, normalized.maxDelayMs)
            ?.putLong(KEY_BUDGET, normalized.totalBudgetMs)
            ?.putBoolean(KEY_ENABLED, normalized.enabled)
            ?.commit() ?: false
    }.getOrDefault(false)
}
