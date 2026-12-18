package io.github.mangi.eta.agent.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StepUsageLedgerTest {

    @Test
    fun stepIndexesStartAtOneAndIncrease() {
        val ledger = StepUsageLedger()

        assertEquals(1, ledger.beginStep("first"))
        assertEquals(2, ledger.beginStep("second"))
        assertEquals(3, ledger.beginStep("third"))
    }

    @Test
    fun stepLabelIsPreserved() {
        val ledger = StepUsageLedger()

        val index = ledger.beginStep("tool:web_search")
        ledger.recordUsage(index, 10, 0, 5)

        val step = ledger.summary().steps.single()
        assertEquals("tool:web_search", step.label)
        assertEquals(index, step.index)
    }

    @Test
    fun recordUsageOverwritesEstimateAndClearsEstimatedFlag() {
        val ledger = StepUsageLedger()
        val index = ledger.beginStep("model call")

        ledger.recordEstimate(index, approximateChars = 400)
        assertTrue(ledger.summary().steps.single().estimated)
        assertEquals(100L, ledger.summary().steps.single().outputTokens)

        ledger.recordUsage(index, inputTokens = 1200, cachedInputTokens = 300, outputTokens = 90)

        val step = ledger.summary().steps.single()
        assertFalse(step.estimated)
        assertEquals(1200L, step.inputTokens)
        assertEquals(300L, step.cachedInputTokens)
        assertEquals(90L, step.outputTokens)
        assertEquals(1290L, step.totalTokens)
    }

    @Test
    fun estimateAfterRealUsageDoesNotOverwrite() {
        val ledger = StepUsageLedger()
        val index = ledger.beginStep("model call")

        ledger.recordUsage(index, 500, 0, 60)
        ledger.recordEstimate(index, approximateChars = 4000)

        val step = ledger.summary().steps.single()
        assertEquals(60L, step.outputTokens)
        assertFalse(step.estimated)
    }

    @Test
    fun estimatedStepsAreCounted() {
        val ledger = StepUsageLedger()
        val first = ledger.beginStep("estimated")
        val second = ledger.beginStep("real")
        val third = ledger.beginStep("estimated too")

        ledger.recordEstimate(first, 8)
        ledger.recordUsage(second, 100, 0, 10)
        ledger.recordEstimate(third, 4)

        val summary = ledger.summary()
        assertEquals(3, summary.steps.size)
        assertEquals(2, summary.estimatedSteps)
        // 8 字符 -> 2，真实 10，4 字符 -> 1。
        assertEquals(13L, summary.outputTokens)
    }

    @Test
    fun summaryAggregatesEachStepTotal() {
        val ledger = StepUsageLedger()
        val first = ledger.beginStep("step 1")
        val second = ledger.beginStep("step 2")

        ledger.recordUsage(first, inputTokens = 1000, cachedInputTokens = 200, outputTokens = 100)
        ledger.recordUsage(second, inputTokens = 2000, cachedInputTokens = 500, outputTokens = 300)

        val summary = ledger.summary()
        assertEquals(3000L, summary.inputTokens)
        assertEquals(700L, summary.cachedInputTokens)
        assertEquals(400L, summary.outputTokens)
        assertEquals(3400L, summary.totalTokens)
        assertEquals(3400L, summary.steps.sumOf { it.totalTokens })
    }

    @Test
    fun stepsBeyondMaxStepsDropOldest() {
        val ledger = StepUsageLedger(maxSteps = 3)

        repeat(5) { ledger.beginStep("step $it") }
        ledger.recordUsage(5, 10, 0, 1)

        val summary = ledger.summary()
        assertEquals(3, summary.steps.size)
        assertEquals(listOf(3, 4, 5), summary.steps.map { it.index })
        assertEquals(listOf("step 2", "step 3", "step 4"), summary.steps.map { it.label })
    }

    @Test
    fun maxStepsKeepsNewestStepOnlyWhenCapacityIsOne() {
        val ledger = StepUsageLedger(maxSteps = 1)

        ledger.beginStep("dropped")
        val kept = ledger.beginStep("kept")

        assertEquals(1, ledger.stepCount())
        assertEquals(kept, ledger.summary().steps.single().index)
        assertEquals("kept", ledger.summary().steps.single().label)
    }

    @Test
    fun negativeValuesAreClampedToZero() {
        val ledger = StepUsageLedger()
        val index = ledger.beginStep("negative")

        ledger.recordUsage(index, inputTokens = -100, cachedInputTokens = -50, outputTokens = -10)
        ledger.recordEstimate(index, approximateChars = -400)

        val summary = ledger.summary()
        val step = summary.steps.single()
        assertEquals(0L, step.inputTokens)
        assertEquals(0L, step.cachedInputTokens)
        assertEquals(0L, step.outputTokens)
        assertEquals(0L, step.totalTokens)
        assertEquals(0L, summary.totalTokens)
    }

    @Test
    fun charEstimateRoundsUp() {
        val ledger = StepUsageLedger()
        val one = ledger.beginStep("1 char")
        val four = ledger.beginStep("4 chars")
        val five = ledger.beginStep("5 chars")

        ledger.recordEstimate(one, 1)
        ledger.recordEstimate(four, 4)
        ledger.recordEstimate(five, 5)

        val steps = ledger.summary().steps
        assertEquals(1L, steps[0].outputTokens)
        assertEquals(1L, steps[1].outputTokens)
        assertEquals(2L, steps[2].outputTokens)
        assertEquals(4L, ledger.summary().outputTokens)
    }

    @Test
    fun zeroCharsProduceZeroTokens() {
        val ledger = StepUsageLedger()
        val index = ledger.beginStep("empty")

        ledger.recordEstimate(index, approximateChars = 0)

        val step = ledger.summary().steps.single()
        assertEquals(0L, step.outputTokens)
        assertEquals(0L, step.totalTokens)
    }

    @Test
    fun resetClearsStepsAndRestartsIndexes() {
        val ledger = StepUsageLedger()
        val index = ledger.beginStep("before reset")
        ledger.recordUsage(index, 100, 20, 30)
        ledger.markCompleted(index)

        ledger.reset()

        val summary = ledger.summary()
        assertTrue(summary.steps.isEmpty())
        assertEquals(0, ledger.stepCount())
        assertEquals(0L, summary.inputTokens)
        assertEquals(0L, summary.cachedInputTokens)
        assertEquals(0L, summary.outputTokens)
        assertEquals(0L, summary.totalTokens)
        assertEquals(0, summary.estimatedSteps)
        assertEquals(1, ledger.beginStep("after reset"))
    }

    @Test
    fun markCompletedKeepsUsage() {
        val ledger = StepUsageLedger()
        val index = ledger.beginStep("completed step")

        ledger.recordUsage(index, 700, 100, 70)
        ledger.markCompleted(index)

        val step = ledger.summary().steps.single()
        assertTrue(ledger.isCompleted(index))
        assertEquals(700L, step.inputTokens)
        assertEquals(70L, step.outputTokens)
        assertEquals(770L, step.totalTokens)
        assertEquals(770L, ledger.summary().totalTokens)
    }

    @Test
    fun largeValuesAccumulateWithoutOverflow() {
        val ledger = StepUsageLedger()
        val first = ledger.beginStep("3e9 #1")
        val second = ledger.beginStep("3e9 #2")

        ledger.recordUsage(first, 3_000_000_000L, 0L, 3_000_000_000L)
        ledger.recordUsage(second, 3_000_000_000L, 0L, 3_000_000_000L)

        val summary = ledger.summary()
        assertEquals(6_000_000_000L, summary.inputTokens)
        assertEquals(6_000_000_000L, summary.outputTokens)
        assertEquals(12_000_000_000L, summary.totalTokens)
    }

    @Test
    fun intMaxValuesAccumulateAsLong() {
        val ledger = StepUsageLedger()
        val first = ledger.beginStep("int max #1")
        val second = ledger.beginStep("int max #2")

        // 两次 Int.MAX_VALUE 相加会溢出 Int，但 Long 里是 4294967294。
        ledger.recordUsage(first, Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
        ledger.recordUsage(second, Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)

        val summary = ledger.summary()
        assertEquals(4_294_967_294L, summary.inputTokens)
        assertEquals(4_294_967_294L, summary.cachedInputTokens)
        assertEquals(4_294_967_294L, summary.outputTokens)
        assertEquals(8_589_934_588L, summary.totalTokens)
    }

    @Test
    fun emptyLedgerSummaryIsAllZeroes() {
        val summary = StepUsageLedger().summary()

        assertTrue(summary.steps.isEmpty())
        assertEquals(0L, summary.inputTokens)
        assertEquals(0L, summary.cachedInputTokens)
        assertEquals(0L, summary.outputTokens)
        assertEquals(0L, summary.totalTokens)
        assertEquals(0, summary.estimatedSteps)
    }

    @Test
    fun summaryStepsFollowStepOrder() {
        val ledger = StepUsageLedger()

        val first = ledger.beginStep("alpha")
        val second = ledger.beginStep("beta")
        val third = ledger.beginStep("gamma")
        ledger.recordUsage(second, 1, 0, 1)
        ledger.recordUsage(first, 1, 0, 1)
        ledger.recordUsage(third, 1, 0, 1)

        val steps = ledger.summary().steps
        assertEquals(listOf(1, 2, 3), steps.map { it.index })
        assertEquals(listOf("alpha", "beta", "gamma"), steps.map { it.label })
    }

    @Test
    fun unknownIndexIsIgnored() {
        val ledger = StepUsageLedger(maxSteps = 2)

        ledger.beginStep("kept")
        ledger.beginStep("evicted")
        ledger.beginStep("newest")
        // 1 号已被容量策略丢弃，写入应被静默忽略。
        ledger.recordUsage(1, 9999, 0, 9999)
        ledger.recordEstimate(1, 4000)
        ledger.markCompleted(1)

        val summary = ledger.summary()
        assertEquals(listOf(2, 3), summary.steps.map { it.index })
        assertEquals(0L, summary.totalTokens)
        assertFalse(ledger.isCompleted(1))
        assertFalse(ledger.isCompleted(999))
    }

    @Test
    fun cachedInputTokensAreExcludedFromTotal() {
        val ledger = StepUsageLedger()
        val index = ledger.beginStep("cached")

        ledger.recordUsage(index, inputTokens = 1000, cachedInputTokens = 800, outputTokens = 200)

        val step = ledger.summary().steps.single()
        assertEquals(800L, step.cachedInputTokens)
        assertEquals(1200L, step.totalTokens)
        assertEquals(1000L, ledger.summary().inputTokens)
        assertEquals(1200L, ledger.summary().totalTokens)
    }

    @Test
    fun estimatedFlagIsPerStep() {
        val ledger = StepUsageLedger()
        val estimated = ledger.beginStep("estimated")
        val real = ledger.beginStep("real")

        ledger.recordEstimate(estimated, 400)
        ledger.recordUsage(real, 10, 0, 10)

        val steps = ledger.summary().steps
        assertTrue(steps[0].estimated)
        assertFalse(steps[1].estimated)
    }
}
