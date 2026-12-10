package io.github.mangi.eta.ui.markdown.rich

internal enum class ImageGalleryLayout { Auto, Grid, Stack }

internal data class ImageGridItemSpec(
    val url: String,
    val caption: String = "",
    val aspectRatio: Float? = null,
    val title: String = "",
    val author: String = "",
    val meta: String = "",
    val referer: String? = null,
    val fallbackUrl: String? = null,
    val sourceUrl: String? = null,
)

internal data class ImageGridSpec(
    val title: String = "",
    val items: List<ImageGridItemSpec> = emptyList(),
    val layout: ImageGalleryLayout = ImageGalleryLayout.Auto,
    val subtitle: String = "",
    val badge: String = "",
)

internal data class VideoCardSpec(
    val url: String,
    val title: String = "",
    val subtitle: String = "",
    val posterUrl: String? = null,
    val durationSeconds: Int? = null,
    val aspectRatio: Float? = null,
    val referer: String? = null,
    val sourceUrl: String? = null,
)