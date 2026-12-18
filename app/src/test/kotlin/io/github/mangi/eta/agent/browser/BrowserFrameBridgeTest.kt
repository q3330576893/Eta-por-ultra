package io.github.mangi.eta.agent.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Base64
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 帧桥接层的 JVM 测试：编码预算、抓帧节流、变化签名。
 *
 * `android.graphics.Bitmap` 在纯 JVM 上是 stub，这里和仓库里的截图测试一样走 Robolectric 的
 * native graphics 模式（[GraphicsMode.Mode.NATIVE]），`createBitmap` / `compress` / `getPixels`
 * 都是真实实现。[EtaRobolectricTestRunner] 会在没有 native runtime 的平台上 skip 整类用例。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrowserFrameBridgeTest {

    // ---------- BrowserFrameEncoder ----------

    @Test
    fun encodeReturnsNullForNullAndRecycledBitmap() {
        assertNull(BrowserFrameEncoder.encode(null))

        val recycled = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        recycled.recycle()
        assertNull(BrowserFrameEncoder.encode(recycled))
    }

    @Test
    fun encodeReturnsNullForZeroSizedBitmap() {
        val zeroWidth = bitmapWithDeclaredSize(width = 0, height = 4)
        val zeroHeight = bitmapWithDeclaredSize(width = 4, height = 0)
        assumeTrue(
            "当前平台的 Bitmap 无法把尺寸改写为 0（mWidth/mHeight 不存在），跳过零尺寸分支",
            zeroWidth != null && zeroHeight != null,
        )
        try {
            assertNull("宽为 0 的帧没有可编码内容", BrowserFrameEncoder.encode(zeroWidth!!))
            assertNull("高为 0 的帧没有可编码内容", BrowserFrameEncoder.encode(zeroHeight!!))
        } finally {
            zeroWidth?.recycle()
            zeroHeight?.recycle()
        }
    }

    @Test
    fun encodeProducesDecodableJpegDataUrl() {
        val bitmap = solidBitmap(width = 32, height = 32, color = Color.rgb(30, 120, 200))
        try {
            val dataUrl = BrowserFrameEncoder.encode(bitmap)
            assertNotNull("正常小图应当编码成功", dataUrl)
            assertTrue(
                "前缀必须是 decodeBrowserFrame 白名单里的 jpeg 前缀",
                dataUrl!!.startsWith("data:image/jpeg;base64,"),
            )

            val bytes = Base64.decode(dataUrl.substringAfter(','), Base64.DEFAULT)
            assertTrue("base64 解码后应当有 JPEG 字节", bytes.isNotEmpty())

            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertNotNull("产出的字节应当能被 BitmapFactory 解码", decoded)
            try {
                assertEquals(32, decoded!!.width)
                assertEquals(32, decoded.height)
            } finally {
                decoded.recycle()
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun encodeReturnsNullWhenBudgetIsImpossible() {
        val bitmap = solidBitmap(width = 96, height = 96, color = Color.WHITE)
        try {
            // 64 字节连 JPEG 头都放不下；必须返回 null 而不是抛异常。
            assertNull(BrowserFrameEncoder.encode(bitmap, maxBytes = 64))
            assertNull(BrowserFrameEncoder.encode(bitmap, maxBytes = 0))
        } finally {
            bitmap.recycle()
        }
    }

    // ---------- BrowserFrameThrottle ----------

    @Test
    fun throttleAllowsFirstFrameThenHonoursIntervalAndIdleRefresh() {
        val throttle = BrowserFrameThrottle()

        assertTrue("首次抓帧必须放行", throttle.shouldCapture(nowEpochMs = 1_000L, hasFrameChanged = true))
        throttle.recordCapture(1_000L)

        assertFalse(
            "变化帧间隔不足 500ms 应当丢弃",
            throttle.shouldCapture(nowEpochMs = 1_200L, hasFrameChanged = true),
        )
        assertTrue(
            "满 500ms 的变化帧应当放行",
            throttle.shouldCapture(nowEpochMs = 1_500L, hasFrameChanged = true),
        )
        throttle.recordCapture(1_500L)

        assertFalse(
            "未变化且未满 2s 不应保活刷新",
            throttle.shouldCapture(nowEpochMs = 3_000L, hasFrameChanged = false),
        )
        assertTrue(
            "未变化但满 2s 应当保活刷新",
            throttle.shouldCapture(nowEpochMs = 3_500L, hasFrameChanged = false),
        )
        assertEquals("两次真实抓帧后配额应递减", 28, throttle.remainingQuota(3_500L))

        throttle.reset()
        assertTrue("reset 后重新按首次抓帧放行", throttle.shouldCapture(3_500L, hasFrameChanged = false))
        assertEquals("reset 后配额回满", 30, throttle.remainingQuota(3_500L))
    }

    @Test
    fun throttleDrainsQuotaAndRecoversAfterSlidingWindow() {
        val throttle = BrowserFrameThrottle(minIntervalMs = 100L)
        var now = 0L
        repeat(30) { index ->
            assertTrue("第 ${index + 1} 帧应当放行", throttle.shouldCapture(now, hasFrameChanged = true))
            throttle.recordCapture(now)
            now += 100L
            assertEquals(29 - index, throttle.remainingQuota(now))
        }

        assertEquals(0, throttle.remainingQuota(now))
        assertFalse("配额耗尽后应当停抓", throttle.shouldCapture(now, hasFrameChanged = true))

        // 滑动窗口 (now - 60s, now]：恰好 60s 前的那一帧已经过期，其余 29 帧仍在窗口里，
        // 所以此刻只剩 1 帧配额，而不是 29 帧。
        assertEquals("t=0 的记录在 t=60s 过期，仅回收 1 帧配额", 1, throttle.remainingQuota(60_000L))

        // 最后一帧记在 t=2.9s，整窗过期要到 t=62.9s（2.9s + 60s）。
        val afterWindow = 62_900L
        assertEquals("整窗过期后配额回满", 30, throttle.remainingQuota(afterWindow))
        assertTrue("配额恢复后应当重新放行", throttle.shouldCapture(afterWindow, hasFrameChanged = true))
    }

    // ---------- BrowserFrameSignatures ----------

    @Test
    fun signaturesTreatUnknownInputAsChanged() {
        val sample = IntArray(64) { Color.BLACK }
        assertTrue("没有上一帧基准时按变化处理", BrowserFrameSignatures.changed(null, sample))
        assertTrue("当前帧没采到样本时按变化处理", BrowserFrameSignatures.changed(sample, null))
        assertTrue("两边都没有样本时保守按变化处理", BrowserFrameSignatures.changed(null, null))
        assertTrue(
            "长度不等说明取样网格变了",
            BrowserFrameSignatures.changed(sample, IntArray(65) { Color.BLACK }),
        )

        val recycled = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        recycled.recycle()
        assertEquals("已回收的位图不产出样本", 0, BrowserFrameSignatures.downsample(recycled).size)
    }

    @Test
    fun signaturesDetectChangesAroundThreshold() {
        val base = IntArray(100) { Color.BLACK }
        assertFalse("完全相同的样本不算变化", BrowserFrameSignatures.changed(base, base.copyOf()))

        val onePixel = base.copyOf().also { it[0] = Color.WHITE }
        assertFalse("1/100 低于 2% 阈值", BrowserFrameSignatures.changed(base, onePixel))

        val twoPixels = base.copyOf().also {
            it[0] = Color.WHITE
            it[50] = Color.WHITE
        }
        assertTrue("2/100 恰好达到 2% 阈值", BrowserFrameSignatures.changed(base, twoPixels))

        assertTrue(
            "阈值为 0 时任何差异都算变化",
            BrowserFrameSignatures.changed(base, onePixel, thresholdPercent = 0),
        )
    }

    @Test
    fun downsampleSamplesFixedGridAndKeepsColours() {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.RED)
            canvas.drawRect(0f, 0f, 4f, 4f, Paint().apply { color = Color.BLUE })

            val samples = BrowserFrameSignatures.downsample(bitmap, step = 2)
            // ceil(8/2) * ceil(8/2) = 4 * 4。
            assertEquals(16, samples.size)
            assertEquals("左上角落在蓝色方块里", Color.BLUE, samples[0])
            assertEquals("(2,2) 仍在蓝色方块里", Color.BLUE, samples[1 * 4 + 1])
            assertEquals("(4,4) 已经在红色背景上", Color.RED, samples[2 * 4 + 2])

            val single = BrowserFrameSignatures.downsample(bitmap, step = 16)
            assertArrayEquals(
                "步长大于边长时只取 (0,0) 一个点",
                intArrayOf(Color.BLUE),
                single,
            )
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun downsampleReadsWideBitmapInBoundedBatches() {
        // 宽于 4096 的单次读取上限，用来验证按列分块的路径不会越界或错位。
        val width = 5_000
        val bitmap = Bitmap.createBitmap(width, 1, Bitmap.Config.ARGB_8888)
        try {
            val pixels = IntArray(width) { if (it % 2 == 0) Color.RED else Color.BLUE }
            bitmap.setPixels(pixels, 0, width, 0, 0, width, 1)

            val samples = BrowserFrameSignatures.downsample(bitmap, step = 1)
            assertEquals(width, samples.size)
            assertEquals(Color.RED, samples[0])
            assertEquals(Color.BLUE, samples[1])
            assertEquals(Color.RED, samples[width - 2])
            assertEquals(Color.BLUE, samples[width - 1])
        } finally {
            bitmap.recycle()
        }
    }

    // ---------- helpers ----------

    private fun solidBitmap(width: Int, height: Int, color: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    /**
     * 造一个「声明尺寸」与真实分配尺寸不一致的 Bitmap。
     *
     * `Bitmap.createBitmap(0, …)` 在 Android 上直接抛 IllegalArgumentException，所以零尺寸分支
     * 只能改写私有字段 `mWidth` / `mHeight` 来构造。字段不存在（未来平台改名）时返回 null，
     * 由调用方 assume 跳过，而不是让整类用例变红。
     */
    private fun bitmapWithDeclaredSize(width: Int, height: Int): Bitmap? {
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val patched = runCatching {
            Bitmap::class.java.getDeclaredField("mWidth").apply { isAccessible = true }
                .setInt(bitmap, width)
            Bitmap::class.java.getDeclaredField("mHeight").apply { isAccessible = true }
                .setInt(bitmap, height)
        }.isSuccess
        if (!patched) {
            bitmap.recycle()
            return null
        }
        return bitmap
    }
}
