package io.github.mangi.eta.agent.browser

import android.graphics.Bitmap

/**
 * 浏览器实时画面的取帧泵：把「要不要抓、抓到了怎么编码」从 WebView 里剥出来，
 * 方便在没有真实 WebView 的环境里验证节流与失败处理。
 *
 * 真正的抓帧动作由调用方以 [capture] 注入（WebView 软绘、`PixelCopy` 或截图通道都行）；
 * 本类只负责节流、编码与事件产出，不持有 WebView、不切线程。[tick] 是挂起函数，
 * 调用方应在 IO/Default 调度器上调用，因为 [capture] 与编码都可能较重。
 *
 * 节流按「变化帧」档位保守判定：WebView 抓帧本身就是取位图，拿不到位图就无法判断是否变化，
 * 所以这里先按最短间隔放行，静止画面的保活刷新交给上层用 [BrowserFrameThrottle] 自行组合。
 */
internal class BrowserLiveFramePump(
    private val capture: suspend () -> Bitmap?,
    private val throttle: BrowserFrameThrottle = BrowserFrameThrottle(),
    private val encode: (Bitmap) -> String? = { BrowserFrameEncoder.encode(it) },
    private val nowMillis: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {

    private var paused = false

    /** 最近一次成功编码出的 data URL；UI 直接渲染它即可。 */
    var lastDataUrl: String? = null
        private set

    /** 暂停后 [tick] 立即返回 null；恢复时不会因为暂停而重置节流窗口。 */
    fun pause() {
        paused = true
    }

    fun resume() {
        paused = false
    }

    fun reset() {
        throttle.reset()
        lastDataUrl = null
    }

    /**
     * 跑一轮「可能要抓一帧」。
     *
     * 返回 null 表示这一轮什么都不用做（被暂停、节流拦下或配额耗尽）；
     * 抓帧或编码失败时返回 [BrowserLiveEvent.CaptureFailed]，让上层把失败显示在状态条上。
     * 返回 [BrowserLiveEvent.FrameCaptured] 时 [lastDataUrl] 已更新。
     */
    suspend fun tick(): BrowserLiveEvent? {
        if (paused) return null
        val now = nowMillis()
        if (!throttle.shouldCapture(now, hasFrameChanged = true)) return null
        val bitmap = capture()
        if (bitmap == null) {
            throttle.recordCapture(now)
            return BrowserLiveEvent.CaptureFailed(CAPTURE_FAILED_MESSAGE)
        }
        throttle.recordCapture(now)
        val dataUrl = encode(bitmap)
        if (dataUrl == null) return BrowserLiveEvent.CaptureFailed(ENCODE_FAILED_MESSAGE)
        lastDataUrl = dataUrl
        return BrowserLiveEvent.FrameCaptured(byteSize = dataUrl.length, atEpochMs = now)
    }

    companion object {
        internal const val CAPTURE_FAILED_MESSAGE = "抓帧失败"
        internal const val ENCODE_FAILED_MESSAGE = "画面编码超出预算"
    }
}
