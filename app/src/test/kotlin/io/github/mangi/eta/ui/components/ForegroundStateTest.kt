package io.github.mangi.eta.ui.components

import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 前台判据只认 `RESUMED`：`CREATED`/`STARTED` 都算后台。
 *
 * `STARTED` 是最容易写错的一档——它包含「被别的 Activity 盖住但还可见」，
 * 那种状态下继续出帧、继续问内存，用户一个像素都看不到。
 */
class ForegroundStateTest {

    @Test
    fun resumedIsTheOnlyForegroundState() {
        assertTrue(isForegroundState(Lifecycle.State.RESUMED))
    }

    @Test
    fun startedIsTreatedAsBackground() {
        assertFalse(isForegroundState(Lifecycle.State.STARTED))
    }

    @Test
    fun createdIsTreatedAsBackground() {
        assertFalse(isForegroundState(Lifecycle.State.CREATED))
    }

    @Test
    fun destroyedIsTreatedAsBackground() {
        assertFalse(isForegroundState(Lifecycle.State.DESTROYED))
    }

    @Test
    fun initialStateIsTreatedAsBackground() {
        assertFalse(isForegroundState(Lifecycle.State.INITIALIZED))
    }
}
