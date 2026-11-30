package io.github.mangi.eta.agent.display

import android.view.View
import android.widget.FrameLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(io.github.mangi.eta.testsupport.EtaRobolectricTestRunner::class)
@Config(sdk = [36])
class VirtualScreenFloatWindowLifecycleTest {
    private fun get(name: String): Any? = VirtualScreenFloatWindow::class.java
        .getDeclaredField(name).apply { isAccessible = true }.get(VirtualScreenFloatWindow)

    private fun set(name: String, value: Any?) {
        VirtualScreenFloatWindow::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.set(VirtualScreenFloatWindow, value)
    }

    private fun hide() {
        VirtualScreenFloatWindow::class.java.getDeclaredMethod("hide")
            .apply { isAccessible = true }.invoke(VirtualScreenFloatWindow)
    }

    @After
    fun tearDown() = hide()

    @Test
    fun hideCancelsWindowJobsAndDropsQueuedTouchWithoutStoppingHost() {
        val window = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val hostJob = (get("scope") as CoroutineScope).coroutineContext[Job]!!
        val queue = Channel<JSONObject>(Channel.UNLIMITED)
        var delivered = 0
        queue.trySend(JSONObject().put("phase", "down"))
        val pump = window.launch(start = CoroutineStart.LAZY) { for (ignored in queue) delivered++ }
        set("windowScope", window)
        set("touchPump", queue)
        set("touchPumpJob", pump)

        hide()
        assertFalse(pump.start())

        assertEquals(0, delivered)
        assertTrue(queue.tryReceive().isFailure)
        assertFalse(window.coroutineContext[Job]!!.isActive)
        assertTrue(hostJob.isActive)
        assertNull(get("windowScope"))
        assertNull(get("touchPump"))
        assertNull(get("touchPumpJob"))
    }

    @Test
    fun hideClearsDetachedWindowAndImeReferencesAndIsIdempotent() {
        val context = RuntimeEnvironment.getApplication()
        set("rootView", FrameLayout(context))
        set("imeSinkView", View(context))
        set("imeBridgeOn", true)
        set("imeVisible", true)
        set("imeReassertAt", 100L)

        hide()
        hide()

        assertNull(get("rootView"))
        assertNull(get("surfaceView"))
        assertNull(get("imeSinkView"))
        assertEquals(false, get("imeBridgeOn"))
        assertEquals(false, get("imeVisible"))
        assertEquals(0L, get("imeReassertAt"))
    }
}
