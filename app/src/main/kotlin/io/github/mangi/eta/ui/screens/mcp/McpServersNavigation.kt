package io.github.mangi.eta.ui.screens.mcp

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import io.github.mangi.eta.ui.components.EtaCard
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.sizeIn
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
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
    onOpenHost: () -> Unit,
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
    var savedQuery by rememberSaveable { mutableStateOf("") }
    val visibleServers = remember(servers, savedQuery) { filterConfiguredMcpServers(servers, savedQuery) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    fun changeTab(tab: McpServersTab) {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
        selectedTab = tab
    }
    val navigateBack: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
        if (selectedTab == McpServersTab.SAVED) onBack() else changeTab(McpServersTab.SAVED)
    }
    if (interceptBack) {
        val backState = rememberNavigationEventState(NavigationEventInfo.None)
        NavigationBackHandler(
            state = backState,
            isBackEnabled = selectedTab != McpServersTab.SAVED,
            onBackCompleted = { changeTab(McpServersTab.SAVED) },
        )
    }
    val listState = when (selectedTab) {
        McpServersTab.SAVED -> configuredListState
        McpServersTab.DOMESTIC -> domesticListState
        McpServersTab.OVERSEAS -> overseasListState
    }

    MiuixScaffold(
        title = stringResource(R.string.mcp_navigation_title),
        onBack = navigateBack,
        modifier = Modifier.imePadding(),
        compactTitle = true,
        actions = {
            IconButton(
                onClick = { focusManager.clearFocus(force = true); keyboard?.hide(); onCustom() },
                enabled = enabled,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics(mergeDescendants = true) {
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
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = sidePadding + EtaPreferenceDefaults.SidePadding, vertical = 4.dp)
                    .height(IntrinsicSize.Min)
                    .squircleSurface(MiuixTheme.colorScheme.surface.copy(alpha = 0.65f), 20.dp)
                    .squircleBorder(0.5.dp, MiuixTheme.colorScheme.dividerLine, 20.dp)
                    .padding(2.dp)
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
                        onClick = { changeTab(tab) },
                        modifier = Modifier.weight(1f).fillMaxHeight().testTag(tag),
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
                McpServersSearchField(
                    query = savedQuery,
                    onQueryChange = {
                        savedQuery = it
                        if (configuredListState.firstVisibleItemIndex > 0) {
                            scope.launch { configuredListState.scrollToItem(0) }
                        }
                    },
                    searchTag = "mcp-saved-search",
                    clearTag = "mcp-clear-saved-search",
                    modifier = Modifier.padding(horizontal = sidePadding + EtaPreferenceDefaults.SidePadding),
                )
                if (!imeVisible) {
                    McpResultCount(
                        visible = visibleServers.size,
                        total = servers.size,
                        tag = "mcp-saved-result-count",
                        modifier = Modifier.padding(horizontal = sidePadding + EtaPreferenceDefaults.SidePadding),
                    )
                }
                LazyColumn(
                    state = configuredListState,
                    modifier = listModifier.testTag("mcp-server-list"),
                    contentPadding = PaddingValues(horizontal = sidePadding),
                ) {
                    item(key = "mcp_host_entry") {
                        EtaArrowPreference(
                            title = stringResource(R.string.mcp_host_title),
                            summary = stringResource(R.string.mcp_host_entry_summary),
                            onClick = onOpenHost,
                        )
                    }
                    if (servers.isNotEmpty() && visibleServers.isEmpty()) {
                        item(key = "servers-search-empty") {
                            EtaPreferenceGroup {
                                ListEmptyState(
                                    title = stringResource(R.string.mcp_navigation_saved_empty_title),
                                    summary = stringResource(R.string.mcp_navigation_saved_empty_summary),
                                    icon = Icons.Rounded.Search,
                                    action = {
                                        EtaTextButton(
                                            text = stringResource(R.string.mcp_navigation_clear_search),
                                            onClick = {
                                                savedQuery = ""
                                                scope.launch { configuredListState.scrollToItem(0) }
                                                focusManager.clearFocus()
                                                keyboard?.hide()
                                            },
                                        )
                                    },
                                )
                            }
                        }
                    } else {
                        mcpConfiguredServerItems(visibleServers, enabled, onCustom) { server ->
                            focusManager.clearFocus(force = true)
                            keyboard?.hide()
                            onServer(server)
                        }
                    }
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
                    ) { controls, catalogItems ->
                        Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            Column(modifier = Modifier.padding(horizontal = sidePadding)) { controls() }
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
}

private fun LazyListScope.mcpConfiguredServerItems(
    servers: List<McpServerSetting>,
    enabled: Boolean,
    onCustom: () -> Unit,
    onServer: (McpServerSetting) -> Unit,
) {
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
                McpSavedServerCard(server = server, onClick = { onServer(server) })
            }
        }
    }
}

@Composable
private fun McpSavedServerCard(server: McpServerSetting, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val host = remember(server.url) { mcpServerDisplayHost(server.url) }
    EtaCard(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = EtaPreferenceDefaults.SidePadding)
            .padding(bottom = 12.dp)
            .testTag("mcp-saved-card-${server.id}")
            .semantics { role = Role.Button },
        insideMargin = PaddingValues(16.dp),
        showIndication = true,
        onClick = onClick,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = server.name,
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = colors.onSurfaceVariantSummary,
                )
            }
            if (host != null) {
                Text(
                    text = host,
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(if (server.enabled) R.string.mcp_saved_status_enabled else R.string.mcp_saved_status_disabled),
                    style = MiuixTheme.textStyles.footnote2,
                    fontWeight = FontWeight.Medium,
                    color = if (server.enabled) colors.primary else colors.onSurfaceVariantSummary,
                    modifier = Modifier
                        .squircleSurface(
                            if (server.enabled) colors.primary.copy(alpha = 0.08f) else colors.onSurface.copy(alpha = 0.05f),
                            8.dp,
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Text(
                text = when {
                    server.tools.isNotEmpty() -> stringResource(
                        R.string.mcp_server_row_summary,
                        server.activeTools.size,
                        server.tools.size,
                    )
                    server.lastRefreshedAt == null -> stringResource(R.string.mcp_saved_never_connected)
                    else -> stringResource(R.string.mcp_saved_no_tools)
                },
                style = MiuixTheme.textStyles.footnote1,
                color = colors.onSurfaceVariantSummary,
            )
        }
    }
}
