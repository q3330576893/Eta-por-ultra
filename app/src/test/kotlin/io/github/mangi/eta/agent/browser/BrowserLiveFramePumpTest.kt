package io.github.mangi.eta.agent.browser

import android.graphics.Bitmap
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 取帧泵的节流、失败与 data URL 契约。 */
@RunWith(EtaRobolectricTestRunner::class)
class BrowserLiveFramePumpTest {

    @Test
    fun pausedPumpDoesNothing() = runBlocking {
        var now = 0L
        var captured = 0
        val pump = pump(now = { now }, capture = { captured++; bitmap() })
        pump.pause()
        assertNull(pump.tick())
        assertEquals(0, captured)
        pump.resume()
        val event = pump.tick()
        assertTrue(event is BrowserLiveEvent.FrameCaptured)
        assertEquals(1, captured)
    }

    @Test
    fun secondTickInsideMinIntervalIsSkipped() = runBlocking {
        var now = 1_000L
        val pump = pump(now = { now }, capture = { bitmap() })
        assertTrue(pump.tick() is BrowserLiveEvent.FrameCaptured)
        now += 100
        assertNull("最小间隔内的第二次 tick 应当被拦下", pump.tick())
        now += 500
        assertTrue(pump.tick() is BrowserLiveEvent.FrameCaptured)
    }

    @Test
    fun failedCaptureReportsFailureAndConsumesQuota() = runBlocking {
        var now = 0L
        var captured = 0
        val pump = pump(now = { now }, capture = { captured++; null })
        val event = pump.tick()
        assertEquals(BrowserLiveEvent.CaptureFailed(BrowserLiveFramePump.CAPTURE_FAILED_MESSAGE), event)
        assertEquals(1, captured)
        now += 100
        assertNull("失败也要占用节流窗口", pump.tick())
        assertEquals(1, captured)
    }

    @Test
    fun oversizedEncodeReportsFailureWithoutOverwritingLastFrame() = runBlocking {
        var now = 0L
        var failNext = false
        val pump = BrowserLiveFramePump(
            capture = { bitmap() },
            encode = { if (failNext) null else "data:image/jpeg;base64,AA" },
            nowMillis = { now },
        )
        assertTrue(pump.tick() is BrowserLiveEvent.FrameCaptured)
        val first = pump.lastDataUrl
        failNext = true
        now += 1_000
        val event = pump.tick()
        assertEquals(BrowserLiveEvent.CaptureFailed(BrowserLiveFramePump.ENCODE_FAILED_MESSAGE), event)
        assertEquals("编码失败时保留上一张成功帧", first, pump.lastDataUrl)
    }

    @Test
    fun successfulTickPublishesFrameWithEncodedSize() = runBlocking {
        var now = 42L
        val pump = pump(now = { now }, capture = { bitmap() })
        val event = pump.tick()
        assertTrue(event is BrowserLiveEvent.FrameCaptured)
        val frame = event as BrowserLiveEvent.FrameCaptured
        assertEquals(42L, frame.atEpochMs)
        assertEquals(pump.lastDataUrl?.length, frame.byteSize)
        assertEquals("data:image/jpeg;base64,AAAA", pump.lastDataUrl)
    }

    @Test
    fun resetAllowsAnImmediateCaptureAgain() = runBlocking {
        var now = 0L
        val pump = pump(now = { now }, capture = { bitmap() })
        assertTrue(pump.tick() is BrowserLiveEvent.FrameCaptured)
        pump.reset()
        assertNull(pump.lastDataUrl)
        assertTrue("reset 之后应立即放行", pump.tick() is BrowserLiveEvent.FrameCaptured)
    }

    private fun pump(now: () -> Long, capture: suspend () -> Bitmap?) = BrowserLiveFramePump(
        capture = capture,
        encode = { "data:image/jpeg;base64,AAAA" },
        nowMillis = now,
        throttle = BrowserFrameThrottle(minIntervalMs = 500L),
    )

    private fun bitmap(): Bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
}
