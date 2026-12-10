package io.github.mangi.eta.data.update

import android.content.Context
import android.os.StatFs
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** 最新可用版本信息，[version] 已去掉 tag 的 v 前缀，附带双网盘高速下载信息。 */
internal data class AppLatestRelease(
    val version: String,
    val url: String,
    val changelog: String = "",
    val quarkUrl: String = EtaUltraLinks.DEFAULT_QUARK_URL,
    val quarkPasscode: String = EtaUltraLinks.DEFAULT_QUARK_PASSCODE,
    val baiduUrl: String = EtaUltraLinks.DEFAULT_BAIDU_URL,
    val baiduPasscode: String = EtaUltraLinks.DEFAULT_BAIDU_PASSCODE,
    val versionCode: Long = 0L,
    /** 清单或 Release 资产里的 APK 直链；为空时由 [AppUpdateApkDownloader.resolveApkUrl] 推导。 */
    val apkUrl: String = "",
)

/**
 * 应用更新检查：优先按序通过无缓存国内实时镜像读取仓内 `update.json`，
 * 全部失败后再回落至 GitHub Releases API / 302 探测。
 *
 * 支持从 `update.json` 或 Release body 提取双网盘链接与提取码，
 * 未填写时自动回落至 [EtaUltraLinks] 中的长期网盘分享链接。
 *
 * 远程 JSON 一律走 `opt*` + 默认值读取；所有对外链接都先经
 * [EtaUltraLinks.normalizeHttpsUrl] 归一化，非 http(s) 直接丢弃。
 */
internal object AppUpdateChecker {

    fun fetchLatest(): AppLatestRelease {
        val manifestResult = runCatching { fetchLatestFromManifestMirrors() }
        manifestResult.getOrNull()?.let { return it }
        val manifestError = manifestResult.exceptionOrNull()
        return try {
            fetchLatestFromGitHubRelease()
        } catch (fallbackError: Exception) {
            // 保留清单侧的失败原因，避免只看到兜底路径的报错。
            if (manifestError != null && manifestError !== fallbackError) {
                fallbackError.addSuppressed(manifestError)
            }
            throw fallbackError
        }
    }

    private fun fetchLatestFromManifestMirrors(): AppLatestRelease {
        var lastError: Throwable? = null
        for (manifestUrl in EtaUltraLinks.UPDATE_MANIFEST_URLS) {
            val request = Request.Builder()
                .url(manifestUrl)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
                .header("User-Agent", USER_AGENT)
                .build()
            val result = runCatching {
                manifestClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Update manifest request failed (HTTP ${response.code})")
                    }
                    parseUpdateManifestJson(response.body.string())
                }
            }
            result.getOrNull()?.let { return it }
            lastError = result.exceptionOrNull() ?: lastError
        }
        throw (lastError ?: IOException("All update manifest mirrors failed"))
    }

    private fun fetchLatestFromGitHubRelease(): AppLatestRelease {
        val request = Request.Builder()
            .url(EtaUltraLinks.LATEST_RELEASE_API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .build()
        val apiResult = runCatching {
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> parseReleaseJson(response.body.string())
                    response.code == 404 -> noPublishedRelease()
                    response.code == 403 || response.code == 429 || response.code >= 500 -> null
                    else -> throw IOException("GitHub Release 请求失败（HTTP ${response.code}）")
                }
            }
        }
        val direct = apiResult.getOrNull()
        if (direct != null) return direct
        val apiError = apiResult.exceptionOrNull()
        // 非网络类异常（例如响应结构损坏）不再兜底，直接抛出；其余走无速率限制的 302 探测。
        if (apiError != null && apiError !is IOException) {
            throw apiError
        }
        return runCatching { fetchLatestFromWebRedirect() }
            .getOrElse { fallbackErr ->
                throw (apiError ?: fallbackErr)
            }
    }

    private fun fetchLatestFromWebRedirect(): AppLatestRelease {
        val request = Request.Builder()
            .url(EtaUltraLinks.LATEST_RELEASE_WEB_URL)
            .head()
            .header("User-Agent", USER_AGENT)
            .build()
        noRedirectClient.newCall(request).execute().use { response ->
            if (response.code == 404) return noPublishedRelease()
            if (response.code in 300..399) {
                parseRedirectLocation(response.header("Location"))?.let { return it }
            }
            throw IOException("GitHub Release 请求失败（HTTP ${response.code}）")
        }
    }

    internal fun parseRedirectLocation(location: String?): AppLatestRelease? {
        val raw = location?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val absolute = when {
            raw.startsWith("http://", ignoreCase = true) ||
                raw.startsWith("https://", ignoreCase = true) -> raw
            raw.startsWith("/") -> "https://github.com$raw"
            else -> "https://github.com/$raw"
        }
        // 只信任 GitHub 自己的 https 跳转，避免被中间人引到任意站点。
        val safeUrl = EtaUltraLinks.normalizeHttpsUrl(absolute) ?: return null
        if (!isGitHubHost(safeUrl)) return null
        val tagMatch = RELEASE_TAG_PATH_REGEX.find(safeUrl)
        if (tagMatch != null) {
            val tag = tagMatch.groupValues[1].trim()
            if (tag.isEmpty()) return null
            return AppLatestRelease(
                version = stripTagPrefix(tag),
                url = safeUrl,
            )
        }
        val normalizedPath = safeUrl.substringBefore('?').substringBefore('#').trimEnd('/')
        if (normalizedPath.endsWith("/releases")) {
            return noPublishedRelease()
        }
        return null
    }

    private fun noPublishedRelease(): AppLatestRelease = AppLatestRelease(
        version = "0.0.0",
        url = "${EtaUltraLinks.REPO_URL}/releases",
    )

    internal fun parseUpdateManifestJson(rawJson: String): AppLatestRelease {
        val json = runCatching { JSONObject(rawJson) }
            .getOrElse {
                throw IOException("Update manifest is not valid JSON", it)
            }
        val version = stripTagPrefix(json.optCleanString("version"))
        val versionCode = json.optLong("versionCode", 0L).coerceAtLeast(0L)
        if (version.isEmpty() && versionCode <= 0L) {
            throw IOException("Update manifest missing version and versionCode")
        }
        val changelog = truncateChangelog(json.optCleanString("changelog"))
        val quarkUrl = EtaUltraLinks.normalizeHttpsUrl(json.optCleanString("quarkUrl"))
            ?: EtaUltraLinks.DEFAULT_QUARK_URL
        val quarkPasscode = resolvePasscode(
            explicit = json.optCleanString("quarkPasscode"),
            url = quarkUrl,
            fallback = EtaUltraLinks.DEFAULT_QUARK_PASSCODE,
        )
        val baiduUrl = EtaUltraLinks.normalizeHttpsUrl(json.optCleanString("baiduUrl"))
            ?: EtaUltraLinks.DEFAULT_BAIDU_URL
        val baiduPasscode = resolvePasscode(
            explicit = json.optCleanString("baiduPasscode"),
            url = baiduUrl,
            fallback = EtaUltraLinks.DEFAULT_BAIDU_PASSCODE,
        )
        val homepage = EtaUltraLinks.normalizeHttpsUrl(json.optCleanString("homepage"))
            ?: EtaUltraLinks.CHANGELOG_WEB_URL
        val apkUrl = EtaUltraLinks.normalizeHttpsUrl(json.optCleanString("apkUrl")).orEmpty()
        return AppLatestRelease(
            version = version.ifEmpty { versionCode.toString() },
            url = homepage,
            changelog = changelog,
            quarkUrl = quarkUrl,
            quarkPasscode = quarkPasscode,
            baiduUrl = baiduUrl,
            baiduPasscode = baiduPasscode,
            versionCode = versionCode,
            apkUrl = apkUrl,
        )
    }

    internal fun parseReleaseJson(rawJson: String): AppLatestRelease {
        val json = runCatching { JSONObject(rawJson) }
            .getOrElse {
                throw IOException("GitHub Release 响应不是有效 JSON", it)
            }
        val tag = json.optCleanString("tag_name")
        val url = EtaUltraLinks.normalizeHttpsUrl(json.optCleanString("html_url"))
        if (tag.isEmpty() || url == null) {
            throw IOException("GitHub Release 响应缺少 tag_name/html_url")
        }
        val body = json.optCleanString("body")
        val parsedQuark = extractPanLink(body, QUARK_URL_REGEX)
        val parsedBaidu = extractPanLink(body, BAIDU_URL_REGEX)
        val changelog = extractChangelogSummary(body)
        return AppLatestRelease(
            version = stripTagPrefix(tag),
            url = url,
            changelog = changelog,
            quarkUrl = parsedQuark?.first ?: EtaUltraLinks.DEFAULT_QUARK_URL,
            quarkPasscode = parsedQuark?.second ?: EtaUltraLinks.DEFAULT_QUARK_PASSCODE,
            baiduUrl = parsedBaidu?.first ?: EtaUltraLinks.DEFAULT_BAIDU_URL,
            baiduPasscode = parsedBaidu?.second ?: EtaUltraLinks.DEFAULT_BAIDU_PASSCODE,
            apkUrl = extractApkAssetUrl(json),
        )
    }

    /** 从 Release 资产列表里取固定 APK 资产；字段全部按 `opt*` 读取，缺失即跳过。 */
    private fun extractApkAssetUrl(json: JSONObject): String {
        val assets = json.optJSONArray("assets") ?: return ""
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            if (!asset.optCleanString("name").equals(EtaUltraLinks.APK_ASSET_NAME, ignoreCase = true)) {
                continue
            }
            EtaUltraLinks.normalizeHttpsUrl(asset.optCleanString("browser_download_url"))
                ?.let { return it }
        }
        return ""
    }

    private fun extractPanLink(body: String, urlRegex: Regex): Pair<String, String>? {
        for (rawLine in body.lineSequence()) {
            val line = rawLine.trim()
            val match = urlRegex.find(line) ?: continue
            val candidate = match.value.trimEnd(')', ']', '>', ',', ';', '。', '，')
            val url = EtaUltraLinks.normalizeHttpsUrl(candidate) ?: continue
            val codeFromQuery = PASSCODE_QUERY_REGEX.find(url)?.groupValues?.getOrNull(1).orEmpty()
            val codeFromLine = PASSCODE_LINE_REGEX.find(line)?.groupValues?.getOrNull(1).orEmpty()
            return url to codeFromLine.ifBlank { codeFromQuery }
        }
        return null
    }

    private fun extractChangelogSummary(body: String): String {
        val cleaned = body.lineSequence()
            .map { it.trimEnd() }
            .filterNot { line ->
                val lower = line.trim().lowercase()
                lower.startsWith("quark:") ||
                    lower.startsWith("baidu:") ||
                    lower.startsWith("夸克网盘") ||
                    lower.startsWith("百度网盘")
            }
            .joinToString("\n")
            .trim()
        return truncateChangelog(cleaned)
    }

    private fun truncateChangelog(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.length <= MAX_CHANGELOG_CHARS) return trimmed
        return trimmed.take(MAX_CHANGELOG_CHARS).trimEnd() + "…"
    }

    private fun resolvePasscode(explicit: String, url: String, fallback: String): String {
        if (explicit.isNotEmpty()) return explicit
        val fromUrl = if (url.isNotEmpty()) {
            PASSCODE_QUERY_REGEX.find(url)?.groupValues?.getOrNull(1).orEmpty()
        } else {
            ""
        }
        // 链接里没带 pwd 时才回落到长期分享的默认提取码，避免返回空串把兜底值弄丢。
        return fromUrl.ifBlank { fallback }
    }

    fun isNewer(
        release: AppLatestRelease,
        currentVersionName: String,
        currentVersionCode: Long,
    ): Boolean {
        if (release.versionCode > 0L && currentVersionCode > 0L && release.versionCode != currentVersionCode) {
            return release.versionCode > currentVersionCode
        }
        return isNewer(release.version, currentVersionName)
    }

    fun isNewer(latest: String, current: String): Boolean = compareVersionNames(latest, current) > 0

    /**
     * 纯函数：按数字分段比较两个版本号，缺失段按 0 处理（`1.0` 与 `1.0.0` 相等）。
     *
     * 规则：忽略 `v`/`V` 前缀、`-debug` 之类的预发布后缀与 `+提交号` 构建元数据；
     * 每段只取前导数字，非数字段视为 0；数字段按位数 + 字典序比较，不受 Long 溢出影响。
     */
    internal fun compareVersionNames(latest: String, current: String): Int {
        if (latest.isBlank() || current.isBlank()) return 0
        val latestSegments = numericSegments(latest)
        val currentSegments = numericSegments(current)
        for (index in 0 until maxOf(latestSegments.size, currentSegments.size)) {
            val compared = compareNumericSegment(
                left = latestSegments.getOrElse(index) { "0" },
                right = currentSegments.getOrElse(index) { "0" },
            )
            if (compared != 0) return compared
        }
        return 0
    }

    private fun numericSegments(version: String): List<String> {
        val core = stripTagPrefix(version)
            .substringBefore('+')
            .substringBefore('-')
        return core.split('.').map { segment ->
            segment.trim().takeWhile { it.isDigit() }.ifEmpty { "0" }
        }
    }

    private fun compareNumericSegment(left: String, right: String): Int {
        val normalizedLeft = left.trimStart('0').ifEmpty { "0" }
        val normalizedRight = right.trimStart('0').ifEmpty { "0" }
        if (normalizedLeft.length != normalizedRight.length) {
            return if (normalizedLeft.length > normalizedRight.length) 1 else -1
        }
        val compared = normalizedLeft.compareTo(normalizedRight)
        return when {
            compared > 0 -> 1
            compared < 0 -> -1
            else -> 0
        }
    }

    /** 只去掉紧跟在数字前的 `v` 前缀，避免把 "version" 之类的词误截断。 */
    private fun stripTagPrefix(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.length <= 1) return trimmed
        val first = trimmed[0]
        if ((first == 'v' || first == 'V') && trimmed[1].isDigit()) {
            return trimmed.substring(1)
        }
        return trimmed
    }

    private fun isGitHubHost(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()?.lowercase() ?: return false
        return host == "github.com" || host == "www.github.com"
    }

    /**
     * Android 的 [JSONObject.optString] 遇到 JSON `null` 会返回字面量 "null"，
     * 远程字段统一经此清洗，避免把 "null" 当成版本号或链接。
     */
    private fun JSONObject.optCleanString(key: String): String {
        val raw = optString(key).trim()
        return if (raw.equals("null", ignoreCase = true)) "" else raw
    }

    private val manifestClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val noRedirectClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val RELEASE_TAG_PATH_REGEX = Regex("""/releases/tag/([^/?#]+)""")

    private val QUARK_URL_REGEX = Regex("""https?://pan\.quark\.cn/s/[A-Za-z0-9?=&_-]+""", RegexOption.IGNORE_CASE)
    private val BAIDU_URL_REGEX = Regex("""https?://pan\.baidu\.com/s/[A-Za-z0-9?=&_-]+""", RegexOption.IGNORE_CASE)
    private val PASSCODE_QUERY_REGEX = Regex("""[?&]pwd=([A-Za-z0-9]{4,8})""", RegexOption.IGNORE_CASE)
    private val PASSCODE_LINE_REGEX = Regex("""(?:提取码|密码|pwd)\s*[:：=]?\s*([A-Za-z0-9]{4,8})""", RegexOption.IGNORE_CASE)
    private const val MAX_CHANGELOG_CHARS = 500
    private const val USER_AGENT = "Eta-Ultra-Update-Checker"
}

/** APK 下载失败分类；只用于提示与日志，不向 UI 抛异常。 */
internal enum class ApkDownloadFailure {
    InvalidUrl,
    InsufficientSpace,
    TooLarge,
    MissingContentLength,
    ContentLengthMismatch,
    Network,
    Write,
}

/** APK 下载结果：成功时给出落盘文件与字节数。 */
internal sealed interface ApkDownloadResult {
    data class Success(val file: File, val bytes: Long) : ApkDownloadResult
    data class Failure(val reason: ApkDownloadFailure, val detail: String = "") : ApkDownloadResult
}

/**
 * 更新 APK 下载器：https-only、Content-Length 必填、单包上限 300MB、写前检查可用空间。
 *
 * 默认落到 `filesDir/updates`（FileProvider 的 `files-path .` 已覆盖，便于后续交给安装器）；
 * 先写 `.part` 临时文件，长度校验通过后再替换目标文件，失败不会留下半截 APK。
 */
internal object AppUpdateApkDownloader {
    /** 单个更新包上限 300MB，超过即拒绝，避免异常清单把磁盘写满。 */
    const val MAX_APK_BYTES: Long = 300L * 1024L * 1024L

    private const val FREE_SPACE_MARGIN_BYTES: Long = 16L * 1024L * 1024L
    private const val PROGRESS_INTERVAL_BYTES: Long = 512L * 1024L
    private const val USER_AGENT = "Eta-Ultra-Update-Downloader"

    private val RELEASE_TAG_URL_REGEX =
        Regex("""^https://github\.com/([^/]+)/([^/]+)/releases/tag/([^/?#]+)$""", RegexOption.IGNORE_CASE)

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .build()

    /** 解析可下载的 APK 直链：优先清单显式地址，其次由 Release 页面推导固定资产。 */
    fun resolveApkUrl(release: AppLatestRelease): String? {
        EtaUltraLinks.normalizeHttpsUrl(release.apkUrl)?.let { return it }
        val page = EtaUltraLinks.normalizeHttpsUrl(release.url) ?: return null
        val match = RELEASE_TAG_URL_REGEX.find(page)
        if (match == null) {
            // 页面不是 release tag（例如 /releases 列表页）时退回 latest 固定资产入口。
            return EtaUltraLinks.normalizeHttpsUrl(EtaUltraLinks.LATEST_APK_DOWNLOAD_URL)
        }
        val (owner, repo, tag) = match.destructured
        return EtaUltraLinks.normalizeHttpsUrl(
            "https://github.com/$owner/$repo/releases/download/$tag/${EtaUltraLinks.APK_ASSET_NAME}",
        )
    }

    suspend fun download(
        context: Context,
        release: AppLatestRelease,
        targetDir: File = File(context.filesDir, "updates"),
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        val url = resolveApkUrl(release)
            ?: return@withContext ApkDownloadResult.Failure(ApkDownloadFailure.InvalidUrl)
        val directory = targetDir
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            return@withContext ApkDownloadResult.Failure(ApkDownloadFailure.Write, "无法创建下载目录")
        }
        val safeVersion = release.version
            .filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }
            .ifEmpty { "latest" }
        val target = File(directory, "Eta-Ultra-$safeVersion.apk")
        val partial = File(directory, "$safeVersion.apk.part")
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/octet-stream")
            .header("User-Agent", USER_AGENT)
            .build()
        try {
            downloadClient.newCall(request).execute().use responseUse@ { response ->
                if (!response.isSuccessful) {
                    return@responseUse ApkDownloadResult.Failure(
                        ApkDownloadFailure.Network,
                        "HTTP ${response.code}",
                    )
                }
                val declaredLength = response.body.contentLength()
                if (declaredLength <= 0L) {
                    return@responseUse ApkDownloadResult.Failure(ApkDownloadFailure.MissingContentLength)
                }
                if (declaredLength > MAX_APK_BYTES) {
                    return@responseUse ApkDownloadResult.Failure(
                        ApkDownloadFailure.TooLarge,
                        declaredLength.toString(),
                    )
                }
                val requiredBytes = declaredLength + FREE_SPACE_MARGIN_BYTES
                val availableBytes = runCatching {
                    StatFs(directory.absolutePath).availableBytes
                }.getOrDefault(0L)
                if (availableBytes > 0L && availableBytes < requiredBytes) {
                    return@responseUse ApkDownloadResult.Failure(
                        ApkDownloadFailure.InsufficientSpace,
                        "$availableBytes/$requiredBytes",
                    )
                }
                partial.delete()
                var written = 0L
                var lastReported = 0L
                var tooLarge = false
                partial.outputStream().buffered().use { output ->
                    response.body.byteStream().use { input ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            written += read.toLong()
                            if (written > MAX_APK_BYTES || written > declaredLength) {
                                tooLarge = true
                                break
                            }
                            output.write(buffer, 0, read)
                            if (written - lastReported >= PROGRESS_INTERVAL_BYTES) {
                                lastReported = written
                                onProgress(written, declaredLength)
                            }
                        }
                    }
                }
                if (tooLarge) {
                    partial.delete()
                    return@responseUse ApkDownloadResult.Failure(ApkDownloadFailure.TooLarge)
                }
                if (written != declaredLength) {
                    partial.delete()
                    return@responseUse ApkDownloadResult.Failure(
                        ApkDownloadFailure.ContentLengthMismatch,
                        "$written/$declaredLength",
                    )
                }
                onProgress(written, declaredLength)
                if (target.exists() && !target.delete()) {
                    partial.delete()
                    return@responseUse ApkDownloadResult.Failure(ApkDownloadFailure.Write, "无法覆盖旧文件")
                }
                val moved = partial.renameTo(target) || runCatching {
                    partial.copyTo(target, overwrite = true)
                    partial.delete()
                    true
                }.getOrDefault(false)
                if (!moved) {
                    partial.delete()
                    return@responseUse ApkDownloadResult.Failure(ApkDownloadFailure.Write, "无法写入目标文件")
                }
                ApkDownloadResult.Success(target, written)
            }
        } catch (cancelled: CancellationException) {
            partial.delete()
            throw cancelled
        } catch (error: Throwable) {
            partial.delete()
            // 落盘类异常单独归类，避免把磁盘写失败误报成网络失败。
            val reason = if (error is FileNotFoundException || error is SecurityException) {
                ApkDownloadFailure.Write
            } else {
                ApkDownloadFailure.Network
            }
            ApkDownloadResult.Failure(reason, error.message.orEmpty())
        }
    }
}
