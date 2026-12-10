package io.github.mangi.eta.ui.markdown.rich

import io.github.mangi.eta.ui.markdown.safeLinkUrl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * `eta-video` / `video` 富媒体 fence 的独立解析器。
 *
 * 与 [RichBlockParser.parseVideoCard] 相比，这里对齐 Eta Flat 完整版语义：
 * - 视频源允许 `/` 绝对路径、`file://`、`content://` 本地三级权限解析入口；
 * - `poster` 额外接受 `data:` 内联图与本地路径；
 * - `aspectRatio` 解析窗口放宽到 `0.4..3.0`，渲染期再由 [clampVideoAspectRatio] 收敛到
 *   `0.65..2.35` 的卡片显示区间；
 * - 顶层允许直接传裸 URL（含本地绝对路径）作为单行容错。
 *
 * 纯函数、无 Android 依赖，可直接用 JUnit4 覆盖。
 */
private val videoJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

/** 卡片渲染允许的最小宽高比（超宽竖屏视频的上限）。 */
internal const val VIDEO_ASPECT_RATIO_MIN = 0.65f

/** 卡片渲染允许的最大宽高比（超宽横屏视频的上限）。 */
internal const val VIDEO_ASPECT_RATIO_MAX = 2.35f

/** 缺省宽高比：16:9。 */
internal const val VIDEO_ASPECT_RATIO_DEFAULT = 16f / 9f

/** 解析期接受的宽高比窗口，超出即视为脏数据丢弃。 */
private const val VIDEO_ASPECT_RATIO_PARSE_MIN = 0.4f
private const val VIDEO_ASPECT_RATIO_PARSE_MAX = 3.0f

/** 时长上限：24 小时，避免脏数据把进度条拉爆。 */
private const val VIDEO_DURATION_MAX_SECONDS = 24 * 60 * 60

/** 可直链播放的视频扩展名（不含查询串/锚点）。 */
private val DIRECT_VIDEO_EXTENSIONS = listOf(
    ".mp4", ".m4v", ".webm", ".mkv", ".mov", ".3gp", ".m3u8", ".mpd",
)

/**
 * 把 `eta-video` fence 的原始 body 解析为 [VideoCardSpec]。
 *
 * 支持两种形态：
 * 1. JSON 对象（键名允许多别名，如 `src` / `path` / `video` / `uri`）；
 * 2. 单行裸值（公开视频 URL 或本地绝对路径），其余字段留空。
 *
 * 非法 JSON 且单行也不构成合法视频源时返回 `null`，由上层回落成代码块/占位符。
 */
internal fun parseVideoCard(rawBody: String): VideoCardSpec? {
    val trimmed = rawBody.trim()
    if (trimmed.isEmpty()) return null

    val element = runCatching { videoJson.parseToJsonElement(trimmed) }.getOrNull()
    if (element is JsonObject) {
        val rawUrl = element.videoStringProp("url", "src", "path", "video", "uri") ?: return null
        val url = sanitizeVideoSource(rawUrl) ?: return null
        return VideoCardSpec(
            url = url,
            title = element.videoStringProp("title", "name", "heading").orEmpty(),
            subtitle = element.videoStringProp("subtitle", "description", "desc", "caption").orEmpty(),
            posterUrl = element
                .videoStringProp("posterUrl", "poster_url", "poster", "cover", "thumbnail", "thumb")
                ?.let { sanitizeVideoPoster(it) },
            durationSeconds = element
                .videoIntProp("durationSeconds", "duration_seconds", "duration")
                ?.takeIf { it in 1..VIDEO_DURATION_MAX_SECONDS },
            aspectRatio = element
                .videoFloatProp("aspectRatio", "aspect_ratio", "ratio")
                ?.takeIf { it.isFinite() && it in VIDEO_ASPECT_RATIO_PARSE_MIN..VIDEO_ASPECT_RATIO_PARSE_MAX },
            referer = element.videoStringProp("referer", "referrer"),
            sourceUrl = element
                .videoStringProp("sourceUrl", "source_url", "pageUrl", "page_url")
                ?.let { safeLinkUrl(it) },
        )
    }

    // 单行容错：直接传入公开视频 URL 或手机本地绝对路径。
    val singleLine = trimmed.lineSequence()
        .map { it.trim().trim('"', '\'', '<', '>') }
        .firstOrNull { it.isNotEmpty() }
        ?: return null
    val safeUrl = sanitizeVideoSource(singleLine) ?: return null
    return VideoCardSpec(url = safeUrl)
}

/**
 * 判断某个源是否具备原生播放能力。
 *
 * 本地路径（`/`、`file://`、`content://`）一律返回 `true`，由卡片内部的三级权限解析决定
 * 最终能否真正解码；网络源必须命中 [DIRECT_VIDEO_EXTENSIONS] 白名单，否则交给网页链接兜底。
 */
internal fun isDirectPlayableVideoSource(url: String): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return false
    val lower = trimmed.lowercase()
    if (trimmed.startsWith("/") || lower.startsWith("file://") || lower.startsWith("content://")) {
        return true
    }
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
    val cleanPath = lower.substringBefore('?').substringBefore('#')
    return DIRECT_VIDEO_EXTENSIONS.any { cleanPath.endsWith(it) }
}

/**
 * 把解析期宽高比收敛到卡片可显示区间 `0.65..2.35`，缺省 16:9。
 *
 * 抽取成独立函数是为了让边界可被单元测试直接覆盖（[EtaVideoCard] 内部同样调用它）。
 */
internal fun clampVideoAspectRatio(value: Float?): Float {
    val resolved = value?.takeIf { it.isFinite() } ?: VIDEO_ASPECT_RATIO_DEFAULT
    return resolved.coerceIn(VIDEO_ASPECT_RATIO_MIN, VIDEO_ASPECT_RATIO_MAX)
}

/** 归一化视频源：本地路径原样保留，其余只放行 http/https（经 [safeLinkUrl]）。 */
private fun sanitizeVideoSource(raw: String): String? {
    val cleaned = raw.trim()
    if (cleaned.isEmpty()) return null
    val lower = cleaned.lowercase()
    if (cleaned.startsWith("/")) return cleaned
    if (lower.startsWith("file://") || lower.startsWith("content://")) return cleaned
    return safeLinkUrl(cleaned)
}

/** 归一化封面源：额外放行 `data:` 内联图与本地路径，便于本地视频抽帧封面。 */
private fun sanitizeVideoPoster(raw: String): String? {
    val cleaned = raw.trim()
    if (cleaned.isEmpty()) return null
    if (cleaned.startsWith("data:", ignoreCase = true)) return cleaned
    return sanitizeVideoSource(cleaned)
}

private fun JsonObject.videoStringProp(vararg keys: String): String? {
    for (key in keys) {
        val value = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()
        if (!value.isNullOrEmpty()) return value
    }
    return null
}

private fun JsonObject.videoFloatProp(vararg keys: String): Float? =
    keys.firstNotNullOfOrNull { key ->
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toFloatOrNull()
    }

private fun JsonObject.videoIntProp(vararg keys: String): Int? =
    keys.firstNotNullOfOrNull { key ->
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toFloatOrNull()?.toInt()
    }
