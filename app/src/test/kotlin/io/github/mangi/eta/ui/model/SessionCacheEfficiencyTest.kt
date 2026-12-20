package io.github.mangi.eta.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCacheEfficiencyTest {

    @Test
    fun openAiStylePromptAlreadyIncludesCacheReads() {
        // OpenAI：prompt_tokens 含缓存命中，分母直接用输入。
        val efficiency = sessionCacheEfficiency(
            listOf(StepUsageRow(index = 1, inputTokens = 10_000, cachedInputTokens = 8_000, outputTokens = 500)),
        )
        requireNotNull(efficiency)
        assertEquals(10_000L, efficiency.promptTokens)
        assertEquals(8_000L, efficiency.cacheReadTokens)
        assertEquals(2_000L, efficiency.uncachedTokens)
        assertEquals(80, efficiency.hitPercent)
        assertTrue(efficiency.hasCacheReads)
    }

    @Test
    fun anthropicStyleInputExcludesCacheReads() {
        // Anthropic：input_tokens 只算未缓存部分，分母要取「输入 + 缓存」中的较大者。
        val efficiency = sessionCacheEfficiency(
            listOf(StepUsageRow(index = 1, inputTokens = 2_000, cachedInputTokens = 8_000, outputTokens = 300)),
        )
        requireNotNull(efficiency)
        assertEquals(10_000L, efficiency.promptTokens)
        assertEquals(2_000L, efficiency.uncachedTokens)
        assertEquals(80, efficiency.hitPercent)
    }

    @Test
    fun totalsAccumulatePerRowBeforeComputingRatio() {
        val efficiency = sessionCacheEfficiency(
            listOf(
                StepUsageRow(index = 1, inputTokens = 4_000, cachedInputTokens = 0, outputTokens = 100),
                StepUsageRow(index = 2, inputTokens = 4_000, cachedInputTokens = 2_000, outputTokens = 100),
                StepUsageRow(index = 3, inputTokens = 2_000, cachedInputTokens = 2_000, outputTokens = 100),
            ),
        )
        requireNotNull(efficiency)
        assertEquals(10_000L, efficiency.promptTokens)
        assertEquals(4_000L, efficiency.cacheReadTokens)
        assertEquals(40, efficiency.hitPercent)
    }

    @Test
    fun cacheReadsNeverExceedReportedPrompt() {
        // 供应商偶发把缓存值报得比输入还大：命中率必须夹在 100%。
        val efficiency = sessionCacheEfficiency(
            listOf(StepUsageRow(index = 1, inputTokens = 100, cachedInputTokens = 900, outputTokens = 10)),
        )
        requireNotNull(efficiency)
        assertEquals(1_000L, efficiency.promptTokens)
        assertEquals(900L, efficiency.cacheReadTokens)
        assertEquals(90, efficiency.hitPercent)
        assertEquals(100L, efficiency.uncachedTokens)
    }

    @Test
    fun emptyOrZeroInputRowsYieldNull() {
        assertNull(sessionCacheEfficiency(emptyList()))
        assertNull(
            sessionCacheEfficiency(
                listOf(StepUsageRow(index = 1, inputTokens = 0, cachedInputTokens = 0, outputTokens = 700)),
            ),
        )
    }

    @Test
    fun rowsWithoutCacheReadsStillReportEfficiencyButFlagIt() {
        val efficiency = sessionCacheEfficiency(
            listOf(StepUsageRow(index = 1, inputTokens = 3_000, cachedInputTokens = 0, outputTokens = 200)),
        )
        requireNotNull(efficiency)
        assertEquals(0, efficiency.hitPercent)
        assertFalse(efficiency.hasCacheReads)
    }
}
