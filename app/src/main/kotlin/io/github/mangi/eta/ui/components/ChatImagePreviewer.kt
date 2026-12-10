package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import io.github.mangi.eta.ui.components.chat.ChatImageLoadState
import io.github.mangi.eta.ui.components.chat.rememberChatImageState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Stable
internal class ChatImagePreviewer {
    internal var request by mutableStateOf<ChatImagePreviewRequest?>(null)
        private set
    internal var targetOpen by mutableStateOf(false)
        private set
    internal var activePage by mutableIntStateOf(0)
    private var sessionId by mutableIntStateOf(0)

    fun open(
        images: List<String>,
        initialIndex: Int = 0,
        groupKey: Any? = null,
        sourceBoundsProvider: ((Int) -> Rect?)? = null,
        sourceCornerRadius: Dp = 16.dp,
        onEditImage: ((String) -> Unit)? = null,
        referers: List<String?> = emptyList(),
        fallbacks: List<String?> = emptyList(),
    ) {
        if (images.isEmpty()) return
        val safeIndex = initialIndex.coerceIn(0, images.lastIndex)
        sessionId += 1
        activePage = safeIndex
        request = ChatImagePreviewRequest(
            id = sessionId,
            images = images.toList(),
            initialIndex = safeIndex,
            groupKey = groupKey,
            sourceBoundsProvider = sourceBoundsProvider,
            sourceCornerRadius = sourceCornerRadius,
            onEditImage = onEditImage,
            referers = referers.toList(),
            fallbacks = fallbacks.toList(),
        )
        targetOpen = true
    }

    fun dismiss() {
        targetOpen = false
    }

    fun closeImmediately() {
        targetOpen = false
        request = null
    }

    fun isPresenting(groupKey: Any?, index: Int): Boolean {
        val current = request ?: return false
        return groupKey != null && current.groupKey == groupKey && activePage == index
    }

    internal fun clearIfClosed(id: Int) {
        if (!targetOpen && request?.id == id) {
            request = null
        }
    }
}

internal class ChatImagePreviewRequest(
    val id: Int,
    val images: List<String>,
    val initialIndex: Int,
    val groupKey: Any?,
    val sourceBoundsProvider: ((Int) -> Rect?)?,
    val sourceCornerRadius: Dp,
    val onEditImage: ((String) -> Unit)? = null,
    val referers: List<String?> = emptyList(),
    val fallbacks: List<String?> = emptyList(),
)

internal val LocalChatImagePreviewer = compositionLocalOf<ChatImagePreviewer?> { null }

@Composable
internal fun ChatImagePreviewHost(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val previewer = remember { ChatImagePreviewer() }
    CompositionLocalProvider(LocalChatImagePreviewer provides previewer) {
        Box(modifier = modifier.fillMaxSize()) {
            content()
            val activeRequest = previewer.request
            if (activeRequest != null && previewer.targetOpen) {
                key(activeRequest.id) {
                    ChatImageViewerOverlay(request = activeRequest, previewer = previewer)
                }
            }
        }
    }
}

@Composable
private fun ChatImageViewerOverlay(
    request: ChatImagePreviewRequest,
    previewer: ChatImagePreviewer,
) {
    val pagerState = rememberPagerState(initialPage = request.initialIndex) { request.images.size }
    androidx.compose.runtime.LaunchedEffect(pagerState.currentPage) {
        previewer.activePage = pagerState.currentPage
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f))
            .pointerInput(request.id) {
                detectTapGestures(onTap = { previewer.dismiss() })
            },
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val source = request.images[page]
            val referer = request.referers.getOrNull(page)
            val fallback = request.fallbacks.getOrNull(page)
            ZoomableImage(source = source, referer = referer, fallback = fallback)
        }
        if (request.images.size > 1) {
            Text(
                text = "${pagerState.currentPage + 1} / ${request.images.size}",
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun ZoomableImage(source: String, referer: String?, fallback: String?) {
    val state = rememberChatImageState(source = source, maxDimensionPx = 2400, referer = referer, fallbackUrl = fallback)
    var scale by remember(source) { mutableFloatStateOf(1f) }
    var offset by remember(source) { mutableStateOf(Offset.Zero) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .pointerInput(source) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 5f)
                    offset = if (scale > 1f) offset + pan else Offset.Zero
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            is ChatImageLoadState.Loaded -> Image(
                bitmap = state.bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
            is ChatImageLoadState.Loading -> Text(text = "…", color = Color.White)
            is ChatImageLoadState.Failed -> Text(text = "图片加载失败", color = Color.White.copy(alpha = 0.7f))
        }
    }
}