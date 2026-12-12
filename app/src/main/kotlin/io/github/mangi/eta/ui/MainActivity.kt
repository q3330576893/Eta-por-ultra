package io.github.mangi.eta.ui

import io.github.mangi.eta.ui.voice.ACTION_SPEECH_SETTINGS
import android.app.UiModeManager
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import io.github.mangi.eta.agent.voice.EtaAssistantOverlayService
import io.github.mangi.eta.agent.display.VirtualScreenSession
import io.github.mangi.eta.agent.runtime.AgentRuntimeService
import io.github.mangi.eta.agent.runtime.AgentRuntimeWire
import io.github.mangi.eta.agent.automation.AutoBackupAlarm
import io.github.mangi.eta.data.repository.AutoBackupRunner
import io.github.mangi.eta.hook.vivo.VivoHandoff
import io.github.mangi.eta.data.model.AppearanceThemeMode
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.app.AgentAppRoot
import io.github.mangi.eta.ui.components.ProvideEtaTextToolbar
import io.github.mangi.eta.ui.app.ArchivedConversationRequest
import io.github.mangi.eta.ui.app.AgentAppTheme
import io.github.mangi.eta.ui.app.PredictiveBackController
import io.github.mangi.eta.ui.app.installStartupSplash
import io.github.mangi.eta.ui.screens.mcp.McpHostTouchGuard
import io.github.mangi.eta.agent.mcp.server.EtaMcpServerHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var assistantConversationKey by mutableStateOf<String?>(null)
    private var assistantConversationSource by mutableStateOf(AgentRuntimeWire.ETA_VOICE_HANDOFF_SOURCE)
    private var requestedConversationId by mutableStateOf<String?>(null)
    private var requestedArchivedConversation by mutableStateOf<ArchivedConversationRequest?>(null)
    private var appliedPredictiveBackEnabled = true
    private var speechSettingsRequested by mutableStateOf(false)
    private var terminalRequested by mutableStateOf(false)
    private var linuxEnvironmentRequested by mutableStateOf(false)
    private var mcpServerHostRequested by mutableStateOf(false)
    /** 上次前台补查自动备份的时间，用来节流 onResume。 */
    private var lastAutoBackupCheckAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 进程被回收后回到前台：按已保存配置恢复 MCP 服务（开关关闭时不拉；前台启动失败不循环重试）。
        // 这里在主线程：恢复放到应用级后台协程里做，启动结果与失败原因进入服务状态，由设置页展示。
        EtaMcpServerHost.restore(applicationContext)
        var contentReady = false
        installStartupSplash { contentReady }
        enableEdgeToEdge()
        updateAssistantHandoff(intent)
        handleShareIntent(intent)
        lifecycleScope.launch {
            val initialAppearance = AppearanceSettingsRepository.settings()
            appliedPredictiveBackEnabled = initialAppearance.predictiveBackEnabled
            setContent {
                val appearance by AppearanceSettingsRepository.settingsFlow()
                    .collectAsState(initial = initialAppearance)
                // 只在冷启动播放一次；主题切换等重建不重复。
                var showBrandSplash by remember { mutableStateOf(savedInstanceState == null) }

                LaunchedEffect(appearance.themeMode) {
                    updateApplicationNightMode(appearance.themeMode)
                }

                LaunchedEffect(appearance.predictiveBackEnabled) {
                    val enabled = appearance.predictiveBackEnabled
                    if (enabled != appliedPredictiveBackEnabled &&
                        PredictiveBackController.apply(applicationInfo, enabled)
                    ) {
                        appliedPredictiveBackEnabled = enabled
                        recreateWithoutTransition()
                    }
                }

                AgentAppTheme(
                    appearance = appearance,
                    applyInterfaceScale = true,
                    onResolvedDarkModeChange = ::updateSystemBars,
                ) {
                  ProvideEtaTextToolbar {
                    io.github.mangi.eta.ui.consent.TestConsentGate {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                    ) {
                    AgentAppRoot(
                        assistantConversationKey = assistantConversationKey,
                        assistantConversationSource = assistantConversationSource,
                        requestedConversationId = requestedConversationId,
                        onRequestedConversationOpened = { requestedConversationId = null; intent?.action = null },
                        requestedArchivedConversation = requestedArchivedConversation,
                        onArchivedConversationOpened = { requestedArchivedConversation = null; intent?.action = null },
                        openSpeechSettings = speechSettingsRequested,
                        openTerminal = terminalRequested,
                        onTerminalOpened = { terminalRequested = false; intent?.action = null },
                        openLinuxEnvironment = linuxEnvironmentRequested,
                        onLinuxEnvironmentOpened = { linuxEnvironmentRequested = false; intent?.action = null },
                        openMcpServerHost = mcpServerHostRequested,
                        onMcpServerHostOpened = { mcpServerHostRequested = false; intent?.action = null },
                        onSpeechSettingsOpened = { speechSettingsRequested = false; intent?.action = null },
                        onAssistantConversationOpened = { opened ->
                            assistantConversationKey = null
                            if (opened && assistantConversationSource == AgentRuntimeWire.ETA_VOICE_HANDOFF_SOURCE) {
                                EtaAssistantOverlayService.notifyHandoffReady(this@MainActivity)
                            }
                        },
                    )
                    io.github.mangi.eta.agent.display.VirtualScreenAppConflictDialog()
                    if (showBrandSplash) {
                        io.github.mangi.eta.ui.app.StartupBrandOverlay {
                            showBrandSplash = false
                        }
                    }
                    }
                  }
                }
                }
            }
            contentReady = true
        }
    }

    /**
     * 每次回到前台顺带做一次「到期检查」。
     *
     * 自动备份的闹钟在国产 ROM 上可能被省电策略推迟甚至清掉；只靠 Application.onCreate 又只在
     * 进程第一次启动时跑一次，应用常驻后台后就再没有第二次机会。这里做带节流的前台补偿：
     * 到点没备份的，用户一打开 Eta 就补上，已经备份过的会被周期判断直接跳过。
     */
    override fun onResume() {
        super.onResume()
        // 冷启动之外的回前台路径也补一次恢复；restore 幂等，关闭态直接停止已运行的监听，同样不在主线程执行。
        EtaMcpServerHost.restore(applicationContext)
        val now = System.currentTimeMillis()
        if (now - lastAutoBackupCheckAt < AUTO_BACKUP_CHECK_INTERVAL_MS) return
        lastAutoBackupCheckAt = now
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { AutoBackupAlarm.refresh(applicationContext) }
            runCatching { AutoBackupRunner.maybeRun(applicationContext) }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean =
        McpHostTouchGuard.blocks(ev) || super.dispatchTouchEvent(ev)

    override fun onStop() {
        // 主界面不可见时清掉窗口常亮标志，避免 Compose 视图标志残留到下一次使用
        window.clearFlags(FLAG_KEEP_SCREEN_ON)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        updateAssistantHandoff(intent)
        handleShareIntent(intent)
    }

    /** 系统分享面板送进来的文字／图片，先暂存起来，界面就绪后由 AgentAppRoot 取走。 */
    private fun handleShareIntent(intent: Intent?) {
        val action = intent?.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return
        val text = intent.shareText()
        val uris = intent.shareUris().take(20)
        val (imageUris, fileUris) = uris.partition { uri ->
            val mime = runCatching { contentResolver.getType(uri) }.getOrNull()
            mime?.startsWith("image/") == true || mime == null && intent.type?.startsWith("image/") == true
        }
        uris.forEach { uri ->
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        io.github.mangi.eta.ui.app.ShareIntake.offer(text, imageUris.map { it.toString() }, fileUris.map { it.toString() })
        intent.action = null
    }

    /**
     * 分享进来的文字：有的应用塞 CharSequence，有的塞 String，还有的只挂在 ClipData 上；
     * 只读一次 EXTRA_TEXT 会漏，表现就是「提示分享成功、输入框却是空的」。
     */
    private fun Intent.shareText(): String? {
        getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
        @Suppress("DEPRECATION")
        getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { return it }
        val clip = clipData ?: return null
        for (index in 0 until clip.itemCount) {
            val item = clip.getItemAt(index)
            item.text?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
            item.htmlText?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    /**
     * 分享进来的图片／文件：EXTRA_STREAM 可能是单个 Uri，也可能是 ArrayList（多选分享），
     * 有的应用只放进 ClipData；三种来源都要收，否则就是「分享成功但没图」。
     */
    private fun Intent.shareUris(): List<android.net.Uri> {
        val uris = linkedSetOf<android.net.Uri>()
        runCatching {
            getParcelableArrayListExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
        }.getOrNull()?.forEach { uri -> uri?.let(uris::add) }
        runCatching {
            getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
        }.getOrNull()?.let(uris::add)
        clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                clip.getItemAt(index)?.uri?.let(uris::add)
            }
        }
        return uris.toList()
    }

    private fun updateAssistantHandoff(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_TERMINAL) {
            terminalRequested = true
            return
        }
        if (intent?.action == ACTION_OPEN_LINUX_ENVIRONMENT) {
            linuxEnvironmentRequested = true
            return
        }
        if (intent?.action == ACTION_OPEN_MCP_SERVER_HOST) {
            mcpServerHostRequested = true
            return
        }
        if (intent?.action == ACTION_VIEW_EXECUTION) {
            assistantConversationSource = intent.getStringExtra(EXTRA_EXECUTION_SOURCE)
                ?.takeIf { it in setOf(
                    VivoHandoff.SOURCE, AgentRuntimeWire.ETA_VOICE_HANDOFF_SOURCE,
                    AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE, "automation",
                ) } ?: AgentRuntimeWire.ETA_VOICE_HANDOFF_SOURCE
            assistantConversationKey = intent.getStringExtra(
                EtaAssistantOverlayService.EXTRA_CONVERSATION_KEY,
            )?.takeIf(String::isNotBlank)
            intent.action = null
            return
        }
        if (intent?.action == ACTION_SPEECH_SETTINGS) {
            speechSettingsRequested = true
            return
        }
        if (intent?.action == ACTION_OPEN_CONVERSATION_ID) {
            val openedId = intent.getStringExtra(EXTRA_CONVERSATION_ID)?.takeIf(String::isNotBlank)
            requestedConversationId = openedId
            // CLEAR_TOP 复用本 Activity 时不重建组合，AgentAppRoot 那次清未读不会重跑；
            // 这里直接把「点开的这条会话」标成已读，胶囊角标与「最新回复」立刻同步。
            openedId?.let { conversationId ->
                runCatching {
                    startService(
                        AgentRuntimeService.startIntent(this, AgentRuntimeService.ACTION_MARK_READ)
                            .putExtra(
                                AgentRuntimeService.EXTRA_MARK_READ_CONVERSATION_ID,
                                conversationId,
                            ),
                    )
                }
            }
            return
        }
        if (intent?.action == ACTION_OPEN_ARCHIVED_CONVERSATION) {
            val source = intent.getStringExtra(EXTRA_HANDOFF_SOURCE)?.takeIf(String::isNotBlank)
            val key = intent.getStringExtra(EXTRA_CONVERSATION_KEY)?.takeIf(String::isNotBlank)
            requestedArchivedConversation = if (source != null && key != null) {
                ArchivedConversationRequest(source, key)
            } else {
                null
            }
            return
        }
        if (intent?.action != EtaAssistantOverlayService.ACTION_OPEN_CONVERSATION) return
        assistantConversationSource = AgentRuntimeWire.ETA_VOICE_HANDOFF_SOURCE
        assistantConversationKey = intent.getStringExtra(
            EtaAssistantOverlayService.EXTRA_CONVERSATION_KEY,
        )?.takeIf(String::isNotBlank)
    }

    private fun updateApplicationNightMode(themeMode: AppearanceThemeMode) {
        val mode = when (themeMode) {
            AppearanceThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
            AppearanceThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
            // 应用级 AUTO 清除夜间模式覆盖，恢复跟随系统。
            AppearanceThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
        }
        getSystemService(UiModeManager::class.java).setApplicationNightMode(mode)
    }

    private fun updateSystemBars(isDark: Boolean) {
        val style = if (isDark) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(
                scrim = android.graphics.Color.TRANSPARENT,
                darkScrim = android.graphics.Color.TRANSPARENT,
            )
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
        window.decorView.post {
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun recreateWithoutTransition() {
        overridePendingTransition(0, 0)
        recreate()
        overridePendingTransition(0, 0)
    }

    companion object {
        /** 前台补查自动备份的最小间隔。 */
        private const val AUTO_BACKUP_CHECK_INTERVAL_MS = 5 * 60 * 1000L
        const val ACTION_OPEN_TERMINAL = "io.github.mangi.eta.action.OPEN_TERMINAL"
        const val ACTION_OPEN_LINUX_ENVIRONMENT = "io.github.mangi.eta.action.OPEN_LINUX_ENVIRONMENT"
        /** 本地 MCP 服务通知点击：回到应用并落到本机 MCP 服务设置页。 */
        const val ACTION_OPEN_MCP_SERVER_HOST = "io.github.mangi.eta.action.OPEN_MCP_SERVER_HOST"
        const val ACTION_VIEW_EXECUTION = "io.github.mangi.eta.action.VIEW_EXECUTION"
        const val EXTRA_EXECUTION_SOURCE = "io.github.mangi.eta.extra.EXECUTION_SOURCE"
        /** 运行浮层的结果卡片回到本体：App 发起的 run 带会话 ID，直接打开该会话；缺省时只回到首页。 */
        const val ACTION_OPEN_CONVERSATION_ID = "io.github.mangi.eta.action.OPEN_CONVERSATION_ID"
        const val EXTRA_CONVERSATION_ID = "io.github.mangi.eta.extra.CONVERSATION_ID"
        /** 系统助手等外部入口发起的 run 按来源与会话键归档，回到本体时打开对应的归档会话。 */
        const val ACTION_OPEN_ARCHIVED_CONVERSATION = "io.github.mangi.eta.action.OPEN_ARCHIVED_CONVERSATION"
        const val EXTRA_HANDOFF_SOURCE = "io.github.mangi.eta.extra.HANDOFF_SOURCE"
        const val EXTRA_CONVERSATION_KEY = "io.github.mangi.eta.extra.CONVERSATION_KEY"
    }
}
