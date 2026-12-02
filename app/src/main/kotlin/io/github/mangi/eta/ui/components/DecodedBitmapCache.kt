package io.github.mangi.eta.ui.components

import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 解码结果按「来源 + 目标尺寸」缓存。
 *
 * 同一张图会同时出现在消息气泡、输入框附件条和全屏预览里，之前每处各自解码一次；
 * 列表回收后重新进入视口又要再解一次。缓存按字节计大小，超出预算自动淘汰最久未用的条目。
 */
internal object DecodedBitmapCache {
    private const val MAX_BYTES = 24 * 1024 * 1024
    private val cache = object : LruCache<String, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    fun key(source: String, maxPx: Int): String =
        "$maxPx:${source.length}:${source.hashCode()}:${source.take(48)}"

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }

    fun clear() {
        cache.evictAll()
    }
}

/**
 * 后台解码的图片读取。
 *
 * 命中缓存时同步返回，滚动回收后重新进入视口不会闪白；未命中时先返回 null，
 * 由 [LaunchedEffect] 在 [Dispatchers.Default] 上解码后回填。Base64 解码与
 * `BitmapFactory` 都按毫秒计，放在 composition 里会直接吃掉一帧以上。
 */
@Composable
internal fun rememberCachedBitmap(
    key: String,
    decode: () -> ImageBitmap?,
): ImageBitmap? {
    var bitmap by remember(key) { mutableStateOf(DecodedBitmapCache.get(key)) }
    LaunchedEffect(key) {
        if (bitmap != null) return@LaunchedEffect
        val decoded = withContext(Dispatchers.Default) { runCatching(decode).getOrNull() }
        if (decoded != null) {
            DecodedBitmapCache.put(key, decoded)
            bitmap = decoded
        }
    }
    return bitmap
}
