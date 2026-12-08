package io.github.mangi.eta.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/**
 * 生成期间保持屏幕常亮。
 *
 * 只给当前窗口视图置位 [android.view.View.setKeepScreenOn]，离开组合或条件变假立刻还原，
 * 因此不会与灵屏的唤醒锁叠加，也不会在用户切走页面后继续占用。
 */
@Composable
internal fun KeepScreenOnWhile(active: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, active) {
        if (!active) {
            onDispose { }
        } else {
            val previous = view.keepScreenOn
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = previous }
        }
    }
}
