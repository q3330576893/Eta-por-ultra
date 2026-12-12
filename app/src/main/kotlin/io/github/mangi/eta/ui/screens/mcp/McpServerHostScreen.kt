package io.github.mangi.eta.ui.screens.mcp

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.device.LocalNetworkPermission
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.mcp.server.EtaMcpServerHost
import io.github.mangi.eta.agent.mcp.server.McpExposureTier
import io.github.mangi.eta.agent.mcp.server.McpServerConfirmation
import io.github.mangi.eta.agent.mcp.server.McpServerHostSettings
import io.github.mangi.eta.agent.mcp.server.McpServerHostSettingsRepository
import io.github.mangi.eta.agent.mcp.server.McpServerSelfCheck
import io.github.mangi.eta.agent.mcp.server.McpServerTouchGuard
import io.github.mangi.eta.agent.mcp.server.McpServerToolBridge
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.ui.app.rememberLocalNetworkPermissionRequest
import io.github.mangi.eta.ui.components.EtaArrowPreference
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaPreferenceGroupTitle
import io.github.mangi.eta.ui.components.EtaSwitchPreference
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.EtaWindowDialog
import io.github.mangi.eta.ui.components.MiuixDialogActions
import io.github.mangi.eta.ui.components.MiuixScaffoldPage
import io.github.mangi.eta.ui.components.EtaPreference
import io.github.mangi.eta.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** MCP 设置页显示期间，由 MainActivity 丢弃无障碍服务注入的触摸（数据敏感标记只隐藏节点，拦不住坐标手势）。 */
internal object McpHostTouchGuard {
    /** 仅在主线程读写；用计数而非布尔，避免页面切换动画中新旧实例交替进出时误清除。 */
    var screens = 0

    /** 正常手指触摸不受影响；只有带「无障碍注入」标记的事件会被丢弃并计数，页面上会给出提示。 */
    fun blocks(event: android.view.MotionEvent): Boolean =
        screens > 0 && McpServerTouchGuard.onTouch(event)
}

/** 让外部 AI Agent 通过 MCP 调用 Eta 能力的设置页。 */
@Composable
internal fun McpServerHostScreen(
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    // 本页能放大外部 Agent 的权限：对非辅助工具类无障碍服务（含 Eta 自己的 GUI 工具）隐藏节点，并丢弃无障碍注入的触摸；TalkBack 等辅助工具不受影响
    DisposableEffect(view) {
        val sensitiveSupported = android.os.Build.VERSION.SDK_INT >= 34
        if (sensitiveSupported) view.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
        McpHostTouchGuard.screens++
        McpServerTouchGuard.reset()
        onDispose {
            if (--McpHostTouchGuard.screens == 0 && sensitiveSupported) view.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_AUTO)
        }
    }
    val settings by McpServerHostSettingsRepository.settings.collectAsStateWithLifecycle()
    val status by EtaMcpServerHost.status.collectAsStateWithLifecycle()
    val calls by EtaMcpServerHost.recentCalls.collectAsStateWithLifecycle()
    val blockedTouches by McpServerTouchGuard.blockedCount.collectAsStateWithLifecycle()
    var token by remember { mutableStateOf<String?>(null) }
    var tokenUnavailable by remember { mutableStateOf(false) }
    var selfCheckRunning by remember { mutableStateOf(false) }
    var selfCheck by remember { mutableStateOf<McpServerSelfCheck.Report?>(null) }
    var localNetworkGranted by remember { mutableStateOf(localNetworkReady(context)) }
    var notificationsEnabled by remember { mutableStateOf(notificationsReady(context)) }
    var resumeCount by remember { mutableIntStateOf(0) }
    // 用户可能从系统设置或工具列表返回，恢复时重新读取权限与工具可用状态
    LifecycleResumeEffect(Unit) {
        notificationsEnabled = notificationsReady(context)
        localNetworkGranted = localNetworkReady(context)
        RootAccess.refresh(context)
        resumeCount += 1
        onPauseOrDispose { }
    }
    val rootGranted = RootAccess.state.collectAsStateWithLifecycle().value.isGranted
    // null 表示尚未计算完成，期间按可用显示，避免开关闪烁成灰色
    var availableTiers by remember { mutableStateOf<Set<McpExposureTier>?>(null) }
    LaunchedEffect(resumeCount, rootGranted, settings.allowRoot) {
        availableTiers = try {
            withContext(Dispatchers.IO) {
                McpServerToolBridge.availableFunctions(context, settings.allowRoot)
                    .mapNotNullTo(mutableSetOf(), McpServerToolBridge::tierOf)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            // 算不出可用分级时保持「按可用显示」。这里必须兜住：页面里一个协程抛出未捕获的异常，
            // 会连带取消本页其余协程，开关看起来就像点了没反应。
            AndroidAgentLogger.warn("MCP host available tiers failed: type=${failure.safeLogType()}")
            null
        }
    }
    var confirmTier by remember { mutableStateOf(false) }
    var retainedTier by remember { mutableStateOf(McpExposureTier.SCREEN) }
    var confirmRoot by remember { mutableStateOf(false) }
    var confirmRegenerate by remember { mutableStateOf(false) }
    var editPort by remember { mutableStateOf(false) }
    var portError by remember { mutableStateOf(false) }
    var portInput by remember { mutableStateOf("") }
    var tokenDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        // 留痕：诊断包里能看到这个页面到底有没有被组合出来
        EtaMcpServerHost.note("host screen composed")
    }
    val requestLocalNetwork = rememberLocalNetworkPermissionRequest { localNetworkGranted = localNetworkReady(context) }

    // 令牌读取有超时：读不出来时页面照常可用，令牌入口给出原因，不再让整页等着
    fun loadToken() {
        scope.launch(Dispatchers.IO) {
            // 页面里任何一个协程抛出未捕获的异常，都会连带取消本页其余协程（开关随之全部失灵），所以这里不往外抛
            val loaded = try {
                McpServerHostSettingsRepository.tokenOrNull(context)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                AndroidAgentLogger.warn("MCP host token load failed: type=${failure.safeLogType()}")
                null
            }
            token = loaded
            tokenUnavailable = loaded == null
        }
    }

    fun update(transform: (McpServerHostSettings) -> McpServerHostSettings) {
        // 设置的保存与服务启停放在应用级协程里：不随页面关闭而取消，也不受页面内其他协程出错的影响
        EtaMcpServerHost.saveSettings(context, transform)
    }

    fun retryStart() {
        EtaMcpServerHost.retryStart(context)
    }

    fun runSelfCheck() {
        if (selfCheckRunning) return
        selfCheckRunning = true
        scope.launch(Dispatchers.IO) {
            val report = runCatching { McpServerSelfCheck.run(context) }.getOrNull()
            selfCheck = report ?: McpServerSelfCheck.Report(emptyList(), EtaMcpServerHost.recentEvents())
            selfCheckRunning = false
        }
    }

    // 进入页面就读取令牌（带超时）：令牌弹窗点开时通常已经有了
    LaunchedEffect(Unit) { loadToken() }

    val port = status.port ?: settings.port
    // 开启局域网时客户端多在另一台设备上，地址与复制的配置都优先使用局域网地址
    val urls = buildList {
        if (settings.lanEnabled) status.lanAddresses.forEach { add("http://$it:$port/mcp") }
        add("http://127.0.0.1:$port/mcp")
    }
    val primaryUrl = urls.first()
    val copied = stringResource(R.string.mcp_host_copied)

    fun copyToClipboard(text: String, sensitive: Boolean) {
        val clip = ClipData.newPlainText("Eta MCP", text)
        if (sensitive) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
    }

    fun jsonConfig(url: String, bearer: String): String = JSONObject()
        .put(
            "mcpServers",
            JSONObject().put(
                "eta",
                JSONObject()
                    .put("type", "http")
                    .put("url", url)
                    .put("headers", JSONObject().put("Authorization", "Bearer $bearer")),
            ),
        )
        .toString(2)

    MiuixScaffoldPage(
        title = stringResource(R.string.mcp_host_title),
        onBack = onBack,
        overlay = {
            EtaWindowDialog(
                show = confirmTier,
                title = stringResource(R.string.mcp_host_tier_enable_title, stringResource(McpServerConfirmation.tierTitle(retainedTier))),
                summary = stringResource(R.string.mcp_host_tier_enable_message, stringResource(tierSummary(retainedTier))),
                onDismissRequest = { confirmTier = false },
            ) {
                MiuixDialogActions(
                    confirmText = stringResource(R.string.mcp_host_enable_action),
                    destructive = true,
                    onCancel = { confirmTier = false },
                    onConfirm = {
                        val tier = retainedTier
                        confirmTier = false
                        update { it.copy(tiers = it.tiers + tier) }
                    },
                )
            }
            EtaWindowDialog(
                show = confirmRoot,
                title = stringResource(R.string.mcp_host_allow_root),
                summary = stringResource(R.string.mcp_host_allow_root_message),
                onDismissRequest = { confirmRoot = false },
            ) {
                MiuixDialogActions(
                    confirmText = stringResource(R.string.mcp_host_enable_action),
                    destructive = true,
                    onCancel = { confirmRoot = false },
                    onConfirm = {
                        confirmRoot = false
                        update { it.copy(allowRoot = true) }
                    },
                )
            }
            EtaWindowDialog(
                show = confirmRegenerate,
                title = stringResource(R.string.mcp_host_token_regenerate),
                summary = stringResource(R.string.mcp_host_token_regenerate_summary),
                onDismissRequest = { confirmRegenerate = false },
            ) {
                MiuixDialogActions(
                    confirmText = stringResource(R.string.mcp_host_token_regenerate),
                    destructive = true,
                    onCancel = { confirmRegenerate = false },
                    onConfirm = {
                        confirmRegenerate = false
                        scope.launch(Dispatchers.IO) {
                            // 重新生成有超时：失败时旧令牌继续有效，这里只提示结果
                            val regenerated = EtaMcpServerHost.regenerateToken(context)
                            if (regenerated != null) {
                                token = regenerated
                                tokenUnavailable = false
                            } else {
                                Toast.makeText(context, R.string.mcp_host_token_regenerate_failed, Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                )
            }
            EtaWindowDialog(
                show = editPort,
                title = stringResource(R.string.mcp_host_port),
                onDismissRequest = { editPort = false },
            ) {
                Column {
                    TextField(
                        value = portInput,
                        onValueChange = { portInput = it },
                        label = stringResource(R.string.mcp_host_port),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (portError) {
                        Text(
                            text = stringResource(R.string.mcp_host_port_invalid),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    MiuixDialogActions(
                        confirmText = stringResource(android.R.string.ok),
                        onCancel = { editPort = false },
                        onConfirm = {
                            val value = portInput.trim().toIntOrNull()
                            if (value == null || value !in 1024..65535) {
                                portError = true
                            } else {
                                editPort = false
                                update { it.copy(port = value) }
                            }
                        },
                    )
                }
            }
            EtaWindowDialog(
                show = tokenDialog,
                title = stringResource(R.string.mcp_host_token),
                summary = stringResource(R.string.mcp_host_token_summary),
                onDismissRequest = { tokenDialog = false },
            ) {
                Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    if (tokenUnavailable) {
                        Text(
                            text = stringResource(R.string.mcp_host_token_unavailable),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.error,
                        )
                        EtaTextButton(
                            text = stringResource(R.string.mcp_host_retry),
                            onClick = { loadToken() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    token?.let { bearer ->
                        EtaTextButton(
                            text = stringResource(R.string.mcp_host_copy_claude_code),
                            onClick = {
                                copyToClipboard(
                                    "claude mcp add --transport http eta $primaryUrl --header \"Authorization: Bearer $bearer\"",
                                    sensitive = true,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        EtaTextButton(
                            text = stringResource(R.string.mcp_host_copy_json),
                            onClick = { copyToClipboard(jsonConfig(primaryUrl, bearer), sensitive = true) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        EtaTextButton(
                            text = stringResource(R.string.mcp_host_copy_token),
                            onClick = { copyToClipboard(bearer, sensitive = true) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    EtaTextButton(
                        text = stringResource(R.string.mcp_host_token_regenerate),
                        onClick = {
                            tokenDialog = false
                            confirmRegenerate = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            EtaWindowDialog(
                show = selfCheck != null,
                title = stringResource(R.string.mcp_host_self_check),
                onDismissRequest = { selfCheck = null },
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    selfCheck?.steps?.forEach { step ->
                        Text(
                            text = stringResource(
                                R.string.mcp_host_self_check_line,
                                stringResource(selfCheckLabel(step.key)),
                                stringResource(selfCheckVerdict(step.verdict)),
                                step.durationMs,
                            ),
                            style = MiuixTheme.textStyles.body1,
                        )
                        Text(text = step.detail, style = MiuixTheme.textStyles.body2)
                    }
                    if (!selfCheck?.events.isNullOrEmpty()) {
                        Text(text = stringResource(R.string.mcp_host_self_check_events), style = MiuixTheme.textStyles.body1)
                        selfCheck?.events?.takeLast(SELF_CHECK_EVENT_LINES)?.forEach { event ->
                            Text(text = event, style = MiuixTheme.textStyles.body2)
                        }
                    }
                    EtaTextButton(
                        text = stringResource(android.R.string.ok),
                        onClick = { selfCheck = null },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
    ) {
        item(key = "switch") {
            EtaPreferenceGroup {
                EtaSwitchPreference(
                    title = stringResource(R.string.mcp_host_enable),
                    summary = hostStatusSummary(status),
                    checked = settings.enabled,
                    onCheckedChange = { enabled -> update { it.copy(enabled = enabled) } },
                    bottomAction = {
                        when (status.error) {
                            null -> Unit
                            // 系统密钥库不可用：由用户主动选择降级，令牌改存应用私有目录
                            EtaMcpServerHost.StatusError.TOKEN_STORE_FAILED -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!settings.tokenCompatMode) {
                                        EtaTextButton(
                                            text = stringResource(R.string.mcp_host_token_compat_enable),
                                            onClick = { update { it.copy(tokenCompatMode = true) } },
                                        )
                                    }
                                    EtaTextButton(
                                        text = stringResource(R.string.mcp_host_retry),
                                        onClick = { retryStart() },
                                    )
                                }
                            }
                            else -> EtaTextButton(text = stringResource(R.string.mcp_host_retry), onClick = { retryStart() })
                        }
                    },
                )
                if (blockedTouches > 0) {
                    EtaPreference(
                        title = stringResource(R.string.mcp_host_touch_blocked_title),
                        summary = stringResource(R.string.mcp_host_touch_blocked_summary, blockedTouches),
                    )
                }
                EtaArrowPreference(
                    title = stringResource(if (selfCheckRunning) R.string.mcp_host_self_check_running else R.string.mcp_host_self_check),
                    summary = stringResource(R.string.mcp_host_self_check_summary),
                    onClick = { selfCheck = null; runSelfCheck() },
                )
            }
        }
        // 关闭、启动中或启动失败时服务没有在监听：只保留开关与自检，连接信息等运行起来再显示
        if (!settings.enabled || !status.running) return@MiuixScaffoldPage

        item(key = "connection") {
            EtaPreferenceGroupTitle(stringResource(R.string.mcp_host_group_connection))
            EtaPreferenceGroup {
                EtaPreference(
                    title = stringResource(R.string.mcp_host_url),
                    summary = urls.joinToString("\n"),
                    onClick = { copyToClipboard(primaryUrl, sensitive = false) },
                )
                EtaPreference(
                    title = stringResource(R.string.mcp_host_token),
                    summary = stringResource(R.string.mcp_host_token_summary),
                    onClick = { tokenDialog = true },
                )
                if (settings.tokenCompatMode) {
                    EtaSwitchPreference(
                        title = stringResource(R.string.mcp_host_token_compat),
                        summary = stringResource(R.string.mcp_host_token_compat_summary),
                        checked = true,
                        onCheckedChange = { update { it.copy(tokenCompatMode = false) } },
                    )
                }
                EtaSwitchPreference(
                    title = stringResource(R.string.mcp_host_lan),
                    summary = stringResource(
                        if (settings.lanEnabled && !localNetworkGranted) R.string.mcp_host_lan_permission_missing else R.string.mcp_host_lan_summary,
                    ),
                    checked = settings.lanEnabled,
                    onCheckedChange = { enabled ->
                        update { it.copy(lanEnabled = enabled) }
                        if (enabled && !localNetworkGranted) requestLocalNetwork()
                    },
                )
                EtaArrowPreference(
                    title = stringResource(R.string.mcp_host_port),
                    summary = settings.port.toString(),
                    onClick = {
                        portInput = settings.port.toString()
                        portError = false
                        editPort = true
                    },
                )
            }
        }

        item(key = "tiers") {
            EtaPreferenceGroupTitle(stringResource(R.string.mcp_host_group_tiers))
            EtaPreferenceGroup {
                McpExposureTier.entries.forEach { tier ->
                    // 该分级的工具在本机全部不可用（缺 Root/Xposed/权限，或已在工具列表关闭）时置灰并显示为关闭
                    val available = availableTiers?.contains(tier) ?: true
                    EtaSwitchPreference(
                        title = stringResource(McpServerConfirmation.tierTitle(tier)),
                        summary = stringResource(tierSummary(tier)),
                        checked = tier in settings.tiers && available,
                        enabled = available,
                        onCheckedChange = { enabled ->
                            when {
                                !enabled -> update { it.copy(tiers = it.tiers - tier) }
                                tier.defaultEnabled -> update { it.copy(tiers = it.tiers + tier) }
                                else -> {
                                    retainedTier = tier
                                    confirmTier = true
                                }
                            }
                        },
                    )
                }
            }
        }

        item(key = "security") {
            EtaPreferenceGroupTitle(stringResource(R.string.mcp_host_group_security))
            EtaPreferenceGroup {
                // 确认依赖通知：未授权时开关置灰显示为关闭，点按跳转系统通知设置
                Box {
                    EtaSwitchPreference(
                        title = stringResource(R.string.mcp_host_confirm_sensitive),
                        summary = stringResource(
                            if (notificationsEnabled) R.string.mcp_host_confirm_sensitive_summary else R.string.mcp_host_notification_missing,
                        ),
                        checked = settings.confirmSensitive && notificationsEnabled,
                        enabled = notificationsEnabled,
                        onCheckedChange = { enabled -> update { it.copy(confirmSensitive = enabled) } },
                    )
                    if (!notificationsEnabled) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .clickable {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                                        )
                                    }
                                },
                        )
                    }
                }
                EtaSwitchPreference(
                    title = stringResource(R.string.mcp_host_allow_root),
                    summary = stringResource(R.string.mcp_host_allow_root_summary),
                    checked = settings.allowRoot && rootGranted,
                    enabled = rootGranted,
                    onCheckedChange = { enabled ->
                        if (enabled) confirmRoot = true else update { it.copy(allowRoot = false) }
                    },
                )
                EtaArrowPreference(
                    title = stringResource(R.string.mcp_host_calls),
                    summary = stringResource(R.string.mcp_host_calls_summary, calls.count { it.atEpochMs >= System.currentTimeMillis() - MCP_CALLS_WINDOW_MS }),
                    onClick = { onNavigate(AppRoute.McpServerCalls) },
                )
            }
        }
    }
}

private fun notificationsReady(context: Context): Boolean =
    context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

/** 开关下方那一行：启动中 / 运行中（带地址）/ 失败（写明原因，重试按钮在下方）。 */
@Composable
private fun hostStatusSummary(status: EtaMcpServerHost.Status): String = when {
    status.starting -> stringResource(R.string.mcp_host_status_starting)
    status.running -> stringResource(
        R.string.mcp_host_status_running_with_url,
        "http://127.0.0.1:${status.port ?: McpServerHostSettings.DEFAULT_PORT}/mcp",
    )
    status.error == EtaMcpServerHost.StatusError.FOREGROUND_REJECTED ->
        stringResource(R.string.mcp_host_status_foreground_rejected)
    status.error == EtaMcpServerHost.StatusError.BIND_FAILED ->
        stringResource(R.string.mcp_host_status_bind_failed)
    status.error == EtaMcpServerHost.StatusError.TOKEN_STORE_FAILED ->
        stringResource(R.string.mcp_host_status_token_failed, status.errorDetail ?: "-")
    status.error == EtaMcpServerHost.StatusError.START_TIMEOUT ->
        stringResource(R.string.mcp_host_status_start_timeout)
    status.error != null -> stringResource(R.string.mcp_host_status_internal_error, status.errorDetail ?: "-")
    else -> stringResource(R.string.mcp_host_entry_summary)
}

private fun selfCheckLabel(key: McpServerSelfCheck.StepKey): Int = when (key) {
    McpServerSelfCheck.StepKey.SETTINGS -> R.string.mcp_host_check_settings
    McpServerSelfCheck.StepKey.TOKEN -> R.string.mcp_host_check_token
    McpServerSelfCheck.StepKey.ADDRESS -> R.string.mcp_host_check_address
    McpServerSelfCheck.StepKey.PORT -> R.string.mcp_host_check_port
    McpServerSelfCheck.StepKey.FOREGROUND -> R.string.mcp_host_check_foreground
    McpServerSelfCheck.StepKey.NOTIFICATION -> R.string.mcp_host_check_notification
    McpServerSelfCheck.StepKey.TOUCH -> R.string.mcp_host_check_touch
}

private fun selfCheckVerdict(verdict: McpServerSelfCheck.Verdict): Int = when (verdict) {
    McpServerSelfCheck.Verdict.PASS -> R.string.mcp_host_check_pass
    McpServerSelfCheck.Verdict.FAIL -> R.string.mcp_host_check_fail
    McpServerSelfCheck.Verdict.SKIPPED -> R.string.mcp_host_check_skipped
}

private const val SELF_CHECK_EVENT_LINES = 12

private fun localNetworkReady(context: Context): Boolean =
    LocalNetworkPermission.accessState(context) != LocalNetworkPermission.AccessState.DENIED

internal fun tierSummary(tier: McpExposureTier): Int = when (tier) {
    McpExposureTier.BASIC -> R.string.mcp_tier_basic_summary
    McpExposureTier.DEVICE_CONTROL -> R.string.mcp_tier_device_control_summary
    McpExposureTier.SCREEN -> R.string.mcp_tier_screen_summary
    McpExposureTier.PERSONAL -> R.string.mcp_tier_personal_summary
    McpExposureTier.CREDENTIALS -> R.string.mcp_tier_credentials_summary
    McpExposureTier.SYSTEM_MODIFY -> R.string.mcp_tier_system_modify_summary
    McpExposureTier.TERMINAL -> R.string.mcp_tier_terminal_summary
    McpExposureTier.WEB -> R.string.mcp_tier_web_summary
}

internal const val MCP_CALLS_WINDOW_MS = 24 * 60 * 60 * 1000L
