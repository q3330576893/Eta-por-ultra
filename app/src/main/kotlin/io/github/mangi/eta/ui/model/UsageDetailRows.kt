package io.github.mangi.eta.ui.model

import io.github.mangi.eta.R
import java.util.Locale

/**
 * 单条回答用量明细里的一行：标签走字符串资源，值已经格式化好。
 *
 * 值在这里就格式化成字符串（而不是交给 Compose），是为了能纯 JVM 单测：
 * 「哪些行会出现、数值怎么取整」是可以脱离界面验证的。
 */
internal data class UsageDetailRow(val labelRes: Int, val value: String)

/**
 * 把一条回答的 [TokenUsageUi] 摊成明细行。
 *
 * 规则：
 * - 只列真正有数的行——全 0 / null 的字段不占位置，面板才不会一半是「0」；
 * - 输入与缓存分开列：OpenAI 口径的 `input` 含缓存命中，Anthropic 口径只算未缓存，
 *   两个数并排放，用户自己对得上服务商账单；
 * - 服务商没给输出但流式还在跑时，用 [estimateTokens] 补一行带 `≈` 的估算。
 */
internal fun usageDetailRows(
    usage: TokenUsageUi?,
    estimateTokens: Int? = null,
): List<UsageDetailRow> {
    if (usage == null && estimateTokens == null) return emptyList()
    val rows = ArrayList<UsageDetailRow>(10)
    if (usage != null) {
        usage.inputTokens?.takeIf { it > 0 }?.let {
            rows += UsageDetailRow(R.string.usage_detail_input, tokensLabel(it))
        }
        usage.cachedTokens?.takeIf { it > 0 }?.let {
            rows += UsageDetailRow(R.string.usage_detail_cached, tokensLabel(it))
            // 命中率比绝对数更好判：同样的命中 token，长提示词里只省一点点，短提示词里几乎全省。
            usage.inputTokens?.takeIf { input -> input > 0 }?.let { input ->
                val write = usage.cacheWriteTokens?.coerceAtLeast(0) ?: 0
                // OpenAI 口径 input 含缓存命中（分母就是 input）；Anthropic 口径 input 只算未缓存
                // （分母要加上命中与写入）。用「input 是否已经覆盖命中+写入」区分两种口径。
                val nonMiss = it + write
                val denominator = if (input >= nonMiss) input else input + nonMiss
                val percent = (it * 100.0 / denominator).toInt().coerceIn(0, 100)
                rows += UsageDetailRow(R.string.usage_detail_cache_rate, "$percent%")
            }
        }
        usage.cacheWriteTokens?.takeIf { it > 0 }?.let {
            rows += UsageDetailRow(R.string.usage_detail_cache_write, tokensLabel(it))
        }
        usage.outputTokens?.takeIf { it > 0 }?.let {
            rows += UsageDetailRow(R.string.usage_detail_output, tokensLabel(it))
        }
        usage.reasoningTokens?.takeIf { it > 0 }?.let {
            rows += UsageDetailRow(R.string.usage_detail_reasoning, tokensLabel(it))
        }
        usage.contextTokens?.takeIf { it > 0 }?.let {
            rows += UsageDetailRow(R.string.usage_detail_context, tokensLabel(it))
        }
        usage.generationTokensPerSecond?.takeIf { it > 0 }?.let {
            rows += UsageDetailRow(
                R.string.usage_detail_speed,
                String.format(Locale.US, "%.1f tok/s", it),
            )
        }
        usage.requestDurationMs?.takeIf { it > 0 }?.let {
            rows += UsageDetailRow(R.string.usage_detail_duration, secondsLabel(it))
        }
        usage.firstTokenMs?.takeIf { it > 0 }?.let {
            rows += UsageDetailRow(R.string.usage_detail_first_token, millisLabel(it))
        }
        usage.toolDurationMs?.takeIf { it > 0 }?.let {
            rows += UsageDetailRow(R.string.usage_detail_tool_time, secondsLabel(it))
        }
        usage.requestCount?.takeIf { it > 0 }?.let {
            rows += UsageDetailRow(R.string.usage_detail_requests, it.toString())
        }
    }
    estimateTokens?.takeIf { it > 0 && usage?.outputTokens == null }?.let {
        rows += UsageDetailRow(R.string.usage_detail_output, "≈$it tok")
    }
    return rows
}

private fun tokensLabel(tokens: Int): String = "${compactStepTokens(tokens.toLong())} tok"

private fun secondsLabel(millis: Long): String =
    String.format(Locale.US, "%.1fs", millis / 1000.0)

private fun millisLabel(millis: Long): String = "${millis}ms"
