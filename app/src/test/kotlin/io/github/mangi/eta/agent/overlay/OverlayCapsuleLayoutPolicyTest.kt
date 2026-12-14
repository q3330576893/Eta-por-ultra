package io.github.mangi.eta.agent.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayCapsuleLayoutPolicyTest {

    @Test
    fun defaultPositionCentersHorizontallyBelowTopInset() {
        val pos = OverlayCapsuleLayoutPolicy.defaultPosition(
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
        )
        assertEquals(240, pos.xPx)
        assertEquals(100, pos.yPx)
        assertEquals(OverlayDockEdge.NONE, pos.dockEdge)
    }

    @Test
    fun settleSnapsToLeftOrRightEdgeWhenDraggedPastThreshold() {
        val left = OverlayCapsuleLayoutPolicy.settlePosition(
            rawXPx = -90,
            rawYPx = 500,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            collapsedHeightPx = 160,
            dockWindowWidthPx = 100,
            dockHeightPx = 140,
            dockTriggerPx = 60,
        )
        assertEquals(OverlayDockEdge.LEFT, left.dockEdge)
        assertEquals(0, left.xPx)

        val right = OverlayCapsuleLayoutPolicy.settlePosition(
            rawXPx = 560, // 560 + 600 - 1080 = 80 >= 60
            rawYPx = 500,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            collapsedHeightPx = 160,
            dockWindowWidthPx = 100,
            dockHeightPx = 140,
            dockTriggerPx = 60,
        )
        assertEquals(OverlayDockEdge.RIGHT, right.dockEdge)
        assertEquals(980, right.xPx)
    }

    @Test
    fun undockRestoresFullWindowInsideScreen() {
        val dockedRight = OverlayCapsulePosition(xPx = 980, yPx = 700, dockEdge = OverlayDockEdge.RIGHT)
        val restored = OverlayCapsuleLayoutPolicy.undockPosition(
            dockedPosition = dockedRight,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            collapsedHeightPx = 160,
            edgeMarginPx = 16,
        )
        assertEquals(OverlayDockEdge.NONE, restored.dockEdge)
        assertEquals(464, restored.xPx)
        assertEquals(700, restored.yPx)
    }

    @Test
    fun expansionDirectionSwitchesUpwardNearBottomAndKeepsBoundsSafe() {
        assertFalse(
            OverlayCapsuleLayoutPolicy.shouldExpandUpward(
                anchorYPx = 120,
                collapsedHeightPx = 160,
                expandedHeightPx = 900,
                screenHeightPx = 2400,
                bottomInsetPx = 80,
            )
        )
        assertTrue(
            OverlayCapsuleLayoutPolicy.shouldExpandUpward(
                anchorYPx = 1800,
                collapsedHeightPx = 160,
                expandedHeightPx = 900,
                screenHeightPx = 2400,
                bottomInsetPx = 80,
            )
        )
        val topY = OverlayCapsuleLayoutPolicy.expandedWindowTopY(
            anchorYPx = 2000,
            collapsedHeightPx = 160,
            expandedHeightPx = 900,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            expandUpward = true,
        )
        assertEquals(1260, topY)
        assertTrue(topY >= 100)
        assertTrue(topY + 900 <= 2400 - 80)
    }

    @Test
    fun normalizedRoundTripPreservesRelativePositionAcrossSizes() {
        val original = OverlayCapsulePosition(xPx = 240, yPx = 1200, dockEdge = OverlayDockEdge.NONE)
        val norm = OverlayCapsuleLayoutPolicy.toNormalized(
            position = original,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            collapsedHeightPx = 160,
        )
        assertEquals(0.5f, norm.xFraction, 0.01f)
        val landscape = OverlayCapsuleLayoutPolicy.fromNormalized(
            normalized = norm,
            screenWidthPx = 2400,
            screenHeightPx = 1080,
            topInsetPx = 40,
            bottomInsetPx = 40,
            windowWidthPx = 600,
            collapsedHeightPx = 160,
            dockWindowWidthPx = 100,
            dockHeightPx = 140,
        )
        assertEquals(900, landscape.xPx)
        assertEquals(OverlayDockEdge.NONE, landscape.dockEdge)
    }

    // ── 本地补充：移植需求第 5 条要求覆盖、但上游测试未直接断言的两个边界 ──────────────

    @Test
    fun clampDragPositionNeverLeavesScreenSafeArea() {
        val topLeft = OverlayCapsuleLayoutPolicy.clampDragPosition(
            rawXPx = -500,
            rawYPx = -500,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            windowHeightPx = 160,
        )
        assertEquals(0, topLeft.xPx)
        assertEquals(100, topLeft.yPx)
        assertEquals(OverlayDockEdge.NONE, topLeft.dockEdge)

        val bottomRight = OverlayCapsuleLayoutPolicy.clampDragPosition(
            rawXPx = 2000,
            rawYPx = 3000,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            windowHeightPx = 160,
        )
        assertEquals(480, bottomRight.xPx)
        assertEquals(2160, bottomRight.yPx)
    }

    @Test
    fun dragOvershootIsCappedSoDockTriggerStaysReachable() {
        val overshoot = 72
        val left = OverlayCapsuleLayoutPolicy.clampDragPosition(
            rawXPx = -500,
            rawYPx = 500,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            windowHeightPx = 160,
            allowEdgeOvershootPx = overshoot,
        )
        assertEquals(-overshoot, left.xPx)

        val right = OverlayCapsuleLayoutPolicy.clampDragPosition(
            rawXPx = 2000,
            rawYPx = 500,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            windowHeightPx = 160,
            allowEdgeOvershootPx = overshoot,
        )
        assertEquals(1080 - 600 + overshoot, right.xPx)
    }

    @Test
    fun settleBelowDockThresholdKeepsCapsuleFloating() {
        val left = OverlayCapsuleLayoutPolicy.settlePosition(
            rawXPx = -40,
            rawYPx = 500,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            collapsedHeightPx = 160,
            dockWindowWidthPx = 100,
            dockHeightPx = 140,
            dockTriggerPx = 60,
        )
        assertEquals(OverlayDockEdge.NONE, left.dockEdge)
        assertEquals(0, left.xPx)

        val noDockWhenDisabled = OverlayCapsuleLayoutPolicy.settlePosition(
            rawXPx = -400,
            rawYPx = 500,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            collapsedHeightPx = 160,
            dockWindowWidthPx = 100,
            dockHeightPx = 140,
            dockTriggerPx = 60,
            canDock = false,
        )
        assertEquals(OverlayDockEdge.NONE, noDockWhenDisabled.dockEdge)
    }

    @Test
    fun dockedTabLeavesClickableMarginForUnderlyingButtons() {
        // 左停靠还原后必须离屏幕左边缘至少 edgeMarginPx，让底层页面的按钮重新可点。
        val leftRestored = OverlayCapsuleLayoutPolicy.undockPosition(
            dockedPosition = OverlayCapsulePosition(xPx = 0, yPx = 700, dockEdge = OverlayDockEdge.LEFT),
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            collapsedHeightPx = 160,
            edgeMarginPx = 16,
        )
        assertEquals(16, leftRestored.xPx)

        // 右停靠还原后窗口右边缘同样留出 edgeMarginPx。
        val rightRestored = OverlayCapsuleLayoutPolicy.undockPosition(
            dockedPosition = OverlayCapsulePosition(xPx = 980, yPx = 700, dockEdge = OverlayDockEdge.RIGHT),
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            collapsedHeightPx = 160,
            edgeMarginPx = 16,
        )
        assertEquals(1080 - 600 - 16, rightRestored.xPx)

        // 窄屏（窗口已占满宽度）时也不能退化成负坐标，否则贴边耳会盖住底层按钮。
        val narrow = OverlayCapsuleLayoutPolicy.undockPosition(
            dockedPosition = OverlayCapsulePosition(xPx = 0, yPx = 700, dockEdge = OverlayDockEdge.LEFT),
            screenWidthPx = 600,
            screenHeightPx = 2400,
            topInsetPx = 100,
            bottomInsetPx = 80,
            windowWidthPx = 600,
            collapsedHeightPx = 160,
            edgeMarginPx = 16,
        )
        assertEquals(16, narrow.xPx)
        assertTrue(narrow.xPx >= 0)
    }
}
