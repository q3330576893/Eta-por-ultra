package io.github.mangi.eta.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import java.io.ByteArrayOutputStream

/** 聊天页实时画面：信封解析、下采样倍率与 base64 解码契约。 */
@RunWith(EtaRobolectricTestRunner::class)
class LiveScreenFrameDecoderTest {

    @Test
    fun sampleSizeKeepsSmallFramesUntouched() {
        assertEquals(1, LiveScreenFrameDecoder.sampleSizeFor(720))
        assertEquals(1, LiveScreenFrameDecoder.sampleSizeFor(480))
    }

    @Test
    fun sampleSizeHalvesUntilItFitsThePreviewWidth() {
        assertEquals(2, LiveScreenFrameDecoder.sampleSizeFor(1_080))
        assertEquals(4, LiveScreenFrameDecoder.sampleSizeFor(2_880))
        assertEquals(1, LiveScreenFrameDecoder.sampleSizeFor(0))
        assertEquals(1, LiveScreenFrameDecoder.sampleSizeFor(1_440, maxWidth = 0))
    }

    @Test
    fun frameReferenceReadsFirstImageOfASuccessfulEnvelope() {
        val envelope = """{"ok":true,"frameId":42,"images":[{"reference":"data:image/jpeg;base64,AAAA"}]}"""
        assertEquals("data:image/jpeg;base64,AAAA", LiveScreenFrameDecoder.frameReference(envelope))
        assertEquals(42L, LiveScreenFrameDecoder.frameId(envelope))
    }

    @Test
    fun frameReferenceIgnoresFailedOrImagelessEnvelopes() {
        assertNull(LiveScreenFrameDecoder.frameReference("""{"ok":false,"message":"停用"}"""))
        assertNull(LiveScreenFrameDecoder.frameReference("""{"ok":true,"images":[]}"""))
        assertNull(LiveScreenFrameDecoder.frameReference("not json"))
        assertNull(LiveScreenFrameDecoder.frameReference(null))
        assertEquals(0L, LiveScreenFrameDecoder.frameId("not json"))
    }

    @Test
    fun decodeRejectsBlankAndGarbagePayloads() {
        assertNull(LiveScreenFrameDecoder.decode(null))
        assertNull(LiveScreenFrameDecoder.decode(""))
        assertNull(LiveScreenFrameDecoder.decode("data:image/jpeg;base64,"))
        // Robolectric 的 BitmapFactory 是替身，任意非空字节都可能解出占位位图；
        // 这里只锁定「空载荷不解码」这一条可验证契约，真机上的坏帧由 runCatching 兜底。
    }

    @Test
    fun decodeAcceptsPlainBase64AndDataUrls() {
        val bytes = jpegBytes(width = 40, height = 20)
        val plain = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val decoded = LiveScreenFrameDecoder.decode(plain)
        assertEquals(40, decoded?.width)
        assertEquals(20, decoded?.height)

        val asDataUrl = LiveScreenFrameDecoder.decode("data:image/jpeg;base64,$plain")
        assertEquals(40, asDataUrl?.width)
    }

    @Test
    fun decodeDownsamplesWideFrames() {
        val bytes = jpegBytes(width = 1_600, height = 800)
        val decoded = LiveScreenFrameDecoder.decode(
            "data:image/jpeg;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}",
            maxWidth = 720,
        )
        assertTrue("宽 ${decoded?.width} 应被下采样", (decoded?.width ?: 0) <= 720)
    }

    private fun jpegBytes(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(24, 32, 48))
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
            out.toByteArray()
        }
    }
}
