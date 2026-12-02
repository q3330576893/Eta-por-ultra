package io.github.mangi.eta.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.Html
import android.text.style.URLSpan
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.runtime.SearchSuggestionsPayload
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 一条搜索建议引用：标题给人看，URL 用来打开浏览器。 */
internal data class CitationLink(val title: String, val url: String) {
    val host: String?
        get() = runCatching { url.toUri().host }.getOrNull()?.takeIf { it.isNotBlank() }
}

/** 单轮最多展示的引用条数；服务端本来只给几条，这里再兜一层。 */
internal const val MAX_CITATION_LINKS = 8

/**
 * 从官方建议的 HTML 里抽出链接。
 *
 * 以前把整段 HTML 塞进 WebView 渲染，WebView 初始化在部分机型上会直接 SIGTRAP（Vulkan 驱动），
 * 而且每条消息都多一个 WebView 实例。这里只取链接，原生排版，代价是丢掉原始 CSS 样式。
 */
internal fun extractCitationLinks(html: String, limit: Int = MAX_CITATION_LINKS): List<CitationLink> {
    if (html.isBlank() || limit <= 0) return emptyList()
    val spanned = runCatching { Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT) }.getOrNull() ?: return emptyList()
    if (spanned.isEmpty()) return emptyList()
    return spanned.getSpans(0, spanned.length, URLSpan::class.java)
        .asSequence()
        .mapNotNull { span ->
            val uri = runCatching { span.url.toUri() }.getOrNull() ?: return@mapNotNull null
            if (!isSearchSuggestionLink(uri)) return@mapNotNull null
            val start = spanned.getSpanStart(span).coerceIn(0, spanned.length)
            val end = spanned.getSpanEnd(span).coerceIn(start, spanned.length)
            val label = spanned.subSequence(start, end).toString().trim()
            CitationLink(title = label.ifEmpty { uri.host ?: span.url }, url = span.url)
        }
        .distinctBy { it.url }
        .take(limit)
        .toList()
}

/** 官方建议的原生渲染：一行标题 + 若干可点链接。 */
@Composable
internal fun SearchSuggestionsView(html: String, modifier: Modifier = Modifier) {
    if (!SearchSuggestionsPayload.isValidHtml(html)) return
    val links = remember(html) { extractCitationLinks(html) }
    if (links.isEmpty()) return
    val context = LocalContext.current
    Column(
        modifier = modifier.fillMaxWidth().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = stringResource(R.string.eta_chat_citations_title),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        links.forEach { link ->
            Text(
                text = link.title,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { context.openCitation(link.url) }
                    .padding(vertical = 4.dp),
            )
        }
    }
}

private fun Context.openCitation(url: String) {
    val uri = url.toUri()
    if (!isSearchSuggestionLink(uri)) return
    try {
        startActivity(
            Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, getString(R.string.eta_chat_citation_no_browser), Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(this, getString(R.string.eta_chat_citation_blocked), Toast.LENGTH_SHORT).show()
    }
}

internal fun isSearchSuggestionLink(uri: Uri): Boolean =
    (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
        !uri.host.isNullOrBlank()
