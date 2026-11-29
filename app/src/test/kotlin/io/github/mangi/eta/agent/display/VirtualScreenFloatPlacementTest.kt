package io.github.mangi.eta.agent.display

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA14/D1 回归：虚拟屏悬浮窗纯几何层（锚点投影/捕获/钳制/环境并集）。
 * 全部为纯 JVM 计算，无 Android 依赖。
 */
class VirtualScreenFloatPlacementTest {

    private val bounds = VirtualScreenFloatPlacement.Rect(0, 0, 1080, 2400)
    private val bars = VirtualScreenFloatPlacement.Insets(left = 0, top = 96, right = 0, bottom = 48)
    private val cutout = VirtualScreenFloatPlacement.Insets(left = 0, top = 120, right = 0, bottom = 0)
    private val env = VirtualScreenFloatPlacement.environment(bounds, bars, cutout)
    private val size = VirtualScreenFloatPlacement.Size(320, 240)

    @Test
    fun environmentUnionsBarsAndCutoutRatherThanAdding() {
        // systemBars top=96 与 cutout top=120 取并集（max），而不是叠加 216。
        assertEquals(120, env.safe.top)
        // Rect.bottom 是坐标：2400-48=2352（可用高度 2256），不是 48。
        assertEquals(2352, env.safe.bottom)
        assertEquals(bounds.left, env.safe.left)
        assertEquals(bounds.right, env.safe.right)
    }

    @Test
    fun imeIntersectsVisibleRect() {
        val ime = VirtualScreenFloatPlacement.Insets(top = 0, bottom = 900)
        val withIme = VirtualScreenFloatPlacement.environment(bounds, bars, cutout, ime)
        assertEquals(2400 - 900, withIme.visible.bottom)
        assertEquals(env.safe.top, withIme.visible.top)
    }

    @Test
    fun anchorFractionClampsNonFiniteValues() {
        assertEquals(0.5f, VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.LEFT, Float.NaN).normalized().fraction)
        assertEquals(1f, VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.RIGHT, 2f).normalized().fraction)
        assertEquals(0f, VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.LEFT, -1f).normalized().fraction)
    }

    @Test
    fun projectPlacesLeftAnchorAtSafeLeftAndRightAnchorFlushRight() {
        val left = VirtualScreenFloatPlacement.project(
            VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.LEFT, 0f), env.safe, size)
        assertEquals(env.safe.left, left.x)
        assertEquals(env.safe.top, left.y)

        val right = VirtualScreenFloatPlacement.project(
            VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.RIGHT, 1f), env.safe, size)
        assertEquals(env.safe.right - size.width, right.x)
        assertEquals(env.safe.bottom - size.height, right.y)
    }

    @Test
    fun captureRecoversAnchorFromProjectedPoint() {
        val anchor = VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.RIGHT, 0.75f)
        val projected = VirtualScreenFloatPlacement.project(anchor, env.safe, size)
        val captured = VirtualScreenFloatPlacement.capture(projected, env.safe, size)
        assertEquals(anchor, captured)
    }

    @Test
    fun capturePicksNearestSideFromPoint() {
        val nearLeft = VirtualScreenFloatPlacement.capture(
            VirtualScreenFloatPlacement.Point(env.safe.left + 10, env.safe.top), env.safe, size)
        assertEquals(VirtualScreenFloatPlacement.Side.LEFT, nearLeft.side)
        val nearRight = VirtualScreenFloatPlacement.capture(
            VirtualScreenFloatPlacement.Point(env.safe.right - 10, env.safe.top), env.safe, size)
        assertEquals(VirtualScreenFloatPlacement.Side.RIGHT, nearRight.side)
    }

    @Test
    fun zeroTravelKeepsFallbackFraction() {
        // safe 高度恰好等于窗口高度：travel=0，fraction 信息无从恢复，保留 fallback。
        val tiny = VirtualScreenFloatPlacement.Rect(0, 0, 1080, 120 + size.height)
        val smallEnv = VirtualScreenFloatPlacement.environment(tiny, VirtualScreenFloatPlacement.Insets(top = 120), VirtualScreenFloatPlacement.Insets())
        val fallback = VirtualScreenFloatPlacement.Anchor(VirtualScreenFloatPlacement.Side.LEFT, 0.4f)
        val captured = VirtualScreenFloatPlacement.capture(
            VirtualScreenFloatPlacement.Point(0, smallEnv.safe.top), smallEnv.safe, size, fallback)
        assertEquals(0.4f, captured.fraction)
    }

    @Test
    fun controllerMigratesLegacyPixelToAnchorOnceMeasured() {
        val store = RecordingStore()
        val controller = VirtualScreenFloatPlacement.Controller(store, legacyX = 200, legacyY = 400)
        // bounds 未到：无 environment 可用，位置未定义。
        assertNull(controller.position(size))
        // bounds 先到、窗口未测量：返回 legacy 直通位置（不迁移、不落盘、不生成锚点）。
        controller.update(env, isMeasured = false)
        assertEquals(200, controller.position(size)!!.x)
        assertNull(controller.anchor)
        assertEquals(0, store.writes.size)
        // 两者齐备：legacy 像素迁移为 v2 锚点并落盘一次。
        controller.update(env, isMeasured = true)
        val position = controller.position(size)
        assertTrue(position != null)
        assertTrue(controller.anchor != null)
        assertEquals("迁移锚点必须落盘一次", 1, store.writes.size)
        // 落盘后再次 position 不再改写。
        controller.position(size)
        assertEquals(1, store.writes.size)
    }

    @Test
    fun draggingWritesOnlyOnFinishAndLocksSideWhenAsked() {
        val store = RecordingStore()
        val controller = VirtualScreenFloatPlacement.Controller(store, legacyX = 200, legacyY = 400)
        controller.update(env, isMeasured = true)
        val start = controller.position(size)!!
        assertTrue(controller.beginDrag(size))
        val moved = controller.dragBy(500, 0)!!
        assertTrue("拖拽预览必须跟着移动", moved.x > start.x)
        assertEquals("拖拽过程不落盘", 1, store.writes.size)
        controller.cancelDrag()
        assertEquals("取消拖拽不落盘", 1, store.writes.size)

        assertTrue(controller.beginDrag(size))
        val locked = controller.dragBy(500, 300, lockSide = true)!!
        controller.finishDrag()
        assertEquals("完成拖拽才落盘", 2, store.writes.size)
        assertEquals(VirtualScreenFloatPlacement.Side.LEFT, controller.anchor?.side)
        assertTrue(locked.x >= 0)
    }

    @Test
    fun boundsChangeCancelsInFlightDragWithoutWriting() {
        val store = RecordingStore()
        val controller = VirtualScreenFloatPlacement.Controller(store, legacyX = 200, legacyY = 400)
        controller.update(env, isMeasured = true)
        controller.beginDrag(size)
        val rotated = VirtualScreenFloatPlacement.environment(
            VirtualScreenFloatPlacement.Rect(0, 0, 2400, 1080), bars, cutout)
        controller.update(rotated, isMeasured = true)
        assertFalse(controller.dragging)
        assertEquals(1, store.writes.size)
    }

    @Test
    fun resetTombstoneKeepsLegacyUntilMeasuredBounds() {
        val store = RecordingStore()
        val controller = VirtualScreenFloatPlacement.Controller(store, legacyX = 800, legacyY = 1600)
        controller.update(env, isMeasured = true)
        controller.reset()
        assertNull(controller.anchor)
        assertTrue(store.resetRequested)
        // reset 后 bounds 未变且已测量：legacy 16/120 立即迁移为 v2 锚点。
        val position = controller.position(size)
        assertTrue(position != null)
        assertTrue(controller.anchor != null)
    }

    @Test
    fun resetPendingStoreForcesFreshLegacyOrigin() {
        val store = RecordingStore(resetPending = true)
        val controller = VirtualScreenFloatPlacement.Controller(store, legacyX = 800, legacyY = 1600)
        controller.update(env, isMeasured = true)
        val position = controller.position(size)!!
        // RESET tombstone (16,120) 迁移为 v2 锚点后投影：LEFT 侧 x 吸附 safe.left=0，fraction=0 → y=120。
        assertEquals(0, position.x)
        assertEquals(120, position.y)
    }

    private class RecordingStore(resetPending: Boolean = false) : VirtualScreenFloatPlacement.Store {
        var writes = mutableListOf<VirtualScreenFloatPlacement.Anchor>()
        var resetRequested = false
        private var stored: VirtualScreenFloatPlacement.Anchor? = null
        private val pending = resetPending

        override fun read(): VirtualScreenFloatPlacement.Anchor? = stored
        override fun write(anchor: VirtualScreenFloatPlacement.Anchor) {
            writes.add(anchor)
            stored = anchor
        }
        override fun reset() {
            resetRequested = true
            stored = null
        }
        override fun resetPending(): Boolean = pending
    }
}
