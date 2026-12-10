package io.github.mangi.eta.ui.markdown.rich

import io.github.mangi.eta.ui.markdown.safeLinkUrl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal object RichBlockParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun normalizeLanguage(language: String?): String =
        language?.trim()?.lowercase().orEmpty()

    fun isRichJsonFence(language: String?): Boolean = when (normalizeLanguage(language)) {
        "eta-gallery", "eta-images", "eta-video", "video", "eta-chart", "chart",
        "eta-task", "eta-status", "eta-ui", "eta-form", "eta-doc", "eta-writing", "eta-document",
        -> true
        else -> false
    }

    fun placeholderLabelFor(language: String?): String = when (normalizeLanguage(language)) {
        "eta-gallery", "eta-images" -> "Gallery"
        "eta-video", "video" -> "Video"
        "eta-chart", "chart" -> "Chart"
        "eta-task", "eta-status" -> "Task"
        "eta-ui", "eta-form" -> "Form"
        "eta-doc", "eta-writing", "eta-document" -> "Document"
        else -> "RichBlock"
    }

    fun parseImageGrid(rawBody: String): ImageGridSpec? {
        val element = runCatching { json.parseToJsonElement(rawBody.trim()) }.getOrNull() ?: return null
        val root = element as? JsonObject
        val array = when {
            element is JsonArray -> element
            root != null -> root["items"] as? JsonArray
                ?: root["images"] as? JsonArray
                ?: root["photos"] as? JsonArray
                ?: root["gallery"] as? JsonArray
                ?: root["list"] as? JsonArray
                ?: root["data"] as? JsonArray
                ?: root["results"] as? JsonArray
            else -> null
        } ?: return null
        val items = array.mapNotNull { parseImageItem(it) }.take(8)
        if (items.isEmpty()) return null
        val layout = when (root?.stringProp("layout", "style", "mode")?.lowercase()) {
            "stack", "carousel", "card", "deck" -> ImageGalleryLayout.Stack
            "grid" -> ImageGalleryLayout.Grid
            else -> ImageGalleryLayout.Auto
        }
        return ImageGridSpec(
            title = root?.stringProp("title", "name", "heading").orEmpty(),
            items = items,
            layout = layout,
            subtitle = root?.stringProp("subtitle", "query", "keyword").orEmpty(),
            badge = root?.stringProp("badge", "tagLabel").orEmpty(),
        )
    }

    private fun parseImageItem(element: JsonElement): ImageGridItemSpec? {
        if (element is JsonPrimitive) {
            val url = element.contentOrNull?.trim().orEmpty()
            val safe = safeImageUrl(url) ?: return null
            return ImageGridItemSpec(url = safe)
        }
        val obj = element as? JsonObject ?: return null
        val rawUrl = obj.stringProp("url", "src", "path", "image", "uri", "link", "href").orEmpty()
        val safe = safeImageUrl(rawUrl) ?: return null
        return ImageGridItemSpec(
            url = safe,
            caption = obj.stringProp("caption", "alt", "label", "description", "desc", "text").orEmpty(),
            aspectRatio = obj.floatProp("aspectRatio", "aspect_ratio", "ratio")?.takeIf { it in 0.1f..10f },
            title = obj.stringProp("title", "name").orEmpty(),
            author = obj.stringProp("author", "artist", "creator", "userName").orEmpty(),
            meta = obj.stringProp("meta", "likes", "bookmarks", "stats", "source_site", "site").orEmpty(),
            referer = obj.stringProp("referer", "referrer"),
            fallbackUrl = obj.stringProp("fallback_url", "fallbackUrl", "thumb", "thumbnail", "turl")?.let { safeImageUrl(it) },
            sourceUrl = obj.stringProp("source_url", "sourceUrl", "pageUrl", "purl")?.let { safeLinkUrl(it) },
        )
    }

    private fun safeImageUrl(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("data:", ignoreCase = true)) return trimmed
        if (trimmed.startsWith("/") || trimmed.startsWith("file://") || trimmed.startsWith("content://")) return trimmed
        return safeLinkUrl(trimmed)
    }

    fun parseVideoCard(rawBody: String): VideoCardSpec? {
        val trimmed = rawBody.trim()
        val element = runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
        if (element is JsonObject) {
            val rawUrl = element.stringProp("url", "src", "path", "video", "uri").orEmpty()
            val safe = sanitizeVideoSource(rawUrl) ?: return null
            return VideoCardSpec(
                url = safe,
                title = element.stringProp("title", "name", "heading").orEmpty(),
                subtitle = element.stringProp("subtitle", "description", "desc", "caption").orEmpty(),
                posterUrl = element.stringProp("posterUrl", "poster_url", "poster", "cover", "thumbnail", "thumb")?.let { safeImageUrl(it) },
                durationSeconds = element.intProp("durationSeconds", "duration_seconds", "duration")?.takeIf { it in 1..86400 },
                aspectRatio = element.floatProp("aspectRatio", "aspect_ratio", "ratio")?.takeIf { it in 0.4f..3.0f },
                referer = element.stringProp("referer", "referrer"),
                sourceUrl = element.stringProp("sourceUrl", "source_url", "pageUrl", "page_url")?.let { safeLinkUrl(it) },
            )
        }
        val single = sanitizeVideoSource(trimmed) ?: return null
        return VideoCardSpec(url = single)
    }

    private fun sanitizeVideoSource(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("/") || trimmed.startsWith("file://") || trimmed.startsWith("content://")) return trimmed
        return safeLinkUrl(trimmed)
    }

    fun isDirectPlayableVideoSource(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return DIRECT_VIDEO_EXTENSIONS.any { path.endsWith(it) }
    }

    private val DIRECT_VIDEO_EXTENSIONS = listOf(".mp4", ".m4v", ".webm", ".mkv", ".mov", ".3gp", ".m3u8", ".mpd")

    private fun JsonObject.stringProp(vararg keys: String): String? {
        for (key in keys) {
            val value = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()
            if (!value.isNullOrEmpty()) return value
        }
        return null
    }

    private fun JsonObject.floatProp(vararg keys: String): Float? {
        for (key in keys) {
            val value = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toFloatOrNull()
            if (value != null) return value
        }
        return null
    }

    private fun JsonObject.intProp(vararg keys: String): Int? {
        for (key in keys) {
            val value = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull()
            if (value != null) return value
        }
        return null
    }
}