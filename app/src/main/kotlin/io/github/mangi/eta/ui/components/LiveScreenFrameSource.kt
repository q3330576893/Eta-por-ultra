package io.github.mangi.eta.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.mangi.eta.agent.display.VirtualScreenSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 聊天页「实时查看」的真实画面来源。
 *
 * 灵屏会话已经在 [VirtualScreenSession] 里维护帧序号与 JPEG 帧缓存，浮窗与接管页都是通过
 * `observeForViewer` 拉取「上一帧之后的下一帧」。这里复用同一条通道，只额外做两件事：
 * 把 base64 解成下采样后的 Bitmap、按固定节奏轮询。
 *
 * 轮询刻意不做「精确帧率」：聊天页只是旁路预览，掉帧比卡住主线程更可接受；解码完成后
 * 交给 Compose 状态，旧的 Bitmap 由 GC 回收（已按最长边下采样，单帧约 1 MB 量级）。
 */
internal object LiveScreenFrameDecoder {

    /** 预览宽度上限：超过就按 2 的幂下采样，避免 1440p 全尺寸位图把聊天页撑爆。 */
    const val MAX_PREVIEW_WIDTH = 720

    /**
     * 解码 `observeForViewer` 返回的图片引用。
     *
     * 只接受 `data:image/…;base64,` 或纯 base64；解析失败、空串、异常一律返回 null，
     * 让调用方继续显示占位卡片，而不是抛给 Compose。
     */
    fun decode(reference: String?, maxWidth: Int = MAX_PREVIEW_WIDTH): Bitmap? {
        val payload = reference?.substringAfter("base64,", reference).orEmpty()
        if (payload.isBlank()) return null
        return runCatching {
            val bytes = Base64.decode(payload, Base64.DEFAULT)
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
                inSampleSize = sampleSizeFor(bounds.outWidth, maxWidth)
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull()
    }

    /** 需要的采样倍率：取最小的 2 的幂，使下采样后宽度不超过 [maxWidth]。 */
    fun sampleSizeFor(sourceWidth: Int, maxWidth: Int = MAX_PREVIEW_WIDTH): Int {
        if (sourceWidth <= 0 || maxWidth <= 0 || sourceWidth <= maxWidth) return 1
        var sample = 1
        while (sourceWidth / sample > maxWidth) sample *= 2
        return sample
    }

    /** 从 `observeForViewer` 的信封里取第一张图的引用；`ok=false` 或没有图返回 null。 */
    fun frameReference(envelope: String?): String? = runCatching {
        val json = JSONObject(envelope ?: return null)
        if (!json.optBoolean("ok")) return null
        json.optJSONArray("images")?.optJSONObject(0)?.optString("reference")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** 从信封里取帧序号，取不到返回 0（下次仍然拉最新帧）。 */
    fun frameId(envelope: String?): Long = runCatching {
        JSONObject(envelope ?: return 0L).optLong("frameId")
    }.getOrDefault(0L)
}

/**
 * 接管中持续取帧的 Composable：`active=false` 时不轮询、返回 null。
 *
 * 取帧失败（灵屏已停、权限丢失、解码失败）保持上一张成功帧，不把预览闪成空白。
 */
@Composable
internal fun rememberLiveScreenFrame(
    active: Boolean,
    intervalMs: Long = DEFAULT_FRAME_INTERVAL_MS,
): Bitmap? {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    // 只在界面前台时取帧：接管面板留在组合里但用户切走（或被弹窗压住）时，
    // 继续按 700ms 让灵屏进程出帧、主线程解码，纯属烧电和抢带宽。
    val foreground by rememberUpdatedState(
        lifecycleState.isAtLeast(Lifecycle.State.RESUMED),
    )
    val frame by produceState<Bitmap?>(initialValue = null, active) {
        if (!active) {
            value = null
            return@produceState
        }
        var lastFrameId = 0L
        while (true) {
            if (foreground) {
                val envelope = withContext(Dispatchers.IO) { readFrame(context, lastFrameId) }
                if (envelope != null) {
                    lastFrameId = LiveScreenFrameDecoder.frameId(envelope).takeIf { it > 0 } ?: lastFrameId
                    LiveScreenFrameDecoder.decode(LiveScreenFrameDecoder.frameReference(envelope))?.let {
                        value = it
                    }
                }
            }
            delay(intervalMs)
        }
    }
    return frame
}

/** 预览刷新间隔：约 1.4 fps，足够看出界面在动，又不会和查看页抢解码。 */
internal const val DEFAULT_FRAME_INTERVAL_MS: Long = 700L

private fun readFrame(context: Context, afterFrameId: Long): String? = runCatching {
    VirtualScreenSession.observeForViewer(context, afterFrameId).content
}.getOrNull()
