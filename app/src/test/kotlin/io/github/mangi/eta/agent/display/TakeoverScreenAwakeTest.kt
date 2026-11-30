package io.github.mangi.eta.agent.display

import android.app.Activity
import android.app.Application
import android.view.WindowManager
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class TakeoverScreenAwakeTest {
    @Test
    fun disablingAnExistingWindowClearsOnlyTheKeepScreenOnFlagAndCanBeReenabled() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val window = controller.get().window
            val keepOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            val unrelated = WindowManager.LayoutParams.FLAG_SECURE
            window.addFlags(unrelated)
            applyTakeoverScreenAwake(window, true)
            assertEquals(keepOn, window.attributes.flags and keepOn)
            applyTakeoverScreenAwake(window, false)
            assertEquals(0, window.attributes.flags and keepOn)
            assertEquals(unrelated, window.attributes.flags and unrelated)
            applyTakeoverScreenAwake(window, false)
            applyTakeoverScreenAwake(window, true)
            assertEquals(keepOn, window.attributes.flags and keepOn)
            assertEquals(unrelated, window.attributes.flags and unrelated)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
