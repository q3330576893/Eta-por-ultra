package io.github.mangi.eta.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** [resolveLiveScreenPlacement] 的纯 JVM 用例：无 Robolectric，无 Android 依赖。 */
class LiveScreenTakeoverPlacementTest {
    @Test
    fun width599dpSelectsPhoneAboveInput() {
        assertEquals(
            LiveScreenTakeoverPlacement.PHONE_ABOVE_INPUT,
            resolveLiveScreenPlacement(screenWidthDp = 599, screenHeightDp = 800),
        )
    }

    @Test
    fun width600dpSelectsTabletSide() {
        assertEquals(
            LiveScreenTakeoverPlacement.TABLET_SIDE,
            resolveLiveScreenPlacement(screenWidthDp = 600, screenHeightDp = 800),
        )
    }

    @Test
    fun phonePortraitWindowSelectsPhoneAboveInput() {
        assertEquals(
            LiveScreenTakeoverPlacement.PHONE_ABOVE_INPUT,
            resolveLiveScreenPlacement(screenWidthDp = 390, screenHeightDp = 844),
        )
    }

    @Test
    fun tabletLandscapeWindowSelectsTabletSide() {
        assertEquals(
            LiveScreenTakeoverPlacement.TABLET_SIDE,
            resolveLiveScreenPlacement(screenWidthDp = 1280, screenHeightDp = 800),
        )
    }

    @Test
    fun heightDoesNotAffectPlacement() {
        assertEquals(
            LiveScreenTakeoverPlacement.PHONE_ABOVE_INPUT,
            resolveLiveScreenPlacement(screenWidthDp = 599, screenHeightDp = 2400),
        )
        assertEquals(
            LiveScreenTakeoverPlacement.TABLET_SIDE,
            resolveLiveScreenPlacement(screenWidthDp = 600, screenHeightDp = 400),
        )
    }
}
