package io.github.mangi.eta.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LiveScreenTakeoverPolicy] 的纯 JVM 用例：JUnit4，无 Robolectric、无 Android 类、无协程调度器。
 *
 * 覆盖不可用、用户收起、600dp 阈值两侧、streaming / idle 文案切换、active 标志，
 * 以及 visible 与 active 的组合。
 */
class LiveScreenTakeoverHostTest {
    private fun resolve(
        available: Boolean = true,
        sessionActive: Boolean = false,
        userCollapsed: Boolean = false,
        screenWidthDp: Float = 390f,
        screenHeightDp: Float = 844f,
        streaming: Boolean = false,
        title: String = "实时查看手机屏幕",
        streamingHint: String = "画面实时同步中，点击画面即可接管",
        idleHint: String = "灵屏空闲，点击进入手动接管",
    ): LiveScreenTakeoverState = LiveScreenTakeoverPolicy.resolve(
        available = available,
        sessionActive = sessionActive,
        userCollapsed = userCollapsed,
        screenWidthDp = screenWidthDp,
        screenHeightDp = screenHeightDp,
        streaming = streaming,
        title = title,
        streamingHint = streamingHint,
        idleHint = idleHint,
    )

    @Test
    fun unavailableHidesPanelEvenWhenSessionActive() {
        val state = resolve(available = false, sessionActive = true, streaming = true)

        assertFalse(state.visible)
        // active 只由会话与收起状态决定，不随 available 变化；宿主看 visible，不会用它渲染。
        assertTrue(state.active)
    }

    @Test
    fun userCollapsedHidesPanelAndDropsTakeoverFlag() {
        val state = resolve(sessionActive = true, userCollapsed = true, screenWidthDp = 900f)

        assertFalse(state.visible)
        assertFalse(state.active)
    }

    @Test
    fun widthBelow600dpKeepsPanelAboveInput() {
        val state = resolve(screenWidthDp = 599f, screenHeightDp = 1000f)

        assertTrue(state.visible)
        assertEquals(LiveScreenTakeoverPlacement.PHONE_ABOVE_INPUT, state.placement)
    }

    @Test
    fun widthAt600dpMovesPanelToTabletSide() {
        assertEquals(
            LiveScreenTakeoverPlacement.TABLET_SIDE,
            resolve(screenWidthDp = 600f, screenHeightDp = 1000f).placement,
        )
        assertEquals(
            LiveScreenTakeoverPlacement.TABLET_SIDE,
            resolve(screenWidthDp = 1280f, screenHeightDp = 800f).placement,
        )
    }

    @Test
    fun tabletPlacementIsResolvedEvenWhenPanelHidden() {
        val state = resolve(available = false, screenWidthDp = 720f, screenHeightDp = 560f)

        assertFalse(state.visible)
        assertEquals(LiveScreenTakeoverPlacement.TABLET_SIDE, state.placement)
    }

    @Test
    fun streamingSwitchesHintToStreamingText() {
        val state = resolve(streaming = true, sessionActive = true)

        assertEquals("画面实时同步中，点击画面即可接管", state.hint)
    }

    @Test
    fun idleSwitchesHintToIdleText() {
        val state = resolve(streaming = false)

        assertEquals("灵屏空闲，点击进入手动接管", state.hint)
    }

    @Test
    fun streamingDoesNotAffectVisibilityOrTakeoverFlag() {
        val streaming = resolve(streaming = true, sessionActive = true)
        val idle = resolve(streaming = false, sessionActive = true)

        assertTrue(streaming.visible)
        assertEquals(streaming.visible, idle.visible)
        assertTrue(streaming.active)
        assertEquals(streaming.active, idle.active)
        assertEquals(streaming.placement, idle.placement)
    }

    @Test
    fun activeFollowsSessionAndCollapseState() {
        assertTrue(resolve(sessionActive = true).active)
        assertFalse(resolve(sessionActive = false).active)
        assertFalse(resolve(sessionActive = true, userCollapsed = true).active)
    }

    @Test
    fun visibleAndActiveCombineIndependently() {
        // 可用 + 会话活跃 → 显示且接管中。
        val takeover = resolve(available = true, sessionActive = true)
        assertTrue(takeover.visible)
        assertTrue(takeover.active)

        // 可用 + 无会话 → 显示但未接管，面板充当「点击进入接管」入口。
        val idleEntry = resolve(available = true, sessionActive = false)
        assertTrue(idleEntry.visible)
        assertFalse(idleEntry.active)

        // 不可用 / 用户收起 → 不显示；active 只反映会话是否在接管。
        assertFalse(resolve(available = false, sessionActive = false).visible)
        assertFalse(resolve(available = true, userCollapsed = true, sessionActive = false).visible)
    }

    @Test
    fun titlePassesThroughUnchanged() {
        assertEquals("会话 A 的灵屏", resolve(title = "会话 A 的灵屏").title)
    }

    @Test
    fun fractionalWindowWidthRoundsToNearestDp() {
        assertEquals(
            LiveScreenTakeoverPlacement.PHONE_ABOVE_INPUT,
            resolve(screenWidthDp = 599.4f).placement,
        )
        assertEquals(
            LiveScreenTakeoverPlacement.TABLET_SIDE,
            resolve(screenWidthDp = 599.6f).placement,
        )
    }
}
