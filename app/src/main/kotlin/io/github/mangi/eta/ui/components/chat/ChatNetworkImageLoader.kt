package io.github.mangi.eta.ui.components.chat

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.webkit.CookieManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.mangi.eta.agent.web.PublicImageSearch
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 聊天图片网络加载器：基于 OkHttp + ImageDecoder 提供防盗链 Referer 映射、
 * 内置浏览器登录态 Cookie 复用、缩略图 fallback 自动降级与磁盘缓存（64 MiB 上限）。
 *
 * 关键点：
 * - OkHttpClient 单例（object 内的 lazy），所有请求共用连接池与线程池，不再每次 new。
 * - 内存缓存由 ChatImageState 侧按 ActivityManager.memoryClass 动态计算，本类只管磁盘。
 * - 解码统一走降采样（ImageDecoder.setTargetSize / BitmapFactory.inSampleSize），
 *   并包一层 OutOfMemoryError 降级重试。
 * - 失败的 (url, referer) 记入小容量失败集合，避免同一请求被无限重试；
 *   只有 retryNonce 变化（forceRefresh=true）才会重新尝试。
 */
internal object ChatNetworkImageLoader {
    private const val MAX_IMAGE_BYTES = 12L * 1024L * 1024L
    private const val MAX_DISK_CACHE_BYTES = 64L * 1024L * 1024L
    private const val CACHE_DIR_NAME = "chat_net_images"
    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val ACCEPT_HEADER = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"
    private const val ACCEPT_LANGUAGE_HEADER = "zh-CN,zh;q=0.9,en;q=0.8"

    /** 失败集合容量：只记住最近这么多个 (url, referer)，不会无限增长。 */
    private const val MAX_FAILED_ENTRIES = 96

    /**
     * 单例 OkHttpClient：连接 10s / 读 20s / 整次调用 30s。
     * 由 lazy 保证进程内只构造一次，所有并发请求共享同一个连接池。
     */
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val diskMutex = Mutex()

    /**
     * 已确认失败的 (url, referer) 组合。
     *
     * 固定容量 LRU（accessOrder=true 的 LinkedHashMap，手动淘汰最旧项），
     * 读写都走 [failedMutex]，多线程解码时结构不会被撕裂。
     */
    private val failedMutex = Any()
    private val failedPairs = LinkedHashMap<String, Boolean>(64, 0.75f, true)

    fun isHttpUrl(source: String): Boolean =
        source.startsWith("http://", ignoreCase = true) ||
            source.startsWith("https://", ignoreCase = true)

    private fun failedKey(url: String, referer: String?): String = "$url\u0000${referer.orEmpty()}"

    private fun isKnownFailure(url: String, referer: String?): Boolean =
        synchronized(failedMutex) { failedPairs.containsKey(failedKey(url, referer)) }

    private fun markFailure(url: String, referer: String?) {
        synchronized(failedMutex) {
            failedPairs[failedKey(url, referer)] = true
            // 超出容量就丢掉最久未使用的一条，避免集合无限增长。
            while (failedPairs.size > MAX_FAILED_ENTRIES) {
                val oldest = failedPairs.keys.firstOrNull() ?: break
                failedPairs.remove(oldest)
            }
        }
    }

    private fun clearFailure(url: String, referer: String?) {
        synchronized(failedMutex) { failedPairs.remove(failedKey(url, referer)) }
    }

    /** 强制刷新（retryNonce 变化）时清掉该 url 的历史失败记录，让候选 referer 重新跑一遍。 */
    private fun clearFailuresFor(url: String) {
        synchronized(failedMutex) {
            val prefix = "$url\u0000"
            failedPairs.keys.removeAll { it.startsWith(prefix) }
        }
    }

    suspend fun ensureCachedFile(
        context: Context,
        url: String,
        forceRefresh: Boolean = false,
        referer: String? = null,
        fallbackUrl: String? = null,
    ): File? = withContext(Dispatchers.IO) {
        if (!isHttpUrl(url)) return@withContext null
        if (forceRefresh) clearFailuresFor(url)
        val cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
        val cacheFile = File(cacheDir, sha256Hex(url))

        if (forceRefresh) {
            cacheFile.delete()
        } else if (cacheFile.isFile && cacheFile.length() > 0L && isDecodableImage(cacheFile)) {
            cacheFile.setLastModified(System.currentTimeMillis())
            return@withContext cacheFile
        } else if (cacheFile.exists()) {
            cacheFile.delete()
        }

        val primary = downloadToFile(url, cacheFile, cacheDir, forceRefresh, referer)
        if (primary != null) return@withContext primary

        // 主 url 失败后才尝试 fallbackUrl（缩略图/镜像），两者都失败才返回 null。
        val cleanFallback = fallbackUrl?.trim()?.takeIf { it.isNotEmpty() && it != url && isHttpUrl(it) }
            ?: return@withContext null
        if (forceRefresh) clearFailuresFor(cleanFallback)
        val fallbackFile = File(cacheDir, sha256Hex(cleanFallback))
        if (!forceRefresh && fallbackFile.isFile && fallbackFile.length() > 0L && isDecodableImage(fallbackFile)) {
            fallbackFile.setLastModified(System.currentTimeMillis())
            return@withContext fallbackFile
        }
        downloadToFile(cleanFallback, fallbackFile, cacheDir, forceRefresh, referer)
    }

    suspend fun loadBitmap(
        context: Context,
        url: String,
        maxDimensionPx: Int = 1600,
        forceRefresh: Boolean = false,
        referer: String? = null,
        fallbackUrl: String? = null,
    ): ImageBitmap? = withContext(Dispatchers.IO) {
        val file = ensureCachedFile(
            context = context,
            url = url,
            forceRefresh = forceRefresh,
            referer = referer,
            fallbackUrl = fallbackUrl,
        ) ?: return@withContext null
        decodeSampledFile(file, maxDimensionPx)
    }

    private suspend fun downloadToFile(
        url: String,
        targetFile: File,
        cacheDir: File,
        forceRefresh: Boolean,
        explicitReferer: String?,
    ): File? = diskMutex.withLock {
        if (!forceRefresh && targetFile.isFile && targetFile.length() > 0L) {
            return@withLock targetFile
        }
        val tempFile = File(cacheDir, "${targetFile.name}.tmp")
        val inferredReferer = PublicImageSearch.inferReferer(url, explicitReferer)
        val originReferer = url.toHttpUrlOrNull()?.let { httpUrl -> "${httpUrl.scheme}://${httpUrl.host}/" }
        // 候选顺序：显式 referer → 推断 referer → 不带 referer → 站点根。去重后按序尝试。
        val refererCandidates = buildList {
            explicitReferer?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            inferredReferer?.let(::add)
            add(null)
            originReferer?.let(::add)
        }.distinct()

        var valid = false
        for (candidateReferer in refererCandidates) {
            // 已确认失败的 (url, referer) 不再重试；只有 retryNonce 触发 forceRefresh 才会走到这里重跑。
            if (!forceRefresh && isKnownFailure(url, candidateReferer)) continue
            tempFile.delete()
            val status = executeDownload(
                url = url,
                referer = candidateReferer,
                cookieHeader = resolveCookieHeader(url, candidateReferer),
                tempFile = tempFile,
            )
            if (status in 200..299 && tempFile.isFile && isDecodableImage(tempFile)) {
                clearFailure(url, candidateReferer)
                valid = true
                break
            }
            markFailure(url, candidateReferer)
            if (status !in setOf(401, 403, 406, -1)) {
                break
            }
        }

        if (!valid) {
            tempFile.delete()
            return@withLock null
        }

        if (targetFile.exists()) targetFile.delete()
        if (!tempFile.renameTo(targetFile)) {
            tempFile.delete()
            return@withLock null
        }
        trimDiskCacheLocked(cacheDir)
        targetFile
    }

    private fun resolveCookieHeader(imageUrl: String, referer: String?): String? = runCatching {
        val cm = CookieManager.getInstance()
        val imageCookie = cm.getCookie(imageUrl)?.trim().orEmpty()
        if (imageCookie.isNotEmpty()) return@runCatching imageCookie
        val refCookie = referer?.let { cm.getCookie(it)?.trim() }.orEmpty()
        refCookie.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun executeDownload(
        url: String,
        referer: String?,
        cookieHeader: String?,
        tempFile: File,
    ): Int = runCatching {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", ACCEPT_HEADER)
            .header("Accept-Language", ACCEPT_LANGUAGE_HEADER)
        if (!referer.isNullOrBlank()) {
            builder.header("Referer", referer)
        }
        if (!cookieHeader.isNullOrBlank()) {
            builder.header("Cookie", cookieHeader)
        }
        client.newCall(builder.build()).execute().use { response ->
            val code = response.code
            if (!response.isSuccessful) return@use code
            val body = response.body
            val contentLength = body.contentLength()
            if (contentLength > MAX_IMAGE_BYTES) return@use -1

            var totalBytes = 0L
            val buffer = ByteArray(8192)
            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_IMAGE_BYTES) return@use -1
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (totalBytes > 0L) code else -1
        }
    }.getOrDefault(-1)

    /**
     * 轻量探测文件是否为可解码图片。
     *
     * 先走 BitmapFactory 的 inJustDecodeBounds（只读文件头，不分配像素）；
     * 读不到尺寸时再用 ImageDecoder 按 1×1 目标尺寸解一次，避免为了"验货"整图解码。
     */
    internal fun isDecodableImage(file: File): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight > 0) return@runCatching true
        val src = ImageDecoder.createSource(file)
        var ok = false
        ImageDecoder.decodeDrawable(src) { decoder, info, _ ->
            ok = info.size.width > 0 && info.size.height > 0
            runCatching { decoder.setTargetSize(1, 1) }
        }
        ok
    }.getOrDefault(false)

    private fun trimDiskCacheLocked(cacheDir: File) {
        val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_DISK_CACHE_BYTES) return
        val sortedByOldest = files.sortedBy { it.lastModified() }
        for (file in sortedByOldest) {
            if (total <= MAX_DISK_CACHE_BYTES * 3 / 4) break
            val size = file.length()
            if (file.delete()) {
                total -= size
            }
        }
    }

    /**
     * 降采样解码文件。
     *
     * 1. 首选 ImageDecoder + setTargetSize：解码器直接按目标尺寸出图，不先解全尺寸。
     * 2. ImageDecoder 不可用/失败时退回 BitmapFactory：inJustDecodeBounds 量尺寸 → 算 inSampleSize。
     * 3. 任意一次解码抛 OutOfMemoryError 就降级到 1/2 尺寸重试一次，仍失败返回 null（上层置 Failed）。
     */
    internal fun decodeSampledFile(file: File, maxDimensionPx: Int): ImageBitmap? {
        val limit = maxDimensionPx.coerceAtLeast(256)
        decodeWithOomFallback(limit) { target -> decodeFileWithImageDecoder(file, target) }
            ?.let { return it }
        return decodeWithOomFallback(limit) { target -> decodeFileWithBitmapFactory(file, target) }
    }

    /** 按 target 尺寸解码，OOM 时把 target 砍半再试一次。 */
    private inline fun decodeWithOomFallback(
        targetPx: Int,
        decode: (Int) -> ImageBitmap?,
    ): ImageBitmap? {
        val first = try {
            decode(targetPx)
        } catch (oom: OutOfMemoryError) {
            null
        } catch (t: Throwable) {
            null
        }
        if (first != null) return first
        val half = (targetPx / 2).coerceAtLeast(64)
        if (half >= targetPx) return null
        return try {
            decode(half)
        } catch (oom: OutOfMemoryError) {
            null
        } catch (t: Throwable) {
            null
        }
    }

    private fun decodeFileWithImageDecoder(file: File, maxDimensionPx: Int): ImageBitmap? {
        val source = ImageDecoder.createSource(file)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            if (w > maxDimensionPx || h > maxDimensionPx) {
                val scale = minOf(
                    maxDimensionPx.toFloat() / w.coerceAtLeast(1),
                    maxDimensionPx.toFloat() / h.coerceAtLeast(1),
                )
                // 宽高都保证 ≥1，setTargetSize 不接受 0。
                decoder.setTargetSize(
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1),
                )
            }
        }.asImageBitmap()
    }

    private fun decodeFileWithBitmapFactory(file: File, maxDimensionPx: Int): ImageBitmap? {
        // 第一遍只量尺寸：inJustDecodeBounds 不分配像素内存。
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while ((w / sample) > maxDimensionPx || (h / sample) > maxDimensionPx) {
            sample *= 2
        }
        // 第二遍按 inSampleSize 解码，内存占用直接降到 1/sample²。
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )?.asImageBitmap()
    }

    internal fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val hex = (byte.toInt() and 0xFF).toString(16)
                if (hex.length == 1) append('0')
                append(hex)
            }
        }
    }
}
