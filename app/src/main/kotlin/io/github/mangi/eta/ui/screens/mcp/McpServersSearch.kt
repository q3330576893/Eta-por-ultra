package io.github.mangi.eta.ui.screens.mcp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.McpServerSetting
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextField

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

/** 短标签在大字体下仍完整显示；搜索和清除均使用原 Miuix 控件。 */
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
    fun finishSearch() {
        focusManager.clearFocus()
        keyboard?.hide()
    }
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextField(
            value = query,
            onValueChange = onQueryChange,
            label = stringResource(R.string.mcp_navigation_search),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { finishSearch() }, onDone = { finishSearch() }),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(searchTag),
        )
        if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange(""); finishSearch() },
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag(clearTag),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.mcp_navigation_clear_search))
            }
        }
    }
}
