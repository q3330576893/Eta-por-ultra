package io.github.mangi.eta.ui.app

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.CompositionLocalProvider
import io.github.mangi.eta.ui.settings.ContextualChatModelRepair
import io.github.mangi.eta.ui.settings.contextualChatModelRepair
import io.github.mangi.eta.ui.settings.SettingsAnchor
import io.github.mangi.eta.ui.settings.SettingsDestination
import io.github.mangi.eta.ui.settings.SettingsDestinationRequest
import io.github.mangi.eta.ui.settings.SettingsModelDestinationScreen
import io.github.mangi.eta.ui.settings.SettingsNavigationState
import io.github.mangi.eta.ui.settings.LocalSettingsDestinationRequest
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import io.github.mangi.eta.agent.browser.AgentBrowserSession
import io.github.mangi.eta.agent.runtime.AgentRuntimeWire
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.DeviceLocationProvider
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.AppearanceSettingsScreen
import io.github.mangi.eta.ui.SettingsScreen
import io.github.mangi.eta.ui.components.AgentInputDrafts
import io.github.mangi.eta.ui.components.ConversationNavigatorSheet
import io.github.mangi.eta.ui.components.EtaSettingsTheme
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.EtaWindowDialog
import io.github.mangi.eta.ui.screens.branches.ConversationBranchScreen
import io.github.mangi.eta.ui.components.MiuixDialogActions
import io.github.mangi.eta.ui.components.RegenerateWithModelSheet
import io.github.mangi.eta.ui.model.AgentHomeAction
import io.github.mangi.eta.ui.model.BranchNodeUi
import io.github.mangi.eta.ui.model.AgentMemoryAction
import io.github.mangi.eta.ui.model.AgentSkillsAction
import io.github.mangi.eta.ui.model.AgentSystemEnhanceAction
import io.github.mangi.eta.ui.model.AgentToolsAction
import io.github.mangi.eta.ui.model.ConversationSummaryUi
import io.github.mangi.eta.ui.model.LOCAL_NETWORK_PERMISSION_ITEM_ID
import io.github.mangi.eta.ui.model.PermissionHealthAction
import io.github.mangi.eta.ui.model.roleplayChatUi
import io.github.mangi.eta.ui.navigation.AgentNavigator
import io.github.mangi.eta.ui.navigation.AppRoute
import io.github.mangi.eta.ui.pages.providers.CommunityCatalogProviderScreen
import io.github.mangi.eta.ui.pages.providers.CommunityCatalogScreen
import io.github.mangi.eta.ui.pages.providers.ModelProviderDetailScreen
import io.github.mangi.eta.ui.pages.providers.ModelProviderListScreen
import io.github.mangi.eta.ui.screens.backup.DataBackupScreen
import io.github.mangi.eta.ui.screens.browser.AgentBrowserScreen
import io.github.mangi.eta.ui.screens.characters.CharacterDetailScreen
import io.github.mangi.eta.ui.screens.characters.CharacterEditorScreen
import io.github.mangi.eta.ui.screens.characters.CharacterLibraryScreen
import io.github.mangi.eta.ui.screens.characters.CharacterMemoryScreen
import io.github.mangi.eta.ui.screens.characters.CharacterPersonaScreen
import io.github.mangi.eta.ui.screens.enhance.SystemEnhanceScreen
import io.github.mangi.eta.ui.screens.home.AgentHomeScreen
import io.github.mangi.eta.ui.screens.mcp.McpServerDetailScreen
import io.github.mangi.eta.ui.screens.github.GitHubAccountScreen
import io.github.mangi.eta.ui.screens.mcp.McpServerCallsScreen
import io.github.mangi.eta.ui.screens.mcp.McpServerHostScreen
import io.github.mangi.eta.ui.screens.mcp.McpServersScreen
import io.github.mangi.eta.ui.screens.memory.AgentMemoryScreen
import io.github.mangi.eta.ui.screens.tasks.AgentTasksScreen
import io.github.mangi.eta.ui.screens.usage.DataUsageScreen
import io.github.mangi.eta.ui.screens.permissions.PermissionHealthScreen
import io.github.mangi.eta.ui.screens.skills.AgentSkillsScreen
import io.github.mangi.eta.ui.screens.plugins.AgentPluginsScreen
import io.github.mangi.eta.ui.screens.plugins.PluginDetailScreen
import io.github.mangi.eta.ui.screens.plugins.PluginPanelScreen
import io.github.mangi.eta.ui.screens.settings.AppIconSettingsScreen
import io.github.mangi.eta.ui.screens.settings.SelfHelpDoctorScreen
import io.github.mangi.eta.ui.screens.subagent.SubagentSettingsScreen
import io.github.mangi.eta.ui.screens.terminal.LinuxEnvironmentScreen
import io.github.mangi.eta.ui.screens.terminal.LinuxFilesScreen
import io.github.mangi.eta.ui.screens.terminal.SharedFoldersScreen
import io.github.mangi.eta.ui.screens.terminal.TerminalEntryScreen
import io.github.mangi.eta.ui.screens.terminal.WorkspaceBrowserSheet
import io.github.mangi.eta.ui.screens.terminal.WorkspaceScreen
import io.github.mangi.eta.ui.screens.tools.AgentToolsScreen
import io.github.mangi.eta.ui.screens.weather.WeatherSettingsScreen
import io.github.mangi.eta.ui.screens.tools.WebToolsSettingsScreen
import io.github.mangi.eta.ui.voice.SpeechOssScreen
import io.github.mangi.eta.ui.voice.SpeechRecognitionScreen
import io.github.mangi.eta.ui.voice.SpeechSettingsScreen
import io.github.mangi.eta.ui.voice.SpeechSynthesisScreen
import io.github.mangi.eta.data.update.AppUpdateManager
import io.github.mangi.eta.data.model.Project
import io.github.mangi.eta.ui.state.TerminalProjectTarget
import io.github.mangi.eta.ui.screens.projects.ProjectEditorSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.layout.DialogDefaults
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.window.WindowDialog

/**
 * Agent App 根组件：持有本地导航栈，并把 Screen actions 交给 [AgentAppState]。
 */
@Composable
fun AgentAppRoot(
    assistantConversationKey: String? = null,
    assistantConversationSource: String = AgentRuntimeWire.ETA_VOICE_HANDOFF_SOURCE,
    requestedConversationId: String? = null,
    onRequestedConversationOpened: () -> Unit = {},
    requestedArchivedConversation: ArchivedConversationRequest? = null,
    onArchivedConversationOpened: () -> Unit = {},
    openSpeechSettings: Boolean = false,
    openTerminal: Boolean = false,
    onTerminalOpened: () -> Unit = {},
    openLinuxEnvironment: Boolean = false,
    onLinuxEnvironmentOpened: () -> Unit = {},
    openMcpServerHost: Boolean = false,
    onMcpServerHostOpened: () -> Unit = {},
    onSpeechSettingsOpened: () -> Unit = {},
    onAssistantConversationOpened: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    // 用户回到 Eta：清掉悬浮胶囊上的「已完成」未读提示。
    LaunchedEffect(Unit) {
        runCatching {
            context.startService(
                io.github.mangi.eta.agent.runtime.AgentRuntimeService.startIntent(
                    context,
                    io.github.mangi.eta.agent.runtime.AgentRuntimeService.ACTION_CLEAR_READ,
                ),
            )
        }
    }
    val resources = LocalResources.current
    val uiScope = rememberCoroutineScope()
    // 灵屏接管：只有真有虚拟屏会话时，聊天输入区上方才出现接管面板。
    val virtualScreenViewer by
        io.github.mangi.eta.agent.display.VirtualScreenSession.state.collectAsStateWithLifecycle()
    val virtualScreenEntries =
        io.github.mangi.eta.ui.components.rememberVirtualScreenMenuEntries()
    val backStack = rememberNavBackStack<AppRoute>(AppRoute.Home)
    val navigator = remember(backStack) { AgentNavigator(backStack) }
    // 静默检更：启动延迟后按 12h 冷却检查一次，有新版本时点亮设置页红点。
    LaunchedEffect(context) {
        AppUpdateManager.init(context)
        delay(2_500L)
        AppUpdateManager.checkSilentlyIfDue(
            currentVersionName = io.github.mangi.eta.BuildConfig.VERSION_NAME,
            currentVersionCode = io.github.mangi.eta.BuildConfig.VERSION_CODE.toLong(),
        )
    }
    // 崩溃自救：回到前台时检查上次未读崩溃报告，弹恢复提示；并记录路由轨迹供诊断包使用。
    var unreadCrash by remember { mutableStateOf<io.github.mangi.eta.core.CrashReportSummary?>(null) }
    var retainedCrash by remember { mutableStateOf<io.github.mangi.eta.core.CrashReportSummary?>(null) }
    LaunchedEffect(context) {
        val summary = runCatching {
            io.github.mangi.eta.core.CrashReportStore.peekUnreadCrash(context)
        }.getOrNull()
        if (summary != null) {
            unreadCrash = summary
            retainedCrash = summary
        }
    }
    LaunchedEffect(backStack.lastOrNull()) {
        val route = backStack.lastOrNull() ?: return@LaunchedEffect
        runCatching {
            io.github.mangi.eta.core.CrashReportStore.recordRoute(route::class.simpleName ?: route.toString())
        }
    }
    val settingsNavigation = rememberSaveable(saver = SettingsNavigationState.Saver) {
        SettingsNavigationState()
    }
    LaunchedEffect(backStack.lastOrNull(), settingsNavigation.pending) {
        val destination = settingsNavigation.pending ?: return@LaunchedEffect
        if (backStack.lastOrNull() == destination.route && destination.anchor == null &&
            destination.modelId == null && destination.settingId == null) {
            settingsNavigation.consume(destination)
        }
    }
    // 返回栈里出现两个同 key 的条目会让 NavDisplay 直接抛 IllegalArgumentException
    // （Duplicate contentKey on the back stack）并崩在主线程；这里对所有来源兜底去重。
    LaunchedEffect(backStack.size) {
        val seen = mutableSetOf<Any>()
        var index = 0
        while (index < backStack.size) {
            if (!seen.add(backStack[index])) backStack.removeAt(index) else index++
        }
    }
    LaunchedEffect(openSpeechSettings) {
        if (openSpeechSettings) {
            navigator.push(AppRoute.SpeechSettings)
            onSpeechSettingsOpened()
        }
    }
    // 进入终端时要定位的项目目录；token 变化即应用一次，避免同一项目重复触发会话重建。
    var terminalProjectTarget by remember { mutableStateOf<TerminalProjectTarget?>(null) }
    var terminalProjectToken by remember { mutableIntStateOf(0) }
    // 项目编辑器：非 null 时弹出，null 表示关闭。
    var projectEditorRequest by remember { mutableStateOf<ProjectEditorRequest?>(null) }
    LaunchedEffect(openTerminal) {
        if (openTerminal) {
            // 通知/外部入口没有项目上下文；下一次进入终端时按默认工作区新建会话。
            terminalProjectTarget = null
            terminalProjectToken += 1
            if (backStack.lastOrNull() != AppRoute.Terminal) backStack.add(AppRoute.Terminal)
            onTerminalOpened()
        }
    }
    LaunchedEffect(openLinuxEnvironment) {
        if (openLinuxEnvironment) {
            // 从「安装进度」通知点进来时，直接落到 Linux 工具环境页，而不是停在首页。
            if (backStack.lastOrNull() != AppRoute.LinuxEnvironment) backStack.add(AppRoute.LinuxEnvironment)
            onLinuxEnvironmentOpened()
        }
    }
    LaunchedEffect(openMcpServerHost) {
        if (openMcpServerHost) {
            if (backStack.lastOrNull() != AppRoute.McpServerHost) backStack.add(AppRoute.McpServerHost)
            onMcpServerHostOpened()
        }
    }
    var navigationResetKey by rememberSaveable { mutableIntStateOf(0) }
    val appViewModel = viewModel<AgentAppViewModel>()
    val agentState = appViewModel.state

    LaunchedEffect(terminalProjectToken) {
        if (terminalProjectToken == 0) return@LaunchedEffect
        appViewModel.terminalStore.focusProject(terminalProjectTarget)
        appViewModel.consoleStore.focusProject(terminalProjectTarget)
    }
    // 会话快照还在后台读：先只画底色，等它落地再挂整棵界面树，
    // 否则「空列表 → 真实列表」会闪一帧，且各入口会在错误状态上抢跑。
    if (!agentState.conversationsReady) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.surface),
        )
        return
    }
    val skills = appViewModel.skills
    val plugins = appViewModel.plugins
    val memory = appViewModel.memory
    val permissionHealth = appViewModel.permissionHealth
    // 分享进来的内容：界面就绪后回到首页，填进当前会话输入框并附图。
    LaunchedEffect(ShareIntake.version) {
        val payload = ShareIntake.consume() ?: return@LaunchedEffect
        navigator.push(AppRoute.Home)
        payload.text?.let { text -> agentState.applySharedText(text) }
        payload.images.forEach { uri -> agentState.attachImage(uri) }
        if (payload.files.isNotEmpty()) agentState.attachFiles(payload.files)
    }
    val toolsState = remember { buildToolsState(context) }
    val characterStore = viewModel<CharacterLibraryViewModel>().store
    val communityCatalogStore = viewModel<CommunityCatalogViewModel>().store
    val requestExecutionNotifications = rememberExecutionNotificationRequest()
    val requestLocalNetworkPermission = rememberLocalNetworkPermissionRequest(permissionHealth::refreshPermissionHealth)
    val requestBluetoothPermission = rememberBluetoothPermissionRequest(permissionHealth::refreshPermissionHealth)
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionHealth.refreshPermissionHealth()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                RootAccess.refresh(context)
                permissionHealth.refreshPermissionHealth()
                agentState.refreshRuntimeResults()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var conversationModelsOpen by remember { mutableStateOf(false) }
    LaunchedEffect(agentState.homeConversationId) { agentState.reloadConversationOptions() }
    var conversationPaneOpen by remember { mutableStateOf(false) }
    // 工作区文件面板：顶栏以下的内容左移、面板从右滑入，顶栏那一行保持原样。
    var workspaceSheetOpen by remember { mutableStateOf(false) }
    var conversationNavigatorOpen by remember { mutableStateOf(false) }
    // 工具与技能面板的数据：改成「打开时主动读一次」，不依赖 Flow 的首次发射，
    // 也不怕读取失败时静默为空——面板每次打开都会重新拉。
    var mcpServers by remember { mutableStateOf<List<io.github.mangi.eta.data.model.McpServerSetting>>(emptyList()) }
    var toolAccessRefresh by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(toolAccessRefresh) {
        runCatching { io.github.mangi.eta.data.repository.McpServerRepository.servers() }
            .onSuccess { mcpServers = it }
        if (appViewModel.skills.skillsState.skills.isEmpty()) {
            appViewModel.skills.refreshSkills()
        }
    }
    val skillItems = appViewModel.skills.skillsState.skills
    // 斜杠命令要能直接调用技能：技能开关一变就把命令表同步给 AgentAppState。
    LaunchedEffect(skillItems) {
        agentState.updateSkillCatalog(skillItems)
    }
    val toolAccess = remember(mcpServers, skillItems) {
        io.github.mangi.eta.ui.model.ToolAccessUiState(
            items = mcpServers.map { server ->
                io.github.mangi.eta.ui.model.ToolToggleItem(
                    id = server.id,
                    title = server.name,
                    subtitle = context.getString(
                        R.string.tool_access_tool_count,
                        server.enabledToolNames.size,
                        server.tools.size,
                    ),
                    enabled = server.enabled,
                    kind = io.github.mangi.eta.ui.model.ToolToggleKind.Mcp,
                )
            } + skillItems.map { skill ->
                io.github.mangi.eta.ui.model.ToolToggleItem(
                    id = skill.id,
                    title = skill.name,
                    subtitle = skill.description.take(60),
                    enabled = skill.enabled,
                    kind = io.github.mangi.eta.ui.model.ToolToggleKind.Skill,
                )
            },
        )
    }
    var conversationRenameTarget by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    var categoryMoveTarget by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    var projectMoveTarget by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    // 工作区里点的 Markdown：路径 to 内容。宿主放在页面层，避免在工作区 sheet 里再套一层弹层。
    var workspaceMarkdown by remember { mutableStateOf<Pair<String, String>?>(null) }
    val workspaceStore = remember { io.github.mangi.eta.ui.app.WorkspaceFileStore(context) }
    var conversationDeleteTarget by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    var conversationBatchDeleteTarget by remember { mutableStateOf<List<ConversationSummaryUi>?>(null) }
    var conversationExportTarget by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    var messageDeleteTarget by remember { mutableStateOf<MessageMutationTarget?>(null) }
    var messageRegenerateTarget by remember { mutableStateOf<MessageMutationTarget?>(null) }
    /** 正在为哪条消息挑「换模型重答」用的模型；保留最后一次目标，让退场动画有内容可画。 */
    var regenerateModelMessageId by remember { mutableStateOf<String?>(null) }
    var regenerateModelShow by remember { mutableStateOf(false) }
    val conversationExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        val target = conversationExportTarget
        conversationExportTarget = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        uiScope.launch {
            try {
                val markdown = agentState.exportConversationMarkdown(target.id)
                    ?: error(resources.getString(R.string.conversation_export_failed))
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error(resources.getString(R.string.conversation_export_failed))
                withContext(Dispatchers.IO) {
                    output.use { it.write(markdown.toByteArray(Charsets.UTF_8)) }
                }
                Toast.makeText(
                    context,
                    resources.getString(R.string.conversation_exported),
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                Toast.makeText(
                    context,
                    resources.getString(R.string.conversation_export_failed),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(EtaApp.serviceInstance)
    }

    LaunchedEffect(requestedConversationId) {
        val conversationId = requestedConversationId ?: return@LaunchedEffect
        agentState.selectConversation(conversationId)
        conversationPaneOpen = false
        navigator.popToHome()
        onRequestedConversationOpened()
    }

    LaunchedEffect(requestedArchivedConversation) {
        val request = requestedArchivedConversation ?: return@LaunchedEffect
        // 外部入口的结果要先导入归档才有会话；找不到时停在当前界面，不切到无关的会话。
        if (agentState.openArchivedConversation(request.source, request.conversationKey)) {
            conversationPaneOpen = false
            navigator.popToHome()
        }
        onArchivedConversationOpened()
    }

    LaunchedEffect(assistantConversationKey, assistantConversationSource) {
        val conversationKey = assistantConversationKey ?: return@LaunchedEffect
        val opened = agentState.openAssistantConversation(conversationKey, assistantConversationSource)
        if (opened) {
            conversationPaneOpen = false
            // 接管落到主聊天舞台：与主界面同一页面、同一侧边对话列表，不再开独立对话页。
            navigator.popToHome()
        } else if (assistantConversationSource == "automation") {
            navigator.popToHome()
            navigator.push(AppRoute.Tasks)
        }
        onAssistantConversationOpened(opened)
    }

    fun pushRoute(
        route: AppRoute,
        restoreConversationPaneOnBack: Boolean = conversationPaneOpen,
    ) {
        conversationPaneOpen = restoreConversationPaneOnBack
        if (settingsNavigation.pending?.route != route) settingsNavigation.clear()
        navigator.push(route)
    }

    /**
     * 从项目或项目内会话进入终端：新会话在对应环境的项目目录启动，
     * 已有该项目的存活会话则直接切过去。project 为 null 时按默认工作区打开。
     */
    fun openTerminal(project: Project?) {
        terminalProjectTarget = project?.let { TerminalProjectTarget.of(context, it) }
        terminalProjectToken += 1
        pushRoute(AppRoute.Terminal)
    }

    fun openSettingsDestination(destination: SettingsDestination) {
        focusManager.clearFocus()
        settingsNavigation.request(destination)
        val existingIndex = backStack.indexOf(destination.route)
        if (existingIndex >= 0) {
            while (backStack.lastIndex > existingIndex) backStack.removeLastOrNull()
        } else {
            pushRoute(destination.route)
        }
    }

    fun popRoute() {
        settingsNavigation.clear()
        if (!navigator.pop()) {
            (context as? Activity)?.finish()
        }
    }

    fun selectConversation(conversationId: String) {
        focusManager.clearFocus()
        agentState.selectConversation(conversationId)
        conversationPaneOpen = false
        conversationNavigatorOpen = false
    }

    fun createConversation() {
        focusManager.clearFocus()
        agentState.createConversation()
        conversationPaneOpen = false
        conversationNavigatorOpen = false
    }

    fun createConversationInCategory(categoryId: String?) {
        focusManager.clearFocus()
        agentState.createConversationInCategory(categoryId)
        conversationPaneOpen = false
        conversationNavigatorOpen = false
    }

    /** 当前会话所属项目；没有归属或项目已删除时返回 null。 */
    fun selectedProject(): Project? =
        agentState.selectedConversationIdOrNull
            ?.let(agentState::projectOf)
            ?.let { projectId -> agentState.conversationProjects.firstOrNull { it.id == projectId } }

    fun openAccessibilitySettings() {
        focusManager.clearFocus()
        // Android's per-service settings action is not exposed in the public SDK.
        val details = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .putExtra("android.intent.extra.COMPONENT_NAME", ComponentName(context, AgentAccessibilityService::class.java))
        if (runCatching { context.startActivity(details) }.isFailure) {
            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
    }

    // 标 @Composable：函数体里要读 WindowInsets（只读源）并挂工作区面板，
    // 都不是普通函数能做的。调用点都在 NavDisplay 的 entry lambda 里，本来就是 Composable 上下文。
    @Composable
    fun RoutedShell(
        route: AppRoute,
        content: @Composable () -> Unit,
    ) {
        AgentAppShell(
            currentRoute = route,
            isCurrentRoute = backStack.lastOrNull() == route,
            conversationPaneState = agentState.conversationPaneState,
            isConversationPaneOpen = conversationPaneOpen,
            conversationStatus = {
                io.github.mangi.eta.ui.components.ConversationStatusCapsules(
                    model = agentState.modelPickerState.selectedModel,
                    onOpenWorkspace = {
                        // 会话列表和工作区都浮在对话页之上，同时开会重叠；
                        // 按「左列表 / 中对话 / 右工作区」的层次，开右边的先把左边的收起。
                        conversationPaneOpen = false
                        workspaceSheetOpen = true
                    },
                    workspaceActive = workspaceSheetOpen,
                    onCloseWorkspace = { workspaceSheetOpen = false },
                )
            },
            workspaceShifted = workspaceSheetOpen,
            workspaceVisible = workspaceSheetOpen,
            onWorkspaceOpen = {
                conversationPaneOpen = false
                workspaceSheetOpen = true
            },
            onWorkspaceDismiss = { workspaceSheetOpen = false },
            workspaceContent = {
                WorkspaceBrowserSheet(
                    visible = true,
                    topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp,
                    onDismiss = { workspaceSheetOpen = false },
                    onOpenMarkdown = { path, text -> workspaceMarkdown = path to text },
                )
            },
            conversationTrimmed = agentState.historyTrimNotice,
            onBack = { popRoute() },
            onOpenConversationPane = {
                // 反向同理：开左侧列表时把右侧工作区收起，避免两层叠在一起。
                workspaceSheetOpen = false
                conversationPaneOpen = true
            },
            onDismissConversationPane = { conversationPaneOpen = false },
            onSearchConversations = { query -> agentState.updateSearchQuery(query) },
            onNewConversation = { createConversation() },
            onNewConversationInCategory = { categoryId -> createConversationInCategory(categoryId) },
            onOpenTerminal = { openTerminal(selectedProject()) },
            onOpenBrowser = { pushRoute(AppRoute.Browser) },
            onOpenBranchGraph = { conversationModelsOpen = true },
            onSelectConversation = { conversationId -> selectConversation(conversationId) },
            onConversationRename = { conversation ->
                conversationRenameTarget = conversation
            },
            onConversationExport = { conversation ->
                conversationExportTarget = conversation
                conversationExportLauncher.launch(
                    ConversationMarkdownExporter.defaultFileName(
                        title = conversation.title.ifBlank { conversation.preview },
                        fallback = resources.getString(R.string.conversation_export_default_name),
                    ),
                )
            },
            onConversationDelete = { conversation ->
                conversationDeleteTarget = conversation
            },
            onConversationPin = { conversation ->
                if (!agentState.setConversationPinned(conversation.id, !conversation.isPinned)) {
                    Toast.makeText(
                        context,
                        resources.getString(R.string.conversation_pin_limit),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            onConversationArchive = { conversation ->
                agentState.setConversationArchived(conversation.id, !conversation.isArchived)
            },
            onBatchDelete = { conversations ->
                conversationBatchDeleteTarget = conversations
            },
            onOpenTools = { pushRoute(AppRoute.Tools) },
            onOpenSkills = { pushRoute(AppRoute.Skills) },
            onOpenCharacters = { pushRoute(AppRoute.Characters) },
            onOpenPermissions = { pushRoute(AppRoute.Permissions) },
            onOpenSettings = { pushRoute(AppRoute.Settings) },
            onOpenRootSettings = { focusManager.clearFocus(); pushRoute(AppRoute.SystemEnhance) },
            onOpenAccessibilitySettings = ::openAccessibilitySettings,
            onOpenModelProviders = { pushRoute(AppRoute.ModelProviders) },
            // 角色身份用 lambda 下发：根节点不读 homeState，流式输出期间整棵树不再跟着重组。
            homeCharacter = {
                if (route is AppRoute.Home) agentState.homeState.roleplayChatUi() else null
            },
            onOpenCharacter = {
                agentState.homeState.roleplay?.let { pushRoute(AppRoute.CharacterDetail(it.characterId)) }
            },
            onOpenTasks = { pushRoute(AppRoute.Tasks) },
            onCreateCategory = { name -> agentState.createConversationCategory(name) },
            onRenameCategory = { id, name -> agentState.renameConversationCategory(id, name) },
            onMoveCategory = { id, delta -> agentState.moveConversationCategory(id, delta) },
            onDeleteCategoryConfirmed = { id -> agentState.deleteConversationCategory(id) },
            onMoveToCategory = { conversation ->
                io.github.mangi.eta.core.AndroidAgentLogger.info("Sidebar: open move-to-category for ${conversation.id}")
                categoryMoveTarget = conversation
            },
            onDropConversationToCategory = { conversation, categoryId ->
                agentState.setConversationCategory(conversation.id, categoryId)
            },
            onSelectProjectFilter = { projectId -> agentState.selectProjectFilter(projectId) },
            onManageProjects = { projectId ->
                projectEditorRequest = ProjectEditorRequest(
                    editingProject = projectId?.let { id -> agentState.conversationProjects.firstOrNull { it.id == id } },
                )
            },
            onMoveToProject = { conversation -> projectMoveTarget = conversation },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                content()
            }
        }

    }

    val swipeBackDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
        NavSwipeDirection.RightToLeft
    } else {
        NavSwipeDirection.LeftToRight
    }
    val swipeDismiss = swipeBackDirection.takeIf {
        LocalAppearanceSettings.current.swipeDismissEnabled
    }
    key(navigationResetKey) {
        io.github.mangi.eta.ui.components.ChatImagePreviewHost(modifier = Modifier.fillMaxSize()) {
        NavDisplay(
            backStack = backStack,
            onBack = { popRoute() },
            effects = NavDisplayEffects(
                cornerClipRadius = rememberNavSystemCornerRadius(),
            ),
        ) {
            entry<AppRoute.Home>(swipeDismiss = swipeDismiss) {
                RoutedShell(route = AppRoute.Home) {
                    Column(Modifier.fillMaxSize()) {
                        ContextualChatModelRepair(
                            conversationId = agentState.homeConversationId,
                            request = contextualChatModelRepair(agentState.homeState, agentState.modelPickerState),
                            onNavigate = ::openSettingsDestination,
                        )
                        io.github.mangi.eta.ui.settings.ContextualTaskFailureRepair(
                            conversationId = agentState.homeConversationId,
                            repair = io.github.mangi.eta.ui.settings.contextualTaskRepair(agentState.homeState, mcpServers),
                            onNavigate = ::openSettingsDestination,
                        )
                        io.github.mangi.eta.ui.components.AgentSendDeliveryBar(
                            deliveries = agentState.homeState.sendDeliveries,
                            onQuery = agentState::querySupplementDelivery,
                            onWithdraw = agentState::withdrawSupplementDelivery,
                            onRestore = agentState::restoreFailedSupplementDraft,
                            onDismiss = agentState::dismissSendDelivery,
                        )
                        AgentHomeScreen(
                            modifier = Modifier.weight(1f),
                            taskPlanSnapshot = agentState.taskPlanSnapshot,
                            taskPlanRunId = agentState.taskPlanRunId,
                            canLoadEarlierMessages = agentState.canLoadEarlierMessages,
                            onLoadEarlierMessages = agentState::loadEarlierMessages,
                            liveTakeoverAvailable = virtualScreenViewer.display != null,
                            onRequestLiveTakeover = {
                                io.github.mangi.eta.ui.components.openVirtualScreen(
                                    context,
                                    uiScope,
                                    virtualScreenEntries.firstOrNull()?.component,
                                )
                            },
                            isPaused = agentState.runPaused,
                            state = agentState.homeState,
                            modelPickerState = agentState.modelPickerState,
                            onOpenModelProviders = { pushRoute(AppRoute.ModelProviders) },
                            conversationKey = agentState.conversationPaneState.selectedConversationId,
                            onTranslateMessage = { text, language ->
                                val result = agentState.translateMessage(
                                    text = text,
                                    modelId = agentState.modelPickerState.selectedModel?.modelId,
                                    targetLanguage = language,
                                )
                                if (result.isNotBlank()) {
                                    uiScope.launch {
                                        runCatching { SettingsDataStore.setLastTranslationLanguage(language) }
                                    }
                                }
                                result
                            },
                            messageRatings = agentState.messageRatings,
                            onRateMessage = { messageId, rating -> agentState.setMessageRating(messageId, rating) },
                            commands = agentState.agentCommands,
                            commandResult = agentState.homeState.commandResult,
                            commandPalette = agentState.commandPalette,
                            onAction = { action ->
                                when (action) {
                                    is AgentHomeAction.ReasoningEffortChanged ->
                                        agentState.updateReasoningEffort(action.effort)
                                    AgentHomeAction.CompactContext -> agentState.compactCurrentContext()
                                    is AgentHomeAction.ModelSelected -> agentState.selectModel(action.modelId)
                                    is AgentHomeAction.OpenConversation -> agentState.selectConversation(action.conversationKey)
                                    is AgentHomeAction.SubmitMessage -> { requestExecutionNotifications(); agentState.sendCurrentMessage(action.text) }
                                    is AgentHomeAction.InterruptAndSubmitMessage -> { requestExecutionNotifications(); agentState.interruptAndSendCurrentMessage(action.text) }
                                    is AgentHomeAction.QueueMessage -> { requestExecutionNotifications(); agentState.queueCurrentMessage(action.text) }
                                    is AgentHomeAction.SteerQueuedMessage -> { requestExecutionNotifications(); agentState.steerQueuedMessage(action.id) }
                                    is AgentHomeAction.RecallQueuedMessage -> agentState.recallQueuedMessage(action.id, action.currentDraftText)
                                    is AgentHomeAction.RemoveQueuedMessage -> agentState.removeQueuedMessage(action.id)
                                    AgentHomeAction.StopRun -> agentState.stopCurrentRun()
                                    AgentHomeAction.PauseRun -> agentState.pauseCurrentRun()
                                    AgentHomeAction.ResumeRun -> agentState.resumeCurrentRun()
                                    is AgentHomeAction.ImageAttached -> agentState.attachImage(action.uri)
                                    is AgentHomeAction.RemoveImage -> agentState.removePendingImage(action.id)
                                    is AgentHomeAction.FilesAttached -> agentState.attachFiles(action.uris)
                                    is AgentHomeAction.FolderAttached -> agentState.attachFolder(action.uri)
                                    is AgentHomeAction.FilePathAttached -> agentState.attachFilePath(action.path)
                                    is AgentHomeAction.RemoveFileReference ->
                                        agentState.removePendingFileReference(action.id)
                                    is AgentHomeAction.EditMessage -> agentState.beginMessageEdit(action.id)
                                    AgentHomeAction.CancelMessageEdit -> agentState.cancelMessageEdit()
                                    AgentHomeAction.SearchJumpConsumed -> agentState.consumeSearchJump()
                                    AgentHomeAction.OpenConversationNavigator -> conversationNavigatorOpen = true
                                    is AgentHomeAction.AttachMessageReference ->
                                        agentState.attachMessageReference(action.reference)
                                    is AgentHomeAction.RemoveMessageReference ->
                                        agentState.removeMessageReference(action.messageId)
                                    is AgentHomeAction.ToggleMcpServer -> uiScope.launch {
                                        runCatching {
                                            val server = io.github.mangi.eta.data.repository.McpServerRepository
                                                .serverById(action.serverId) ?: return@runCatching
                                            io.github.mangi.eta.data.repository.McpServerRepository.update(
                                                server.copy(enabled = action.enabled),
                                            )
                                            toolAccessRefresh += 1
                                        }
                                    }
                                    is AgentHomeAction.ToggleSkill ->
                                        appViewModel.skills.toggleSkill(action.skillId, action.enabled)
                                    AgentHomeAction.ConfirmAgentCommand -> agentState.resolveCommandConfirm(true)
                                    AgentHomeAction.DismissAgentCommandConfirm -> agentState.resolveCommandConfirm(false)
                                    is AgentHomeAction.PickPaletteEntry -> agentState.runPaletteEntry(action.entryKey)
                                    AgentHomeAction.CloseCommandPalette -> agentState.closeCommandPalette()
                                    is AgentHomeAction.ShowPaletteEntryDetail -> agentState.showPaletteEntryDetail(action.entryKey)
                                    AgentHomeAction.DismissCommandResult -> agentState.dismissCommandResult()
                                    is AgentHomeAction.DismissQuickAction -> agentState.dismissQuickAction(action.generation)
                                    is AgentHomeAction.QuickActionRetry -> agentState.retryQuickAction(action.generation)
                                    is AgentHomeAction.QuickActionRefresh -> agentState.refreshQuickAction(action.generation)
                                    is AgentHomeAction.ContinueAnsweredQuestions -> {
                                        requestExecutionNotifications()
                                        agentState.continueAnsweredQuestions(action.conversationKey)
                                    }
                                    is AgentHomeAction.QuickActionCityInput ->
                                        agentState.submitQuickActionCity(action.generation, action.query)
                                    is AgentHomeAction.QuickActionCitySelected ->
                                        agentState.selectQuickActionCity(action.generation, action.cityId)
                                    AgentHomeAction.ResumeInterruptedRun -> agentState.resumeInterruptedRun()
                                    AgentHomeAction.DismissInterruptedRun -> agentState.dismissInterruptedRun()
                                    is AgentHomeAction.DeleteMessage -> {
                                        agentState.messageRevisionImpact(action.id)?.let { impact ->
                                            messageDeleteTarget = MessageMutationTarget(action.id, impact.laterTurnCount)
                                        }
                                    }
                                    is AgentHomeAction.RegenerateMessage -> {
                                        val impact = agentState.messageRevisionImpact(action.id)
                                        if (agentState.homeState.roleplay != null || impact?.laterTurnCount == 0) {
                                            agentState.regenerateMessage(action.id)
                                        } else if (impact != null) {
                                            messageRegenerateTarget = MessageMutationTarget(action.id, impact.laterTurnCount)
                                        }
                                    }
                                    is AgentHomeAction.RegenerateMessageWithModel -> {
                                        regenerateModelMessageId = action.id
                                        regenerateModelShow = true
                                    }
                                    is AgentHomeAction.SelectReplyCandidate -> agentState.selectReplyCandidate(action.id, action.index)
                                    is AgentHomeAction.ForkMessage -> agentState.forkConversationFromMessage(action.id)
                                    AgentHomeAction.OpenTools -> pushRoute(AppRoute.Tools)
                                    AgentHomeAction.OpenSkills -> pushRoute(AppRoute.Skills)
                                    AgentHomeAction.OpenPermissions -> pushRoute(AppRoute.Permissions)
                                    AgentHomeAction.OpenSystemEnhance -> pushRoute(AppRoute.SystemEnhance)
                                    AgentHomeAction.OpenSettings -> pushRoute(AppRoute.Settings)
                                    AgentHomeAction.OpenBrowser -> pushRoute(AppRoute.Browser)
                                }
                            },
                            isDrawerOpen = conversationPaneOpen,
                            toolAccess = toolAccess,
                            onRefreshToolAccess = { toolAccessRefresh += 1 },
                        )
                        }
                    ConversationNavigatorSheet(
                        show = conversationNavigatorOpen,
                        messagesKey = agentState.homeState.messages,
                        latestMessageId = agentState.homeState.messages.lastOrNull()?.id,
                        onDismiss = { conversationNavigatorOpen = false },
                        onReference = { messageId ->
                            val messages = agentState.homeState.messages
                            val index = messages.indexOfFirst { it.id == messageId }
                            if (index >= 0) {
                                val content = when (val message = messages[index]) {
                                    is io.github.mangi.eta.ui.model.UserMessageUi -> message.content
                                    is io.github.mangi.eta.ui.model.AgentMessageUi -> message.content
                                    else -> ""
                                }.trim()
                                if (content.isNotEmpty()) {
                                    agentState.attachMessageReference(
                                        io.github.mangi.eta.ui.model.MessageReferenceUi(
                                            messageId = messageId,
                                            sequence = index + 1,
                                            fromUser = messages[index] is io.github.mangi.eta.ui.model.UserMessageUi,
                                            preview = content.replace(Regex("\\s+"), " ").take(60),
                                            searchText = content.take(4_000),
                                        ),
                                    )
                                }
                            }
                            conversationNavigatorOpen = false
                        },
                        onJump = { messageId ->
                            conversationNavigatorOpen = false
                            agentState.jumpToMessage(messageId)
                        },
                        entriesFor = { query -> agentState.conversationNavEntries(query) },
                    )
                }
            }
            entry<AppRoute.ConversationBranches>(swipeDismiss = swipeDismiss) {
                RoutedShell(route = AppRoute.ConversationBranches) {
                    var branchNodes by remember { mutableStateOf<List<BranchNodeUi>>(emptyList()) }
                    var branchLoading by remember { mutableStateOf(true) }
                    LaunchedEffect(Unit) {
                        branchNodes = agentState.loadBranchNodes()
                        branchLoading = false
                    }
                    ConversationBranchScreen(
                        nodes = branchNodes,
                        currentConversationId = agentState.homeConversationId,
                        loading = branchLoading,
                        onOpenConversation = { conversationId ->
                            agentState.selectConversation(conversationId)
                            navigator.popToHome()
                        },
                    )
                }
            }
            entry<AppRoute.Browser>(swipeDismiss = swipeDismiss) {
                RoutedShell(route = AppRoute.Browser) {
                    AgentBrowserScreen()
                }
            }
            entry<AppRoute.Terminal>(swipeDismiss = swipeDismiss) {
                LaunchedEffect(Unit) { requestExecutionNotifications() }
                RoutedShell(route = AppRoute.Terminal) {
                    TerminalEntryScreen(
                        terminalStore = appViewModel.terminalStore,
                        consoleStore = appViewModel.consoleStore,
                        onOpenEnvironment = { pushRoute(AppRoute.LinuxEnvironment) },
                    )
                }
            }
            entry<AppRoute.Tools>(swipeDismiss = swipeDismiss) {
                AgentToolsScreen(
                    state = toolsState,
                    onAction = { action ->
                        when (action) {
                            AgentToolsAction.NavigateBack -> popRoute()
                            AgentToolsAction.OpenBrowser -> pushRoute(AppRoute.Browser)
                            AgentToolsAction.OpenWebToolsSettings -> pushRoute(AppRoute.WebToolsSettings)
                            AgentToolsAction.OpenEnhancements -> pushRoute(AppRoute.SystemEnhance)
                            AgentToolsAction.OpenPermissions -> pushRoute(AppRoute.Permissions)
                        }
                    },
                )
            }
            entry<AppRoute.WebToolsSettings>(swipeDismiss = swipeDismiss) {
                WebToolsSettingsScreen(onBack = ::popRoute)
            }
            entry<AppRoute.Subagents>(swipeDismiss = swipeDismiss) {
                SubagentSettingsScreen(onBack = ::popRoute)
            }
            entry<AppRoute.Plugins>(swipeDismiss = swipeDismiss) {
                LaunchedEffect(Unit) {
                    plugins.refresh()
                }
                // 连接器登录在外部浏览器完成后回到本页：重新拉取授权态，避免开关停在旧值。
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) plugins.refreshAuthStates()
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }
                AgentPluginsScreen(
                    state = plugins.uiState,
                    onBack = ::popRoute,
                    onSearchQueryChange = plugins::updateSearchQuery,
                    onInstallBuiltinConnector = plugins::installBuiltinConnector,
                    onCreateCustomConnector = { name, loginUrl, description, desktopMode, onCreated ->
                        plugins.createCustomWebConnector(name, loginUrl, description, desktopMode, onCreated)
                    },
                    onImportArchive = plugins::importArchive,
                    onConfirmPending = plugins::confirmPendingInstall,
                    onDismissPending = plugins::dismissPendingInstall,
                    onTogglePlugin = plugins::togglePlugin,
                    onOpenDetail = { pluginId -> pushRoute(AppRoute.PluginDetail(pluginId)) },
                    onAskAiBuildPlugin = {
                        createConversation()
                        AgentInputDrafts.inject("请使用 plugin-builder 技能帮我制作一个 Eta 插件：")
                        navigator.popToHome()
                    },
                    onDismissNotice = plugins::dismissNotice,
                )
            }
            entry<AppRoute.PluginDetail>(swipeDismiss = swipeDismiss) { route ->
                DisposableEffect(lifecycleOwner, route.pluginId) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) plugins.refreshAuthStates()
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }
                val record = plugins.uiState.plugins.firstOrNull { it.manifest.id == route.pluginId }
                PluginDetailScreen(
                    record = record,
                    storageBytes = plugins.storageSizeBytes(route.pluginId),
                    authConnected = plugins.uiState.authConnectedMap[route.pluginId] == true,
                    hasSavedTokenField = { key -> plugins.hasSavedTokenField(route.pluginId, key) },
                    notice = plugins.uiState.notice,
                    onDismissNotice = plugins::dismissNotice,
                    onBack = ::popRoute,
                    onToggleEnabled = { enabled -> plugins.togglePlugin(route.pluginId, enabled) },
                    onToggleSurface = { surface, enabled -> plugins.toggleSurface(route.pluginId, surface, enabled) },
                    onOpenPanel = { panelId -> pushRoute(AppRoute.PluginPanel(route.pluginId, panelId)) },
                    onOpenWebLogin = { loginUrl, desktopMode ->
                        if (loginUrl.isNotBlank()) {
                            // 复用内建浏览器会话：登录产生的 Cookie 直接落进连接器作用域，
                            // 不再另开一个与工具链脱节的 WebView。
                            AgentBrowserSession.navigateFromUser(
                                context = context,
                                url = loginUrl,
                                desktopMode = desktopMode,
                            )
                            pushRoute(AppRoute.Browser)
                        }
                    },
                    onSaveTokenFields = { values -> plugins.saveTokenAuth(route.pluginId, values) },
                    onDisconnectAuth = { plugins.disconnectAuth(route.pluginId) },
                    onAskAiFixPlugin = { broken ->
                        val dir = plugins.pluginDir(broken.manifest.id).absolutePath
                        createConversation()
                        AgentInputDrafts.inject(
                            "请使用 plugin-builder 技能帮我检查并修复插件「${broken.manifest.name}」" +
                                "（目录：$dir），最近报错：${broken.lastError.orEmpty()}",
                        )
                        navigator.popToHome()
                    },
                    onUninstall = {
                        plugins.uninstallPlugin(route.pluginId)
                        popRoute()
                    },
                )
            }
            entry<AppRoute.PluginPanel>(swipeDismiss = swipeDismiss) { route ->
                LaunchedEffect(route.pluginId, route.panelId) {
                    plugins.openPanel(route.pluginId, route.panelId)
                }
                PluginPanelScreen(
                    state = plugins.panelState,
                    pluginDir = plugins.pluginDir(route.pluginId),
                    onBack = ::popRoute,
                    onRefresh = { plugins.openPanel(route.pluginId, route.panelId) },
                    onAction = plugins::dispatchPanelAction,
                )
            }
            entry<AppRoute.Skills>(swipeDismiss = swipeDismiss) {
                LaunchedEffect(Unit) {
                    skills.refreshSkills()
                }
                AgentSkillsScreen(
                    state = skills.skillsState,
                    onAction = { action ->
                        when (action) {
                            AgentSkillsAction.NavigateBack -> popRoute()
                            is AgentSkillsAction.ImportZip -> skills.importSkillZip(action.uri)
                            AgentSkillsAction.ConfirmZipReplacement -> skills.confirmSkillZipReplacement()
                            AgentSkillsAction.CancelZipReplacement -> skills.cancelSkillZipReplacement()
                            AgentSkillsAction.DismissNotice -> skills.dismissSkillNotice()
                            is AgentSkillsAction.ToggleSkill -> skills.toggleSkill(action.skillId, action.enabled)
                            is AgentSkillsAction.DeleteSkill -> skills.deleteSkill(action.skillId)
                            is AgentSkillsAction.ReinstallBuiltin -> skills.reinstallBuiltin(action.skillId)
                            else -> skills.handleGithubAction(action)
                        }
                    },
                )
            }
            entry<AppRoute.Characters>(swipeDismiss = swipeDismiss) {
                LaunchedEffect(backStack.lastOrNull() == AppRoute.Characters) {
                    if (backStack.lastOrNull() == AppRoute.Characters) characterStore.loadLibrary()
                }
                CharacterLibraryScreen(characterStore, { if (navigator.current() == AppRoute.Characters) pushRoute(it) }, ::popRoute)
            }
            entry<AppRoute.CharacterDetail>(swipeDismiss = swipeDismiss) { route ->
                LaunchedEffect(route.characterId, backStack.lastOrNull() == route) {
                    if (backStack.lastOrNull() == route) characterStore.loadDetail(route.characterId)
                }
                CharacterDetailScreen(route.characterId, characterStore, { if (navigator.current() == route) pushRoute(it) }, ::popRoute) { binding, greeting ->
                    if (navigator.current() == route) {
                        agentState.startCharacterConversation(binding, greeting)
                        conversationPaneOpen = false
                        navigator.popToHome()
                        // 开始新故事直接呈现首页；重置导航呈现态，避免多层退栈扫过角色列表。
                        navigationResetKey++
                    }
                }
            }
            entry<AppRoute.CharacterEditor>(swipeDismiss = swipeDismiss) { route ->
                LaunchedEffect(route.characterId, backStack.lastOrNull() == route) {
                    if (backStack.lastOrNull() == route) characterStore.loadEditor(route.characterId)
                }
                CharacterEditorScreen(route.characterId, characterStore, ::popRoute) { id ->
                    if (navigator.current() == route) navigator.replace(AppRoute.CharacterDetail(id))
                }
            }
            entry<AppRoute.CharacterPersona>(swipeDismiss = swipeDismiss) {
                LaunchedEffect(backStack.lastOrNull() == AppRoute.CharacterPersona) {
                    if (backStack.lastOrNull() == AppRoute.CharacterPersona) characterStore.loadPersona()
                }
                CharacterPersonaScreen(characterStore) {
                    if (navigator.current() == AppRoute.CharacterPersona) popRoute()
                }
            }
            entry<AppRoute.CharacterMemory>(swipeDismiss = swipeDismiss) { route ->
                LaunchedEffect(route.characterId, backStack.lastOrNull() == route) {
                    if (backStack.lastOrNull() == route) characterStore.loadMemory(route.characterId)
                }
                CharacterMemoryScreen(route.characterId, characterStore, ::popRoute)
            }
            entry<AppRoute.Permissions>(swipeDismiss = swipeDismiss) {
                LaunchedEffect(Unit) {
                    permissionHealth.refreshPermissionHealth()
                }
                PermissionHealthScreen(
                    state = permissionHealth.permissionHealthState,
                    onAction = { action ->
                        when (action) {
                            PermissionHealthAction.NavigateBack -> popRoute()
                            is PermissionHealthAction.OpenItemAction -> {
                                when (action.itemId) {
                                    LOCAL_NETWORK_PERMISSION_ITEM_ID -> requestLocalNetworkPermission()
                                    "bluetooth" -> requestBluetoothPermission()
                                    "calendar" -> locationPermissionLauncher.launch(io.github.mangi.eta.agent.device.CalendarPermissions.requested)
                                    "notification_policy" -> context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                                    "accessibility" -> {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                        }
                                    }
                                    "overlay" -> {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    "package:${context.packageName}".toUri()
                                                )
                                            )
                                        }
                                    }
                                    "background" -> {
                                        if (RootAccess.isGranted && Build.MANUFACTURER.lowercase() in setOf("oppo", "realme", "oneplus")) {
                                            uiScope.launch(Dispatchers.IO) {
                                                BoundedRootCommandExecutor(AndroidAgentLogger).use {
                                                    it.execute(
                                                        "am start --user current -n " +
                                                            "com.oplus.battery/com.oplus.powermanager.fuelgaue.PowerControlActivity " +
                                                            "--es title Eta --es pkgName io.github.mangi.eta --es drainType APP",
                                                    )
                                                }
                                            }
                                        } else {
                                            runCatching {
                                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                            }
                                        }
                                    }
                                    "app_list" -> {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    "package:${context.packageName}".toUri()
                                                )
                                            )
                                        }
                                    }
                                    "location" -> {
                                        when (DeviceLocationProvider.accessState(context)) {
                                            DeviceLocationProvider.AccessState.DENIED -> {
                                                locationPermissionLauncher.launch(
                                                    arrayOf(
                                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                                    )
                                                )
                                            }
                                            DeviceLocationProvider.AccessState.FOREGROUND_ONLY -> {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(
                                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                            "package:${context.packageName}".toUri()
                                                        )
                                                    )
                                                }
                                            }
                                            DeviceLocationProvider.AccessState.DISABLED -> {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                                    )
                                                }
                                            }
                                            DeviceLocationProvider.AccessState.AVAILABLE -> {
                                                permissionHealth.refreshPermissionHealth()
                                            }
                                        }
                                    }
                                    "notification_history" -> {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                        }
                                    }
                                    "usage_access" -> {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                                        }
                                    }
                                    "notifications" -> {
                                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                                    }
                                    "root" -> pushRoute(AppRoute.SystemEnhance)
                                }
                            }
                        }
                    },
                )
            }
            entry<AppRoute.SystemEnhance>(swipeDismiss = swipeDismiss) {
                SystemEnhanceScreen(
                    onAction = { action ->
                        when (action) {
                            AgentSystemEnhanceAction.NavigateBack -> popRoute()
                            AgentSystemEnhanceAction.RequestRoot -> { RootAccess.request(context) }
                            AgentSystemEnhanceAction.RefreshRoot -> { RootAccess.refresh(context) }
                        }
                    },
                )
            }
            entry<AppRoute.Workspace>(swipeDismiss = swipeDismiss) {
                WorkspaceScreen(onBack = ::popRoute)
            }
            entry<AppRoute.Settings>(swipeDismiss = swipeDismiss) {
                SettingsScreen(
                    context = context,
                    onNavigate = { route -> pushRoute(route) },
                    onNavigateDestination = ::openSettingsDestination,
                    destination = settingsNavigation.destinationFor(AppRoute.Settings),
                    onDestinationConsumed = settingsNavigation::consume,
                    onBack = ::popRoute
                )
            }
            entry<AppRoute.ConversationCategories>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.conversations.ConversationCategoriesScreen(
                    categories = agentState.conversationCategories,
                    conversationCategoryIds = agentState.conversationCategoryIds,
                    conversations = agentState.conversationPaneState.conversations,
                    onBack = ::popRoute,
                    onCreate = { name -> agentState.createConversationCategory(name) },
                    onRename = { id, name -> agentState.renameConversationCategory(id, name) },
                    onDelete = { id -> agentState.deleteConversationCategory(id) },
                    onMove = { id, delta -> agentState.moveConversationCategory(id, delta) },
                    onOpenConversation = { id ->
                        agentState.selectConversation(id)
                        popRoute()
                    },
                )
            }

            entry<AppRoute.Tasks>(swipeDismiss = swipeDismiss) {
                AgentTasksScreen(onBack = { popRoute() })
            }

            entry<AppRoute.DataUsage>(swipeDismiss = swipeDismiss) {
                EtaSettingsTheme { DataUsageScreen(onBack = { popRoute() }) }
            }
            entry<AppRoute.SelfCheck>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.selfcheck.FeatureSelfCheckScreen(onBack = { popRoute() })
            }
            entry<AppRoute.DiagnosticsPatrol>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.selfcheck.DiagnosticsPatrolScreen(onBack = { popRoute() })
            }
            entry<AppRoute.DiagnosticsCenter>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.diagnostics.DiagnosticsCenterScreen(onBack = { popRoute() })
            }

            entry<AppRoute.PromptStudio>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.prompts.PromptStudioScreen(
                    onBack = ::popRoute,
                    onNavigate = { route -> pushRoute(route) },
                )
            }

            entry<AppRoute.PromptEditor>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.prompts.PromptEditorScreen(
                    onBack = ::popRoute,
                    onOpenNewPreset = { pushRoute(AppRoute.PromptPresetEditor(null)) },
                    onManageGroups = { pushRoute(AppRoute.PromptToolGroups) },
                )
            }

            entry<AppRoute.PromptVersions>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.prompts.PromptVersionsScreen(onBack = ::popRoute)
            }

            entry<AppRoute.PromptTools>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.prompts.PromptToolsScreen(
                    onBack = ::popRoute,
                    onManageGroups = { pushRoute(AppRoute.PromptToolGroups) },
                )
            }

            entry<AppRoute.PromptPresets>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.prompts.PromptPresetsScreen(
                    onBack = ::popRoute,
                    onEditPreset = { name -> pushRoute(AppRoute.PromptPresetEditor(name)) },
                )
            }

            entry<AppRoute.PromptPresetEditor>(swipeDismiss = swipeDismiss) { route ->
                io.github.mangi.eta.ui.screens.prompts.PromptEditorScreen(
                    onBack = ::popRoute,
                    presetMode = true,
                    presetName = route.name,
                    onManageGroups = { pushRoute(AppRoute.PromptToolGroups) },
                )
            }

            entry<AppRoute.PromptSnapshots>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.prompts.PromptSnapshotsScreen(
                    onBack = ::popRoute,
                    onOpen = { fileName -> pushRoute(AppRoute.PromptSnapshotDetail(fileName)) },
                )
            }

            entry<AppRoute.PromptSnapshotDetail>(swipeDismiss = swipeDismiss) { route ->
                io.github.mangi.eta.ui.screens.prompts.PromptSnapshotDetailScreen(
                    fileName = route.fileName,
                    onBack = ::popRoute,
                )
            }

            entry<AppRoute.PromptEffective>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.prompts.PromptEffectiveScreen(
                    onBack = ::popRoute,
                    onOpenSegment = { index -> pushRoute(AppRoute.PromptEffectiveItem(index)) },
                )
            }
            entry<AppRoute.PromptEffectiveItem>(swipeDismiss = swipeDismiss) { route ->
                io.github.mangi.eta.ui.screens.prompts.PromptEffectiveItemScreen(
                    segment = route.segment,
                    onBack = ::popRoute,
                )
            }
            entry<AppRoute.PromptToolGroups>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.prompts.PromptToolGroupsScreen(onBack = ::popRoute)
            }
            entry<AppRoute.PromptIntegrity>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.prompts.PromptIntegrityScreen(onBack = ::popRoute)
            }
            entry<AppRoute.VirtualScreen>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.tasks.VirtualScreenSettingsScreen(
                    onBack = ::popRoute,
                    destination = settingsNavigation.destinationFor(AppRoute.VirtualScreen),
                    onDestinationConsumed = settingsNavigation::consume,
                )
            }
            entry<AppRoute.SpeechSettings>(swipeDismiss = swipeDismiss) {
                SpeechSettingsScreen(
                    onBack = ::popRoute,
                    onNavigate = { route -> pushRoute(route) },
                )
            }
            entry<AppRoute.SpeechRecognition>(swipeDismiss = swipeDismiss) {
                SpeechRecognitionScreen(
                    onBack = ::popRoute,
                    onOpenOss = { pushRoute(AppRoute.SpeechOss) },
                )
            }
            entry<AppRoute.SpeechSynthesis>(swipeDismiss = swipeDismiss) {
                SpeechSynthesisScreen(onBack = ::popRoute)
            }
            entry<AppRoute.SpeechOss>(swipeDismiss = swipeDismiss) {
                SpeechOssScreen(onBack = ::popRoute)
            }
            entry<AppRoute.AppearanceSettings>(swipeDismiss = swipeDismiss) {
                EtaSettingsTheme { AppearanceSettingsScreen(onBack = ::popRoute) }
            }
            entry<AppRoute.AppIconSettings>(swipeDismiss = swipeDismiss) {
                EtaSettingsTheme { AppIconSettingsScreen(onBack = ::popRoute) }
            }
            entry<AppRoute.SelfHelpDoctor>(swipeDismiss = swipeDismiss) {
                EtaSettingsTheme {
                    SelfHelpDoctorScreen(
                        onStartDoctorDiagnosis = { prompt ->
                            // 已有当前会话就复用，避免每次点「一键诊断」都新开一条空会话。
                            if (agentState.homeConversationId == null) createConversation()
                            requestExecutionNotifications()
                            agentState.sendCurrentMessage(prompt)
                            navigator.popToHome()
                        },
                        onBack = ::popRoute,
                    )
                }
            }
            entry<AppRoute.WeatherSettings>(swipeDismiss = swipeDismiss) {
                WeatherSettingsScreen(onBack = ::popRoute)
            }
            entry<AppRoute.DataBackup>(swipeDismiss = swipeDismiss) {
                EtaSettingsTheme {
                    DataBackupScreen(
                        context = context,
                        onBack = ::popRoute,
                        onExport = agentState::exportBackup,
                        onImport = agentState::importBackup,
                    )
                }
            }
            entry<AppRoute.Memory>(swipeDismiss = swipeDismiss) {
                LaunchedEffect(Unit) {
                    memory.refreshMemory()
                }
                AgentMemoryScreen(
                    state = memory.memoryState,
                    onAction = { action ->
                        when (action) {
                            AgentMemoryAction.NavigateBack -> popRoute()
                            is AgentMemoryAction.ToggleEnabled -> memory.setMemoryEnabled(action.enabled)
                            is AgentMemoryAction.ToggleAutoMemory -> memory.setAutomaticReview(memory = action.enabled)
                            is AgentMemoryAction.ToggleAutoSkills -> memory.setAutomaticReview(skills = action.enabled)
                            is AgentMemoryAction.ToggleAutoCompact -> memory.setMemoryAutoCompact(action.enabled)
                            is AgentMemoryAction.DraftChanged -> memory.updateMemoryDraft(action.content)
                            AgentMemoryAction.Save -> memory.saveMemory()
                            AgentMemoryAction.Clear -> memory.clearMemory()
                            AgentMemoryAction.DismissNotice -> memory.dismissMemoryNotice()
                        }
                    },
                    onOpenDocument = { pushRoute(AppRoute.MemoryDocument) },
                )
            }
            entry<AppRoute.MemoryDocument>(swipeDismiss = swipeDismiss) {
                io.github.mangi.eta.ui.screens.memory.MemoryDocumentScreen(
                    state = memory.memoryState,
                    onAction = { action ->
                        when (action) {
                            is AgentMemoryAction.DraftChanged -> memory.updateMemoryDraft(action.content)
                            AgentMemoryAction.Save -> memory.saveMemory()
                            AgentMemoryAction.Clear -> memory.clearMemory()
                            AgentMemoryAction.NavigateBack -> popRoute()
                            else -> Unit
                        }
                    },
                    onBack = ::popRoute,
                )
            }
            entry<AppRoute.LinuxEnvironment>(swipeDismiss = swipeDismiss) {
                LinuxEnvironmentScreen(
                    context = context,
                    onNavigate = { route -> pushRoute(route) },
                    onBack = ::popRoute,
                )
            }
            entry<AppRoute.SharedFolders>(swipeDismiss = swipeDismiss) {
                SharedFoldersScreen(
                    context = context,
                    onBack = ::popRoute,
                )
            }
            entry<AppRoute.LinuxFiles>(swipeDismiss = swipeDismiss) { route ->
                LinuxFilesScreen(
                    context = context,
                    distribution = route.distribution,
                    onBack = ::popRoute,
                )
            }
            entry<AppRoute.ModelProviders>(swipeDismiss = swipeDismiss) {
                ModelProviderListScreen(
                    onNavigate = { route ->
                        val destination = settingsNavigation.destinationFor(AppRoute.ModelProviders)
                        if (route is AppRoute.ModelProviderDetail && destination != null) {
                            openSettingsDestination(destination.copy(route = route))
                        } else pushRoute(route)
                    },
                    onBack = ::popRoute
                )
            }
            entry<AppRoute.CommunityCatalog>(swipeDismiss = swipeDismiss) {
                CommunityCatalogScreen(
                    store = communityCatalogStore,
                    onNavigate = { route -> pushRoute(route) },
                    onBack = ::popRoute,
                )
            }
            entry<AppRoute.CommunityCatalogProvider>(swipeDismiss = swipeDismiss) { route ->
                CommunityCatalogProviderScreen(
                    catalogId = route.catalogId,
                    store = communityCatalogStore,
                    onImported = { providerId -> navigator.replace(AppRoute.ModelProviderDetail(providerId)) },
                    onBack = ::popRoute,
                )
            }
            entry<AppRoute.GitHubAccount>(swipeDismiss = swipeDismiss) {
                GitHubAccountScreen(onBack = ::popRoute)
            }
            entry<AppRoute.McpServers>(swipeDismiss = swipeDismiss) {
                val destination = settingsNavigation.destinationFor(AppRoute.McpServers)
                CompositionLocalProvider(LocalSettingsDestinationRequest provides destination?.let { request ->
                    SettingsDestinationRequest(request) { settingsNavigation.consume(request) }
                }) {
                    McpServersScreen(
                        onNavigate = { route ->
                            if (route is AppRoute.McpServerDetail && destination != null) {
                                openSettingsDestination(destination.copy(route = route))
                            } else pushRoute(route)
                        },
                        onBack = ::popRoute,
                    )
                }
            }
            entry<AppRoute.McpServerDetail>(swipeDismiss = swipeDismiss) { route ->
                val destination = settingsNavigation.destinationFor(route)
                CompositionLocalProvider(LocalSettingsDestinationRequest provides destination?.let { request ->
                    SettingsDestinationRequest(request) { settingsNavigation.consume(request) }
                }) {
                    McpServerDetailScreen(serverId = route.serverId, onBack = ::popRoute)
                }
            }
            entry<AppRoute.McpServerHost>(swipeDismiss = swipeDismiss) {
                McpServerHostScreen(
                    onNavigate = { route -> pushRoute(route) },
                    onBack = ::popRoute,
                )
            }
            entry<AppRoute.McpServerCalls>(swipeDismiss = swipeDismiss) {
                McpServerCallsScreen(onBack = ::popRoute)
            }
            entry<AppRoute.ModelProviderDetail>(swipeDismiss = swipeDismiss) { route ->
                val destination = settingsNavigation.destinationFor(route)
                // Keep the real model page after consumption and after Activity recreation.
                var directModels by rememberSaveable(route.providerId) {
                    mutableStateOf(destination?.let {
                        it.modelId != null || it.anchor == SettingsAnchor.MODEL_CONTEXT_BUDGET
                    } == true)
                }
                LaunchedEffect(destination) {
                    if (destination?.modelId != null || destination?.anchor == SettingsAnchor.MODEL_CONTEXT_BUDGET) {
                        directModels = true
                    } else if (destination != null) {
                        settingsNavigation.consume(destination)
                    }
                }
                if (directModels) {
                    SettingsModelDestinationScreen(
                        providerId = route.providerId,
                        destination = destination,
                        onDestinationConsumed = settingsNavigation::consume,
                        onBack = ::popRoute,
                    )
                } else {
                    ModelProviderDetailScreen(providerId = route.providerId, onBack = ::popRoute)
                }
            }
            entry<AppRoute.ModelProviderNew>(swipeDismiss = swipeDismiss) { route ->
                ModelProviderDetailScreen(
                    newType = route.providerType,
                    onBack = ::popRoute
                )
            }
        }
        }
    }


    characterStore.notice?.let { notice ->
        WindowDialog(
            show = true,
            title = "角色",
            summary = notice,
            cornerRadius = DialogDefaults.CornerRadius,
            onDismissRequest = characterStore::dismissNotice,
        ) {
            top.yukonga.miuix.kmp.basic.TextButton(
                text = "知道了", onClick = characterStore::dismissNotice, modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // 工作区 Markdown 预览：在页面层弹出，OverlayBottomSheet 才能自带跟手与返回同步退场。
    workspaceMarkdown?.let { (path, original) ->
        io.github.mangi.eta.ui.markdown.MarkdownFileDialog(
            path = path,
            original = original,
            onDismiss = { workspaceMarkdown = null },
            readDisk = { relative -> io.github.mangi.eta.ui.app.readWorkspaceText(workspaceStore, relative) },
            editRealPath = {
                java.io.File(io.github.mangi.eta.agent.terminal.TerminalRuntime.ROOT_WORKSPACE_PATH, path)
                    .absolutePath
            },
            // 工作区浏览器本身是 sheet，这里用 Dialog 卡片；会话里的卡片保持原来的底部弹层。
            useBottomSheet = false,
        )
    }

    // 底部弹层必须始终在 composition 里（由 show 控制显隐），条件式调用会挂不上窗口导致点了没反应。
    io.github.mangi.eta.ui.components.ConversationMoveCategorySheet(
        conversationTitle = categoryMoveTarget?.title,
        categories = agentState.conversationCategories,
        currentCategoryId = categoryMoveTarget?.let { agentState.conversationCategoryOf(it.id) },
        onPick = { categoryId ->
            categoryMoveTarget?.let { target -> agentState.setConversationCategory(target.id, categoryId) }
            categoryMoveTarget = null
        },
        onCreateAndPick = { name ->
            val target = categoryMoveTarget
            categoryMoveTarget = null
            target?.let { conversation ->
                agentState.createConversationCategory(name)?.let { newId ->
                    agentState.setConversationCategory(conversation.id, newId)
                }
            }
        },
        onDismiss = { categoryMoveTarget = null },
    )

    // 项目归属弹层：与分类弹层同一位置、同一显隐约定。
    io.github.mangi.eta.ui.components.ConversationMoveProjectSheet(
        conversationTitle = projectMoveTarget?.title,
        projects = agentState.conversationProjects,
        currentProjectId = projectMoveTarget?.let { agentState.projectOf(it.id) },
        onPick = { projectId ->
            projectMoveTarget?.let { target -> agentState.moveConversationToProject(target.id, projectId) }
            projectMoveTarget = null
        },
        onCreateAndPick = { name ->
            val target = projectMoveTarget
            projectMoveTarget = null
            target?.let { conversation -> agentState.createProjectForConversation(name, conversation.id) }
        },
        onDismiss = { projectMoveTarget = null },
    )

    if (conversationModelsOpen) {
        WindowDialog(
            show = true,
            title = stringResource(R.string.conversation_models_title),
            onDismissRequest = { conversationModelsOpen = false },
        ) {
            androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) {
                io.github.mangi.eta.ui.components.EtaTextButton(
                    text = stringResource(R.string.conversation_models_branches),
                    onClick = { conversationModelsOpen = false; pushRoute(AppRoute.ConversationBranches) },
                )
                io.github.mangi.eta.ui.settings.SessionSamplingPanel(
                    override = agentState.homeState.samplingOverride,
                    onChange = agentState::setSessionSampling,
                )
                ConversationModelComparisonPanel(agentState)
            }
        }
    }

    conversationRenameTarget?.let { conversation ->
        var renameInput by remember(conversation.id) { mutableStateOf(conversation.title) }
        WindowDialog(
            show = true,
            cornerRadius = DialogDefaults.CornerRadius,
            title = stringResource(R.string.conversation_rename_title),
            onDismissRequest = { conversationRenameTarget = null },
        ) {
            Column {
                TextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = stringResource(R.string.conversation_rename_hint),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                MiuixDialogActions(
                    confirmText = stringResource(R.string.action_save),
                    confirmEnabled = renameInput.isNotBlank(),
                    onCancel = { conversationRenameTarget = null },
                    onConfirm = {
                        agentState.renameConversation(conversation.id, renameInput)
                        conversationRenameTarget = null
                    },
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }

    conversationDeleteTarget?.let { conversation ->
        WindowDialog(
            show = true,
            cornerRadius = DialogDefaults.CornerRadius,
            title = stringResource(R.string.conversation_delete_title),
            summary = stringResource(R.string.conversation_delete_message),
            onDismissRequest = { conversationDeleteTarget = null },
        ) {
            MiuixDialogActions(
                confirmText = stringResource(R.string.action_delete),
                destructive = true,
                onCancel = { conversationDeleteTarget = null },
                onConfirm = {
                    agentState.deleteConversation(conversation.id)
                    conversationDeleteTarget = null
                },
            )
        }
    }

    conversationBatchDeleteTarget?.let { conversations ->
        WindowDialog(
            show = true,
            cornerRadius = DialogDefaults.CornerRadius,
            title = stringResource(R.string.conversation_delete_title),
            summary = pluralStringResource(
                R.plurals.conversation_batch_delete_message,
                conversations.size,
                conversations.size,
            ),
            onDismissRequest = { conversationBatchDeleteTarget = null },
        ) {
            MiuixDialogActions(
                confirmText = stringResource(R.string.action_delete),
                destructive = true,
                onCancel = { conversationBatchDeleteTarget = null },
                onConfirm = {
                    conversations.forEach { conversation ->
                        agentState.deleteConversation(conversation.id)
                    }
                    conversationBatchDeleteTarget = null
                },
            )
        }
    }

    messageDeleteTarget?.let { target ->
        WindowDialog(
            show = true,
            cornerRadius = DialogDefaults.CornerRadius,
            title = stringResource(R.string.conversation_delete_message_title),
            summary = if (target.laterTurnCount == 0) {
                stringResource(R.string.conversation_delete_message_body)
            } else {
                pluralStringResource(
                    R.plurals.conversation_delete_later_turns,
                    target.laterTurnCount,
                    target.laterTurnCount,
                )
            },
            onDismissRequest = { messageDeleteTarget = null },
        ) {
            MiuixDialogActions(
                confirmText = stringResource(R.string.action_delete),
                destructive = true,
                onCancel = { messageDeleteTarget = null },
                onConfirm = {
                    agentState.deleteMessageTurn(target.messageId)
                    messageDeleteTarget = null
                },
            )
        }
    }

    messageRegenerateTarget?.let { target ->
        WindowDialog(
            show = true,
            cornerRadius = DialogDefaults.CornerRadius,
            title = stringResource(R.string.conversation_regenerate_title),
            summary = if (target.laterTurnCount == 0) {
                stringResource(R.string.conversation_regenerate_current_turn)
            } else {
                pluralStringResource(
                    R.plurals.conversation_regenerate_later_turns,
                    target.laterTurnCount,
                    target.laterTurnCount,
                )
            },
            onDismissRequest = { messageRegenerateTarget = null },
        ) {
            MiuixDialogActions(
                confirmText = stringResource(R.string.action_regenerate),
                destructive = true,
                onCancel = { messageRegenerateTarget = null },
                onConfirm = {
                    agentState.regenerateMessage(target.messageId, target.modelId)
                    messageRegenerateTarget = null
                },
            )
        }
    }

    if (regenerateModelMessageId != null) {
        RegenerateWithModelSheet(
            show = regenerateModelShow,
            state = agentState.modelPickerState,
            title = stringResource(R.string.chat_regenerate_with_model_title),
            onDismissRequest = { regenerateModelShow = false },
            onModelSelected = { modelId ->
                regenerateModelShow = false
                val messageId = regenerateModelMessageId
                if (messageId != null) {
                    val impact = agentState.messageRevisionImpact(messageId)
                    if (agentState.homeState.roleplay != null || impact?.laterTurnCount == 0) {
                        agentState.regenerateMessage(messageId, modelId)
                    } else if (impact != null) {
                        messageRegenerateTarget = MessageMutationTarget(messageId, impact.laterTurnCount, modelId)
                    }
                }
            },
        )
    }

    // 项目编辑器：新建或改绑工作目录；保存后侧栏项目标签与终端 cwd 立即生效。
    val activeProjectEditor = projectEditorRequest
    ProjectEditorSheet(
        show = activeProjectEditor != null,
        editingProject = activeProjectEditor?.editingProject,
        onDismiss = { projectEditorRequest = null },
        onSave = { draft ->
            val editing = activeProjectEditor?.editingProject
            projectEditorRequest = null
            if (editing == null) {
                agentState.createProject(
                    name = draft.name,
                    workingDirKind = draft.workingDirKind,
                    workingDirPath = draft.workingDirPath,
                    createDirIfMissing = draft.createDirIfMissing,
                )
            } else {
                agentState.updateProject(
                    editing.copy(
                        name = draft.name,
                        workingDirKind = draft.workingDirKind,
                        workingDirPath = draft.workingDirPath,
                    ),
                    createDirIfMissing = draft.createDirIfMissing,
                )
            }
        },
    )

    // 崩溃自救恢复弹窗：上次崩溃未读时提示，可复制/分享诊断包，或忽略。
    val activeCrash = unreadCrash ?: retainedCrash
    val crashShareLabel = stringResource(R.string.crash_action_share)
    EtaWindowDialog(
        show = unreadCrash != null,
        title = stringResource(R.string.crash_resume_dialog_title),
        summary = activeCrash?.let { summary ->
            stringResource(R.string.crash_resume_dialog_summary, summary.headline)
        },
        onDismissRequest = {
            io.github.mangi.eta.core.CrashReportStore.markUnreadCrashHandled(context)
            unreadCrash = null
        },
        onDismissFinished = { if (unreadCrash == null) retainedCrash = null },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EtaTextButton(
                    text = stringResource(R.string.crash_action_copy),
                    onClick = {
                        val report = activeCrash ?: return@EtaTextButton
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                            ClipData.newPlainText("Eta Ultra Crash Report", report.reportText),
                        )
                        Toast.makeText(context, R.string.crash_copied_toast, Toast.LENGTH_SHORT).show()
                        io.github.mangi.eta.core.CrashReportStore.markUnreadCrashHandled(context)
                        unreadCrash = null
                    },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
                EtaTextButton(
                    text = stringResource(R.string.crash_action_share),
                    onClick = {
                        val report = activeCrash ?: return@EtaTextButton
                        val shareIntent = io.github.mangi.eta.core.CrashReportStore.createShareDiagnosticIntent(
                            context, report.reportText,
                        )
                        if (shareIntent != null) {
                            runCatching {
                                context.startActivity(
                                    Intent.createChooser(shareIntent, crashShareLabel),
                                )
                            }.onFailure {
                                Toast.makeText(context, R.string.crash_share_failed, Toast.LENGTH_SHORT).show()
                            }
                        }
                        io.github.mangi.eta.core.CrashReportStore.markUnreadCrashHandled(context)
                        unreadCrash = null
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            EtaTextButton(
                text = stringResource(R.string.crash_resume_dismiss),
                onClick = {
                    io.github.mangi.eta.core.CrashReportStore.markUnreadCrashHandled(context)
                    unreadCrash = null
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private data class ProjectEditorRequest(
    val editingProject: Project?,
)

private data class MessageMutationTarget(
    val messageId: String,
    val laterTurnCount: Int,
    /** 非空表示这一轮改用指定模型重答。 */
    val modelId: String? = null,
)
