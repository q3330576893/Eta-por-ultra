package io.github.mangi.eta.agent.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryPreviewTest {
    @Test
    fun completeEntriesIncludeTheirActualSeparators() {
        val plan = MemoryPreview.plan(
            MemoryPreview.splitEntries("ab\n\nc"),
            MemoryBudgetSnapshot.of(7, MemoryFixedSegment("heading", 2)),
        )

        assertEquals("ab\n\nc", plan.injectedBody)
        assertEquals(7, plan.usedChars)
        assertEquals(2, plan.included.size)
        assertFalse(plan.truncated)
    }

    @Test
    fun firstExcludedEntryAlsoExcludesLaterSmallerEntries() {
        val plan = MemoryPreview.plan(
            MemoryPreview.splitEntries("first\n\n" + "x".repeat(20) + "\n\na"),
            MemoryBudgetSnapshot.of(10),
            clipOversizedFirstEntry = true,
        )

        assertEquals("first", plan.injectedBody)
        assertEquals(5, plan.usedChars)
        assertEquals(listOf(MemoryExcludedRange(2, 3)), plan.excludedRanges)
        assertEquals(0, plan.oversizedInjectedChars)
    }

    @Test
    fun oversizedEntryReportsTheRenderedPrefixRatherThanTheAvailableLimit() {
        val plan = MemoryPreview.plan(
            MemoryPreview.splitEntries("abc😀tail"),
            MemoryBudgetSnapshot.of(6, MemoryFixedSegment("heading", 2)),
            clipOversizedFirstEntry = true,
        )
        val report = plan.toReport()

        assertEquals(4, plan.availableChars)
        assertEquals("abc", plan.injectedBody)
        assertEquals(3, report.oversizedInjectedChars)
        assertEquals(5, report.usedChars)
        assertEquals(1, report.remainingChars)
        assertTrue(report.oversizedClipped)
        assertEquals(0, report.includedCount)
        assertEquals(1, report.excludedCount)
    }

    @Test
    fun surrogatePairWithOnlyOneAvailableCodeUnitIsEntirelyExcluded() {
        val plan = MemoryPreview.plan(
            MemoryPreview.splitEntries("😀tail"),
            MemoryBudgetSnapshot.of(3, MemoryFixedSegment("heading", 2)),
            clipOversizedFirstEntry = true,
        )

        assertEquals("", plan.injectedBody)
        assertEquals(0, plan.oversizedInjectedChars)
        assertEquals(2, plan.usedChars)
        assertFalse(plan.toReport().oversizedClipped)
        assertTrue(plan.truncated)
    }

    @Test
    fun fixedReservationStaysUnavailableEvenWhenNotRendered() {
        val plan = MemoryPreview.plan(
            MemoryPreview.splitEntries("123456789"),
            MemoryBudgetSnapshot.of(10, MemoryFixedSegment("heading", 3)),
            clipOversizedFirstEntry = true,
            fixedInjectedChars = 0,
        )

        assertEquals("1234567", plan.injectedBody)
        assertEquals(7, plan.usedChars)
        assertEquals(0, plan.toReport().fixedInjectedChars)
        assertEquals(3, plan.toReport().reservedUnusedChars)
    }

    @Test
    fun fixedSegmentsOverBudgetExcludeEveryEntryWithoutNegativeUsage() {
        val plan = MemoryPreview.plan(
            MemoryPreview.splitEntries("body"),
            MemoryBudgetSnapshot.of(2, MemoryFixedSegment("heading", 4)),
            clipOversizedFirstEntry = true,
        )

        assertEquals("", plan.injectedBody)
        assertEquals(4, plan.usedChars)
        assertEquals(0, plan.remainingChars)
        assertEquals(0, plan.oversizedInjectedChars)
        assertEquals(listOf(MemoryExcludedRange(1, 1)), plan.excludedRanges)
    }

    @Test
    fun excludedPreviewLinesDoNotSplitSurrogatePairsEither() {
        val text = "a".repeat(119) + "😀tail\n" + "b".repeat(119) + "😀end"
        val report = MemoryPreview.plan(
            MemoryPreview.splitEntries(text),
            MemoryBudgetSnapshot.of(0),
        ).toReport()

        assertEquals("a".repeat(119), report.excludedPreviews.single().headLine)
        assertEquals("b".repeat(119), report.excludedPreviews.single().tailLine)
    }

    @Test
    fun unicodePrefixPreservesWholeSurrogatePairsAtEveryBoundary() {
        val value = "中😀文🚀"
        val expected = listOf("", "中", "中", "中😀", "中😀文", "中😀文", value)
        expected.forEachIndexed { limit, prefix -> assertEquals(prefix, unicodePrefix(value, limit)) }
        assertEquals("", unicodePrefix(value, -1))
        assertEquals(value, unicodePrefix(value, 100))
    }
}
