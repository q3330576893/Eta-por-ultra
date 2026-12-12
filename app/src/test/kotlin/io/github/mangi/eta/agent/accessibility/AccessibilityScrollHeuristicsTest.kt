package io.github.mangi.eta.agent.accessibility

import io.github.mangi.eta.agent.device.ScrollDirection
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * 锚点位移推断是从无障碍服务里搬出来的纯逻辑；这里只覆盖列表位移与样本不足两类分支。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36])
class AccessibilityScrollHeuristicsTest {

    @Test
    fun verticalTwoConsistentAnchorsInferPositiveDownDelta() {
        val before = listOf(
            ScrollAnchor("k1", 120, 100),
            ScrollAnchor("k2", 300, 200),
        )
        val after = listOf(
            ScrollAnchor("k1", 120, 70),
            ScrollAnchor("k2", 300, 170),
        )
        val delta = AccessibilityScrollHeuristics.inferScrollAnchorDelta(before, after, ScrollDirection.DOWN)
        assertEquals(30, delta)
    }

    @Test
    fun singleAnchorIsInsufficientAndReturnsNull() {
        val before = listOf(ScrollAnchor("k1", 120, 100))
        val after = listOf(ScrollAnchor("k1", 120, 70))
        assertNull(
            AccessibilityScrollHeuristics.inferScrollAnchorDelta(before, after, ScrollDirection.DOWN),
        )
    }
}
