package io.github.mangi.eta.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * 「界面是否在前台」的稳定读法。
 *
 * 轮询类效果（实时画面、内存胶囊、任何定时采样）都该先问这个，再决定要不要干活：
 * 组合还活着不等于用户在看——切到别的应用、被全屏页面压住时，继续出帧/采样只会白烧电。
 *
 * 返回的 `State` 由生命周期观察者更新，协程里每次读 `value` 都是最新值，不需要拿生命周期
 * 状态去做效果 key：那样会把「上一张画面」「上次采样」这类游标一起清掉，回到前台还得重新热身。
 */
@Composable
internal fun rememberIsForeground(): State<Boolean> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val foreground = remember(lifecycle) {
        mutableStateOf(isForegroundState(lifecycle.currentState))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground.value = isForegroundState(lifecycle.currentState)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return foreground
}

/**
 * 用 `RESUMED` 而不是 `STARTED` 划线：`STARTED` 包含「被别的 Activity 盖住但仍可见」，
 * 那种状态下继续出帧同样是浪费；`RESUMED` 才是用户真正在看这一屏。
 */
internal fun isForegroundState(state: Lifecycle.State): Boolean =
    state.isAtLeast(Lifecycle.State.RESUMED)
