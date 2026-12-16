package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.markdown.StaticMarkdown
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet

/**
 * 上下文压缩胶囊点开后的摘要回看：正文就是当时写进模型上下文的摘要，
 * 只读、可选中复制；不参与后续请求，也不触发重新压缩。
 */
@Composable
internal fun CompactionSummarySheet(
    show: Boolean,
    summaryText: String,
    tokensBefore: Int? = null,
    coveredUserTurns: Int? = null,
    onDismiss: () -> Unit,
) {
    // 复制动作沿用 SelectionCopyDialog 的剪贴板写法；点击后文案短暂切换为已复制。
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }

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
            // 元信息行：有值才显示，置于摘要正文上方。
            if (tokensBefore != null || coveredUserTurns != null) {
                val meta = buildList {
                    tokensBefore?.let { add(stringResource(R.string.compaction_meta_tokens_before, it)) }
                    coveredUserTurns?.let { add(stringResource(R.string.compaction_meta_covered_turns, it)) }
                }
                Text(
                    text = meta.joinToString(" · "),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            StaticMarkdown(
                content = summaryText,
                tone = MarkdownTone.Thinking,
                modifier = Modifier.fillMaxWidth(),
            )
            // 底部复制按钮：把整段摘要正文写入系统剪贴板，点击后短暂显示已复制。
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                EtaTextButton(
                    text = stringResource(
                        if (copied) R.string.copy_copied else R.string.compaction_summary_copy,
                    ),
                    onClick = {
                        clipboardManager.setText(AnnotatedString(summaryText))
                        copied = true
                    },
                )
            }
        }
    }
}
