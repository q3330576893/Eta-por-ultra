package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.markdown.StaticMarkdown
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet

/**
 * 上下文压缩胶囊点开后的摘要回看：正文就是当时写进模型上下文的摘要，
 * 只读、可选中复制；不参与后续请求，也不触发重新压缩。
 */
@Composable
internal fun CompactionSummarySheet(
    show: Boolean,
    summaryText: String,
    onDismiss: () -> Unit,
) {
    OverlayBottomSheet(
        show = show,
        title = stringResource(R.string.context_compaction_summary_title),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            StaticMarkdown(
                content = summaryText,
                tone = MarkdownTone.Thinking,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
