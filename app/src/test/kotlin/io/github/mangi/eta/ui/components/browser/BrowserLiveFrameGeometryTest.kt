package io.github.mangi.eta.ui.components.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 纯 JVM (JUnit4) 测试：只覆盖帧的「摆放」与「什么时候没有帧」。
 *
 * 刻意不碰 Robolectric，也不碰 [android.graphics.Bitmap] / [android.util.Base64]：
 * - [fitBrowserFrame] 是纯算术，入参出参都是普通数字，断言可以精确到 0.001；
 * - [decodeBrowserFrame] 只测它的**拒绝分支**（null / 空串 / 非图片前缀 / 坏 base64 /
 *   超大载荷），这些分支在 Android 类被真正调用之前就已经返回 null，JVM 上可判定；
 * 真正的解码与绘制交给设备/插桩测试，JVM 层不假装覆盖。
 */
class BrowserLiveFrameGeometryTest {

    // ── fitBrowserFrame：等比缩放居中 ──────────────────────────────────────

    @Test
    fun `width limited frame fills the width and centers vertically`() {
        // 1280×720 进 640×640：宽度先贴边（0.5），高度 360，上下各留 140。
        val geometry = fitBrowserFrame(
            sourceWidth = 1280,
            sourceHeight = 720,
            targetWidth = 640f,
            targetHeight = 640f,
        )

        assertGeometry(left = 0f, top = 140f, width = 640f, height = 360f, actual = geometry)
    }

    @Test
    fun `height limited frame fills the height and centers horizontally`() {
        // 720×1280 进 640×640：高度先贴边（0.5），宽度 360，左右各留 140。
        val geometry = fitBrowserFrame(
            sourceWidth = 720,
            sourceHeight = 1280,
            targetWidth = 640f,
            targetHeight = 640f,
        )

        assertGeometry(left = 140f, top = 0f, width = 360f, height = 640f, actual = geometry)
    }

    @Test
    fun `frame with the same aspect ratio as the target covers it exactly`() {
        val geometry = fitBrowserFrame(
            sourceWidth = 400,
            sourceHeight = 300,
            targetWidth = 400f,
            targetHeight = 300f,
        )

        // 缩放比 1：没有留白，也不该出现 -0.0 之类的负零。
        assertGeometry(left = 0f, top = 0f, width = 400f, height = 300f, actual = geometry)
    }

    @Test
    fun `upscaled frame keeps the short edge centered`() {
        // 100×50 进 300×300：放大 3 倍，宽度贴边 300，高度 150，上下各留 75。
        val geometry = fitBrowserFrame(
            sourceWidth = 100,
            sourceHeight = 50,
            targetWidth = 300f,
            targetHeight = 300f,
        )

        assertGeometry(left = 0f, top = 75f, width = 300f, height = 150f, actual = geometry)
    }

    @Test
    fun `square source in a tall target is centered on both sides`() {
        // 50×50 进 200×400：放大 4 倍，左右无留白，上下各留 100。
        val geometry = fitBrowserFrame(
            sourceWidth = 50,
            sourceHeight = 50,
            targetWidth = 200f,
            targetHeight = 400f,
        )

        assertGeometry(left = 0f, top = 100f, width = 200f, height = 200f, actual = geometry)
    }

    @Test
    fun `zero source width yields empty geometry`() {
        assertEmptyGeometry(
            fitBrowserFrame(sourceWidth = 0, sourceHeight = 720, targetWidth = 640f, targetHeight = 640f),
        )
    }

    @Test
    fun `negative source height yields empty geometry`() {
        assertEmptyGeometry(
            fitBrowserFrame(sourceWidth = 1280, sourceHeight = -1, targetWidth = 640f, targetHeight = 640f),
        )
    }

    @Test
    fun `zero target width yields empty geometry`() {
        assertEmptyGeometry(
            fitBrowserFrame(sourceWidth = 1280, sourceHeight = 720, targetWidth = 0f, targetHeight = 640f),
        )
    }

    @Test
    fun `zero target height yields empty geometry`() {
        assertEmptyGeometry(
            fitBrowserFrame(sourceWidth = 1280, sourceHeight = 720, targetWidth = 640f, targetHeight = 0f),
        )
    }

    @Test
    fun `non finite target yields empty geometry instead of NaN`() {
        // 布局还没量出来时约束可能是 NaN/无穷；这时给全零，不让 NaN 流进 Canvas。
        assertEmptyGeometry(
            fitBrowserFrame(
                sourceWidth = 1280,
                sourceHeight = 720,
                targetWidth = Float.NaN,
                targetHeight = 640f,
            ),
        )
        assertEmptyGeometry(
            fitBrowserFrame(
                sourceWidth = 1280,
                sourceHeight = 720,
                targetWidth = 640f,
                targetHeight = Float.POSITIVE_INFINITY,
            ),
        )
    }

    // ── decodeBrowserFrame：拒绝分支（无帧） ──────────────────────────────

    @Test
    fun `null data url has no frame`() {
        assertNull(decodeBrowserFrame(null))
    }

    @Test
    fun `blank data url has no frame`() {
        assertNull(decodeBrowserFrame(""))
        assertNull(decodeBrowserFrame("   "))
    }

    @Test
    fun `non image prefix is rejected`() {
        // text/plain 即使 base64 合法也不算浏览器帧。
        assertNull(decodeBrowserFrame("data:text/plain;base64,AA=="))
    }

    @Test
    fun `image prefix with extra parameters is rejected`() {
        // 只认 `data:image/png;base64,` 这种精确前缀，带 charset 参数的不在约定里。
        assertNull(decodeBrowserFrame("data:image/png;charset=utf-8;base64,AA=="))
    }

    @Test
    fun `corrupted base64 is rejected`() {
        assertNull(decodeBrowserFrame("data:image/png;base64,!!!!not-base64!!!!"))
        assertNull(decodeBrowserFrame("data:image/jpeg;base64,@@@"))
    }

    @Test
    fun `empty payload after the marker is rejected`() {
        assertNull(decodeBrowserFrame("data:image/png;base64,"))
        assertNull(decodeBrowserFrame("data:image/webp;base64,   "))
    }

    @Test
    fun `oversized payload is rejected before decoding`() {
        // 9MB 的编码串已经超过 4MB 原始字节这条硬线的两倍上界，解码前就该被丢掉。
        val payload = "A".repeat(9 * 1024 * 1024)
        assertNull(decodeBrowserFrame("data:image/png;base64,$payload"))
    }

    // ── 断言辅助 ──────────────────────────────────────────────────────────

    private fun assertGeometry(
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        actual: BrowserLiveFrameGeometry,
    ) {
        assertEquals(left, actual.left, TOLERANCE)
        assertEquals(top, actual.top, TOLERANCE)
        assertEquals(width, actual.width, TOLERANCE)
        assertEquals(height, actual.height, TOLERANCE)
    }

    private fun assertEmptyGeometry(actual: BrowserLiveFrameGeometry) {
        // 全零：调用方画 0×0 等于不画，不会抛异常也不会留下半张图。
        assertGeometry(left = 0f, top = 0f, width = 0f, height = 0f, actual = actual)
    }

    private companion object {
        /** 几何只做乘除，0.001px 的误差足够区分「居中」与「贴边」。 */
        const val TOLERANCE: Float = 0.001f
    }
}
