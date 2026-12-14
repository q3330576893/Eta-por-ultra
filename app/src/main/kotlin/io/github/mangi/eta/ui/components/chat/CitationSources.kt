package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 一条回答引用到的外部来源。 */
@Immutable
internal data class MessageSource(
    val title: String,
    val url: String,
)

@Immutable
internal data class MessageCitationParseResult(
    val text: String,
    val sources: List<MessageSource>,
)

private val INLINE_CITATION = Regex("""\[\[(\d+)]]\(<([^>]+)>\)""")

/**
 * 正文里的 `[[n]](<url>)` 是上一版模型引用写法。新版不在正文插角标：
 * 这里把标记从展示文本里摘掉，按出现顺序去重后交给底部的「参考来源」胶囊。
 */
internal fun extractCitationSources(raw: String): MessageCitationParseResult {
    if (!raw.contains("[[") || !raw.contains("]](<")) {
        return MessageCitationParseResult(raw, emptyList())
    }
    val sources = linkedMapOf<String, MessageSource>()
    INLINE_CITATION.findAll(raw).forEach { match ->
        val url = match.groupValues[2].trim()
        if (url.isBlank()) return@forEach
        sources.getOrPut(url) {
            val host = runCatching { java.net.URI(url).host }.getOrNull()
                ?.removePrefix("www.")
                ?.takeIf { it.isNotBlank() }
            MessageSource(title = host ?: url, url = url)
        }
    }
    if (sources.isEmpty()) return MessageCitationParseResult(raw, emptyList())
    val cleaned = INLINE_CITATION.replace(raw) { "" }
        .replace(Regex("""[ \t]+\n"""), "\n")
        .replace(Regex(""" {2,}"""), " ")
        .trimEnd()
    return MessageCitationParseResult(cleaned, sources.values.toList())
}

/** 回答底部的轻量来源胶囊：正文保持纯净，点开才展示完整链接。 */
@Composable
internal fun MessageSourcesPill(
    messageId: String,
    sources: List<MessageSource>,
    modifier: Modifier = Modifier,
) {
    if (sources.isEmpty()) return
    var showSheet by rememberSaveable(messageId) { mutableStateOf(false) }
    val shape = RoundedCornerShape(percent = 50)
    val tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
    MessageSourcesSheet(
        show = showSheet,
        sources = sources,
        onDismiss = { showSheet = false },
    )
    Row(
        modifier = modifier
            .clip(shape)
            .background(MiuixTheme.colorScheme.surfaceContainer, shape)
            .clickable { showSheet = true }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Language,
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = tint,
        )
        Text(
            text = stringResource(R.string.chat_sources_pill, sources.size),
            style = MiuixTheme.textStyles.footnote1.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun MessageSourcesSheet(
    show: Boolean,
    sources: List<MessageSource>,
    onDismiss: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    OverlayBottomSheet(
        show = show,
        title = stringResource(R.string.chat_sources_title),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 480.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            sources.forEachIndexed { index, source ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            runCatching { uriHandler.openUri(source.url) }
                        }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${index + 1}",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(24.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = source.title,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = source.url,
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}
