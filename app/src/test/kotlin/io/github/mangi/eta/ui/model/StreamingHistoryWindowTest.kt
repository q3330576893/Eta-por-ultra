package io.github.mangi.eta.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingHistoryWindowTest {

    @Test
    fun emptyHistoryReturnsEmptyWindow() {
        assertEquals(HistoryWindow(0, 0, 0), windowFor(total = 0, visibleCount = 20, anchorIndex = 0, pageSize = 20))
        assertEquals(HistoryWindow(0, 0, 0), windowFor(total = -5, visibleCount = 20, anchorIndex = 99, pageSize = 20))
    }

    @Test
    fun windowBoundsStayInsideTotal() {
        val totals = listOf(1, 2, 7, 50, 1000)
        for (total in totals) {
            val anchors = listOf(-100, 0, total / 2, total - 1, total + 100)
            val pageSizes = listOf(-1, 0, 1, 3, 128, 10000)
            val visibleCounts = listOf(-1, 0, 1, 7, 10000)
            for (anchor in anchors) {
                for (pageSize in pageSizes) {
                    for (visibleCount in visibleCounts) {
                        val window = windowFor(total, visibleCount, anchor, pageSize)
                        assertEquals(total, window.total)
                        assertTrue("startIndex >= 0", window.startIndex >= 0)
                        assertTrue("endIndex <= total", window.endIndex <= total)
                        assertTrue("startIndex <= endIndex", window.startIndex <= window.endIndex)
                    }
                }
            }
        }
    }

    @Test
    fun anchorIsAlwaysInsideWindow() {
        for (total in listOf(1, 2, 7, 50, 1000)) {
            for (anchor in 0 until total step maxOf(1, total / 17)) {
                for (pageSize in listOf(1, 3, 20, 128, 10000)) {
                    for (visibleCount in listOf(1, 7, 20, 10000)) {
                        val window = windowFor(total, visibleCount, anchor, pageSize)
                        assertTrue(
                            "anchor $anchor missing from ${window.startIndex}..${window.endIndex} (total=$total)",
                            window.startIndex <= anchor && anchor < window.endIndex,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun streamingGrowthDoesNotMoveAnchor() {
        val before = windowFor(total = 100, visibleCount = 20, anchorIndex = 50, pageSize = 20)
        val after = windowFor(total = 140, visibleCount = 20, anchorIndex = 50, pageSize = 20)

        assertEquals(40, before.startIndex)
        assertEquals(before.startIndex, after.startIndex)
        assertEquals(50 - before.startIndex, 50 - after.startIndex)
        assertTrue(after.startIndex <= 50 && 50 < after.endIndex)
    }

    @Test
    fun streamingGrowthKeepsStartStableEvenWhenEarlierWindowWasClipped() {
        val before = windowFor(total = 55, visibleCount = 20, anchorIndex = 50, pageSize = 20)
        val after = windowFor(total = 70, visibleCount = 20, anchorIndex = 50, pageSize = 20)

        assertEquals(40, before.startIndex)
        assertEquals(40, after.startIndex)
        assertEquals(55, before.endIndex)
        assertEquals(60, after.endIndex)
    }

    @Test
    fun pageSizeLargerThanTotalCoversWholeHistory() {
        val window = windowFor(total = 5, visibleCount = 3, anchorIndex = 2, pageSize = 100)

        assertEquals(HistoryWindow(startIndex = 0, endIndex = 5, total = 5), window)
    }

    @Test
    fun anchorIsClampedAtBothEnds() {
        assertEquals(
            windowFor(total = 10, visibleCount = 4, anchorIndex = 0, pageSize = 4),
            windowFor(total = 10, visibleCount = 4, anchorIndex = -99, pageSize = 4),
        )
        assertEquals(
            windowFor(total = 10, visibleCount = 4, anchorIndex = 9, pageSize = 4),
            windowFor(total = 10, visibleCount = 4, anchorIndex = 999, pageSize = 4),
        )
    }

    @Test
    fun nonPositiveSizesAreNormalized() {
        assertEquals(
            windowFor(total = 10, visibleCount = 4, anchorIndex = 5, pageSize = 1),
            windowFor(total = 10, visibleCount = 4, anchorIndex = 5, pageSize = 0),
        )
        assertEquals(
            windowFor(total = 10, visibleCount = 1, anchorIndex = 5, pageSize = 3),
            windowFor(total = 10, visibleCount = 0, anchorIndex = 5, pageSize = 3),
        )
    }

    @Test
    fun startIndexIsPageAligned() {
        for (anchor in 0 until 97) {
            val window = windowFor(total = 97, visibleCount = 10, anchorIndex = anchor, pageSize = 16)
            assertEquals(0, window.startIndex % 16)
        }
    }

    @Test
    fun visibleCountLargerThanTotalStillReturnsBoundedWindow() {
        val window = windowFor(total = 5, visibleCount = 1000, anchorIndex = 4, pageSize = 3)

        assertEquals(5, window.total)
        assertTrue(window.startIndex >= 0)
        assertTrue(window.endIndex <= 5)
        assertTrue(window.startIndex <= 4 && 4 < window.endIndex)
    }
}
