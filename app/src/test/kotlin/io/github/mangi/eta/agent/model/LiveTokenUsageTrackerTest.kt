package io.github.mangi.eta.agent.model

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTokenUsageTrackerTest {

    @Test
    fun initialSnapshotIsZero() {
        val tracker = LiveTokenUsageTracker()

        assertEquals(LiveTokenUsage(0L, 0L, 0L, 0L), tracker.snapshot())
        assertEquals(LiveTokenUsage.ZERO, tracker.current)
    }

    @Test
    fun reportedUsageAccumulatesAcrossUpdates() {
        val tracker = LiveTokenUsageTracker()

        val first = tracker.update(promptTokens = 100L, completionTokens = 20L, approximateChars = 0)
        assertEquals(100L, first.inputTokens)
        assertEquals(20L, first.outputTokens)
        assertEquals(120L, first.totalTokens)

        // Non-null usage wins: approximateChars must not be added on top.
        val second = tracker.update(promptTokens = 50L, completionTokens = 30L, approximateChars = 9999)
        assertEquals(150L, second.inputTokens)
        assertEquals(50L, second.outputTokens)
        assertEquals(200L, second.totalTokens)
    }

    @Test
    fun nullUsageFallsBackToCharacterEstimate() {
        val tracker = LiveTokenUsageTracker()

        val usage = tracker.update(promptTokens = null, completionTokens = null, approximateChars = 400)

        assertEquals(0L, usage.inputTokens)
        assertEquals(100L, usage.outputTokens)
        assertEquals(100L, usage.totalTokens)
        assertEquals(0L, usage.cachedInputTokens)
    }

    @Test
    fun characterEstimateRoundsUpAndTreatsNegativeCharsAsZero() {
        val tracker = LiveTokenUsageTracker()

        assertEquals(1L, tracker.update(null, null, 1).totalTokens)
        assertEquals(3L, tracker.update(null, null, 5).totalTokens) // +ceil(5 / 4) = +2
        assertEquals(3L, tracker.update(null, null, -8).totalTokens) // negative chars -> 0

        assertEquals(0L, LiveTokenUsageTracker.estimateTokens(0))
        assertEquals(1L, LiveTokenUsageTracker.estimateTokens(4))
        assertEquals(2L, LiveTokenUsageTracker.estimateTokens(5))
        assertEquals(0L, LiveTokenUsageTracker.estimateTokens(-1))
    }

    @Test
    fun negativeReportedValuesAreClampedToZero() {
        val tracker = LiveTokenUsageTracker()

        val usage = tracker.update(promptTokens = -100L, completionTokens = -50L, approximateChars = 0)

        assertEquals(0L, usage.inputTokens)
        assertEquals(0L, usage.outputTokens)
        assertEquals(0L, usage.totalTokens)

        val after = tracker.update(promptTokens = -1L, completionTokens = 10L, approximateChars = 0)
        assertEquals(0L, after.inputTokens)
        assertEquals(10L, after.outputTokens)
        assertEquals(10L, after.totalTokens)
    }

    @Test
    fun partialUsageUsesCharacterFallbackForTheMissingSide() {
        val tracker = LiveTokenUsageTracker()

        val missingPrompt = tracker.update(promptTokens = null, completionTokens = 50L, approximateChars = 40)
        assertEquals(10L, missingPrompt.inputTokens)
        assertEquals(50L, missingPrompt.outputTokens)
        assertEquals(60L, missingPrompt.totalTokens)

        val missingCompletion = tracker.update(promptTokens = 100L, completionTokens = null, approximateChars = 40)
        assertEquals(110L, missingCompletion.inputTokens)
        assertEquals(60L, missingCompletion.outputTokens)
        assertEquals(170L, missingCompletion.totalTokens)
    }

    @Test
    fun cachedInputTokensAreSubsetAndDoNotInflateTotal() {
        val tracker = LiveTokenUsageTracker()
        tracker.update(promptTokens = 100L, completionTokens = 25L, approximateChars = 0)

        val usage = tracker.recordCachedInputTokens(60L)

        assertEquals(60L, usage.cachedInputTokens)
        assertEquals(100L, usage.inputTokens)
        assertEquals(125L, usage.totalTokens)
        assertTrue(usage.cachedInputTokens <= usage.inputTokens)

        assertEquals(60L, tracker.recordCachedInputTokens(-5L).cachedInputTokens) // negative -> 0
    }

    @Test
    fun resetClearsAllAccumulatedValues() {
        val tracker = LiveTokenUsageTracker()
        tracker.update(promptTokens = 100L, completionTokens = 20L, approximateChars = 0)
        tracker.recordCachedInputTokens(60L)

        tracker.reset()

        assertEquals(LiveTokenUsage(0L, 0L, 0L, 0L), tracker.snapshot())
        assertEquals(5L, tracker.update(promptTokens = 3L, completionTokens = 2L, approximateChars = 0).totalTokens)
    }

    @Test
    fun totalIsAlwaysInputPlusOutput() {
        val tracker = LiveTokenUsageTracker()
        val updates = listOf(
            tracker.update(10L, 5L, 0),
            tracker.update(null, null, 13),
            tracker.update(7L, null, 8),
            tracker.update(null, 4L, 100),
        )

        for (usage in updates) {
            assertEquals(usage.inputTokens + usage.outputTokens, usage.totalTokens)
            assertTrue(usage.inputTokens >= 0L)
            assertTrue(usage.outputTokens >= 0L)
            assertTrue(usage.cachedInputTokens >= 0L)
        }
    }

    @Test
    fun concurrentUpdatesAreLostUpdateFree() {
        val tracker = LiveTokenUsageTracker()
        val threads = 8
        val iterations = 500
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val futures = (0 until threads).map {
                pool.submit {
                    start.await()
                    repeat(iterations) { tracker.update(promptTokens = 1L, completionTokens = 1L, approximateChars = 0) }
                }
            }
            start.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }

        val usage = tracker.snapshot()
        assertEquals(threads.toLong() * iterations, usage.inputTokens)
        assertEquals(threads.toLong() * iterations, usage.outputTokens)
        assertEquals(threads.toLong() * iterations * 2, usage.totalTokens)
    }
}
