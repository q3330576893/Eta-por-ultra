package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.TerminalDirectoryBrowser
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 目录浏览器顶部的一键跳转目标（工作区、主目录、共享文件夹等）。 */
internal data class DirectoryShortcut(val label: String, val path: String)

/**
 * 目录选择弹窗：输入框可手打路径，快捷 chip 一键跳转，列表逐级浏览子目录。
 *
 * 与上游 Eta Flat 的 DirectoryBrowserDialog 行为一致，只把 Glass 组件换成 miuix：
 * 列表结果由调用方注入（[list]），Linux 与 Android 侧各自用 [TerminalDirectoryBrowser] 执行。
 */
@Composable
internal fun DirectoryBrowserDialog(
    show: Boolean,
    title: String,
    initialPath: String,
    shortcuts: List<DirectoryShortcut>,
    list: suspend (String) -> TerminalDirectoryBrowser.Listing,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    extraAction: (@Composable () -> Unit)? = null,
) {
    OverlayBottomSheet(
        show = show,
        title = title,
        onDismissRequest = onDismiss,
    ) {
        key(show, initialPath) {
            DirectoryBrowserBody(
                initialPath = initialPath,
                shortcuts = shortcuts,
                list = list,
                onDismiss = onDismiss,
                onSelect = onSelect,
                extraAction = extraAction,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectoryBrowserBody(
    initialPath: String,
    shortcuts: List<DirectoryShortcut>,
    list: suspend (String) -> TerminalDirectoryBrowser.Listing,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    extraAction: (@Composable () -> Unit)?,
) {
    val start = remember(initialPath) {
        TerminalDirectoryBrowser.normalizeDirectory(initialPath) ?: "/"
    }
    var path by remember(start) { mutableStateOf(start) }
    var listing by remember(start) { mutableStateOf<TerminalDirectoryBrowser.Listing?>(null) }
    LaunchedEffect(path) {
        listing = null
        listing = list(path)
    }
    val current = listing
    val colors = MiuixTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextField(
            value = path,
            onValueChange = { raw ->
                val normalized = TerminalDirectoryBrowser.normalizeDirectory(raw)
                path = normalized ?: raw
            },
            label = stringResource(R.string.shared_folders_path_label),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (shortcuts.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                shortcuts.forEach { shortcut ->
                    BrowserChip(
                        label = shortcut.label,
                        selected = path == shortcut.path,
                        onClick = { path = shortcut.path },
                    )
                }
            }
        }

        if (extraAction != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                extraAction()
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = 280.dp),
        ) {
            when {
                current == null -> Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) { InfiniteProgressIndicator(size = 24.dp) }
                current is TerminalDirectoryBrowser.Listing.Failure -> Text(
                    text = stringResource(current.reason.messageRes()),
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.error,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                current is TerminalDirectoryBrowser.Listing.Success -> {
                    val parent = TerminalDirectoryBrowser.parentOf(current.path)
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        if (parent != null) {
                            item {
                                DirectoryRow(
                                    label = "..",
                                    onClick = { path = parent },
                                )
                            }
                        }
                        items(current.directories) { name ->
                            DirectoryRow(
                                label = name,
                                onClick = {
                                    TerminalDirectoryBrowser.normalizeDirectory("${current.path}/$name")
                                        ?.let { path = it }
                                },
                            )
                        }
                    }
                }
            }
        }

        DialogActions(
            confirmText = stringResource(R.string.directory_browser_select),
            onCancel = onDismiss,
            onConfirm = { onSelect(path) },
            confirmEnabled = current is TerminalDirectoryBrowser.Listing.Success,
        )
    }
}

@Composable
private fun DirectoryRow(
    label: String,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = if (label == "..") Icons.Rounded.FolderOpen else Icons.Rounded.Folder,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = colors.onSurfaceVariantSummary,
        )
        Text(
            text = label,
            style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp),
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BrowserChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.primary.copy(alpha = if (selected) 0.16f else 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
            color = if (selected) colors.primary else colors.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}

private fun TerminalDirectoryBrowser.Reason.messageRes(): Int = when (this) {
    TerminalDirectoryBrowser.Reason.LINUX_NOT_READY -> R.string.directory_browser_linux_not_ready
    TerminalDirectoryBrowser.Reason.ROOT_REQUIRED -> R.string.directory_browser_root_required
    TerminalDirectoryBrowser.Reason.UNREADABLE -> R.string.shared_folders_browse_unavailable
}
