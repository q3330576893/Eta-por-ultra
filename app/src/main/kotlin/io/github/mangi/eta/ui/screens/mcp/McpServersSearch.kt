package io.github.mangi.eta.ui.screens.mcp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.McpServerSetting
import java.net.URI
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 已添加连接只按名称和地址匹配，不读取鉴权字段，并保持原顺序及对象。 */
internal fun filterConfiguredMcpServers(
    servers: List<McpServerSetting>,
    query: String,
): List<McpServerSetting> {
    val keyword = query.trim()
    if (keyword.isEmpty()) return servers
    return servers.filter { server ->
        server.name.contains(keyword, ignoreCase = true) ||
            server.url.contains(keyword, ignoreCase = true)
    }
}

/** 列表只显示主机名，不展示可能携带凭据的 user-info、路径、查询和 fragment。 */
internal fun mcpServerDisplayHost(url: String): String? =
    runCatching { URI(url).host?.takeIf { it.isNotBlank() } }.getOrNull()

/** 搜索保留原主题材质，用占位提示代替浮动标签，输入与清除按钮始终各有空间。 */
@Composable
internal fun McpServersSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    searchTag: String,
    clearTag: String,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MiuixTheme.colorScheme
    val searchLabel = stringResource(R.string.mcp_navigation_search)
    val searchPlaceholder = stringResource(R.string.mcp_search_placeholder)
    var focused by remember { mutableStateOf(false) }
    fun finishSearch() {
        focusManager.clearFocus()
        keyboard?.hide()
    }
    Row(
        modifier = modifier.fillMaxWidth()
            .squircleSurface(color = colors.surface, cornerRadius = 16.dp)
            .squircleBorder(
                width = if (focused) 1.5.dp else 0.5.dp,
                color = if (focused) colors.primary else colors.dividerLine,
                cornerRadius = 16.dp,
            )
            .padding(start = 12.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = colors.onSurfaceVariantSummary,
        )
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            textStyle = MiuixTheme.textStyles.body1.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { finishSearch() }, onDone = { finishSearch() }),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = searchLabel }
                .testTag(searchTag),
            decorationBox = { input ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = searchPlaceholder,
                            style = MiuixTheme.textStyles.body1,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                    input()
                }
            },
        )
        if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange(""); finishSearch() },
                modifier = Modifier.size(48.dp).testTag(clearTag),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.mcp_navigation_clear_search),
                    modifier = Modifier.size(20.dp),
                    tint = colors.onSurfaceVariantSummary,
                )
            }
        } else {
            Spacer(modifier = Modifier.size(48.dp))
        }
    }
}

@Composable
internal fun McpResultCount(
    visible: Int,
    total: Int,
    tag: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringResource(R.string.mcp_navigation_result_count, visible, total),
        style = MiuixTheme.textStyles.footnote1,
        fontWeight = FontWeight.Medium,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = modifier.padding(vertical = 2.dp).testTag(tag),
    )
}
