package io.github.mangi.eta.ui.screens.mcp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.ConnectorCatalog
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.ui.components.EtaArrowPreference
import io.github.mangi.eta.ui.components.EtaPreferenceDefaults
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaPreferenceGroupTitle
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.MiuixPageBottomSpacer
import io.github.mangi.eta.ui.components.MiuixScaffold
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private enum class McpServersTab { SAVED, DOMESTIC, OVERSEAS }

/** 固定地区导航留在滚动容器之外，每栏独立保存列表位置和目录条件。 */
@Composable
internal fun McpServersContent(
    servers: List<McpServerSetting>,
    enabled: Boolean,
    onBack: () -> Unit,
    onCustom: () -> Unit,
    onServer: (McpServerSetting) -> Unit,
    onConfigure: (ConnectorCatalog.Template) -> Unit,
    onGuide: (ConnectorCatalog.Template) -> Unit,
    configuredListState: LazyListState = rememberLazyListState(),
    domesticListState: LazyListState = rememberLazyListState(),
    overseasListState: LazyListState = rememberLazyListState(),
    interceptBack: Boolean = true,
) {
    var selectedTab by rememberSaveable { mutableStateOf(McpServersTab.SAVED) }
    val catalogStateHolder = rememberSaveableStateHolder()
    val navigateBack: () -> Unit = {
        if (selectedTab == McpServersTab.SAVED) onBack() else selectedTab = McpServersTab.SAVED
    }
    if (interceptBack) {
        val backState = rememberNavigationEventState(NavigationEventInfo.None)
        NavigationBackHandler(
            state = backState,
            isBackEnabled = selectedTab != McpServersTab.SAVED,
            onBackCompleted = { selectedTab = McpServersTab.SAVED },
        )
    }
    val listState = when (selectedTab) {
        McpServersTab.SAVED -> configuredListState
        McpServersTab.DOMESTIC -> domesticListState
        McpServersTab.OVERSEAS -> overseasListState
    }

    MiuixScaffold(
        title = stringResource(R.string.route_mcp_servers),
        onBack = navigateBack,
        actions = {
            IconButton(
                onClick = onCustom,
                enabled = enabled,
                modifier = Modifier.semantics(mergeDescendants = true) {
                    role = Role.Button
                    if (!enabled) disabled()
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.mcp_discovery_custom_title),
                )
            }
        },
    ) { paddingValues, scrollBehavior, sidePadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .horizontalCutoutPadding()
                .padding(top = paddingValues.calculateTopPadding()),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = sidePadding + EtaPreferenceDefaults.SidePadding, vertical = 8.dp)
                    .selectableGroup(),
            ) {
                McpServersTab.entries.forEach { tab ->
                    val label = stringResource(
                        when (tab) {
                            McpServersTab.SAVED -> R.string.mcp_navigation_saved
                            McpServersTab.DOMESTIC -> R.string.mcp_navigation_domestic
                            McpServersTab.OVERSEAS -> R.string.mcp_navigation_overseas
                        },
                    )
                    val tag = when (tab) {
                        McpServersTab.SAVED -> "mcp-tab-saved"
                        McpServersTab.DOMESTIC -> "mcp-tab-domestic"
                        McpServersTab.OVERSEAS -> "mcp-tab-overseas"
                    }
                    ConnectorFilterChip(
                        text = label,
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        modifier = Modifier.weight(1f).testTag(tag),
                        role = Role.Tab,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            val listModifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
            if (selectedTab == McpServersTab.SAVED) {
                LazyColumn(
                    state = configuredListState,
                    modifier = listModifier.testTag("mcp-server-list"),
                    contentPadding = PaddingValues(horizontal = sidePadding),
                ) {
                    mcpConfiguredServerItems(servers, enabled, onCustom, onServer)
                    item(key = "bottom_spacer") { MiuixPageBottomSpacer() }
                }
            } else {
                val region = when (selectedTab) {
                    McpServersTab.DOMESTIC -> McpConnectorRegion.DOMESTIC
                    else -> McpConnectorRegion.OVERSEAS
                }
                catalogStateHolder.SaveableStateProvider(region.name) {
                    McpConnectorCatalogContent(
                        region = region,
                        enabled = enabled,
                        onConfigure = onConfigure,
                        onGuide = onGuide,
                        listState = listState,
                    ) { catalogItems ->
                        LazyColumn(
                            state = listState,
                            modifier = listModifier.testTag("mcp-catalog-list-${region.name}"),
                            contentPadding = PaddingValues(horizontal = sidePadding),
                        ) {
                            catalogItems()
                            item(key = "bottom_spacer") { MiuixPageBottomSpacer() }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.mcpConfiguredServerItems(
    servers: List<McpServerSetting>,
    enabled: Boolean,
    onCustom: () -> Unit,
    onServer: (McpServerSetting) -> Unit,
) {
    item(key = "servers-title") {
        EtaPreferenceGroupTitle(stringResource(R.string.mcp_configured_servers, servers.size))
    }
    if (servers.isEmpty()) {
        item(key = "servers-empty") {
            EtaPreferenceGroup {
                ListEmptyState(
                    title = stringResource(R.string.mcp_empty_title),
                    summary = stringResource(R.string.mcp_empty_summary),
                    icon = Icons.Rounded.Hub,
                    action = {
                        EtaTextButton(
                            text = stringResource(R.string.mcp_add_server),
                            onClick = onCustom,
                            enabled = enabled,
                        )
                    },
                )
            }
        }
    } else {
        servers.forEach { server ->
            item(key = "server-${server.id}") {
                EtaPreferenceGroup {
                    EtaArrowPreference(
                        title = server.name,
                        summary = when {
                            server.tools.isNotEmpty() -> stringResource(
                                R.string.mcp_server_row_summary,
                                server.activeTools.size,
                                server.tools.size,
                            )
                            server.lastRefreshedAt == null -> "已保存，但从未握手成功 · 点开重试"
                            else -> "已保存，服务端没有返回工具 · 点开刷新"
                        },
                        onClick = { onServer(server) },
                    )
                }
            }
        }
    }
}
