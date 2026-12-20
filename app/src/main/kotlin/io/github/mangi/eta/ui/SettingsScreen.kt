package io.github.mangi.eta.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.net.toUri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.ImportContacts
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Inventory
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsVoice
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SportsBar
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.SwipeUp
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.size
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.accessibility.AccessibilityProtectionClient
import io.github.mangi.eta.core.CrashRecorder
import io.github.mangi.eta.core.DiagnosticsBundle
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import io.github.mangi.eta.config.PowerAssistantTarget
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.app.EnhancementSettingsHistory
import io.github.mangi.eta.ui.app.rememberDeviceCapabilities
import io.github.mangi.eta.ui.components.EtaDesign
import io.github.mangi.eta.ui.components.EtaBrandHeroCard
import io.github.mangi.eta.ui.components.etaSettingsGlass
import io.github.mangi.eta.ui.components.EtaArrowPreference
import io.github.mangi.eta.ui.components.EtaDropdownPreference
import io.github.mangi.eta.ui.components.EtaPreference
import io.github.mangi.eta.ui.components.EtaPreferenceColors
import io.github.mangi.eta.ui.components.EtaPreferenceDivider
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaPreferenceGroupTitle
import io.github.mangi.eta.ui.components.EtaPreferenceIcon
import io.github.mangi.eta.ui.components.EtaSwitchPreference
import io.github.mangi.eta.data.update.AppLatestRelease
import io.github.mangi.eta.data.update.AppUpdateChecker
import io.github.mangi.eta.data.update.AppUpdateManager
import io.github.mangi.eta.data.update.ManualUpdateCheckResult
import io.github.mangi.eta.ui.components.EtaWindowDialog
import io.github.mangi.eta.ui.components.LanguagePreference
import io.github.mangi.eta.ui.components.MiuixDialogActions
import io.github.mangi.eta.ui.components.MiuixScaffoldPage
import io.github.mangi.eta.ui.navigation.AppRoute
import io.github.mangi.eta.ui.settings.SettingsDestination
import io.github.mangi.eta.ui.settings.AboutIdentityPreference
import io.github.mangi.eta.ui.settings.SettingsInlineTarget
import io.github.mangi.eta.ui.settings.SettingsSearchModel
import io.github.mangi.eta.ui.settings.settingsSearchResults
import io.github.mangi.eta.ui.settings.rememberSettingsBrowserState
import io.github.mangi.eta.ui.settings.searchSettingsEntries
import io.github.mangi.eta.ui.settings.settingsSearchEntries
import io.github.mangi.eta.ui.settings.settingsSectionTitle
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalResources
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 模块配置界面。
 *
 * 开关默认值由 [Prefs.Keys.BOOLEAN_DEFAULTS] 统一定义。Eta Runtime 自己消费的开关写入
 * App 本地配置；仅 Hook 消费的开关通过 RemotePreferences 提交到 LSPosed。
 */
/** Eta Ultra 的源码、问题反馈、正式安装包与版本记录统一由本仓库提供。 */
private const val PROJECT_REPO_URL = "https://github.com/q3330576893/Eta-por-ultra"

@Composable
internal fun SettingsScreen(
    context: Context,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
    onNavigateDestination: (SettingsDestination) -> Unit,
    destination: SettingsDestination? = null,
    onDestinationConsumed: (SettingsDestination) -> Unit = {},
) {
    SettingsPageContent(
        context = context,
        onNavigate = onNavigate,
        onBack = onBack,
        onNavigateDestination = onNavigateDestination,
        destination = destination,
        onDestinationConsumed = onDestinationConsumed,
    )
}

@Composable
private fun SettingsPageContent(
    context: Context,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
    onNavigateDestination: (SettingsDestination) -> Unit,
    destination: SettingsDestination?,
    onDestinationConsumed: (SettingsDestination) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val capabilities = rememberDeviceCapabilities()
    val enhancementHistory = remember(context.applicationContext) { EnhancementSettingsHistory(context) }
    var hasConnectedFramework by remember { mutableStateOf(enhancementHistory.hasConnected) }
    var showTestConsent by remember { mutableStateOf(false) }

    // 静默更新：设置页收到红点后支持手动检查，弹窗提供网盘/GitHub 下载与版本忽略。
    AppUpdateManager.init(context)
    val updateBadgeState by AppUpdateManager.stateFlow.collectAsStateWithLifecycle()
    val checkingUpdate = updateBadgeState.isChecking
    var availableUpdate by remember { mutableStateOf<AppLatestRelease?>(null) }
    var retainedUpdate by remember { mutableStateOf<AppLatestRelease?>(null) }
    if (availableUpdate != null) retainedUpdate = availableUpdate
    val appVersionName = io.github.mangi.eta.BuildConfig.VERSION_NAME
    val checkForUpdate: () -> Unit = {
        val cachedRelease = updateBadgeState.availableRelease
        if (cachedRelease != null && AppUpdateChecker.isNewer(
                release = cachedRelease,
                currentVersionName = appVersionName,
                currentVersionCode = io.github.mangi.eta.BuildConfig.VERSION_CODE.toLong(),
            )
        ) {
            availableUpdate = cachedRelease
        } else if (!checkingUpdate) {
            coroutineScope.launch {
                val result = AppUpdateManager.checkManually(
                    currentVersionName = appVersionName,
                    currentVersionCode = io.github.mangi.eta.BuildConfig.VERSION_CODE.toLong(),
                )
                when (result) {
                    is ManualUpdateCheckResult.Available -> availableUpdate = result.release
                    ManualUpdateCheckResult.UpToDate -> Toast.makeText(
                        context,
                        context.getString(R.string.ui_update_already_latest),
                        Toast.LENGTH_SHORT,
                    ).show()
                    ManualUpdateCheckResult.Failed -> Toast.makeText(
                        context,
                        context.getString(R.string.ui_update_check_failed),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    // 悬浮窗权限状态：授权后从系统设置返回时（ON_RESUME）刷新。
    var overlayGranted by remember {
        mutableStateOf(android.provider.Settings.canDrawOverlays(context))
    }
    var accessibilityGranted by remember {
        mutableStateOf(isAgentAccessibilityEnabled(context))
    }
    var accessibilityProtectionEnabled by remember {
        mutableStateOf(AccessibilityProtectionClient.isEnabled(context))
    }
    var accessibilityProtectionPending by remember { mutableStateOf(false) }
    val openAssistantSettings: () -> Unit = {
        val failed = runCatching {
            context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
        }.isFailure
        if (failed) {
            Toast.makeText(context, context.getString(R.string.settings_open_assistant_failed), Toast.LENGTH_SHORT).show()
        }
    }

    // 关于组：反馈与诊断。
    val openUrl: (String) -> Unit = { url ->
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    }
    // 崩溃记录条数：只给关于页那行入口写摘要；明细都在「诊断与日志」里。
    var crashCount by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = android.provider.Settings.canDrawOverlays(context)
                accessibilityGranted = isAgentAccessibilityEnabled(context)
                accessibilityProtectionEnabled =
                    AccessibilityProtectionClient.isEnabled(context)
                val crashes = CrashRecorder.records(context)
                crashCount = crashes.size
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Provider / Model 选中状态展示
    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val selectedProviderId by RuntimeConfigRepository.selectedProviderIdFlow()
        .collectAsStateWithLifecycle(initialValue = null)
    val selectedModelId by RuntimeConfigRepository.selectedModelIdFlow()
        .collectAsStateWithLifecycle(initialValue = null)
    val selectedProvider = remember(providers, selectedProviderId) {
        providers.find { it.id == selectedProviderId && it.isEnabled }
    }
    val selectedModel = remember(selectedProvider, selectedModelId) {
        selectedProvider?.models?.find { it.id == selectedModelId && it.isEnabled }
    }
    // Only presentation names are shown; connection credentials and request configuration stay private.
    val providerSummary = selectedProvider?.name
        ?: stringResource(R.string.settings_priority_provider_hint)
    val currentModelSummary = selectedModel?.let { model ->
        stringResource(
            R.string.settings_priority_current_model_provider,
            selectedProvider?.name.orEmpty(),
            model.displayName,
        )
    } ?: stringResource(R.string.settings_priority_current_model_unset)

    // prefs 绑定到 XposedService：service 到达时切换到 RemotePreferences（跨进程提交到
    // LSPosed 数据库）；未就绪时保持 null，UI 禁止修改。
    var prefs by remember { mutableStateOf(Prefs.remotePreferencesForUi(EtaApp.serviceInstance)) }
    val agentPrefs = remember { Prefs.localAgentPreferences() }
    var powerAssistantTarget by remember(prefs) {
        mutableStateOf(prefs?.let(Prefs::powerAssistantTarget) ?: enhancementHistory.powerTarget())
    }
    DisposableEffect(prefs) {
        val targetPrefs = prefs ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changedPrefs, key ->
            if (key == Prefs.Keys.POWER_KEY_ASSISTANT_TARGET ||
                key == Prefs.Keys.POWER_KEY_TAKEOVER
            ) {
                powerAssistantTarget = Prefs.powerAssistantTarget(changedPrefs)
            }
        }
        targetPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { targetPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    DisposableEffect(Unit) {
        val listener = object : EtaApp.ServiceStateListener {
            override fun onServiceStateChanged(service: io.github.libxposed.service.XposedService?) {
                prefs = Prefs.remotePreferencesForUi(service)
                prefs?.let { connected ->
                    enhancementHistory.captureConnected(connected)
                    hasConnectedFramework = true
                }
                Prefs.reconcileAgentPreferences(service)
                coroutineScope.launch {
                    RuntimeConfigRepository.ensureDefaults(service)
                }
            }
        }
        EtaApp.addServiceStateListener(listener, notifyImmediately = true)
        onDispose { EtaApp.removeServiceStateListener(listener) }
    }
    val powerAssistantTargets = PowerAssistantTarget.entries
    val powerAssistantItems = powerAssistantTargets.map { target ->
        DropdownItem(text = target.displayName(context))
    }

    val browser = rememberSettingsBrowserState()
    val settings by SettingsDataStore.settingsFlow().collectAsStateWithLifecycle(initialValue = null)
    val browserListState = rememberLazyListState()
    val inlineListState = rememberLazyListState()
    val searchResources = LocalResources.current
    val searchModels = providers.flatMap { provider ->
        provider.models.map { model ->
            SettingsSearchModel(provider.id, provider.name, model.id, model.displayName)
        }
    }
    val searchEntries = settingsSearchEntries(
        models = searchModels,
        selectedProviderId = selectedProviderId,
        selectedModelId = selectedModelId,
        betaBuild = io.github.mangi.eta.BuildConfig.BETA_BUILD,
        frameworkConnected = prefs != null || hasConnectedFramework,
        accessibilityProtectionSupported = AccessibilityProtectionClient.isSupported(),
    )
    val results = searchSettingsEntries(browser.query, searchEntries, searchResources::getString)
    val focusedSection = browser.focusedSection
    val visibleSections = focusedSection?.let(::listOf) ?: visibleSettingsSections(
        query = "",
        searchHaystacks = emptyMap(),
        selectedCategory = SettingsSection.entries.firstOrNull { it.name == browser.category },
    )
    val settingsNoHit = browser.query.isNotBlank() && results.isEmpty()
    val navigateBack: () -> Unit = { if (!browser.backToResults()) onBack() }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = focusedSection != null,
        onBackCompleted = { browser.backToResults() },
    )
    LaunchedEffect(destination) {
        destination?.takeIf { it.route == AppRoute.Settings }?.let {
            if (browser.openInline(it)) {
                inlineListState.scrollToItem(0)
                onDestinationConsumed(it)
            }
        }
    }

    // 设置页视觉沿用品牌造型；此入口保留为统一包装点。
    io.github.mangi.eta.ui.components.EtaSettingsTheme {
    MiuixScaffoldPage(
        title = focusedSection?.let { stringResource(settingsSectionTitle(it)) }
            ?: stringResource(R.string.ui_set_up_7debf9),
        onBack = navigateBack,
        listState = if (focusedSection == null) browserListState else inlineListState,
    ) {
            if (focusedSection == null) {
                item(key = "settings_brand_hero") {
                    EtaBrandHeroCard()
                }
                item(key = "settings_search") {
                    SettingsSearchBar(
                        query = browser.query,
                        onQueryChange = { browser.query = it },
                        emptyResult = settingsNoHit,
                    )
                }
                if (browser.query.isBlank()) {
                    item(key = "settings_section_nav") {
                        SettingsSectionChips(
                            sections = SettingsSection.entries.toList(),
                            selected = browser.category,
                            onSelect = { browser.category = it },
                        )
                    }
                }
            }

            if (focusedSection == null && browser.query.isNotBlank()) {
                settingsSearchResults(results, onNavigateDestination)
            } else {
            settingsSections(visibleSections) {
                section(SettingsSection.APPEARANCE_DATA) {
                    EtaPreferenceGroupTitle(stringResource(R.string.settings_priority_appearance_data))
                    EtaPreferenceGroup {
                        EtaArrowPreference(
                            title = stringResource(R.string.appearance_title),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.Palette,
                                    tint = EtaPreferenceColors.Orange,
                                )
                            },
                            onClick = { onNavigate(AppRoute.AppearanceSettings) },
                        )

                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.app_icon_settings_title),
                            summary = stringResource(R.string.app_icon_entry_summary),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.Apps,
                                    tint = EtaPreferenceColors.Yellow,
                                )
                            },
                            onClick = { onNavigate(AppRoute.AppIconSettings) },
                        )

                        EtaPreferenceDivider()
                        SettingsInlineTarget("appearance.language", browser.focusedSettingId) {
                            LanguagePreference(iconTint = EtaPreferenceColors.Blue)
                        }

                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.data_backup_title),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.Description,
                                    tint = EtaPreferenceColors.Blue,
                                )
                            },
                            onClick = { onNavigate(AppRoute.DataBackup) },
                        )
                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.data_usage_title),
                            summary = stringResource(R.string.data_usage_summary),
                            startAction = {
                                EtaPreferenceIcon(icon = Icons.Rounded.Inventory2, tint = EtaPreferenceColors.Blue)
                            },
                            onClick = { onNavigate(AppRoute.DataUsage) },
                        )
                        EtaPreferenceDivider()
                        EtaSwitchPreference(
                            title = stringResource(R.string.settings_show_reasoning),
                            summary = stringResource(R.string.settings_show_reasoning_summary),
                            checked = settings?.showReasoning ?: true,
                            onCheckedChange = { enabled ->
                                coroutineScope.launch { SettingsDataStore.setShowReasoning(enabled) }
                            },
                        )
                    }
                }

                section(SettingsSection.MODELS_CONNECTIONS) {
                    EtaPreferenceGroupTitle(stringResource(R.string.settings_priority_models_connections))
                    EtaPreferenceGroup {
                        EtaArrowPreference(
                            title = stringResource(R.string.settings_priority_provider_title),
                            summary = providerSummary,
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.Cloud,
                                    tint = EtaPreferenceColors.Blue,
                                )
                            },
                            onClick = { onNavigate(AppRoute.ModelProviders) },
                        )

                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.settings_priority_current_model),
                            summary = currentModelSummary,
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.Hub,
                                    tint = EtaPreferenceColors.Green,
                                )
                            },
                            onClick = {
                                onNavigate(
                                    selectedProvider?.id?.let { AppRoute.ModelProviderDetail(it) }
                                        ?: AppRoute.ModelProviders,
                                )
                            },
                        )

                        EtaPreferenceDivider()
                        SettingsInlineTarget("models.thinking", browser.focusedSettingId) {
                            SwitchPref(
                                context = context,
                                prefs = agentPrefs,
                                title = stringResource(R.string.ui_deep_thinking_enabled_by_default_c032d6),
                                key = Prefs.Keys.AGENT_THINKING_ENABLED,
                                icon = Icons.Rounded.Psychology,
                                iconTint = EtaPreferenceColors.Blue,
                            )
                        }
                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.route_github_account),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.Code,
                                    tint = EtaPreferenceColors.Blue,
                                )
                            },
                            onClick = { onNavigate(AppRoute.GitHubAccount) },
                        )
                    }
                }

                section(SettingsSection.ASSISTANT_VOICE) {
                    EtaPreferenceGroupTitle(stringResource(R.string.settings_priority_assistant_voice))
                    EtaPreferenceGroup {
                        EtaArrowPreference(
                            title = stringResource(R.string.speech_settings_title),
                            summary = stringResource(R.string.settings_priority_voice_summary),
                            startAction = {
                                EtaPreferenceIcon(icon = Icons.Rounded.Mic, tint = EtaPreferenceColors.Blue)
                            },
                            onClick = { onNavigate(AppRoute.SpeechSettings) },
                        )
                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.lingscreen_entry_title),
                            startAction = {
                                EtaPreferenceIcon(icon = Icons.Rounded.Smartphone, tint = EtaPreferenceColors.Blue)
                            },
                            onClick = { onNavigate(AppRoute.VirtualScreen) },
                        )
                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.weather_settings_title),
                            summary = stringResource(R.string.weather_settings_entry_summary),
                            startAction = {
                                EtaPreferenceIcon(icon = Icons.Rounded.Cloud, tint = EtaPreferenceColors.Blue)
                            },
                            onClick = { onNavigate(AppRoute.WeatherSettings) },
                        )
                    }
                }

                section(SettingsSection.TOOLS_EXTENSIONS) {
                    EtaPreferenceGroupTitle(stringResource(R.string.settings_priority_tools_extensions))
                    EtaPreferenceGroup {
                        EtaArrowPreference(
                            title = stringResource(R.string.settings_tools_list),
                            startAction = { EtaPreferenceIcon(Icons.Rounded.Dashboard, tint = EtaPreferenceColors.Green) },
                            onClick = { onNavigate(AppRoute.Tools) },
                        )

                        EtaPreferenceDivider()
                        SettingsInlineTarget("tools.browser", browser.focusedSettingId) {
                            SwitchPref(
                                context = context,
                                prefs = agentPrefs,
                                title = stringResource(R.string.ui_enable_web_browsing_tools_8b6b03),
                                key = Prefs.Keys.AGENT_BROWSER_TOOLS,
                                icon = Icons.Rounded.Language,
                                iconTint = EtaPreferenceColors.Blue,
                            )
                        }

                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.web_tools_settings_title),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.TravelExplore,
                                    tint = EtaPreferenceColors.Blue,
                                )
                            },
                            onClick = { onNavigate(AppRoute.WebToolsSettings) },
                        )

                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.ui_linux_tool_environment_314d22),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.Inventory2,
                                    tint = EtaPreferenceColors.Orange,
                                )
                            },
                            onClick = { onNavigate(AppRoute.LinuxEnvironment) },
                        )
                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.automation_title),
                            startAction = { EtaPreferenceIcon(icon = Icons.Rounded.FilterAlt, tint = EtaPreferenceColors.Blue) },
                            onClick = { onNavigate(AppRoute.Tasks) },
                        )
                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.route_subagents),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.Hub,
                                    tint = EtaPreferenceColors.Blue,
                                )
                            },
                            onClick = { onNavigate(AppRoute.Subagents) },
                        )

                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.route_skills),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.ImportContacts,
                                    tint = EtaPreferenceColors.Green,
                                )
                            },
                            onClick = { onNavigate(AppRoute.Skills) },
                        )

                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.plugin_route_plugins),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.Extension,
                                    tint = EtaPreferenceColors.Orange,
                                )
                            },
                            onClick = { onNavigate(AppRoute.Plugins) },
                        )

                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.route_mcp_servers),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.AccountTree,
                                    tint = EtaPreferenceColors.Blue,
                                )
                            },
                            onClick = { onNavigate(AppRoute.McpServers) },
                        )

                    }
                }

                section(SettingsSection.PROMPTS_MEMORY) {
                    EtaPreferenceGroupTitle(stringResource(R.string.settings_priority_prompts_memory))
                    EtaPreferenceGroup {
                        EtaArrowPreference(
                            title = stringResource(R.string.ui_memory_b55ff5),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                                    tint = EtaPreferenceColors.Orange,
                                )
                            },
                            onClick = { onNavigate(AppRoute.Memory) },
                        )
                        EtaPreferenceDivider()
                        SettingsInlineTarget("prompts.compaction", browser.focusedSettingId) {
                            SwitchPref(
                                context = context,
                                prefs = agentPrefs,
                                title = stringResource(R.string.settings_auto_compaction),
                                key = Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED,
                                icon = Icons.Rounded.Layers,
                                iconTint = EtaPreferenceColors.Blue,
                            )
                        }
                        EtaPreferenceDivider()
                        SettingsInlineTarget("prompts.conversation_title", browser.focusedSettingId) {
                            SwitchPref(
                                context = context,
                                prefs = agentPrefs,
                                title = stringResource(R.string.settings_auto_conversation_title),
                                summary = stringResource(R.string.settings_auto_conversation_title_summary),
                                key = Prefs.Keys.AGENT_AUTO_CONVERSATION_TITLE,
                                icon = Icons.Rounded.EditNote,
                                iconTint = EtaPreferenceColors.Green,
                            )
                        }
                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.prompt_studio_title),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.Psychology,
                                    tint = EtaPreferenceColors.Blue,
                                )
                            },
                            onClick = { onNavigate(AppRoute.PromptStudio) },
                        )
                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.sidebar_characters),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.SportsBar,
                                    tint = EtaPreferenceColors.Orange,
                                )
                            },
                            onClick = { onNavigate(AppRoute.Characters) },
                        )
                    }
                }

                section(SettingsSection.PERMISSIONS_DEVICES) {
                    EtaPreferenceGroupTitle(stringResource(R.string.settings_priority_permissions_devices))
                    EtaPreferenceGroup {
                        SettingsInlineTarget("permissions.overlay", browser.focusedSettingId) {
                            EtaArrowPreference(
                                title = stringResource(R.string.ui_floating_window_permissions_076b77),
                                startAction = {
                                    EtaPreferenceIcon(
                                        icon = Icons.Rounded.Layers,
                                        tint = EtaPreferenceColors.Blue,
                                    )
                                },
                                endActions = {
                                    Text(
                                        text = stringResource(
                                            if (overlayGranted) R.string.status_authorized else R.string.status_unauthorized,
                                        ),
                                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                                        color = if (overlayGranted) {
                                            MiuixTheme.colorScheme.onSurfaceVariantActions
                                        } else {
                                            MiuixTheme.colorScheme.error
                                        },
                                    )
                                },
                                onClick = {
                                    if (!overlayGranted) {
                                        runCatching {
                                            context.startActivity(
                                                android.content.Intent(
                                                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    "package:${context.packageName}".toUri(),
                                                ),
                                            )
                                        }
                                    }
                                },
                            )
                        }

                        EtaPreferenceDivider()
                        SettingsInlineTarget("permissions.accessibility", browser.focusedSettingId) {
                            EtaArrowPreference(
                                title = stringResource(R.string.ui_accessibility_enhancement_tools_8fd257),
                                startAction = {
                                    EtaPreferenceIcon(
                                        icon = Icons.Rounded.AccessibilityNew,
                                        tint = EtaPreferenceColors.Blue,
                                    )
                                },
                                endActions = {
                                    val enabled = accessibilityGranted || AgentAccessibilityService.isAvailable()
                                    Text(
                                        text = stringResource(
                                            if (enabled) R.string.status_enabled else R.string.status_disabled,
                                        ),
                                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                                        color = if (enabled) {
                                            MiuixTheme.colorScheme.onSurfaceVariantActions
                                        } else {
                                            MiuixTheme.colorScheme.primary
                                        },
                                    )
                                },
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS),
                                        )
                                    }
                                },
                            )
                        }
                        if (AccessibilityProtectionClient.isSupported() && (prefs != null || hasConnectedFramework)) {
                            EtaPreferenceDivider()
                            SettingsInlineTarget("permissions.accessibility_protection", browser.focusedSettingId) {
                                EtaSwitchPreference(
                                    title = stringResource(R.string.ui_enforce_accessibility_55e838),
                                    checked = accessibilityProtectionEnabled,
                                    onCheckedChange = { enabled ->
                                        if (accessibilityProtectionPending) {
                                            return@EtaSwitchPreference
                                        }
                                        accessibilityProtectionPending = true
                                        AccessibilityProtectionClient.setEnabled(
                                            context = context,
                                            enabled = enabled,
                                        ) { result ->
                                            accessibilityProtectionPending = false
                                            accessibilityProtectionEnabled = result.enabled
                                            accessibilityGranted = isAgentAccessibilityEnabled(context)
                                            val failureMessage = when (result.status) {
                                                AccessibilityProtectionClient.ControlStatus.APPLIED -> null
                                                AccessibilityProtectionClient.ControlStatus.UNAVAILABLE ->
                                                    context.getString(R.string.accessibility_protection_unavailable)
                                                AccessibilityProtectionClient.ControlStatus.REJECTED ->
                                                    context.getString(R.string.accessibility_protection_rejected)
                                            }
                                            if (failureMessage != null) {
                                                Toast.makeText(
                                                    context.applicationContext,
                                                    failureMessage,
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        }
                                    },
                                    startAction = {
                                        EtaPreferenceIcon(
                                            icon = Icons.Rounded.VerifiedUser,
                                            tint = EtaPreferenceColors.Blue,
                                            enabled = prefs != null && !accessibilityProtectionPending,
                                        )
                                    },
                                    enabled = prefs != null && !accessibilityProtectionPending,
                                )
                            }
                        }

                        // 流体云属于「通知可见性」范畴，跟权限放一起：常驻与降级是同一类开关。
                        EtaPreferenceDivider()
                        SettingsInlineTarget("permissions.fluid_pinned", browser.focusedSettingId) {
                            FluidPinnedPref()
                        }

                        EtaPreferenceDivider()
                        SettingsInlineTarget("permissions.fluid_downgrade", browser.focusedSettingId) {
                            FluidDowngradePref()
                        }
                        EtaPreferenceDivider()
                        SettingsInlineTarget("permissions.device_tools", browser.focusedSettingId) {
                            SwitchPref(
                                context = context,
                                prefs = agentPrefs,
                                title = stringResource(R.string.ui_enable_device_direct_tools_e2d595),
                                key = Prefs.Keys.AGENT_DEVICE_DIRECT_TOOLS,
                                icon = Icons.Rounded.Smartphone,
                                iconTint = EtaPreferenceColors.Green,
                            )
                        }

                        EtaPreferenceDivider()
                        SettingsInlineTarget("permissions.sensitive_read", browser.focusedSettingId) {
                            SwitchPref(
                                context = context,
                                prefs = agentPrefs,
                                title = stringResource(R.string.ui_allow_reading_of_sensitive_device_information_feaec0),
                                key = Prefs.Keys.AGENT_DEVICE_SENSITIVE_READ_TOOLS,
                                icon = Icons.Rounded.Visibility,
                                iconTint = EtaPreferenceColors.Blue,
                            )
                        }

                        EtaPreferenceDivider()
                        SettingsInlineTarget("permissions.sensitive_action", browser.focusedSettingId) {
                            SwitchPref(
                                context = context,
                                prefs = agentPrefs,
                                title = stringResource(R.string.ui_allow_sensitive_device_operation_3d42ea),
                                key = Prefs.Keys.AGENT_DEVICE_SENSITIVE_ACTION_TOOLS,
                                icon = Icons.Rounded.GppMaybe,
                                iconTint = EtaPreferenceColors.Orange,
                            )
                        }

                        // 运行时透视默认只读视图树；堆内省需要单独确认，这里再给用户一个总闸。
                        EtaPreferenceDivider()
                        SettingsInlineTarget("permissions.runtime_inspect_deep", browser.focusedSettingId) {
                            SwitchPref(
                                context = context,
                                prefs = agentPrefs,
                                title = stringResource(R.string.ui_enable_app_runtime_inspect_deep_tools),
                                key = Prefs.Keys.AGENT_APP_RUNTIME_INSPECT_DEEP_TOOLS,
                                icon = Icons.Rounded.DocumentScanner,
                                iconTint = EtaPreferenceColors.Yellow,
                            )
                        }

                        EtaPreferenceDivider()
                        SettingsInlineTarget("permissions.terminal", browser.focusedSettingId) {
                            SwitchPref(
                                context = context,
                                prefs = agentPrefs,
                                title = stringResource(R.string.ui_enable_terminal_file_tools_18bb43),
                                key = Prefs.Keys.AGENT_TERMINAL_TOOLS,
                                icon = Icons.Rounded.Terminal,
                                iconTint = EtaPreferenceColors.Green,
                            )
                        }

                    }
                }

                section(SettingsSection.SYSTEM_INTEGRATION) {
                    EtaPreferenceGroupTitle(stringResource(R.string.settings_priority_system_integration))
                    EtaPreferenceGroup {
                        EtaArrowPreference(
                            title = stringResource(R.string.capability_enhancements),
                            startAction = { EtaPreferenceIcon(Icons.Rounded.Security, tint = EtaPreferenceColors.Blue) },
                            onClick = { onNavigate(AppRoute.SystemEnhance) },
                        )
                        EtaPreferenceDivider()
                        SettingsInlineTarget("system.assistant", browser.focusedSettingId) {
                            EtaArrowPreference(
                                title = stringResource(R.string.ui_eta_system_assistant_003e9b),
                                startAction = {
                                    EtaPreferenceIcon(
                                        icon = Icons.Rounded.SupportAgent,
                                        tint = EtaPreferenceColors.Green,
                                    )
                                },
                                onClick = openAssistantSettings,
                            )
                        }
                        EtaPreferenceDivider()
                        if (prefs != null || hasConnectedFramework) {
                            EtaPreferenceDivider()
                            SettingsInlineTarget("system.power", browser.focusedSettingId) {
                                EtaDropdownPreference(
                                    title = stringResource(R.string.ui_long_press_the_power_button_1958d0),
                                    items = powerAssistantItems,
                                    selectedIndex = powerAssistantTargets.indexOf(powerAssistantTarget),
                                    onSelectedIndexChange = { index ->
                                        val target = powerAssistantTargets.getOrNull(index)
                                            ?: return@EtaDropdownPreference
                                        val targetPrefs = prefs ?: return@EtaDropdownPreference
                                        if (putStringSync(
                                                prefs = targetPrefs,
                                                key = Prefs.Keys.POWER_KEY_ASSISTANT_TARGET,
                                                value = target.persistedValue,
                                            )
                                        ) {
                                            powerAssistantTarget = target
                                            enhancementHistory.recordCommittedTarget(target)
                                        } else {
                                            Toast.makeText(
                                                context.applicationContext,
                                                context.getString(R.string.settings_write_failed),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    },
                                    startAction = {
                                        EtaPreferenceIcon(
                                            icon = Icons.Rounded.PowerSettingsNew,
                                            tint = EtaPreferenceColors.Yellow,
                                            enabled = prefs != null,
                                        )
                                    },
                                    enabled = prefs != null,
                                )
                            }

                            EtaPreferenceDivider()
                            SettingsInlineTarget("system.auto_assistant", browser.focusedSettingId) {
                                SwitchPref(
                                    context = context,
                                    prefs = prefs,
                                    title = stringResource(R.string.ui_automatically_set_default_assistant_f86963),
                                    key = Prefs.Keys.ASSISTANT_AUTO_CONFIG,
                                    icon = Icons.Rounded.Settings,
                                    iconTint = EtaPreferenceColors.Green,
                                )
                            }
                            EtaPreferenceDivider()
                            SettingsInlineTarget("system.vendor_models", browser.focusedSettingId) {
                                SwitchPref(
                                    context = context,
                                    prefs = prefs,
                                    title = stringResource(R.string.ui_enable_vendor_assistant_custom_models_c8e465),
                                    key = Prefs.Keys.AGENT_CUSTOM_MODEL,
                                    icon = Icons.Rounded.Cloud,
                                    iconTint = EtaPreferenceColors.Blue,
                                )
                            }
                            EtaPreferenceDivider()
                            SettingsInlineTarget("system.prefix", browser.focusedSettingId) {
                                SwitchPref(
                                    context = context,
                                    prefs = prefs,
                                    title = stringResource(R.string.ui_only_take_over_with_agent_prefix_d17556),
                                    summary = stringResource(R.string.ui_vendor_assistant_require_prefix_summary),
                                    key = Prefs.Keys.AGENT_REQUIRE_PREFIX,
                                    icon = Icons.Rounded.FilterAlt,
                                    iconTint = EtaPreferenceColors.Blue,
                                )
                            }
                        }
                    }
                }

                section(SettingsSection.DIAGNOSTICS) {
                    EtaPreferenceGroupTitle(stringResource(R.string.settings_priority_diagnostics))
                    EtaPreferenceGroup {
                        EtaArrowPreference(
                            title = stringResource(R.string.settings_self_check_title),
                            summary = "一键体检：授权、自动任务依赖、本机数据",
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.VerifiedUser,
                                    tint = EtaPreferenceColors.Green,
                                )
                            },
                            onClick = { onNavigate(AppRoute.SelfCheck) },
                        )

                        EtaPreferenceDivider()
                        if (io.github.mangi.eta.BuildConfig.BETA_BUILD) {
                        EtaPreferenceDivider()
                        SettingsInlineTarget("diagnostics.privacy", browser.focusedSettingId) {
                            EtaArrowPreference(
                                title = stringResource(R.string.settings_test_privacy_title),
                                startAction = {
                                    EtaPreferenceIcon(
                                        icon = Icons.Rounded.VerifiedUser,
                                        tint = EtaPreferenceColors.Blue,
                                    )
                                },
                                onClick = { showTestConsent = true },
                            )
                        }
                        }

                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.settings_diagnostics_title),
                            summary = if (crashCount <= 0) {
                                "诊断包 · 暂无崩溃记录"
                            } else {
                                "诊断包 · 崩溃记录 $crashCount 条"
                            },
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.BugReport,
                                    tint = EtaPreferenceColors.Orange,
                                )
                            },
                            onClick = { onNavigate(AppRoute.DiagnosticsCenter) },
                        )
                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.diag_patrol_title),
                            summary = stringResource(R.string.diag_patrol_entry_summary),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.BugReport,
                                    tint = EtaPreferenceColors.Blue,
                                )
                            },
                            onClick = { onNavigate(AppRoute.DiagnosticsPatrol) },
                        )
                        EtaPreferenceDivider()
                        EtaArrowPreference(
                            title = stringResource(R.string.self_help_doctor_title),
                            summary = stringResource(R.string.self_help_doctor_summary),
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.SupportAgent,
                                    tint = EtaPreferenceColors.Green,
                                )
                            },
                            onClick = { onNavigate(AppRoute.SelfHelpDoctor) },
                        )
                    }
                }

                section(SettingsSection.ABOUT_DOWNLOADS) {
                    EtaPreferenceGroupTitle(stringResource(R.string.settings_priority_about_downloads))
                    EtaPreferenceGroup {
                        SettingsInlineTarget("about.identity", browser.focusedSettingId) {
                            AboutIdentityPreference(onNavigate = onNavigate)
                        }

                        EtaPreferenceDivider()
                        SettingsInlineTarget("about.latest", browser.focusedSettingId) {
                            EtaArrowPreference(
                                title = stringResource(R.string.ui_about_update_title),
                                summary = if (checkingUpdate) {
                                    stringResource(R.string.ui_about_update_checking)
                                } else {
                                    stringResource(R.string.ui_about_update_summary)
                                },
                                startAction = {
                                    EtaPreferenceIcon(
                                        icon = Icons.Rounded.SystemUpdate,
                                        tint = EtaPreferenceColors.Blue,
                                    )
                                },
                                onClick = checkForUpdate,
                            )
                        }

                        EtaPreferenceDivider()
                        SettingsInlineTarget("about.history", browser.focusedSettingId) {
                            EtaArrowPreference(
                                title = stringResource(R.string.about_email_title),
                                summary = stringResource(R.string.about_email_summary),
                                startAction = {
                                    EtaPreferenceIcon(
                                        icon = Icons.Rounded.Email,
                                        tint = EtaPreferenceColors.Green,
                                    )
                                },
                                onClick = { openUrl("$PROJECT_REPO_URL/releases") },
                            )
                        }

                        EtaPreferenceDivider()
                        SettingsInlineTarget("about.feedback", browser.focusedSettingId) {
                            EtaArrowPreference(
                                title = stringResource(R.string.ui_about_feedback_title),
                                startAction = {
                                    EtaPreferenceIcon(
                                        icon = Icons.Rounded.BugReport,
                                        tint = EtaPreferenceColors.Orange,
                                    )
                                },
                                onClick = { openUrl("$PROJECT_REPO_URL/issues") },
                            )
                        }

                        EtaPreferenceDivider()
                        SettingsInlineTarget("about.source", browser.focusedSettingId) {
                            EtaArrowPreference(
                                title = stringResource(R.string.ui_about_github_star_title),
                                summary = stringResource(R.string.ui_about_github_star_hint),
                                startAction = {
                                    EtaPreferenceIcon(
                                        icon = Icons.Rounded.Code,
                                        tint = EtaPreferenceColors.Blue,
                                    )
                                },
                                onClick = { openUrl(PROJECT_REPO_URL) },
                            )
                        }

                    }
                }
            }
            }
        }

        if (showTestConsent) {
            io.github.mangi.eta.ui.consent.TestConsentSettingsDialog(
                onDismiss = { showTestConsent = false },
            )
        }

        // 更新弹窗：版本对比 + changelog + 双网盘与 GitHub 回落，可暂不提醒此版本。
        val activeUpdate = availableUpdate ?: retainedUpdate
        EtaWindowDialog(
            show = availableUpdate != null,
            title = stringResource(R.string.ui_update_available_title),
            summary = activeUpdate?.let { update ->
                val baseMsg =
                    stringResource(R.string.ui_update_available_message, update.version, appVersionName)
                if (update.changelog.isNotBlank()) "$baseMsg\n\n${update.changelog}" else baseMsg
            },
            onDismissRequest = { availableUpdate = null },
            onDismissFinished = { if (availableUpdate == null) retainedUpdate = null },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (activeUpdate?.quarkUrl?.isNotBlank() == true) {
                    EtaTextButton(
                        text = stringResource(R.string.about_update_quark),
                        onClick = {
                            val target = activeUpdate
                            availableUpdate = null
                            if (target.quarkPasscode.isNotBlank()) {
                                copyUpdatePasscode(context, target.quarkPasscode)
                            }
                            openUrl(target.quarkUrl)
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val baiduCode = activeUpdate?.baiduPasscode?.takeIf { it.isNotBlank() }
                if (activeUpdate?.baiduUrl?.isNotBlank() == true) {
                    EtaTextButton(
                        text = if (baiduCode != null) {
                            stringResource(R.string.about_update_baidu_passcode, baiduCode)
                        } else {
                            stringResource(R.string.about_update_baidu)
                        },
                        onClick = {
                            val target = activeUpdate
                            availableUpdate = null
                            if (target.baiduPasscode.isNotBlank()) {
                                copyUpdatePasscode(context, target.baiduPasscode)
                            }
                            openUrl(target.baiduUrl)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EtaTextButton(
                        text = stringResource(R.string.about_update_github_fallback),
                        onClick = {
                            val target = activeUpdate ?: return@EtaTextButton
                            availableUpdate = null
                            openUrl(target.url)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    EtaTextButton(
                        text = stringResource(R.string.about_update_dismiss_version),
                        onClick = {
                            activeUpdate?.let(AppUpdateManager::dismissUpdate)
                            availableUpdate = null
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

// ── 带图标的布尔开关 ─────────────────────────────────────────────────────────

/** 复制网盘提取码并提示；失败静默（部分 ROM 剪贴板策略限制）。 */
private fun copyUpdatePasscode(context: android.content.Context, passcode: String) {
    runCatching {
        val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager ?: return
        manager.setPrimaryClip(
            android.content.ClipData.newPlainText(
                "Eta Update Passcode",
                passcode,
            ),
        )
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.about_update_passcode_copied, passcode),
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }
}

/**
 * 单个布尔开关：状态随 [prefs]/[key] 变化重读，切换时同步写入。
 *
 * 配置来源由调用方按能力边界传入。Hook 开关仍可能因 LSPosed 未连接而禁用；Agent
 * Runtime 开关始终使用 App 本地配置。
 */
/** 流体云常驻：与灵屏解耦，属于全局流体云行为。 */
@Composable
private fun FluidPinnedPref() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by SettingsDataStore.settingsFlow().collectAsStateWithLifecycle(initialValue = null)
    val current = settings ?: return
    EtaSwitchPreference(
        title = stringResource(R.string.lingscreen_fluid_pinned),
        summary = stringResource(R.string.lingscreen_fluid_pinned_summary),
        checked = current.overlayFluidPinned,
        onCheckedChange = { value ->
            scope.launch {
                SettingsDataStore.updateSettings { it.copy(overlayFluidPinned = value) }
                runCatching {
                    context.startService(
                        io.github.mangi.eta.agent.runtime.AgentRuntimeService.startIntent(
                            context,
                            io.github.mangi.eta.agent.runtime.AgentRuntimeService.ACTION_REFRESH_FLUID,
                        )
                    )
                }
            }
        },
        startAction = { EtaPreferenceIcon(Icons.Rounded.Cloud, tint = EtaPreferenceColors.Green) },
    )
}

/**
 * 流体云通知降级：把进度卡、锁屏胶囊这类通知退化成普通通知。
 *
 * 原理是这些通知不再申请 promoted ongoing（[android.app.Notification.Builder.setRequestPromotedOngoing]），
 * 系统不给提升，ColorOS 就不会把它放进流体云，只在通知栏按常驻通知显示；
 * 标题、正文、暂停／停止／插入这些按钮都保留。
 */
@Composable
private fun FluidDowngradePref() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by SettingsDataStore.settingsFlow().collectAsStateWithLifecycle(initialValue = null)
    val current = settings ?: return
    EtaSwitchPreference(
        title = stringResource(R.string.lingscreen_fluid_downgrade),
        summary = stringResource(R.string.lingscreen_fluid_downgrade_summary),
        checked = current.overlayFluidDowngrade,
        onCheckedChange = { value ->
            // 先同步进程内策略，避免刷新时通知仍按旧值构建。
            io.github.mangi.eta.agent.runtime.FluidNotificationPolicy.set(value)
            scope.launch {
                SettingsDataStore.updateSettings { it.copy(overlayFluidDowngrade = value) }
                runCatching {
                    context.startService(
                        io.github.mangi.eta.agent.runtime.AgentRuntimeService.startIntent(
                            context,
                            io.github.mangi.eta.agent.runtime.AgentRuntimeService.ACTION_REFRESH_FLUID,
                        )
                    )
                }
            }
        },
        startAction = { EtaPreferenceIcon(Icons.Rounded.Notifications, tint = EtaPreferenceColors.Orange) },
    )
}

@Composable
private fun SwitchPref(
    context: Context,
    prefs: SharedPreferences?,
    title: String,
    summary: String? = null,
    key: String,
    icon: ImageVector,
    iconTint: Color,
    /** 与本项互斥的开关：对方开启时本项置灰；本项开启时先把对方关掉。 */
    exclusiveKey: String? = null,
) {
    val writable = prefs != null
    val history = remember(context.applicationContext) { EnhancementSettingsHistory(context) }
    val default = Prefs.Keys.BOOLEAN_DEFAULTS[key] ?: true
    val exclusiveDefault = exclusiveKey?.let { Prefs.Keys.BOOLEAN_DEFAULTS[it] ?: true } ?: false
    var checked by remember(prefs, key) {
        mutableStateOf(prefs?.getBoolean(key, default) ?: history.checked(key, default))
    }
    var exclusiveChecked by remember(prefs, exclusiveKey) {
        mutableStateOf(
            exclusiveKey != null && (prefs?.getBoolean(exclusiveKey, exclusiveDefault) ?: false),
        )
    }
    DisposableEffect(prefs, key, exclusiveKey) {
        val targetPrefs = prefs ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changedPrefs, changedKey ->
            if (changedKey == key) {
                checked = changedPrefs.getBoolean(key, default)
            }
            if (exclusiveKey != null && changedKey == exclusiveKey) {
                exclusiveChecked = changedPrefs.getBoolean(exclusiveKey, exclusiveDefault)
            }
        }
        targetPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { targetPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val enabled = writable && !exclusiveChecked
    EtaSwitchPreference(
        title = title,
        summary = if (exclusiveChecked) {
            context.getString(R.string.ui_vendor_assistant_exclusive_summary)
        } else {
            summary
        },
        checked = checked,
        onCheckedChange = { value ->
            // 同步提交；RemotePreferences.commit() 失败（binder 提交失败）时回滚 UI 状态，
            // 避免 UI 显示已切换而 hook 进程实际未收到。
            val targetPrefs = prefs ?: return@EtaSwitchPreference
            // 互斥：开启本项前先关掉对方，避免两边同时接管同一条 query。
            if (value && exclusiveKey != null && !putBooleanSync(targetPrefs, exclusiveKey, false)) {
                Toast.makeText(
                    context.applicationContext,
                    context.getString(R.string.settings_write_failed),
                    Toast.LENGTH_SHORT,
                ).show()
                return@EtaSwitchPreference
            }
            if (putBooleanSync(targetPrefs, key, value)) {
                checked = value
                if (exclusiveKey != null && value) {
                    exclusiveChecked = false
                }
                history.recordCommittedBoolean(key, value)
                if (key in Prefs.Keys.LOCAL_AGENT_KEYS) {
                    Prefs.reconcileAgentPreferences(EtaApp.serviceInstance)
                }
            } else {
                Toast.makeText(
                    context.applicationContext,
                    context.getString(R.string.settings_write_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        },
        startAction = {
            EtaPreferenceIcon(icon = icon, enabled = enabled, tint = iconTint)
        },
        enabled = enabled,
    )
}

/**
 * 同步写入布尔值。RemotePreferences 的 [commit] 先更新本进程 map 再同步等待 binder 提交，
 * 失败（binder RemoteException）返回 false 但本进程 map 已被改写——此时 hook 进程收不到新值。
 * 返回是否提交成功，供调用方决定是否更新 UI。
 */
private fun putBooleanSync(
    prefs: SharedPreferences,
    key: String,
    value: Boolean
): Boolean =
    Prefs.putBooleanForUi(prefs, key, value)

private fun putStringSync(
    prefs: SharedPreferences,
    key: String,
    value: String
): Boolean =
    runCatching { prefs.edit().putString(key, value).commit() }.getOrDefault(false)

private fun PowerAssistantTarget.displayName(context: Context): String =
    when (this) {
        PowerAssistantTarget.OEM -> context.getString(R.string.power_assistant_system_default)
        PowerAssistantTarget.GEMINI -> "Gemini"
        PowerAssistantTarget.ETA -> "Eta"
    }

private fun isAgentAccessibilityEnabled(context: Context): Boolean {
    val expected = ComponentName(
        context,
        AgentAccessibilityService::class.java
    ).flattenToString()
    val enabledServices = android.provider.Settings.Secure.getString(
        context.contentResolver,
        android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ).orEmpty()
    return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
}


/** 玻璃搜索框：保留查询、清除与无结果反馈，焦点使用清晰的主题色轮廓。 */
@Composable
private fun SettingsSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    emptyResult: Boolean,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = MiuixTheme.colorScheme
    val searchShape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 2.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .etaSettingsGlass(shape = searchShape, emphasized = focused)
                .border(1.dp, colors.primary.copy(alpha = if (focused) 0.36f else 0f), searchShape)
                .heightIn(min = 52.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = if (focused) colors.primary else colors.onSurfaceVariantSummary,
                modifier = Modifier.size(EtaDesign.Size.IconSm),
            )
            Spacer(Modifier.width(EtaDesign.Space.SM))
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.settings_search_hint),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = MiuixTheme.colorScheme.onSurface, fontSize = 15.sp),
                    cursorBrush = SolidColor(colors.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused },
                )
            }
            if (query.isNotEmpty()) {
                Spacer(Modifier.width(EtaDesign.Space.SM))
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.12f))
                        .clickable { onQueryChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        if (emptyResult) {
            Text(
                text = stringResource(R.string.settings_search_empty),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 4.dp, top = 6.dp),
            )
        }
    }
}

// ── 设置分组导航 ────────────────────────────────────────────────────────────

/** 分组标题与 [SettingsSection] 一一对应，顺序沿用页面优先级。 */
@Composable
private fun settingsSectionLabel(section: SettingsSection): String = stringResource(
    when (section) {
        SettingsSection.MODELS_CONNECTIONS -> R.string.settings_priority_models_connections
        SettingsSection.ASSISTANT_VOICE -> R.string.settings_priority_assistant_voice
        SettingsSection.APPEARANCE_DATA -> R.string.settings_priority_appearance_data
        SettingsSection.TOOLS_EXTENSIONS -> R.string.settings_priority_tools_extensions
        SettingsSection.PROMPTS_MEMORY -> R.string.settings_priority_prompts_memory
        SettingsSection.PERMISSIONS_DEVICES -> R.string.settings_priority_permissions_devices
        SettingsSection.SYSTEM_INTEGRATION -> R.string.settings_priority_system_integration
        SettingsSection.DIAGNOSTICS -> R.string.settings_priority_diagnostics
        SettingsSection.ABOUT_DOWNLOADS -> R.string.settings_priority_about_downloads
    },
)

/**
 * 横向分组条：默认「全部」，点某组只看该组。
 *
 * 只过滤展示范围，不改路由、不隐藏功能；搜索时自动让位，避免和结果冲突。
 */
@Composable
private fun SettingsSectionChips(
    sections: List<SettingsSection>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SettingsSectionChip(
            text = stringResource(R.string.settings_refinement_group_all),
            active = selected == null,
            onClick = { onSelect(null) },
        )
        sections.forEach { section ->
            SettingsSectionChip(
                text = settingsSectionLabel(section),
                active = selected == section.name,
                onClick = { onSelect(if (selected == section.name) null else section.name) },
            )
        }
    }
}

@Composable
private fun SettingsSectionChip(text: String, active: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .etaSettingsGlass(shape = RoundedCornerShape(22.dp), emphasized = active)
            .background(if (active) colors.primary.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(role = Role.Tab, onClickLabel = text, onClick = onClick)
            .semantics { selected = active }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) colors.primary else colors.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}
