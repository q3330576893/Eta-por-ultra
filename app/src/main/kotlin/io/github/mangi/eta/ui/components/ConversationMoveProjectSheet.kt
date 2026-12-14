package io.github.mangi.eta.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.Project
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.layout.DialogDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

/**
 * 「移动到项目」底部弹层（移植自 eta-flat v4.4.0 的项目分组）。
 *
 * 与 [ConversationMoveCategorySheet] 同一套视觉：可滚动列表 + 当前项打勾 + 末尾新建。
 * 首项固定是「独立对话」，用来把会话从项目里移出来。
 */
@Composable
internal fun ConversationMoveProjectSheet(
    conversationTitle: String?,
    projects: List<Project>,
    currentProjectId: String?,
    onPick: (String?) -> Unit,
    onCreateAndPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    WindowDialog(
        show = conversationTitle != null,
        cornerRadius = DialogDefaults.CornerRadius,
        title = stringResource(R.string.project_move_title),
        onDismissRequest = onDismiss,
    ) {
        if (conversationTitle != null) {
            val shownTitle = conversationTitle.ifBlank { stringResource(R.string.conversation_unnamed) }
            var creating by remember { mutableStateOf(false) }
            var newName by remember { mutableStateOf("") }
            val ordered = remember(projects) { projects.sortedBy { it.createdAt } }
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = shownTitle,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 8.dp),
                )
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 4.dp),
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .fillMaxWidth(),
                ) {
                    item(key = "standalone") {
                        ProjectPickRow(
                            label = stringResource(R.string.project_move_none),
                            selected = currentProjectId == null,
                            onClick = { onPick(null); onDismiss() },
                        )
                    }
                    items(ordered, key = { it.id }) { project ->
                        ProjectPickRow(
                            label = project.name,
                            selected = currentProjectId == project.id,
                            onClick = { onPick(project.id); onDismiss() },
                        )
                    }
                    item(key = "create") {
                        if (!creating) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { creating = true }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MiuixIcon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.project_new_title),
                                    style = MiuixTheme.textStyles.body1,
                                    fontSize = 16.sp,
                                    color = MiuixTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                            ) {
                                TextField(
                                    value = newName,
                                    onValueChange = { newName = it },
                                    label = stringResource(R.string.project_name_label),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    TextButton(
                                        text = stringResource(R.string.action_cancel),
                                        onClick = { creating = false; newName = "" },
                                        minWidth = 0.dp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        text = stringResource(R.string.action_confirm),
                                        onClick = {
                                            val name = newName.trim()
                                            if (name.isNotEmpty()) {
                                                onCreateAndPick(name)
                                                onDismiss()
                                            }
                                        },
                                        minWidth = 0.dp,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp).navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun ProjectPickRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.body1,
            fontSize = 16.sp,
            color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            MiuixIcon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
