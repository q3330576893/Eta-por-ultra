package io.github.mangi.eta.agent.overlay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 顶部视觉位仲裁的回归测试：悬浮胶囊、顶栏胶囊与系统流体云通知同一时间只能有一方占用。
 * 上游用窗口快照 + GuiControlCoordinator 实现，本地 fork 没有那套设施，改由纯状态仲裁。
 */
class UiPresenceArbiterTest {

    @Before
    fun setUp() {
        UiPresenceArbiter.reset()
    }

    @Test
    fun topBarCapsulesHideWhileFloatingCapsuleOwnsTheSpace() {
        assertTrue(UiPresenceArbiter.canShowTopBarCapsules())
        assertTrue(UiPresenceArbiter.allowsPromotedLiveUpdate())

        val token = Any()
        UiPresenceArbiter.acquire(EphemeralUiOwner.FLOATING_CAPSULE, token)

        assertFalse(UiPresenceArbiter.canShowTopBarCapsules())
        assertFalse(UiPresenceArbiter.allowsPromotedLiveUpdate())

        UiPresenceArbiter.release(EphemeralUiOwner.FLOATING_CAPSULE, token)
        assertTrue(UiPresenceArbiter.canShowTopBarCapsules())
        assertTrue(UiPresenceArbiter.allowsPromotedLiveUpdate())
    }

    @Test
    fun staleDetachDoesNotReleaseTheNewOwner() {
        val oldToken = Any()
        UiPresenceArbiter.acquire(EphemeralUiOwner.FLOATING_CAPSULE, oldToken)
        val newToken = Any()
        UiPresenceArbiter.acquire(EphemeralUiOwner.RESULT_CARD, newToken)

        // 旧窗口的 onViewDetached 迟到，不能把结果卡的占用清掉。
        UiPresenceArbiter.release(EphemeralUiOwner.FLOATING_CAPSULE, oldToken)
        assertFalse(UiPresenceArbiter.canShowTopBarCapsules())
        assertFalse(UiPresenceArbiter.allowsPromotedLiveUpdate())

        UiPresenceArbiter.release(EphemeralUiOwner.RESULT_CARD, newToken)
        assertTrue(UiPresenceArbiter.canShowTopBarCapsules())
    }

    @Test
    fun resultCardBeatsFloatingCapsuleForTopBarSpace() {
        UiPresenceArbiter.acquire(EphemeralUiOwner.FLOATING_CAPSULE, Any())
        UiPresenceArbiter.acquire(EphemeralUiOwner.RESULT_CARD, Any())
        assertFalse(UiPresenceArbiter.canShowTopBarCapsules())
        assertFalse(UiPresenceArbiter.allowsPromotedLiveUpdate())
    }

    @Test
    fun lockScreenAndVirtualScreenSuppressEveryCapsule() {
        UiPresenceArbiter.setLockScreenRedacted(true)
        assertFalse(UiPresenceArbiter.canShowTopBarCapsules())
        assertFalse(UiPresenceArbiter.canShowFloatingCapsule())
        assertFalse(UiPresenceArbiter.allowsPromotedLiveUpdate())

        UiPresenceArbiter.setLockScreenRedacted(false)
        UiPresenceArbiter.setVirtualScreenActive(true)
        assertFalse(UiPresenceArbiter.canShowTopBarCapsules())
        assertFalse(UiPresenceArbiter.allowsPromotedLiveUpdate())
    }

    @Test
    fun everyUpstreamSevenConditionSuppressesPromotedLiveUpdate() {
        assertTrue(UiPresenceArbiter.allowsPromotedLiveUpdate())
        assertTrue(
            AgentOverlayVisibilityPolicy.shouldSuppressLiveUpdate(
                capsuleVisible = false,
                resultCardVisible = false,
                virtualDisplayActive = false,
                hasActiveGuiOwner = false,
                allActiveRunsSilent = false,
                targetRunUsedGuiOverlay = false,
                targetRunFinalizing = false,
            ).not(),
        )

        assertTrue(
            AgentOverlayVisibilityPolicy.shouldSuppressLiveUpdate(
                capsuleVisible = true,
                resultCardVisible = false,
                virtualDisplayActive = false,
                hasActiveGuiOwner = false,
                allActiveRunsSilent = false,
                targetRunUsedGuiOverlay = false,
                targetRunFinalizing = false,
            ),
        )
        assertTrue(
            AgentOverlayVisibilityPolicy.shouldSuppressLiveUpdate(
                capsuleVisible = false,
                resultCardVisible = true,
                virtualDisplayActive = false,
                hasActiveGuiOwner = false,
                allActiveRunsSilent = false,
                targetRunUsedGuiOverlay = false,
                targetRunFinalizing = false,
            ),
        )
        assertTrue(
            AgentOverlayVisibilityPolicy.shouldSuppressLiveUpdate(
                capsuleVisible = false,
                resultCardVisible = false,
                virtualDisplayActive = true,
                hasActiveGuiOwner = false,
                allActiveRunsSilent = false,
                targetRunUsedGuiOverlay = false,
                targetRunFinalizing = false,
            ),
        )
        assertTrue(
            AgentOverlayVisibilityPolicy.shouldSuppressLiveUpdate(
                capsuleVisible = false,
                resultCardVisible = false,
                virtualDisplayActive = false,
                hasActiveGuiOwner = true,
                allActiveRunsSilent = false,
                targetRunUsedGuiOverlay = false,
                targetRunFinalizing = false,
            ),
        )
        assertTrue(
            AgentOverlayVisibilityPolicy.shouldSuppressLiveUpdate(
                capsuleVisible = false,
                resultCardVisible = false,
                virtualDisplayActive = false,
                hasActiveGuiOwner = false,
                allActiveRunsSilent = true,
                targetRunUsedGuiOverlay = false,
                targetRunFinalizing = false,
            ),
        )
        assertTrue(
            AgentOverlayVisibilityPolicy.shouldSuppressLiveUpdate(
                capsuleVisible = false,
                resultCardVisible = false,
                virtualDisplayActive = false,
                hasActiveGuiOwner = false,
                allActiveRunsSilent = false,
                targetRunUsedGuiOverlay = true,
                targetRunFinalizing = false,
            ),
        )
        assertTrue(
            AgentOverlayVisibilityPolicy.shouldSuppressLiveUpdate(
                capsuleVisible = false,
                resultCardVisible = false,
                virtualDisplayActive = false,
                hasActiveGuiOwner = false,
                allActiveRunsSilent = false,
                targetRunUsedGuiOverlay = false,
                targetRunFinalizing = true,
            ),
        )
    }
}
