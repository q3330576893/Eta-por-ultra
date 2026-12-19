package io.github.mangi.eta.agent.model

/**
 * 模型级「最大输出 token」的决策层。
 *
 * 这里只回答「这次请求该用多少输出上限、这个值从哪来」，不负责写库、也不负责拼请求体：
 * 写入走 `ProviderModelDao`，注入走各 provider 的请求体构造处。
 *
 * 数值边界与上游目录保持一致：小于 1 或大于 [ABSOLUTE_MAX_OUTPUT_TOKENS] 的一律当作脏数据，
 * 而不是截断成边界值——脏数据静默截断会让人以为设置生效了。
 */

/** 输出上限的合法下界。 */
const val ABSOLUTE_MIN_OUTPUT_TOKENS: Int = 1

/** 输出上限的合法上界，与主流厂商当前的最大 completion 预算同量级。 */
const val ABSOLUTE_MAX_OUTPUT_TOKENS: Int = 200_000

/** 上下文窗口低于该值时视为未知，不参与夹紧。 */
private const val MIN_TRUSTED_CONTEXT_WINDOW: Int = 256

/** 输出上限的来源，用于日志与设置页说明。 */
enum class OutputLimitSource {
    /** 用户在模型编辑里显式填写。 */
    USER_OVERRIDE,

    /** 来自模型目录（内置目录或接口返回的能力声明）。 */
    CATALOG,

    /** 服务商默认值。 */
    PROVIDER_DEFAULT,

    /** 没有任何来源，交给服务商自行决定。 */
    NONE,
}

/** [ModelOutputLimits.resolve] 的返回值。 */
data class ResolvedOutputLimit(
    val tokens: Int?,
    val source: OutputLimitSource,
) {
    /** 是否有明确数值；`false` 表示请求里不应带输出上限字段。 */
    val isExplicit: Boolean
        get() = tokens != null && source != OutputLimitSource.NONE
}

object ModelOutputLimits {

    /** 合法则原样返回，非法（null、小于 1、大于上限）返回 null。 */
    fun sanitize(persisted: Int?): Int? {
        val value = persisted ?: return null
        return if (value < ABSOLUTE_MIN_OUTPUT_TOKENS || value > ABSOLUTE_MAX_OUTPUT_TOKENS) null else value
    }

    /**
     * 按上下文窗口夹紧输出上限。
     *
     * 上下文窗口不可信（null 或小于 [MIN_TRUSTED_CONTEXT_WINDOW]）时只做 [sanitize]；
     * 否则结果不超过窗口本身，并保证不小于 [ABSOLUTE_MIN_OUTPUT_TOKENS]。
     */
    fun clamp(requested: Int?, contextWindow: Int?): Int? {
        val value = sanitize(requested) ?: return null
        val window = contextWindow ?: return value
        if (window < MIN_TRUSTED_CONTEXT_WINDOW) return value
        return value.coerceAtMost(window).coerceAtLeast(ABSOLUTE_MIN_OUTPUT_TOKENS)
    }

    /**
     * 按优先级取第一个合法值：用户设置 > 模型目录 > 服务商默认。
     *
     * 每个候选都先过 [sanitize]，非法候选视为缺失而继续向下回落；最终值再过一次 [clamp]，
     * 因为窗口来自另一处配置，可能比刚拿到的上限还小。
     */
    fun resolve(
        userOverride: Int?,
        catalogValue: Int?,
        providerDefault: Int?,
        contextWindow: Int? = null,
    ): ResolvedOutputLimit {
        sanitize(userOverride)?.let {
            return ResolvedOutputLimit(clamp(it, contextWindow), OutputLimitSource.USER_OVERRIDE)
        }
        sanitize(catalogValue)?.let {
            return ResolvedOutputLimit(clamp(it, contextWindow), OutputLimitSource.CATALOG)
        }
        sanitize(providerDefault)?.let {
            return ResolvedOutputLimit(clamp(it, contextWindow), OutputLimitSource.PROVIDER_DEFAULT)
        }
        return ResolvedOutputLimit(null, OutputLimitSource.NONE)
    }

    /** 固定中文串，供日志与设置页复用，避免各处自己拼。 */
    fun describeSource(source: OutputLimitSource): String = when (source) {
        OutputLimitSource.USER_OVERRIDE -> "用户设置"
        OutputLimitSource.CATALOG -> "模型目录"
        OutputLimitSource.PROVIDER_DEFAULT -> "服务商默认"
        OutputLimitSource.NONE -> "未指定"
    }
}
