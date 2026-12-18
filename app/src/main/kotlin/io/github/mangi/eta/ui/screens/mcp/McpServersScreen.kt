package io.github.mangi.eta.ui.screens.mcp

import android.widget.Toast
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import io.github.mangi.eta.agent.mcp.McpConnectionChecks
import io.github.mangi.eta.agent.mcp.auth.McpOAuthCoordinator
import io.github.mangi.eta.agent.mcp.auth.McpOAuthCredentialState
import io.github.mangi.eta.agent.mcp.McpHealthOperation
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import io.github.mangi.eta.ui.components.MiuixScaffold
import io.github.mangi.eta.ui.components.MiuixPageBottomSpacer
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.popup.OverlayDropdownPopup
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.mcp.McpDiscoveryChange
import io.github.mangi.eta.agent.mcp.McpEmptyCatalogException
import io.github.mangi.eta.agent.mcp.McpGatewayGuide
import io.github.mangi.eta.agent.mcp.McpProtocolStatus
import io.github.mangi.eta.agent.mcp.McpRunSnapshot
import io.github.mangi.eta.agent.mcp.McpServerManager
import io.github.mangi.eta.agent.mcp.validateMcpEndpoint
import io.github.mangi.eta.data.model.ConnectorCatalog
import io.github.mangi.eta.data.model.McpAuthorizationType
import io.github.mangi.eta.data.model.validateConnectorEndpoint
import io.github.mangi.eta.data.model.McpProtocolMode
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.model.McpToolDefinition
import io.github.mangi.eta.data.repository.McpServerRepository
import io.github.mangi.eta.ui.components.EtaArrowPreference
import io.github.mangi.eta.ui.components.EtaCard
import io.github.mangi.eta.ui.components.EtaDesign
import io.github.mangi.eta.ui.components.EtaPreference
import io.github.mangi.eta.ui.components.EtaPreferenceDefaults
import io.github.mangi.eta.ui.components.EtaPreferenceDivider
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaPreferenceGroupTitle
import io.github.mangi.eta.ui.components.EtaSwitchPreference
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.EtaWindowDialog
import io.github.mangi.eta.ui.components.InlineAlert
import io.github.mangi.eta.ui.components.InlineAlertLevel
import io.github.mangi.eta.ui.pages.mcp.McpOAuthSection
import io.github.mangi.eta.ui.pages.mcp.McpOAuthStatus
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.MiuixDialogActions
import io.github.mangi.eta.ui.components.MiuixScaffoldPage
import io.github.mangi.eta.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponentColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/** 新增连接的草稿：凭据只随当前目标保留，模板重选不覆盖用户输入。 */
internal data class McpConnectorDraft(
    val connectorId: String? = null,
    val name: String = "",
    val url: String = "",
    val token: String = "",
    val authorizationType: String = McpAuthorizationType.NONE,
    val templateAuthorizationType: String = authorizationType,
) {
    fun selectTemplate(template: ConnectorCatalog.Template): McpConnectorDraft =
        if (connectorId == template.id) {
            this
        } else {
            copy(
                connectorId = template.id,
                name = template.name,
                url = template.endpoint,
                token = "",
                authorizationType = template.authorization,
                templateAuthorizationType = template.authorization,
            )
        }

    fun withToken(value: String): McpConnectorDraft = copy(
        token = value,
        authorizationType = McpCredentialUpdate.from(templateAuthorizationType, value).authorizationType,
    )

    fun toServerSetting(): McpServerSetting = McpServerSetting(
        id = "",
        name = name.trim(),
        url = url.trim(),
        protocolMode = McpProtocolMode.AUTO,
        // 查询鉴权缺值仍保留参数类型，由客户端报错，不能降为匿名并保存 URL 中的旧密钥。
        authorizationType = McpCredentialUpdate.from(authorizationType, token).authorizationType,
    )
}

/** 保存前固定输入；查询鉴权的参数类型独立于密钥是否存在，清空后仍可正确重填。 */
internal class McpCredentialUpdate private constructor(
    val authorizationType: String,
    val value: String,
) {
    companion object {
        fun from(currentType: String, value: String): McpCredentialUpdate = McpCredentialUpdate(
            authorizationType = when {
                McpAuthorizationType.queryParameterName(currentType) != null -> currentType
                // OAuth 的令牌由授权服务器下发，输入框留空不代表要退回匿名。
                currentType == McpAuthorizationType.OAUTH -> McpAuthorizationType.OAUTH
                value.isBlank() -> McpAuthorizationType.NONE
                else -> McpAuthorizationType.BEARER
            },
            value = value,
        )
    }
}

/** 两个独立的发现范围；国外列表不再混入国内服务。 */
/**
 * 数据层授权快照 → 区块状态。
 *
 * `authorized = false` 且带有到期时间代表「令牌过期且没有 refresh_token，只能重新登录」，
 * 其余 `authorized = false` 就是从未授权过；两者给用户的动作不同（重新授权 / 授权登录）。
 */
private fun oauthStatusOf(state: McpOAuthCredentialState): McpOAuthStatus = when {
    !state.configured -> McpOAuthStatus.NotConfigured
    !state.authorized && state.expiresAtEpochSeconds != null -> McpOAuthStatus.Expired
    !state.authorized -> McpOAuthStatus.NotAuthorized
    else -> McpOAuthStatus.Authorized(
        expiresAtEpochSeconds = state.expiresAtEpochSeconds,
        scope = state.scope,
    )
}

internal enum class McpConnectorRegion { DOMESTIC, OVERSEAS }

/** 自定义入口独立于目录，搜索和场景过滤只作用于当前地区。 */
internal fun filterMcpConnectorTemplates(
    templates: List<ConnectorCatalog.Template>,
    region: McpConnectorRegion = McpConnectorRegion.DOMESTIC,
    query: String = "",
    category: ConnectorCatalog.Category? = null,
): List<ConnectorCatalog.Template> {
    val keyword = query.trim()
    return templates.filter { template ->
        template.id != "custom" &&
            template.domestic == (region == McpConnectorRegion.DOMESTIC) &&
            (category == null || template.category == category) &&
            (keyword.isEmpty() || listOf(template.name, template.category.label, template.hint, template.setupLabel)
                .any { it.contains(keyword, ignoreCase = true) })
    }
}

@Composable
internal fun McpServersScreen(
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val servers by McpServerRepository.serversFlow().collectAsState(initial = emptyList())
    var showAdd by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(McpConnectorDraft()) }
    val name = draft.name
    val url = draft.url
    val token = draft.token
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val selectedConnectorId = draft.connectorId
    val connector = selectedConnectorId?.let { ConnectorCatalog.byId(it) }
    val connectorHint = connector?.hint
    val connectorCredentialHint = connector?.credentialHint?.takeIf { it.isNotBlank() }
    // 选中的模板是不是「服务方只给 REST/Bot API，必须自建网关」：决定提示语气与错误解读。
    val connectorRequiresGateway = connector?.requiresGateway == true
    // 本地文件类模板：连上去没有任何收益，界面劝阻而不是让用户白填一次地址。
    val connectorNoConnectorNeeded = connector?.noConnectorNeeded == true
    val customTemplate = remember { requireNotNull(ConnectorCatalog.byId("custom")) }

    fun configure(template: ConnectorCatalog.Template) {
        if (working) return
        if (draft.connectorId != template.id) {
            draft = draft.selectTemplate(template)
            error = null
        }
        showAdd = true
    }

    fun configureCustom() {
        configure(customTemplate)
    }

    fun openGuide(template: ConnectorCatalog.Template) {
        runCatching { uriHandler.openUri(template.guideUrl) }.onFailure {
            Toast.makeText(context, R.string.mcp_discovery_guide_failed, Toast.LENGTH_LONG).show()
        }
    }

    McpServersContent(
        servers = servers,
        enabled = !working,
        onBack = onBack,
        onCustom = ::configureCustom,
        onOpenHost = { onNavigate(AppRoute.McpServerHost) },
        onServer = { onNavigate(AppRoute.McpServerDetail(it.id)) },
        onConfigure = ::configure,
        onGuide = ::openGuide,
        interceptBack = !showAdd,
    )

    EtaWindowDialog(
        show = showAdd,
        title = connector?.let { stringResource(R.string.mcp_discovery_configure_service, it.name) }
            ?: stringResource(R.string.mcp_add_server),
        onDismissRequest = { if (!working) showAdd = false },
    ) {
        // 只有表单滚动，按钮固定在底部：输入法弹出或错误较长时确认操作仍然可达。
        val urlCheck = remember(url) { validateConnectorEndpoint(url.trim()) }
        Column(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                connector?.let { selected ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ConnectorBrandIcon(selected.badge, selected.brandColor, enabled = !working)
                        Text(
                            text = connectorSetupLabel(selected),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                    if (selected.guideUrl.isNotBlank()) {
                        EtaTextButton(
                            text = stringResource(R.string.mcp_discovery_guide),
                            onClick = { openGuide(selected) },
                        )
                    }
                }
                // 端点为空的模板不会自动带出地址：明确告诉用户这里要自己填，而不是留个空输入框。
                // 需要网关的模板把「为什么必须自建」讲在前面，用户才不会去粘官方 API 地址。
                if (connector?.endpoint?.isEmpty() == true && !connectorNoConnectorNeeded) {
                    InlineAlert(
                        text = if (connectorRequiresGateway) {
                            stringResource(R.string.mcp_discovery_gateway_required)
                        } else {
                            stringResource(R.string.mcp_discovery_instance_required)
                        },
                        level = InlineAlertLevel.Warning,
                    )
                }
                if (connectorNoConnectorNeeded) {
                    InlineAlert(
                        text = stringResource(R.string.mcp_discovery_local_tools_hint),
                        level = InlineAlertLevel.Info,
                    )
                }
                // 粘了官方 API 域名时当场点出来，不必等一次必然失败的连接。
                val gatewayHostHint = remember(url) { McpGatewayGuide.hintForEndpoint(url) }
                gatewayHostHint?.let { hint ->
                    InlineAlert(text = hint, level = InlineAlertLevel.Warning)
                }
                connectorHint?.let { hint ->
                    Text(
                        text = hint,
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                // 凭据获取指引：只讲去哪里拿、需要什么权限，绝不预置任何凭据。
                connectorCredentialHint?.let { credential ->
                    Text(
                        text = credential,
                        style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                TextField(
                    value = name,
                    onValueChange = { draft = draft.copy(name = it) },
                    label = stringResource(R.string.mcp_server_name),
                    singleLine = true,
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextField(
                    value = url,
                    onValueChange = { draft = draft.copy(url = it) },
                    label = stringResource(R.string.mcp_server_url),
                    singleLine = true,
                    enabled = !working,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                // 地址校验是纯本地判断：填错立刻说清原因，不必等连接失败才发现。
                if (url.isNotBlank()) {
                    urlCheck.error?.let { reason ->
                        InlineAlert(text = reason, level = InlineAlertLevel.Error)
                    }
                    urlCheck.warning?.let { note ->
                        InlineAlert(text = note, level = InlineAlertLevel.Warning)
                    }
                }
                TextField(
                    value = token,
                    onValueChange = { draft = draft.withToken(it) },
                    label = stringResource(
                        if (connector?.let { McpAuthorizationType.queryParameterName(it.authorization) } != null) {
                            R.string.mcp_discovery_api_key
                        } else {
                            R.string.mcp_discovery_access_token
                        },
                    ),
                    singleLine = true,
                    enabled = !working,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                connector?.let { McpAuthorizationType.queryParameterName(it.authorization) }?.let { parameter ->
                    Text(
                        text = stringResource(R.string.mcp_discovery_query_key_hint, parameter),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                error?.let {
                    Text(
                        text = it,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.error,
                    )
                }
            }
            MiuixDialogActions(
                modifier = Modifier.padding(top = 16.dp),
                confirmText = if (working) {
                    stringResource(R.string.mcp_connecting)
                } else {
                    stringResource(R.string.mcp_add_server)
                },
                confirmEnabled = !working && urlCheck.isValid,
                onCancel = { showAdd = false },
                onConfirm = {
                    val normalizedName = name.trim()
                    val normalizedUrl = url.trim()
                    error = when {
                        normalizedName.isBlank() -> resources.getString(R.string.mcp_name_required)
                        // 本地格式校验先行：能明确说清原因的错误不必等联网才发现。
                        urlCheck.error != null -> urlCheck.error
                        else -> runCatching { validateMcpEndpoint(normalizedUrl) }
                            .exceptionOrNull()?.message
                    }
                    if (error == null) scope.launch {
                        working = true
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val serverDraft = draft.toServerSetting()
                                val discovered = McpServerManager.discover(serverDraft, token)
                                McpServerRepository.add(discovered, token)
                            }
                        }
                        working = false
                        result.onSuccess { saved ->
                            showAdd = false
                            draft = McpConnectorDraft()
                            error = null
                            // 0 工具是「连接成功但服务端没发布工具」，与「连接失败」是两件事：
                            // 前者已经落库，用户进详情页只会看到空列表，必须在这里说清原因。
                            val message = if (saved.tools.isEmpty()) {
                                "服务器已保存，但服务端没有返回任何工具：" +
                                    "网关需先暴露工具（或先建好 Zap / 发布应用），否则连上也没有可用的工具"
                            } else {
                                resources.getString(R.string.mcp_server_added, saved.tools.size)
                            }
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        }.onFailure {
                            // 失败时服务器没有被保存：错误要写成「未保存」，避免用户以为设置已经生效。
                            val reason = McpGatewayGuide.describeFailure(normalizedUrl, it)
                            error = "未保存：$reason"
                        }
                    }
                },
            )
        }
    }
}

/** 首层只显示地区入口和自定义入口，列表长度不随目录扩充而增长。 */
@Composable
internal fun McpConnectorMenu(
    onRegion: (McpConnectorRegion) -> Unit,
    onCustom: () -> Unit,
) {
    EtaPreferenceGroupTitle(stringResource(R.string.mcp_discovery_title))
    EtaPreferenceGroup {
        EtaArrowPreference(
            title = stringResource(R.string.mcp_discovery_domestic),
            summary = stringResource(
                R.string.mcp_discovery_domestic_summary,
                filterMcpConnectorTemplates(ConnectorCatalog.templates, McpConnectorRegion.DOMESTIC).size,
            ),
            onClick = { onRegion(McpConnectorRegion.DOMESTIC) },
        )
        EtaPreferenceDivider(hasLeading = false)
        EtaArrowPreference(
            title = stringResource(R.string.mcp_discovery_overseas),
            summary = stringResource(
                R.string.mcp_discovery_overseas_summary,
                filterMcpConnectorTemplates(ConnectorCatalog.templates, McpConnectorRegion.OVERSEAS).size,
            ),
            onClick = { onRegion(McpConnectorRegion.OVERSEAS) },
        )
        EtaPreferenceDivider(hasLeading = false)
        EtaArrowPreference(
            title = stringResource(R.string.mcp_discovery_custom_title),
            summary = stringResource(R.string.mcp_discovery_custom_summary),
            onClick = onCustom,
        )
    }
}

/** 保留旧发现页 API，固定筛选与主导航共用相同内容。 */
@Composable
internal fun McpConnectorDiscoveryPage(
    region: McpConnectorRegion,
    enabled: Boolean,
    onBack: () -> Unit,
    onCustom: () -> Unit,
    onConfigure: (ConnectorCatalog.Template) -> Unit,
    onGuide: (ConnectorCatalog.Template) -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun dismissKeyboard() { focusManager.clearFocus(force = true); keyboard?.hide() }
    MiuixScaffold(
        title = stringResource(
            if (region == McpConnectorRegion.DOMESTIC) R.string.mcp_discovery_domestic_short
            else R.string.mcp_discovery_overseas_short,
        ),
        onBack = { dismissKeyboard(); onBack() },
        compactTitle = true,
        modifier = Modifier.imePadding(),
        actions = {
            IconButton(
                onClick = { dismissKeyboard(); onCustom() },
                enabled = enabled,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.mcp_discovery_custom_title))
            }
        },
    ) { paddingValues, scrollBehavior, sidePadding ->
        Column(
            modifier = Modifier.fillMaxSize().horizontalCutoutPadding()
                .padding(top = paddingValues.calculateTopPadding()),
        ) {
            McpConnectorCatalogContent(region, enabled, onConfigure, onGuide, listState) { controls, catalogItems ->
                Column(modifier = Modifier.padding(horizontal = sidePadding)) { controls() }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                        .testTag("mcp-catalog-list-${region.name}")
                        .scrollEndHaptic().overScrollVertical()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(horizontal = sidePadding),
                ) {
                    catalogItems()
                    item(key = "bottom_spacer") { MiuixPageBottomSpacer() }
                }
            }
        }
    }
}

/** 条件按地区保存；固定控件和结果 slot 分离，不随列表滚走。 */
@Composable
internal fun McpConnectorCatalogContent(
    region: McpConnectorRegion,
    enabled: Boolean,
    onConfigure: (ConnectorCatalog.Template) -> Unit,
    onGuide: (ConnectorCatalog.Template) -> Unit,
    listState: LazyListState,
    content: @Composable (controls: @Composable () -> Unit, results: LazyListScope.() -> Unit) -> Unit,
) {
    var query by rememberSaveable(region) { mutableStateOf("") }
    var category by rememberSaveable(region) { mutableStateOf<ConnectorCatalog.Category?>(null) }
    var categoryExpanded by remember(region) { mutableStateOf(false) }
    var guideExpanded by rememberSaveable(region) { mutableStateOf(false) }
    val regionTemplates = remember(region) {
        filterMcpConnectorTemplates(ConnectorCatalog.templates, region)
    }
    val visibleTemplates = remember(region, query, category) {
        filterMcpConnectorTemplates(ConnectorCatalog.templates, region, query, category)
    }
    val categories = remember(region) {
        ConnectorCatalog.Category.entries.filter { candidate -> regionTemplates.any { it.category == candidate } }
    }
    val groupedTemplates = remember(region, query, category) { visibleTemplates.groupBy { it.category } }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    fun dismissKeyboard() { focusManager.clearFocus(force = true); keyboard?.hide() }
    fun resetScroll() {
        if (listState.firstVisibleItemIndex > 0) scope.launch { listState.scrollToItem(0) }
    }

    content(
        {
            Column(modifier = Modifier.padding(horizontal = EtaPreferenceDefaults.SidePadding)) {
                McpServersSearchField(
                    query = query,
                    onQueryChange = { query = it; resetScroll() },
                    searchTag = "mcp-catalog-search-${region.name}",
                    clearTag = "mcp-clear-catalog-search-${region.name}",
                )
                // 输入法占据小屏时优先保留搜索和结果，完成搜索后恢复类别与计数。
                if (!imeVisible) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            McpCategorySelector(
                                text = stringResource(
                                    R.string.mcp_navigation_category,
                                    category?.let { connectorCategoryLabel(it) } ?: stringResource(R.string.mcp_discovery_all),
                                ),
                                selected = category != null,
                                onClick = { dismissKeyboard(); categoryExpanded = true },
                                modifier = Modifier.fillMaxWidth().testTag("mcp-category-selector-${region.name}"),
                            )
                            OverlayDropdownPopup(
                                entry = DropdownEntry(
                                    (listOf<ConnectorCatalog.Category?>(null) + categories).map { candidate ->
                                        DropdownItem(
                                            text = candidate?.let { connectorCategoryLabel(it) }
                                                ?: stringResource(R.string.mcp_discovery_all),
                                            selected = category == candidate,
                                            onClick = {
                                                category = candidate
                                                categoryExpanded = false
                                                dismissKeyboard()
                                                resetScroll()
                                            },
                                        )
                                    },
                                ),
                                show = categoryExpanded,
                                onDismiss = { categoryExpanded = false },
                                onDismissFinished = {},
                                maxHeight = null,
                                dropdownColors = DropdownDefaults.dropdownColors(),
                                renderInRootScaffold = true,
                            )
                        }
                        McpResultCount(
                            visible = visibleTemplates.size,
                            total = regionTemplates.size,
                            tag = "mcp-result-count-${region.name}",
                            modifier = Modifier.widthIn(max = 128.dp),
                        )
                    }
                }
            }
        },
        {
            if (visibleTemplates.isEmpty()) {
                item(key = "connector-search-empty") {
                    EtaPreferenceGroup {
                        ListEmptyState(
                            title = stringResource(R.string.mcp_discovery_empty_title),
                            summary = stringResource(R.string.mcp_discovery_empty_summary),
                            icon = Icons.Rounded.Search,
                            action = {
                                EtaTextButton(
                                    text = stringResource(R.string.mcp_discovery_show_all),
                                    onClick = { query = ""; category = null; dismissKeyboard(); resetScroll() },
                                )
                            },
                        )
                    }
                }
            }
            ConnectorCatalog.Category.entries.forEach { group ->
                val templates = groupedTemplates[group].orEmpty()
                if (templates.isNotEmpty()) {
                    item(key = "connector-category-${group.name}") {
                        EtaPreferenceGroupTitle(connectorCategoryLabel(group))
                    }
                    templates.forEach { template ->
                        item(key = "connector-${template.id}") {
                            ConnectorServiceCard(
                                template = template,
                                enabled = enabled,
                                onConfigure = { dismissKeyboard(); onConfigure(template) },
                                onGuide = { dismissKeyboard(); onGuide(template) },
                            )
                        }
                    }
                }
            }
            item(key = "connector-conditions") {
                McpCatalogGuide(
                    region = region,
                    expanded = guideExpanded,
                    onExpandedChange = { guideExpanded = it },
                )
            }
        },
    )
}

@Composable
internal fun McpServerDetailScreen(
    serverId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val servers by McpServerRepository.serversFlow().collectAsState(initial = emptyList())
    val server = servers.firstOrNull { it.id == serverId }
    val resources = LocalResources.current
    val checks = remember(context) { McpConnectionChecks.get(context) }
    val healthRecords by checks.records.collectAsState()
    val health = healthRecords[serverId]
    val checking = health?.latest?.running == true
    val emptyCatalogs by checks.emptyCatalogs.collectAsState()
    val pendingEmptyCatalog = emptyCatalogs[serverId]
    LaunchedEffect(server) { withContext(Dispatchers.IO) { checks.reconcile(serverId) } }
    var credentialConfigured by remember(serverId) { mutableStateOf(false) }
    LaunchedEffect(server) {
        credentialConfigured = withContext(Dispatchers.IO) {
            server?.let {
                runCatching { !McpServerRepository.bearerToken(it.id).isNullOrBlank() }.getOrDefault(false)
            } ?: false
        }
    }
    var working by remember { mutableStateOf(false) }
    var pendingRiskyTool by remember { mutableStateOf<McpToolDefinition?>(null) }
    var pendingBulk by remember { mutableStateOf<PendingBulk?>(null) }
    var showDelete by remember { mutableStateOf(false) }
    var showToken by remember { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }
    // OAuth 授权是一次可能持续数分钟的交互（要等用户在浏览器里登录），
    // 所以忙碌与错误都留在页面上，不弹一次就消失的 toast。
    var oauthBusy by remember(serverId) { mutableStateOf(false) }
    var oauthError by remember(serverId) { mutableStateOf<String?>(null) }
    // 刷新结果：留在页面上而不是只弹一次 toast，用户回头还能看到「少了什么」。
    var refreshNote by remember { mutableStateOf<String?>(null) }
    // 服务端返回空目录时的确认：先问，再决定是否覆盖既有工具与勾选。


    MiuixScaffoldPage(
        title = server?.name ?: stringResource(R.string.route_mcp_server_detail),
        onBack = onBack,
        actions = {
            IconButton(
                enabled = server != null && !working && !checking,
                onClick = { checks.start(serverId, McpHealthOperation.REFRESH) },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.mcp_refresh_tools),
                )
            }
        },
    ) {
        if (server == null) {
            item(key = "missing") {
                ListEmptyState(title = stringResource(R.string.mcp_server_missing))
            }
            return@MiuixScaffoldPage
        }
        item(key = "health") {
            McpConnectionHealthPanel(
                record = health, catalogCount = server.tools.size, catalogUpdatedAt = server.lastRefreshedAt,
                busy = working,
                onTest = { checks.start(serverId, McpHealthOperation.TEST) },
                onRefresh = { checks.start(serverId, McpHealthOperation.REFRESH) },
                onCancel = { checks.cancel(serverId) },
                onCredentials = { showToken = true },
                onCopy = {
                    health?.let { record ->
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("MCP", mcpHealthSafeReport(resources, record)))
                        Toast.makeText(context, R.string.mcp_health_copied, Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
        item(key = "server") {
            EtaPreferenceGroupTitle(stringResource(R.string.mcp_server_settings))
            EtaPreferenceGroup {
                EtaSwitchPreference(
                    title = stringResource(R.string.mcp_enable_server),
                    summary = server.url,
                    checked = server.enabled,
                    onCheckedChange = { enabled ->
                        scope.launch(Dispatchers.IO) {
                            McpServerRepository.update(server.copy(enabled = enabled))
                        }
                    },
                )

                EtaPreferenceDivider(hasLeading = false)
                EtaArrowPreference(
                    title = stringResource(R.string.mcp_update_token),
                    summary = stringResource(
                        when {
                            McpAuthorizationType.queryParameterName(server.authorizationType) != null -> {
                                if (credentialConfigured) R.string.mcp_discovery_key_configured
                                else R.string.mcp_discovery_key_missing
                            }
                            credentialConfigured -> R.string.mcp_token_configured
                            else -> R.string.mcp_no_authentication
                        },
                    ),
                    onClick = { showToken = true },
                )

                EtaPreferenceDivider(hasLeading = false)
                // OAuth 是「换一种凭据来源」，因此和「更新令牌」并列，而不是藏在弹窗里：
                // 支持 OAuth 的服务器不必手工粘贴令牌，切过来就能走浏览器登录。
                EtaArrowPreference(
                    title = stringResource(R.string.mcp_oauth_title),
                    summary = if (server.authorizationType == McpAuthorizationType.OAUTH) {
                        stringResource(R.string.mcp_oauth_enabled_summary)
                    } else {
                        stringResource(R.string.mcp_oauth_enable_hint)
                    },
                    onClick = {
                        if (server.authorizationType != McpAuthorizationType.OAUTH) {
                            scope.launch(Dispatchers.IO) {
                                McpServerRepository.update(
                                    server.copy(authorizationType = McpAuthorizationType.OAUTH),
                                )
                            }
                        }
                    },
                )

                EtaPreferenceDivider(hasLeading = false)
                // AUTO 会静默回退 legacy：把当前实际生效的版本与来源摆出来，
                // 用户排查「工具怎么少了」时至少知道自己跑在哪个协议家族上。
                EtaPreference(
                    title = "协议版本",
                    summary = McpProtocolStatus.summary(
                        protocolMode = server.protocolMode,
                        lastProtocolVersion = server.lastProtocolVersion,
                    ),
                )
                if (McpProtocolStatus.isLegacyFallback(server.protocolMode, server.lastProtocolVersion)) {
                    EtaPreference(
                        title = "已回退到旧版协议",
                        summary = "现代协议握手未被接受，当前走旧版会话握手；" +
                            "部分新工具可能因此不可见，可尝试在服务端开启现代协议后重新刷新。",
                        summaryColor = BasicComponentColors(
                            color = MiuixTheme.colorScheme.primary,
                            disabledColor = MiuixTheme.colorScheme.disabledOnSurface,
                        ),
                    )
                }
            }
            refreshNote?.let { note ->
                // 放在卡片外：卡片里的 InlineAlert 会被 EtaPreferenceGroup 的内边距裁掉。
                Column(modifier = Modifier.padding(horizontal = EtaPreferenceDefaults.SidePadding)) {
                    InlineAlert(text = note, level = InlineAlertLevel.Info)
                }
            }
            // 地址指向官方 REST/Bot API 时，无论有没有工具都当场点破：
            // 这类地址永远连不上 MCP，光靠刷新解决不了，必须换成自建网关。
            McpGatewayGuide.hintForEndpoint(server.url)?.let { hint ->
                Column(modifier = Modifier.padding(horizontal = EtaPreferenceDefaults.SidePadding)) {
                    InlineAlert(text = hint, level = InlineAlertLevel.Warning)
                }
            }
        }
        // OAuth 区块只在服务器确实启用了 OAuth 时出现：其余情况下「更新令牌」就是全部凭据入口。
        if (server.authorizationType == McpAuthorizationType.OAUTH) {
            item(key = "oauth") {
                Column(modifier = Modifier.padding(horizontal = EtaPreferenceDefaults.SidePadding)) {
                    EtaPreferenceGroup {
                        McpOAuthSection(
                            status = oauthStatusOf(McpOAuthCoordinator.credentialState(context, server)),
                            busy = oauthBusy,
                            authorizationInProgress = oauthBusy,
                            errorMessage = oauthError,
                            onAuthorize = {
                                if (!oauthBusy) {
                                    oauthBusy = true
                                    oauthError = null
                                    scope.launch {
                                        runCatching { McpOAuthCoordinator.authorize(context, server) }
                                            .onFailure { failure ->
                                                oauthError = failure.message ?: "授权失败"
                                            }
                                        oauthBusy = false
                                    }
                                }
                            },
                            onCancel = {
                                McpOAuthCoordinator.cancel(server.id)
                                oauthBusy = false
                            },
                            onRevoke = {
                                if (!oauthBusy) {
                                    oauthBusy = true
                                    oauthError = null
                                    scope.launch {
                                        runCatching { McpOAuthCoordinator.revoke(context, server) }
                                            .onFailure { failure ->
                                                oauthError = failure.message ?: "撤销失败"
                                            }
                                        oauthBusy = false
                                    }
                                }
                            },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
        item(key = "tool-actions") {
            val current = server
            if (current.tools.isNotEmpty()) {
                fun enable(names: Set<String>) {
                    val toAdd = names.filter { it !in current.enabledToolNames }.toSet()
                    if (toAdd.isEmpty()) return
                    val risky = current.tools.filter { it.name in toAdd && it.readOnlyHint != true }
                    if (risky.isEmpty()) {
                        scope.launch(Dispatchers.IO) {
                            McpServerRepository.setToolsEnabled(serverId, toAdd, true)
                        }
                    } else {
                        pendingBulk = PendingBulk(toAdd, risky)
                    }
                }

                val readOnly = current.tools.filter { it.readOnlyHint == true }.map { it.name }.toSet()
                val writable = current.tools.map { it.name }.toSet() - readOnly
                EtaPreferenceGroupTitle("快捷勾选")
                Column(modifier = Modifier.padding(horizontal = EtaPreferenceDefaults.SidePadding)) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        EtaTextButton(text = "全选只读（${readOnly.size}）", onClick = { enable(readOnly) })
                        EtaTextButton(
                            text = "清空",
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    McpServerRepository.setToolsEnabled(
                                        serverId,
                                        current.tools.map { it.name },
                                        false,
                                    )
                                }
                            },
                        )
                        if (isGitHubServer(current)) {
                            EtaTextButton(
                                text = "GitHub 常用预设",
                                onClick = { enable(githubPresetNames(current.tools)) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        toolGroups(current.tools).forEach { group ->
                            EtaTextButton(
                                text = "${group.label}（${group.names.size}）",
                                onClick = { enable(group.names) },
                            )
                        }
                        if (writable.isNotEmpty()) {
                            EtaTextButton(text = "可写（${writable.size}）", onClick = { enable(writable) })
                        }
                    }
                }
            }
        }
        item(key = "tools") {
            EtaPreferenceGroupTitle(stringResource(R.string.mcp_tools_count, server.tools.size))
            // 启用数超过直连上限后，运行期换成「先搜后调」的目录模式。这里必须讲清楚，
            // 否则用户会在工具列表里看到几十个开关，却发现模型侧的调用方式已经变了。
            val catalogModeThreshold = McpRunSnapshot.DIRECT_TOOL_LIMIT
            if (server.enabledToolNames.size > catalogModeThreshold) {
                EtaPreferenceGroup(modifier = Modifier.padding(bottom = 8.dp)) {
                    EtaPreference(
                        title = stringResource(R.string.mcp_catalog_mode_title),
                        summary = stringResource(
                            R.string.mcp_catalog_mode_hint,
                            server.enabledToolNames.size,
                        ),
                    )
                }
            }
            EtaPreferenceGroup {
                if (server.tools.isEmpty()) {
                    // 「从没握手成功」与「握手成功但服务端没有工具」是两种完全不同的处境：
                    // 前者是地址/网关问题，后者是服务方没发布工具，混成一句话用户无从下手。
                    val neverHandshook = server.lastRefreshedAt == null
                    ListEmptyState(
                        title = stringResource(R.string.mcp_no_tools),
                        summary = if (neverHandshook) {
                            "还没有成功握手过：检查地址是否指向 MCP 端点（多数平台需要自建网关），" +
                                "确认后点右上角刷新"
                        } else {
                            stringResource(R.string.mcp_refresh_tools_hint)
                        },
                        icon = Icons.Rounded.Refresh,
                    )
                } else {
                    server.tools.forEachIndexed { index, tool ->
                        if (index > 0) EtaPreferenceDivider(hasLeading = false)
                        val checked = tool.name in server.enabledToolNames
                        EtaSwitchPreference(
                            title = tool.title.ifBlank { tool.name },
                            summary = toolSummary(tool),
                            checked = checked,
                            onCheckedChange = { enabled ->
                                if (enabled && tool.readOnlyHint != true) {
                                    pendingRiskyTool = tool
                                } else {
                                    scope.launch(Dispatchers.IO) {
                                        McpServerRepository.setToolEnabled(serverId, tool.name, enabled)
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        item(key = "delete") {
            EtaPreferenceGroup(modifier = Modifier.padding(horizontal = EtaPreferenceDefaults.SidePadding).padding(top = 8.dp, bottom = EtaPreferenceDefaults.GroupSpacing)) {
                EtaPreference(
                    title = stringResource(R.string.mcp_delete_server),
                    titleColor = BasicComponentColors(
                        color = MiuixTheme.colorScheme.error,
                        disabledColor = MiuixTheme.colorScheme.disabledOnSurface,
                    ),
                    summary = stringResource(R.string.mcp_delete_server_summary),
                    onClick = { showDelete = true },
                )
            }
        }
    }

    pendingEmptyCatalog?.let { empty ->
        EtaWindowDialog(
            show = true,
            title = "服务端返回了 0 个工具",
            summary = "原有 ${empty.previousToolCount} 个工具与已勾选项都还在。" +
                "确认后才会用空列表覆盖；如果只是网关重启或发布中，先取消再刷新一次。",
            onDismissRequest = { checks.clearEmptyCatalog(serverId) },
        ) {
            MiuixDialogActions(
                confirmText = "仍然覆盖为空列表",
                destructive = true,
                onCancel = { checks.clearEmptyCatalog(serverId) },
                onConfirm = {
                    scope.launch {
                        working = true
                        // 落库的就是刚才被拒绝的那一份空目录，不再重新握手。
                        val result = withContext(Dispatchers.IO) {
                            runCatching { McpServerManager.acceptEmptyCatalog(empty) }
                        }
                        working = false
                        result.onSuccess {
                            refreshNote = "已按服务端返回覆盖为空列表，工具勾选已清空"
                        }.onFailure {
                            refreshNote = "覆盖失败，原有 ${empty.previousToolCount} 个工具与勾选仍然保留：" +
                                (it.message ?: "未知原因")
                        }
                    }
                    checks.clearEmptyCatalog(serverId)
                },
            )
        }
    }

    pendingRiskyTool?.let { tool ->
        EtaWindowDialog(
            show = true,
            title = stringResource(R.string.mcp_enable_risky_tool),
            summary = stringResource(R.string.mcp_enable_risky_tool_summary, tool.name, server?.name.orEmpty()),
            onDismissRequest = { pendingRiskyTool = null },
        ) {
            MiuixDialogActions(
                confirmText = stringResource(R.string.mcp_enable_tool),
                destructive = true,
                onCancel = { pendingRiskyTool = null },
                onConfirm = {
                    scope.launch(Dispatchers.IO) {
                        McpServerRepository.setToolEnabled(serverId, tool.name, true)
                    }
                    pendingRiskyTool = null
                },
            )
        }
    }

    pendingBulk?.let { bulk ->
        EtaWindowDialog(
            show = true,
            title = "开启 ${bulk.names.size} 个工具",
            summary = buildString {
                append("其中 ${bulk.risky.size} 个可以修改数据：")
                append(bulk.risky.take(6).joinToString("、") { it.name })
                if (bulk.risky.size > 6) append(" 等")
            },
            onDismissRequest = { pendingBulk = null },
        ) {
            MiuixDialogActions(
                confirmText = "确认开启",
                destructive = true,
                onCancel = { pendingBulk = null },
                onConfirm = {
                    scope.launch(Dispatchers.IO) {
                        McpServerRepository.setToolsEnabled(serverId, bulk.names, true)
                    }
                    pendingBulk = null
                },
            )
        }
    }

    EtaWindowDialog(
        show = showToken,
        title = stringResource(R.string.mcp_update_token),
        summary = stringResource(R.string.mcp_discovery_credential_update_summary),
        onDismissRequest = { if (!working) showToken = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(
                value = token,
                onValueChange = { token = it },
                label = stringResource(
                    if (server?.let { McpAuthorizationType.queryParameterName(it.authorizationType) } != null) {
                        R.string.mcp_discovery_api_key
                    } else {
                        R.string.mcp_discovery_access_token
                    },
                ),
                singleLine = true,
                enabled = !working,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            server?.let { McpAuthorizationType.queryParameterName(it.authorizationType) }?.let { parameter ->
                Text(
                    text = stringResource(R.string.mcp_discovery_query_key_hint, parameter),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            MiuixDialogActions(
                confirmText = stringResource(R.string.action_save),
                confirmEnabled = !working,
                onCancel = { if (!working) showToken = false },
                onConfirm = {
                    server?.let { current ->
                        val update = McpCredentialUpdate.from(current.authorizationType, token)
                        scope.launch {
                            working = true
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    McpServerRepository.update(
                                        current.copy(authorizationType = update.authorizationType),
                                        bearerToken = update.value,
                                    )
                                }
                            }
                            working = false
                            result.onSuccess {
                                checks.invalidate(serverId)
                                credentialConfigured = update.value.isNotBlank()
                                token = ""
                                showToken = false
                            }.onFailure {
                                Toast.makeText(
                                    context,
                                    R.string.mcp_discovery_credential_save_failed,
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    }
                },
            )
        }
    }

    EtaWindowDialog(
        show = showDelete,
        title = stringResource(R.string.mcp_delete_server),
        summary = stringResource(R.string.mcp_delete_confirm, server?.name.orEmpty()),
        onDismissRequest = { showDelete = false },
    ) {
        MiuixDialogActions(
            confirmText = stringResource(R.string.ui_delete_3755f5),
            destructive = true,
            onCancel = { showDelete = false },
            onConfirm = {
                scope.launch {
                    withContext(Dispatchers.IO) { McpServerRepository.delete(serverId); checks.forget(serverId) }
                    onBack()
                }
            },
        )
    }
}

@Composable
private fun toolSummary(tool: McpToolDefinition): String = when {
    tool.readOnlyHint == true -> tool.description.ifBlank { stringResource(R.string.mcp_read_only_tool) }
    else -> tool.description.ifBlank { stringResource(R.string.mcp_may_modify_data) }
}

/** 批量勾选的中转状态：先确认，再一次性写入。 */
private data class PendingBulk(val names: Set<String>, val risky: List<McpToolDefinition>)

/**
 * 刷新后给用户看的一句话。
 *
 * 工具数骤降（尤其降到 0）时如果只弹「已刷新 · N 个」，用户看到的是勾选莫名消失。
 * 这里把「服务端移除了哪些、哪几个勾选因此被取消」写清楚，让状态变化可追溯。
 */
private fun refreshNoteFor(
    refreshed: McpServerSetting,
    change: McpDiscoveryChange,
): String {
    if (change.isEmpty) {
        return "已刷新 · ${refreshed.tools.size} 个工具，目录没有变化"
    }
    return buildString {
        append("已刷新 · ${refreshed.tools.size} 个工具")
        if (change.added.isNotEmpty()) {
            append("；新增 ${change.added.size} 个：")
            append(change.added.take(6).joinToString("、"))
            if (change.added.size > 6) append(" 等")
        }
        if (change.removed.isNotEmpty()) {
            append("；服务端已移除 ${change.removed.size} 个：")
            append(change.removed.take(6).joinToString("、"))
            if (change.removed.size > 6) append(" 等")
        }
        if (change.disabledSelections.isNotEmpty()) {
            append("；其中 ${change.disabledSelections.size} 个原本已启用，勾选已同步取消")
        }
    }
}

/** 导航与目录筛选共用现有颜色和触控尺寸，导航标签允许自然换行。 */
@Composable
internal fun ConnectorFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: Role = Role.RadioButton,
    textAlign: TextAlign? = null,
) {
    val container by animateColorAsState(
        targetValue = if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
        animationSpec = tween(durationMillis = EtaDesign.Motion.FAST_MS),
        label = "connector_filter_container",
    )
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote1.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
        color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
        textAlign = textAlign,
        softWrap = true,
        maxLines = Int.MAX_VALUE,
        overflow = TextOverflow.Clip,
        modifier = modifier
            .semantics { this.selected = selected }
            .heightIn(min = 48.dp)
            .squircleSurface(color = container, cornerRadius = 16.dp)
            .clickable(role = role, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
    )
}

@Composable
private fun ConnectorServiceCard(
    template: ConnectorCatalog.Template,
    enabled: Boolean,
    onConfigure: () -> Unit,
    onGuide: () -> Unit,
) {
    EtaCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaPreferenceDefaults.SidePadding)
            .padding(bottom = 12.dp)
            .testTag("mcp-connector-card-${template.id}"),
        insideMargin = PaddingValues(16.dp),
        pressFeedbackType = if (enabled) PressFeedbackType.Sink else PressFeedbackType.None,
        showIndication = enabled,
        onClick = if (enabled) onConfigure else null,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ConnectorBrandIcon(
                    template.badge, template.brandColor, enabled,
                    size = 32.dp * LocalDensity.current.fontScale.coerceAtLeast(1f),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = template.name,
                        style = MiuixTheme.textStyles.body1,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = connectorPurpose(template.category),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            Text(
                text = template.hint,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = connectorSetupLabel(template),
                style = MiuixTheme.textStyles.footnote2,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.fillMaxWidth()
                    .squircleSurface(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f), 12.dp)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EtaTextButton(
                    text = stringResource(R.string.mcp_discovery_configure),
                    onClick = onConfigure,
                    enabled = enabled,
                    minHeight = 48.dp,
                    colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.testTag("mcp-configure-${template.id}"),
                )
                if (template.guideUrl.isNotBlank()) {
                    EtaTextButton(
                        text = stringResource(R.string.mcp_discovery_guide),
                        onClick = onGuide,
                        minHeight = 48.dp,
                        modifier = Modifier.testTag("mcp-guide-${template.id}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun connectorCategoryLabel(category: ConnectorCatalog.Category): String = stringResource(
    when (category) {
        ConnectorCatalog.Category.SEARCH -> R.string.mcp_discovery_category_search
        ConnectorCatalog.Category.MAPS -> R.string.mcp_discovery_category_maps
        ConnectorCatalog.Category.PRODUCTIVITY -> R.string.mcp_discovery_category_productivity
        ConnectorCatalog.Category.CODE -> R.string.mcp_discovery_category_code
        ConnectorCatalog.Category.DATA -> R.string.mcp_discovery_category_data
        ConnectorCatalog.Category.COMMUNICATION -> R.string.mcp_discovery_category_communication
        ConnectorCatalog.Category.IM -> R.string.mcp_discovery_category_im
        ConnectorCatalog.Category.DOCS -> R.string.mcp_discovery_category_docs
        ConnectorCatalog.Category.AUTOMATION -> R.string.mcp_discovery_category_automation
    },
)

@Composable
private fun connectorPurpose(category: ConnectorCatalog.Category): String = stringResource(
    when (category) {
        ConnectorCatalog.Category.SEARCH -> R.string.mcp_discovery_purpose_search
        ConnectorCatalog.Category.MAPS -> R.string.mcp_discovery_purpose_maps
        ConnectorCatalog.Category.PRODUCTIVITY -> R.string.mcp_discovery_purpose_productivity
        ConnectorCatalog.Category.CODE -> R.string.mcp_discovery_purpose_code
        ConnectorCatalog.Category.DATA -> R.string.mcp_discovery_purpose_data
        ConnectorCatalog.Category.COMMUNICATION, ConnectorCatalog.Category.IM -> R.string.mcp_discovery_purpose_communication
        ConnectorCatalog.Category.DOCS -> R.string.mcp_discovery_purpose_docs
        ConnectorCatalog.Category.AUTOMATION -> R.string.mcp_discovery_purpose_automation
    },
)

/** 与目录的 setupLabel 同一条件顺序，文案交给资源保持三语言同步。 */
@Composable
private fun connectorSetupLabel(template: ConnectorCatalog.Template): String = stringResource(
    when {
        template.noConnectorNeeded -> R.string.mcp_discovery_setup_local
        template.requiresGateway -> R.string.mcp_discovery_setup_gateway
        template.endpoint.isBlank() -> R.string.mcp_discovery_setup_personal_url
        template.authorization == McpAuthorizationType.NONE -> R.string.mcp_discovery_setup_url
        else -> R.string.mcp_discovery_setup_key
    },
)

/**
 * 连接器品牌图标：品牌色圆角方块 + 白色短标识。
 *
 * 尺寸固定 20dp 让整排胶囊图标对齐；标识 1~2 字符用 9sp、3 字符用 7sp，
 * 保证「PDF」「XL」这类三字母标识不溢出方块。禁用时整体降低不透明度。
 */
@Composable
private fun ConnectorBrandIcon(
    badge: String,
    brandColor: Long,
    enabled: Boolean,
    size: androidx.compose.ui.unit.Dp = EtaDesign.Size.IconSm,
) {
    val label = badge.ifBlank { "?" }.take(3)
    val brand = Color(brandColor).let { if (enabled) it else it.copy(alpha = 0.45f) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .squircleSurface(color = brand, cornerRadius = if (size > EtaDesign.Size.IconSm) 10.dp else 6.dp)
            .size(size),
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2.copy(
                fontSize = if (size > EtaDesign.Size.IconSm) {
                    if (label.length >= 3) 9.sp else 12.sp
                } else {
                    if (label.length >= 3) 7.sp else 9.sp
                },
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            ),
            color = Color.White,
            maxLines = 1,
        )
    }
}

private data class ToolGroupSpec(val label: String, val names: Set<String>)

/** 按名字前缀把工具归类，给「一键勾选」用。 */
private fun toolGroups(tools: List<McpToolDefinition>): List<ToolGroupSpec> {
    fun match(vararg keys: String) = tools
        .filter { tool -> keys.any { tool.name.contains(it) } }
        .map { it.name }
        .toSet()
    return listOf(
        ToolGroupSpec("Issue", match("issue")),
        ToolGroupSpec("PR", match("pull_request")),
        ToolGroupSpec("仓库与文件", match("repo", "file", "branch", "commit", "gist")),
        ToolGroupSpec("Actions", match("workflow", "actions", "check")),
        ToolGroupSpec("搜索", match("search")),
    ).filter { it.names.isNotEmpty() }
}

/** GitHub 预设里额外开启的写操作；删除类一律不碰。 */
private val GITHUB_PRESET_WRITES = setOf(
    "issue_write",
    "add_issue_comment",
    "create_pull_request",
    "merge_pull_request",
    "create_branch",
    "create_or_update_file",
    "push_files",
    "create_repository",
)

private fun githubPresetNames(tools: List<McpToolDefinition>): Set<String> = tools
    .filter { it.readOnlyHint == true || it.name in GITHUB_PRESET_WRITES }
    .map { it.name }
    .toSet()

private fun isGitHubServer(server: McpServerSetting): Boolean =
    server.url.contains("githubcopilot", ignoreCase = true)
