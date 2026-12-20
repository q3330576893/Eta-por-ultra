package io.github.mangi.eta.ui.model

import io.github.mangi.eta.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用量明细行只做投影：哪些字段出现、怎么格式化，都能在这里锁定。
 *
 * 刻意不依赖 Compose/Robolectric——这样它能在纯 JVM 上跑，顺带守住「不要为了排版去改投影」
 * 这条边界。
 */
class UsageDetailRowsTest {

    private fun labels(rows: List<UsageDetailRow>): List<Int> = rows.map { it.labelRes }

    private fun valueOf(rows: List<UsageDetailRow>, labelRes: Int): String =
        rows.first { it.labelRes == labelRes }.value

    @Test
    fun noUsageAndNoEstimateProducesNoRows() {
        assertEquals(emptyList<UsageDetailRow>(), usageDetailRows(null))
        assertEquals(emptyList<UsageDetailRow>(), usageDetailRows(null, estimateTokens = 0))
    }

    @Test
    fun zeroAndNullFieldsAreNotListed() {
        val rows = usageDetailRows(
            TokenUsageUi(
                inputTokens = 0,
                cachedTokens = null,
                outputTokens = 0,
                reasoningTokens = 0,
                contextTokens = 0,
                requestDurationMs = 0,
                requestCount = 0,
            ),
        )
        assertEquals(emptyList<UsageDetailRow>(), rows)
    }

    @Test
    fun rowsFollowDisplayOrder() {
        val rows = usageDetailRows(fullUsage())
        assertEquals(
            listOf(
                R.string.usage_detail_input,
                R.string.usage_detail_cached,
                R.string.usage_detail_cache_rate,
                R.string.usage_detail_cache_write,
                R.string.usage_detail_output,
                R.string.usage_detail_reasoning,
                R.string.usage_detail_context,
                R.string.usage_detail_speed,
                R.string.usage_detail_duration,
                R.string.usage_detail_first_token,
                R.string.usage_detail_tool_time,
                R.string.usage_detail_requests,
            ),
            labels(rows),
        )
    }

    @Test
    fun tokenValuesUseCompactForm() {
        val rows = usageDetailRows(fullUsage())
        assertEquals("12.3K tok", valueOf(rows, R.string.usage_detail_input))
        assertEquals("4.5K tok", valueOf(rows, R.string.usage_detail_cached))
        // 4500 / 12345 ≈ 36%：分母取 max(input, cached)，两种供应商口径都成立。
        assertEquals("36%", valueOf(rows, R.string.usage_detail_cache_rate))
        // 紧凑写法去掉尾随 .0：2000 → "2K"，与输入框 Token chip 保持一致。
        assertEquals("2K tok", valueOf(rows, R.string.usage_detail_output))
        assertEquals("900 tok", valueOf(rows, R.string.usage_detail_reasoning))
    }

    @Test
    fun durationAndSpeedAreFormatted() {
        val rows = usageDetailRows(fullUsage())
        // 生成速度是派生属性：2000 tok ÷（3200ms − 1200ms 首 token）= 1000 tok/s。
        assertEquals("1000.0 tok/s", valueOf(rows, R.string.usage_detail_speed))
        assertEquals("3.2s", valueOf(rows, R.string.usage_detail_duration))
        assertEquals("1200ms", valueOf(rows, R.string.usage_detail_first_token))
        assertEquals("1.5s", valueOf(rows, R.string.usage_detail_tool_time))
        assertEquals("3", valueOf(rows, R.string.usage_detail_requests))
    }

    @Test
    fun cacheRateHandlesAnthropicStyleUncachedInput() {
        // Anthropic 口径：input=1000 只算未缓存部分，另有 4000 命中 → 4000 / 5000 = 80%。
        val rows = usageDetailRows(TokenUsageUi(inputTokens = 1_000, cachedTokens = 4_000))
        assertEquals("80%", valueOf(rows, R.string.usage_detail_cache_rate))
    }

    @Test
    fun cacheWriteIsListedAndCountedInTheDenominator() {
        // Anthropic 写入 2000、命中 4000、未缓存 1000 → 分母 7000，命中率 57%。
        val rows = usageDetailRows(
            TokenUsageUi(inputTokens = 1_000, cachedTokens = 4_000, cacheWriteTokens = 2_000),
        )
        assertEquals("2K tok", valueOf(rows, R.string.usage_detail_cache_write))
        assertEquals("57%", valueOf(rows, R.string.usage_detail_cache_rate))
    }

    @Test
    fun estimateOnlyFillsMissingOutput() {
        val streaming = TokenUsageUi(inputTokens = 500, requestDurationMs = 1_200)
        val rows = usageDetailRows(streaming, estimateTokens = 220)
        assertEquals("≈220 tok", valueOf(rows, R.string.usage_detail_output))
    }

    @Test
    fun estimateIsIgnoredOnceRealOutputArrives() {
        val usage = TokenUsageUi(inputTokens = 500, outputTokens = 300)
        val rows = usageDetailRows(usage, estimateTokens = 220)
        assertEquals("300 tok", valueOf(rows, R.string.usage_detail_output))
        assertTrue(rows.none { it.value.startsWith("≈") })
    }

    @Test
    fun estimateWorksWithoutAnyReportedUsage() {
        val rows = usageDetailRows(null, estimateTokens = 120)
        assertEquals(listOf(R.string.usage_detail_output), labels(rows))
        assertEquals("≈120 tok", rows.single().value)
    }

    private fun fullUsage() = TokenUsageUi(
        contextTokens = 20_000,
        inputTokens = 12_345,
        outputTokens = 2_000,
        reasoningTokens = 900,
        cachedTokens = 4_500,
        cacheWriteTokens = 2_000,
        requestDurationMs = 3_200,
        firstTokenMs = 1_200,
        toolDurationMs = 1_500,
        requestCount = 3,
    )
}
