package io.github.mangi.eta.ui.markdown.rich

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.chat.rememberChatImageBitmap
import io.github.mangi.eta.ui.markdown.MarkdownStyle
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 富格式视频卡：海报缩略图 + 标题/副标题 + 时长徽章。
 * 直链视频点击后在弹窗内用 VideoView 播放；网页视频跳转来源页/浏览器。
 */
@Composable
internal fun EtaVideoCard(
    spec: VideoCardSpec,
    style: MarkdownStyle,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var playing by remember(spec.url) { mutableStateOf(false) }
    val directPlayable = remember(spec.url) { RichBlockParser.isDirectPlayableVideoSource(spec.url) }
    val poster = spec.posterUrl?.let { rememberChatImageBitmap(source = it, maxDimensionPx = 1200, referer = spec.referer) }
    val ratio = (spec.aspectRatio ?: (16f / 9f)).coerceIn(0.56f, 2.4f)
    val shape = RoundedCornerShape(16.dp)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .clip(shape)
                .background(style.codeBackground, shape)
                .border(0.5.dp, style.subtleBorderColor, shape)
                .clickable {
                    if (directPlayable) {
                        playing = true
                    } else {
                        runCatching { uriHandler.openUri(spec.sourceUrl ?: spec.url) }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (poster != null) {
                Image(
                    bitmap = poster,
                    contentDescription = spec.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.05f),
                                1.0f to Color.Black.copy(alpha = 0.45f),
                            ),
                        ),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Videocam,
                    contentDescription = null,
                    tint = style.secondaryColor,
                    modifier = Modifier.size(36.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (directPlayable) Icons.Rounded.PlayArrow else Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
            spec.durationSeconds?.let { seconds ->
                Text(
                    text = formatDuration(seconds),
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        if (spec.title.isNotBlank()) {
            Text(
                text = spec.title,
                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                color = style.strongColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (spec.subtitle.isNotBlank()) {
            Text(
                text = spec.subtitle,
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp),
                color = style.secondaryColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (playing && directPlayable) {
        Dialog(
            onDismissRequest = { playing = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { playing = false },
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            val controller = MediaController(ctx)
                            controller.setAnchorView(this)
                            setMediaController(controller)
                            setVideoURI(Uri.parse(spec.url))
                            setOnPreparedListener { it.isLooping = false; start() }
                            setOnErrorListener { _, _, _ -> playing = false; true }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun formatDuration(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) {
        "%d:%02d:%02d".format(h, m, s)
    } else {
        "%d:%02d".format(m, s)
    }
}