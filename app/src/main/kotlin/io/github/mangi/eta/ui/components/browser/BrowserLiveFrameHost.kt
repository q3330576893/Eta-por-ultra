package io.github.mangi.eta.ui.components.browser

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.mangi.eta.agent.browser.AgentBrowserSession
import io.github.mangi.eta.agent.browser.BrowserLiveEvent
import io.github.mangi.eta.agent.browser.BrowserLiveFramePump
import io.github.mangi.eta.agent.browser.BrowserLiveSurfaceReducer
import io.github.mangi.eta.agent.browser.BrowserLiveSurfaceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * 宿主拿到的实时画面：状态机快照 + 已解码的位图。
 *
 * [bitmap] 为 null 表示这一次还没抓成功过（不是失败）：面板照 [state.displayTitle] 画占位，
 * 状态条照 [io.github.mangi.eta.agent.browser.BrowserLiveTelemetry.summarize] 说话。
 */
internal data class BrowserLiveFrame(
    val state: BrowserLiveSurfaceState = BrowserLiveSurfaceState.idle(),
    val bitmap: Bitmap? = null,
)

/** 轮询节拍：比泵的最短间隔（500 ms）略密，保证到点那一轮不被节拍本身拖慢。 */
internal const val LIVE_FRAME_TICK_MS: Long = 300L

/**
 * 把 [BrowserLiveFramePump] 接到共享 WebView 的预览通道上。
 *
 * 帧源是 [AgentBrowserSession.capturePreview]（只在主线程绘制、不占用串行操作锁），
 * 所以这里不需要在聊天页挂 WebView：浏览器在后台由模型驱动时也能出画面。
 *
 * 行为约定：
 * - [active] 为 false 时不做任何抓帧，回到 idle；
 * - [url] 变化时清空帧并重发 [BrowserLiveEvent.NavigationStarted]，避免把上一页的画面
 *   挂在新的地址下面；
 * - [isLoading] 为 true 代表页面还在导航，状态停在 `NAVIGATING`；页面就绪后由帧事件推进到
 *   `CAPTURING`，不需要额外的“导航结束”事件；
 * - 组合销毁即停止轮询，不保留后台任务。
 */
@Composable
internal fun rememberBrowserLiveFrame(
    active: Boolean,
    url: String,
    title: String = "",
    isLoading: Boolean = false,
    tickMs: Long = LIVE_FRAME_TICK_MS,
): BrowserLiveFrame {
    val pump = remember {
        BrowserLiveFramePump(
            capture = {
                // capturePreview 返回的是已经压好的 JPEG data URL，解码成位图后再交给泵统一编码，
                // 这样面板拿到的帧口径（320 KB / 降质 / 缩放）与其它宿主一致。
                AgentBrowserSession.capturePreview()?.let { decodeBrowserFrame(it.dataUrl) }
            },
        )
    }
    var snapshot by remember { mutableStateOf(BrowserLiveFrame()) }
    // 只在界面前台取帧：面板留在组合里但用户切走时，别让 WebView 继续画图、编码、跨线程解码。
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val foreground by rememberUpdatedState(lifecycleState.isAtLeast(Lifecycle.State.RESUMED))

    LaunchedEffect(active) {
        if (active) pump.resume() else pump.pause()
    }

    LaunchedEffect(active, url, isLoading) {
        if (!active) {
            pump.reset()
            snapshot = BrowserLiveFrame()
            return@LaunchedEffect
        }
        if (url.isBlank()) return@LaunchedEffect
        // 换地址就丢掉上一页的帧：把旧页面挂在新的 URL 下面比空画面更误导。
        snapshot = BrowserLiveFrame(
            state = BrowserLiveSurfaceReducer.reduce(
                snapshot.state,
                BrowserLiveEvent.NavigationStarted(url),
            ),
            bitmap = if (isLoading) null else snapshot.bitmap,
        )
    }

    LaunchedEffect(active, url) {
        if (!active) return@LaunchedEffect
        // 让第一帧等到本帧绘制完再抓，避免进入页面时的空帧。
        withFrameNanos { }
        while (isActive) {
            val event = if (foreground) withContext(Dispatchers.IO) { pump.tick() } else null
            if (event != null) {
                val dataUrl = pump.lastDataUrl
                val bitmap = if (event is BrowserLiveEvent.FrameCaptured && dataUrl != null) {
                    withContext(Dispatchers.IO) { decodeBrowserFrame(dataUrl) }
                } else {
                    null
                }
                snapshot = BrowserLiveFrame(
                    state = BrowserLiveSurfaceReducer.reduce(snapshot.state, event),
                    bitmap = bitmap ?: snapshot.bitmap,
                )
            }
            delay(tickMs)
        }
    }

    return snapshot.copy(state = snapshot.state.copy(title = title))
}
