package io.github.mangi.eta.ui.markdown.rich

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.markdown.StaticMarkdown
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 文档卡片全屏编辑器。保留参考实现的「阅读 / 编辑双模式 + 撤销栈 + 恢复原文 + 复制 + 发回 AI」，
 * 但整页只使用 MiuixTheme 色板与标准 Compose 控件，零 WebView、零毛玻璃。
 */
@Composable
internal fun EtaDocumentEditorDialog(
    spec: DocumentBlockSpec,
    docKey: String,
    initialEditedContent: String,
    startInEditMode: Boolean,
    onSaveContent: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val host = LocalRichMarkdownHost.current
    val history = remember(docKey) { DocumentEditHistory(initialEditedContent) }
    var editing by rememberSaveable(docKey, startInEditMode) { mutableStateOf(startInEditMode) }
    var currentText by rememberSaveable(docKey) { mutableStateOf(history.current) }
    var copied by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val onSurface = MiuixTheme.colorScheme.onSurface
    val onSurfaceVariant = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val divider = MiuixTheme.colorScheme.outline
    val accent = MiuixTheme.colorScheme.primary
    val container = MiuixTheme.colorScheme.surfaceContainer
    val background = MiuixTheme.colorScheme.surface
    val disabled = divider.copy(alpha = 0.5f)

    fun applyText(next: String, commit: Boolean) {
        currentText = next
        if (commit) {
            history.commit(next)
            onSaveContent(next)
        }
    }

    fun undo() {
        if (!history.canUndo) return
        val next = history.undo()
        currentText = next
        onSaveContent(next)
    }

    fun redo() {
        if (!history.canRedo) return
        val next = history.redo()
        currentText = next
        onSaveContent(next)
    }

    fun restoreOriginal() {
        val original = history.original
        history.commit(original)
        currentText = original
        onSaveContent(original)
    }

    fun saveAndClose() {
        onSaveContent(currentText)
        onDismiss()
    }

    DisposableEffect(Unit) {
        onDispose { onSaveContent(currentText) }
    }

    Dialog(
        onDismissRequest = { saveAndClose() },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(background)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // 顶部导航：返回 + 类型徽章 + 历史操作 + 阅读/编辑切换 + 复制。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EditorIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.rich_doc_close),
                    tint = onSurface,
                    onClick = { saveAndClose() },
                )
                Spacer(modifier = Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(container)
                        .border(0.5.dp, divider, RoundedCornerShape(7.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = spec.kind.displayLabel(),
                        style = MiuixTheme.textStyles.footnote2.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = spec.title.ifBlank { stringResource(R.string.rich_doc_untitled) },
                    style = MiuixTheme.textStyles.footnote1.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                EditorIconButton(
                    icon = Icons.Rounded.Undo,
                    contentDescription = stringResource(R.string.rich_doc_undo),
                    tint = if (history.canUndo) onSurface else disabled,
                    enabled = history.canUndo,
                    onClick = { undo() },
                )
                EditorIconButton(
                    icon = Icons.Rounded.Redo,
                    contentDescription = stringResource(R.string.rich_doc_redo),
                    tint = if (history.canRedo) onSurface else disabled,
                    enabled = history.canRedo,
                    onClick = { redo() },
                )
                EditorIconButton(
                    icon = if (editing) Icons.Rounded.Visibility else Icons.Rounded.Edit,
                    contentDescription = stringResource(
                        if (editing) R.string.rich_doc_mode_read else R.string.rich_doc_mode_edit,
                    ),
                    tint = onSurface,
                    onClick = { editing = !editing },
                )
                EditorIconButton(
                    icon = if (copied) Icons.Rounded.Done else Icons.Rounded.ContentCopy,
                    contentDescription = stringResource(
                        if (copied) R.string.copy_copied else R.string.copy_code,
                    ),
                    tint = if (copied) accent else onSurface,
                    onClick = {
                        if (currentText.isBlank()) return@EditorIconButton
                        clipboard.setText(AnnotatedString(currentText))
                        copied = true
                        scope.launch {
                            delay(1400)
                            copied = false
                        }
                    },
                )
            }

            // 模式说明行：切换模式时给出即时反馈。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(
                        if (editing) R.string.rich_doc_mode_edit else R.string.rich_doc_mode_read,
                    ),
                    style = MiuixTheme.textStyles.footnote2.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = accent,
                )
                Text(
                    text = stringResource(
                        R.string.rich_doc_placeholder_hint,
                        currentText.length,
                    ),
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp),
                    color = onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 正文：阅读态走 StaticMarkdown 原生渲染；编辑态走 BasicTextField。
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(container)
                    .border(0.5.dp, divider, RoundedCornerShape(14.dp))
                    .verticalScroll(scrollState),
            ) {
                if (editing) {
                    BasicTextField(
                        value = currentText,
                        onValueChange = { applyText(it, commit = true) },
                        cursorBrush = SolidColor(accent),
                        textStyle = TextStyle(
                            color = onSurface,
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            fontFamily = FontFamily.Default,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 420.dp)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                } else {
                    SelectionContainer {
                        if (currentText.isBlank()) {
                            Text(
                                text = stringResource(R.string.rich_doc_empty),
                                style = MiuixTheme.textStyles.footnote2.copy(
                                    fontSize = 13.sp,
                                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                ),
                                color = onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                        } else {
                            StaticMarkdown(
                                content = currentText,
                                tone = MarkdownTone.Answer,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                        }
                    }
                }
            }

            // 底栏：字数 / 已编辑 / 恢复原文 / 发回 AI。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, divider)
                    .background(background)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.rich_doc_char_count, currentText.length),
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
                    color = onSurfaceVariant,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.width(8.dp))
                if (currentText != history.original) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(accent.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.rich_doc_edited_badge),
                            style = MiuixTheme.textStyles.footnote2.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = accent,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = stringResource(R.string.rich_doc_restore_original),
                    style = MiuixTheme.textStyles.footnote2.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { restoreOriginal() }
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                )
                if (host != null && currentText.isNotBlank()) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(accent)
                            .clickable {
                                host.onSendPrompt(
                                    RichInteractionFormatter.formatDocumentFollowUpPrompt(
                                        title = spec.title,
                                        revisedContent = currentText,
                                    ),
                                )
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Send,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.surface,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.rich_doc_send_to_ai),
                            style = MiuixTheme.textStyles.footnote2.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MiuixTheme.colorScheme.surface,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/** 编辑器顶部图标按钮，替代 FlatCircleIconButton，保持 34dp 圆形点击区。 */
@Composable
private fun EditorIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = contentDescription, tint = tint)
    }
}

/** 文档类型中文标签，供卡片与编辑器徽章复用。 */
@Composable
internal fun DocumentBlockKind.displayLabel(): String = stringResource(
    when (this) {
        DocumentBlockKind.Article -> R.string.rich_doc_kind_article
        DocumentBlockKind.Email -> R.string.rich_doc_kind_email
        DocumentBlockKind.Outline -> R.string.rich_doc_kind_outline
        DocumentBlockKind.Notes -> R.string.rich_doc_kind_notes
        DocumentBlockKind.CodeDoc -> R.string.rich_doc_kind_codedoc
        DocumentBlockKind.Generic -> R.string.rich_doc_kind_generic
    },
)
