package io.github.mangi.eta.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionStepUsageTest {

    @Test
    fun rowsSkipStreamingPlaceholdersWithoutAnyNumbers() {
        val rows = stepUsageRows(
            listOf(
                TokenUsageUi(contextTokens = 900, systemPromptTokens = 120),
                TokenUsageUi(inputTokens = 1_200, outputTokens = 300),
                TokenUsageUi(inputTokens = 1_800, cachedTokens = 400, outputTokens = 250),
            ),
        )
        assertEquals(2, rows.size)
        assertEquals(1, rows[0].index)
        assertEquals(1_200L, rows[0].inputTokens)
        assertEquals(0L, rows[0].cachedInputTokens)
        assertEquals(2, rows[1].index)
        assertEquals(400L, rows[1].cachedInputTokens)
        assertEquals(2_050L, rows[1].totalTokens)
    }

    @Test
    fun negativeProviderValuesAreClampedInsteadOfPropagating() {
        val rows = stepUsageRows(listOf(TokenUsageUi(inputTokens = -5, outputTokens = 10)))
        assertEquals(1, rows.size)
        assertEquals(0L, rows[0].inputTokens)
        assertEquals(10L, rows[0].outputTokens)
    }

    @Test
    fun totalsAccumulateEveryStepAndReportVisibility() {
        val rows = stepUsageRows(
            listOf(
                TokenUsageUi(inputTokens = 1_000, cachedTokens = 200, outputTokens = 100),
                TokenUsageUi(inputTokens = 2_000, cachedTokens = 800, outputTokens = 400),
            ),
        )
        val totals = stepUsageTotals(rows)
        assertEquals(2, totals.steps)
        assertEquals(3_000L, totals.inputTokens)
        assertEquals(1_000L, totals.cachedInputTokens)
        assertEquals(500L, totals.outputTokens)
        assertEquals(3_500L, totals.totalTokens)
        assertTrue(totals.hasUsage)
        assertFalse(stepUsageTotals(emptyList()).hasUsage)
    }

    @Test
    fun totalsSaturateInsteadOfWrappingIntoNegative() {
        val rows = listOf(
            StepUsageRow(1, Long.MAX_VALUE - 5, 0, 0),
            StepUsageRow(2, 100, 0, 0),
        )
        val totals = stepUsageTotals(rows)
        assertEquals(Long.MAX_VALUE, totals.inputTokens)
        assertTrue(totals.totalTokens > 0)
    }

    @Test
    fun recentRowsKeepOnlyTheTailAndStayOrdered() {
        val rows = (1..12).map { StepUsageRow(it, it.toLong(), 0, 0) }
        val visible = recentStepRows(rows, limit = 8)
        assertEquals(8, visible.size)
        assertEquals(5, visible.first().index)
        assertEquals(12, visible.last().index)
        assertEquals(rows, recentStepRows(rows, limit = 0))
    }

    @Test
    fun compactTokensMatchesTheChipFormattingForLongValues() {
        assertEquals("0", compactStepTokens(0))
        assertEquals("999", compactStepTokens(999))
        assertEquals("1.2K", compactStepTokens(1_200))
        assertEquals("99.4K", compactStepTokens(99_400))
        assertEquals("100K", compactStepTokens(100_400))
        assertEquals("1M", compactStepTokens(1_000_000))
        assertEquals("2.5M", compactStepTokens(2_500_000))
    }
}
