package io.github.mangi.eta.agent.display

import android.content.Context
import android.graphics.Rect as AndroidRect
import android.graphics.Insets as AndroidInsets
import android.os.Build
import android.view.WindowManager

/**
 * eta14：把 Android 窗口环境转成 [VirtualScreenFloatPlacement.Environment]。
 *
 * API 30+ 用 currentWindowMetrics 的 systemBars∪displayCutout 与 ime insets；
 * 低版本或 metrics 不可用时退化为全屏（安全区=可视区=全屏，行为等同旧版像素逻辑）。
 */
internal object VirtualScreenFloatWindowEnvironment {

    fun current(context: Context): VirtualScreenFloatPlacement.Environment? {
        val dm = context.resources.displayMetrics
        if (dm.widthPixels <= 0 || dm.heightPixels <= 0) return null
        val full = VirtualScreenFloatPlacement.Rect(0, 0, dm.widthPixels, dm.heightPixels)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return VirtualScreenFloatPlacement.Environment(
                bounds = full, safe = full, visible = full,
            )
        }
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return null
        val metrics = runCatching { wm.currentWindowMetrics }.getOrNull() ?: return null
        val b = metrics.bounds
        if (b.width() <= 0 || b.height() <= 0) return null
        val bounds = VirtualScreenFloatPlacement.Rect(b.left, b.top, b.right, b.bottom)
        val insets = metrics.windowInsets
        val barsCombined = runCatching {
            insets.getInsets(
                android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout(),
            )
        }.getOrDefault(AndroidInsets.NONE)
        val bars = VirtualScreenFloatPlacement.Insets(
            left = barsCombined.left,
            top = barsCombined.top,
            right = bounds.width - barsCombined.right - barsCombined.left,
            bottom = bounds.height - barsCombined.bottom - barsCombined.top,
        )
        val imeCombined = runCatching { insets.getInsets(android.view.WindowInsets.Type.ime()) }
            .getOrDefault(AndroidInsets.NONE)
        val imeVisible = runCatching { insets.isVisible(android.view.WindowInsets.Type.ime()) }.getOrDefault(false)
        val ime = if (imeVisible && imeCombined.bottom > 0) {
            VirtualScreenFloatPlacement.Insets(bottom = imeCombined.bottom)
        } else {
            null
        }
        return VirtualScreenFloatPlacement.environment(
            bounds = bounds,
            bars = bars,
            cutout = VirtualScreenFloatPlacement.Insets(),
            ime = ime ?: VirtualScreenFloatPlacement.Insets(),
        )
    }
}
