package io.github.mangi.eta.ui.components.chat

import android.app.ActivityManager
import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.net.toUri
import android.provider.MediaStore
import android.util.Base64
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** data-url 分支的解码字节上限：base64 解出后超过 8 MiB 直接判失败。 */
private const val MAX_DATA_URL_BYTES = 8L * 1024L * 1024L

/**
 * 解码后位图占用的上限（同样 8 MiB）对应的最长边像素数：
 * 8 MiB / 4 字节 = 2097152 像素，开方约 1448。data-url 一律按这个上限降采样，
 * 保证"解码后不超过 8 MiB"这条约束对任意长宽比都成立。
 */
private const val MAX_DATA_URL_SIDE_PX = 1448

/** 位图内存缓存上限的夹取区间：低端机别把 heap 吃掉，高端机也别只留 48 MiB。 */
private const val CACHE_MIN_BYTES = 16 * 1024 * 1024
private const val CACHE_MAX_BYTES = 96 * 1024 * 1024

/**
 * 位图内存缓存（按字节计）。
 *
 * 上限不再写死 48 MiB，而是取 `ActivityManager.memoryClass` 的 1/8，并夹在 16 MiB~96 MiB：
 * memoryClass 128 → 16 MiB，192 → 24 MiB，512 → 64 MiB，1024 → 96 MiB（封顶）。
 */
private object ChatImageBitmapCache {
    @Volatile
    private var cache: LruCache<String, ImageBitmap>? = null

    fun get(context: Context): LruCache<String, ImageBitmap> {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val created = object : LruCache<String, ImageBitmap>(maxBytes(context)) {
                override fun sizeOf(key: String, value: ImageBitmap): Int =
                    (value.width * value.height * 4).coerceAtLeast(1)
            }
            cache = created
            return created
        }
    }

    private fun maxBytes(context: Context): Int {
        val memoryClassMb = runCatching {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.memoryClass
        }.getOrNull() ?: 0
        // memoryClass 取不到时按 192 MB 设备的保守值（24 MiB）估算。
        val baseMb = if (memoryClassMb > 0) memoryClassMb / 8 else 24
        return (baseMb * 1024 * 1024).coerceIn(CACHE_MIN_BYTES, CACHE_MAX_BYTES)
    }
}

/** 记录当前加载任务与代数：key 变化时取消上一次加载，并挡住旧结果回写。 */
private class LoadJobHolder {
    private var job: Job? = null
    private var generation = 0

    fun cancel() {
        job?.cancel()
        job = null
    }

    fun nextGeneration(): Int = ++generation

    fun isCurrent(token: Int): Boolean = token == generation

    fun attach(newJob: Job) {
        job = newJob
    }
}

internal sealed interface ChatImageLoadState {
    data object Loading : ChatImageLoadState
    data class Loaded(val bitmap: ImageBitmap) : ChatImageLoadState
    data object Failed : ChatImageLoadState
}

@Composable
internal fun rememberDataUrlBitmap(dataUrl: String): ImageBitmap? =
    rememberChatImageBitmap(source = dataUrl, maxDimensionPx = 1600)

@Composable
internal fun rememberChatImageBitmap(
    source: String,
    maxDimensionPx: Int = 1600,
    referer: String? = null,
    fallbackUrl: String? = null,
): ImageBitmap? =
    (rememberChatImageState(
        source = source,
        maxDimensionPx = maxDimensionPx,
        referer = referer,
        fallbackUrl = fallbackUrl,
    ) as? ChatImageLoadState.Loaded)?.bitmap

@Composable
internal fun rememberChatImageState(
    source: String,
    maxDimensionPx: Int = 1600,
    retryNonce: Int = 0,
    referer: String? = null,
    fallbackUrl: String? = null,
): ChatImageLoadState {
    val appContext = LocalContext.current.applicationContext
    val bitmapCache = remember(appContext) { ChatImageBitmapCache.get(appContext) }
    // 缓存 key 必须带 url + 目标尺寸 + referer（外加 fallbackUrl）：
    // 同一张图在 1400/1800/2400 三种尺寸下各自独立，不会互相顶掉。
    val cacheKey = remember(source, maxDimensionPx, referer, fallbackUrl) {
        "$maxDimensionPx|$source|${referer.orEmpty()}|${fallbackUrl.orEmpty()}"
    }
    val initialState = remember(cacheKey, retryNonce, bitmapCache) {
        when {
            source.isBlank() -> ChatImageLoadState.Failed
            else -> bitmapCache.get(cacheKey)?.let { ChatImageLoadState.Loaded(it) }
                ?: ChatImageLoadState.Loading
        }
    }
    var state by remember(cacheKey, retryNonce) { mutableStateOf(initialState) }
    val scope = rememberCoroutineScope()
    val loader = remember { LoadJobHolder() }

    LaunchedEffect(cacheKey, retryNonce) {
        if (state !is ChatImageLoadState.Loading) return@LaunchedEffect
        // key / retryNonce 变化：先取消上一次加载，避免两个请求同时跑。
        loader.cancel()
        val generation = loader.nextGeneration()
        val job = scope.launch {
            val decoded = try {
                // 解码全部下沉到 Dispatchers.IO：组合线程只做状态读写。
                withContext(Dispatchers.IO) {
                    decodeChatImage(
                        context = appContext,
                        source = source,
                        maxDimensionPx = maxDimensionPx,
                        forceRefresh = retryNonce > 0,
                        referer = referer,
                        fallbackUrl = fallbackUrl,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                null
            }
            // 只有最新一次加载才允许回写：旧结果不会覆盖新 key 的状态。
            if (!loader.isCurrent(generation)) return@launch
            // scope 默认在 Main 上恢复，这里已经在主线程，直接更新 Compose 状态。
            state = if (decoded != null) {
                bitmapCache.put(cacheKey, decoded)
                ChatImageLoadState.Loaded(decoded)
            } else {
                ChatImageLoadState.Failed
            }
        }
        loader.attach(job)
    }
    return state
}

/** 统一解码入口：网络 / data-url / 本地文件三条分支，均返回已降采样的位图。 */
private suspend fun decodeChatImage(
    context: Context,
    source: String,
    maxDimensionPx: Int,
    forceRefresh: Boolean,
    referer: String?,
    fallbackUrl: String?,
): ImageBitmap? {
    val limit = maxDimensionPx.coerceAtLeast(64)
    return when {
        ChatNetworkImageLoader.isHttpUrl(source) -> ChatNetworkImageLoader.loadBitmap(
            context = context,
            url = source,
            maxDimensionPx = limit,
            forceRefresh = forceRefresh,
            referer = referer,
            fallbackUrl = fallbackUrl,
        )
        source.startsWith("data:", ignoreCase = true) -> decodeDataUrlBitmap(source, limit)
        else -> decodeLocalFileBitmap(context, source, limit)
    }
}

internal fun decodeDataUrlBitmap(dataUrl: String, maxDimensionPx: Int = 1600): ImageBitmap? {
    val base64 = dataUrl.substringAfter("base64,", "")
    if (base64.isBlank()) return null
    return try {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        // data-url 解码后超过 8 MiB 直接失败：内嵌大图不进入解码，避免瞬时几十 MB 占用。
        if (bytes.size.toLong() > MAX_DATA_URL_BYTES) return null
        decodeByteArraySampled(bytes, maxDimensionPx)
    } catch (oom: OutOfMemoryError) {
        null
    } catch (t: Throwable) {
        null
    }
}

/** 先量尺寸再算 inSampleSize，绝不全尺寸解码后再缩放。 */
private fun decodeByteArraySampled(bytes: ByteArray, maxDimensionPx: Int): ImageBitmap? {
    val limit = maxDimensionPx.coerceAtLeast(64).coerceAtMost(MAX_DATA_URL_SIDE_PX)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return null
    val sample = sampleSizeFor(w, h, limit)
    val bitmap = BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample },
    ) ?: return null
    // 兜底：降采样后仍超过 8 MiB（异常长宽比）就判失败，不让它进缓存。
    if (bitmap.width.toLong() * bitmap.height.toLong() * 4L > MAX_DATA_URL_BYTES) {
        bitmap.recycle()
        return null
    }
    return bitmap.asImageBitmap()
}

private fun sampleSizeFor(width: Int, height: Int, limit: Int): Int {
    var sample = 1
    val longest = maxOf(width, height)
    while (longest > 0 && longest / (sample * 2) >= limit) sample *= 2
    return sample
}

private fun decodeLocalFileBitmap(
    context: Context,
    source: String,
    maxDimensionPx: Int,
): ImageBitmap? {
    val trimmed = source.trim()
    if (trimmed.isEmpty()) return null
    val limit = maxDimensionPx.coerceAtLeast(256)
    if (trimmed.startsWith("content://", ignoreCase = true)) {
        return decodeContentUriBitmap(context, trimmed.toUri(), limit)
    }
    val cleanPath = trimmed.removePrefix("file://").trim()
    val file = File(cleanPath)
    if (file.isFile && file.canRead()) {
        ChatNetworkImageLoader.decodeSampledFile(file, limit)?.let { return it }
    }
    return decodeViaMediaStorePath(context, cleanPath, limit)
}

private fun decodeContentUriBitmap(context: Context, uri: Uri, maxDimensionPx: Int): ImageBitmap? =
    try {
        decodeContentUriOnce(context, uri, maxDimensionPx)
    } catch (oom: OutOfMemoryError) {
        // OOM 降级：半尺寸重试一次，仍失败就返回 null，由上层置 Failed。
        try {
            decodeContentUriOnce(context, uri, (maxDimensionPx / 2).coerceAtLeast(64))
        } catch (t: Throwable) {
            null
        }
    } catch (t: Throwable) {
        null
    }

private fun decodeContentUriOnce(context: Context, uri: Uri, maxDimensionPx: Int): ImageBitmap? {
    val source = ImageDecoder.createSource(context.contentResolver, uri)
    return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val w = info.size.width
        val h = info.size.height
        if (w > maxDimensionPx || h > maxDimensionPx) {
            val scale = minOf(
                maxDimensionPx.toFloat() / w.coerceAtLeast(1),
                maxDimensionPx.toFloat() / h.coerceAtLeast(1),
            )
            // setTargetSize 直接让解码器按目标尺寸出图，不是先解全尺寸再缩放。
            decoder.setTargetSize(
                (w * scale).toInt().coerceAtLeast(1),
                (h * scale).toInt().coerceAtLeast(1),
            )
        }
    }.asImageBitmap()
}

private fun decodeViaMediaStorePath(
    context: Context,
    path: String,
    maxDimensionPx: Int,
): ImageBitmap? = runCatching {
    val projection = arrayOf(MediaStore.Images.Media._ID)
    val selection = "${MediaStore.Images.Media.DATA} = ?"
    context.contentResolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        projection,
        selection,
        arrayOf(path),
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val id = cursor.getLong(0)
            val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
            return@runCatching decodeContentUriBitmap(context, uri, maxDimensionPx)
        }
    }
    null
}.getOrNull()
