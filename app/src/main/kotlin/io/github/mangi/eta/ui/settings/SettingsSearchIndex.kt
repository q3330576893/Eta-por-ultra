package io.github.mangi.eta.ui.settings

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.SettingsSection
import io.github.mangi.eta.ui.navigation.AppRoute
import java.text.Normalizer
import java.util.Locale

/** Stable identity and a real destination for each result, independent of translated labels. */
internal data class SettingsSearchEntry(
    val id: String,
    val section: SettingsSection,
    val title: Int,
    val aliases: String,
    val destination: SettingsDestination,
    val parents: List<Int> = emptyList(),
    val displayName: String? = null,
)

/** Presentation-only inputs: credentials, URLs and request bodies never enter the index. */
internal data class SettingsSearchModel(
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val displayName: String,
)

private fun page(
    id: String, section: SettingsSection, title: Int, aliases: String, route: AppRoute,
    anchor: SettingsAnchor? = null, parents: List<Int> = emptyList(),
) = SettingsSearchEntry(id, section, title, aliases, SettingsDestination(route, anchor), parents)

private fun inline(id: String, section: SettingsSection, title: Int, aliases: String) =
    SettingsSearchEntry(id, section, title, aliases, SettingsDestination(AppRoute.Settings, settingId = id))

internal val SETTINGS_SEARCH_INDEX: List<SettingsSearchEntry> = listOf(
    page("models.providers", SettingsSection.MODELS_CONNECTIONS, R.string.settings_priority_provider_title,
        "模型 提供商 供应商 連線 供應商 model provider connection api key 密钥 金鑰 接口 baseurl", AppRoute.ModelProviders),
    page("models.current", SettingsSection.MODELS_CONNECTIONS, R.string.settings_priority_current_model,
        "当前模型 當前模型 current selected model", AppRoute.ModelProviders),
    page("models.context_budget", SettingsSection.MODELS_CONNECTIONS, R.string.eta_settings_context_budget,
        "上下文 预算 預算 長度 长度 context window budget tokens token 模型 编辑 編輯", AppRoute.ModelProviders,
        SettingsAnchor.MODEL_CONTEXT_BUDGET, listOf(R.string.settings_priority_current_model)),
    inline("models.thinking", SettingsSection.MODELS_CONNECTIONS, R.string.ui_deep_thinking_enabled_by_default_c032d6,
        "深度思考 推理 預設思考 reasoning thinking default"),
    page("models.github", SettingsSection.MODELS_CONNECTIONS, R.string.route_github_account,
        "github 账号 帳號 登录 登入 令牌 token oauth 授权 授權", AppRoute.GitHubAccount),
    page("assistant.speech", SettingsSection.ASSISTANT_VOICE, R.string.speech_settings_title,
        "语音 語音 朗读 朗讀 播报 播報 tts asr speech voice vosk 麦克风 麥克風", AppRoute.SpeechSettings),
    page("assistant.virtual_screen", SettingsSection.ASSISTANT_VOICE, R.string.lingscreen_entry_title,
        "灵屏 靈屏 虚拟屏 虛擬螢幕 小窗 virtual screen display", AppRoute.VirtualScreen),
    page("assistant.virtual_screen.keyboard", SettingsSection.ASSISTANT_VOICE, R.string.eta_settings_virtual_keyboard,
        "灵屏 靈屏 虚拟屏 虛擬螢幕 键盘 鍵盤 输入 輸入 keyboard virtual screen usage ime", AppRoute.VirtualScreen,
        SettingsAnchor.VIRTUAL_SCREEN_USAGE, listOf(R.string.lingscreen_entry_title, R.string.lingscreen_usage_title)),
    page("assistant.weather", SettingsSection.ASSISTANT_VOICE, R.string.weather_settings_title,
        "天气 天氣 预报 預報 定位 城市 weather location forecast", AppRoute.WeatherSettings),
    page("appearance.theme", SettingsSection.APPEARANCE_DATA, R.string.appearance_title,
        "外观 外觀 主题 主題 深色 浅色 淺色 monet 字号 字型 缩放 縮放 appearance theme font scale", AppRoute.AppearanceSettings),
    inline("appearance.language", SettingsSection.APPEARANCE_DATA, R.string.settings_language,
        "语言 語言 简体 簡體 繁体 繁體 英文 中文 language english chinese"),
    page("data.backup", SettingsSection.APPEARANCE_DATA, R.string.data_backup_title,
        "备份 備份 自动备份 自動備份 导入 匯入 导出 匯出 恢复 還原 backup automatic backup autobackup restore import export", AppRoute.DataBackup),
    page("data.usage", SettingsSection.APPEARANCE_DATA, R.string.data_usage_title,
        "数据占用 資料用量 存储 儲存 清理 缓存 快取 database storage cache", AppRoute.DataUsage),
    page("tools.list", SettingsSection.TOOLS_EXTENSIONS, R.string.settings_tools_list,
        "工具 能力 列表 tool capability profile", AppRoute.Tools),
    inline("tools.browser", SettingsSection.TOOLS_EXTENSIONS, R.string.ui_enable_web_browsing_tools_8b6b03,
        "网页 網頁 浏览器 瀏覽器 browser web fetch"),
    page("tools.web", SettingsSection.TOOLS_EXTENSIONS, R.string.web_tools_settings_title,
        "网页 網頁 搜索 搜尋 读取 讀取 web search fetch", AppRoute.WebToolsSettings),
    page("tools.linux", SettingsSection.TOOLS_EXTENSIONS, R.string.ui_linux_tool_environment_314d22,
        "linux debian alpine 环境 環境 终端 終端 apk 分析", AppRoute.LinuxEnvironment),
    page("tools.tasks", SettingsSection.TOOLS_EXTENSIONS, R.string.automation_title,
        "自动任务 自動任務 定时 定時 计划 排程 automation scheduled task", AppRoute.Tasks),
    page("tools.subagents", SettingsSection.TOOLS_EXTENSIONS, R.string.route_subagents,
        "子智能体 子代理 子智慧體 subagent agent", AppRoute.Subagents),
    page("tools.skills", SettingsSection.TOOLS_EXTENSIONS, R.string.route_skills,
        "技能 扩展 擴充 skill extension", AppRoute.Skills),
    page("tools.plugins", SettingsSection.TOOLS_EXTENSIONS, R.string.plugin_route_plugins,
        "插件 外挂 外掛 连接器 連接器 网站连接 網站連接 小红书 小紅書 pixiv github bilibili 微博 登录 登入 " +
            "cookie 令牌 金鑰 账号 帳號 plugin connector extension etaplugin import 导入 匯入 自定义网站 自訂網站",
        AppRoute.Plugins),
    page("tools.mcp", SettingsSection.TOOLS_EXTENSIONS, R.string.route_mcp_servers,
        "mcp 服务器 伺服器 连接器 連接器 connector server", AppRoute.McpServers),
    page("tools.mcp.authentication", SettingsSection.TOOLS_EXTENSIONS, R.string.eta_settings_mcp_authentication,
        "mcp token 令牌 密钥 金鑰 认证 認證 授权 授權 凭据 憑證 bearer oauth connection test 连接测试 連線測試", AppRoute.McpServers,
        SettingsAnchor.MCP_AUTHENTICATION, listOf(R.string.route_mcp_servers)),
    page("prompts.memory", SettingsSection.PROMPTS_MEMORY, R.string.ui_memory_b55ff5,
        "记忆 記憶 长期 長期 memory", AppRoute.Memory),
    inline("prompts.compaction", SettingsSection.PROMPTS_MEMORY, R.string.settings_auto_compaction,
        "上下文 自动压缩 自動壓縮 context auto compaction compression"),
    inline("prompts.conversation_title", SettingsSection.PROMPTS_MEMORY, R.string.settings_auto_conversation_title,
        "标题 標題 对话 對話 自动生成 title conversation auto naming"),
    page("prompts.studio", SettingsSection.PROMPTS_MEMORY, R.string.prompt_studio_title,
        "提示词 提示詞 工坊 系统 系統 人格 prompt studio version snapshot", AppRoute.PromptStudio),
    page("prompts.characters", SettingsSection.PROMPTS_MEMORY, R.string.sidebar_characters,
        "角色 人设 人設 character persona", AppRoute.Characters),
    inline("permissions.overlay", SettingsSection.PERMISSIONS_DEVICES, R.string.ui_floating_window_permissions_076b77,
        "悬浮窗 懸浮視窗 浮窗 权限 權限 overlay permission"),
    inline("permissions.accessibility", SettingsSection.PERMISSIONS_DEVICES, R.string.ui_accessibility_enhancement_tools_8fd257,
        "无障碍 無障礙 增强 增強 accessibility permission"),
    inline("permissions.accessibility_protection", SettingsSection.PERMISSIONS_DEVICES, R.string.ui_enforce_accessibility_55e838,
        "强制 強制 保持 无障碍 無障礙 accessibility protection"),
    inline("permissions.fluid_pinned", SettingsSection.PERMISSIONS_DEVICES, R.string.lingscreen_fluid_pinned,
        "流体云 流體雲 常驻 常駐 胶囊 膠囊 live activity pinned"),
    inline("permissions.fluid_downgrade", SettingsSection.PERMISSIONS_DEVICES, R.string.lingscreen_fluid_downgrade,
        "流体云 流體雲 通知 降级 降級 notification downgrade"),
    inline("permissions.device_tools", SettingsSection.PERMISSIONS_DEVICES, R.string.ui_enable_device_direct_tools_e2d595,
        "设备 裝置 直达 直達 工具 device direct tools"),
    inline("permissions.sensitive_read", SettingsSection.PERMISSIONS_DEVICES, R.string.ui_allow_reading_of_sensitive_device_information_feaec0,
        "敏感 信息 資訊 读取 讀取 device sensitive read"),
    inline("permissions.sensitive_action", SettingsSection.PERMISSIONS_DEVICES, R.string.ui_allow_sensitive_device_operation_3d42ea,
        "敏感 操作 device sensitive action"),
    inline("permissions.runtime_inspect_deep", SettingsSection.PERMISSIONS_DEVICES, R.string.ui_enable_app_runtime_inspect_deep_tools,
        "运行时 執行時 透视 透視 视图树 視圖樹 界面结构 app runtime inspect view tree heap"),
    inline("permissions.terminal", SettingsSection.PERMISSIONS_DEVICES, R.string.ui_enable_terminal_file_tools_18bb43,
        "终端 終端 文件 檔案 terminal shell file"),
    page("system.enhance", SettingsSection.SYSTEM_INTEGRATION, R.string.capability_enhancements,
        "系统 系統 增强 增強 root magisk kernelsu lsposed xposed system enhancement", AppRoute.SystemEnhance),
    inline("system.assistant", SettingsSection.SYSTEM_INTEGRATION, R.string.ui_eta_system_assistant_003e9b,
        "系统助手 系統助理 默认 預設 assistant default"),
    inline("system.power", SettingsSection.SYSTEM_INTEGRATION, R.string.ui_long_press_the_power_button_1958d0,
        "长按 長按 电源 電源 power button"),
    inline("system.auto_assistant", SettingsSection.SYSTEM_INTEGRATION, R.string.ui_automatically_set_default_assistant_f86963,
        "自动 自動 默认 預設 助手 助理 assistant configure"),
    inline("system.vendor_models", SettingsSection.SYSTEM_INTEGRATION, R.string.ui_enable_vendor_assistant_custom_models_c8e465,
        "厂商 廠商 助手 助理 自定义 自訂 模型 vendor model"),
    inline("system.prefix", SettingsSection.SYSTEM_INTEGRATION, R.string.ui_only_take_over_with_agent_prefix_d17556,
        "agent 前缀 前綴 接管 prefix takeover"),
    page("diagnostics.self_check", SettingsSection.DIAGNOSTICS, R.string.settings_self_check_title,
        "自检 自檢 体检 體檢 未实测 未實測 权限 權限 self check readiness device", AppRoute.SelfCheck),
    page("diagnostics.logs", SettingsSection.DIAGNOSTICS, R.string.settings_diagnostics_title,
        "诊断 診斷 日志 日誌 崩溃 崩潰 diagnostics logs crash", AppRoute.DiagnosticsCenter),
    page("diagnostics.identity", SettingsSection.DIAGNOSTICS, R.string.eta_settings_identity,
        "身份 发布 發布 核验 核驗 签名 簽章 版本 安装包 安裝包 identity release verify signature apk", AppRoute.DiagnosticsCenter),
    page("diagnostics.patrol", SettingsSection.DIAGNOSTICS, R.string.diag_patrol_title,
        "巡检 巡檢 自动排查 自動排查 patrol", AppRoute.DiagnosticsPatrol),
    page("diagnostics.self_help_doctor", SettingsSection.DIAGNOSTICS, R.string.self_help_doctor_title,
        "自助 排障 急救 体检 體檢 脱敏 脫敏 一键诊断 一鍵診斷 崩溃 崩潰 无障碍 無障礙 悬浮窗 懸浮窗 电池 電池 doctor self help troubleshoot snapshot", AppRoute.SelfHelpDoctor),
    inline("diagnostics.privacy", SettingsSection.DIAGNOSTICS, R.string.settings_test_privacy_title,
        "测试 測試 隐私 隱私 同意 撤回 privacy consent"),
    inline("about.identity", SettingsSection.ABOUT_DOWNLOADS, R.string.eta_about_identity_title,
        "版本身份 身分 身分核對 签名 簽章 指纹 指紋 构建 建置 提交 commit package versionname versioncode 安装包 安裝包"),
    inline("about.latest", SettingsSection.ABOUT_DOWNLOADS, R.string.about_group_title,
        "正式 下载 下載 更新 release download apk latest"),
    inline("about.history", SettingsSection.ABOUT_DOWNLOADS, R.string.about_email_title,
        "历史 歷史 版本 version release history"),
    inline("about.feedback", SettingsSection.ABOUT_DOWNLOADS, R.string.ui_about_feedback_title,
        "反馈 回饋 问题 問題 报错 回報 issue feedback"),
    inline("about.source", SettingsSection.ABOUT_DOWNLOADS, R.string.ui_about_github_star_title,
        "github star 开源 開源 仓库 倉庫 源代码 原始碼 source repository"),
)

internal fun settingsSectionTitle(section: SettingsSection): Int = when (section) {
    SettingsSection.MODELS_CONNECTIONS -> R.string.settings_priority_models_connections
    SettingsSection.ASSISTANT_VOICE -> R.string.settings_priority_assistant_voice
    SettingsSection.APPEARANCE_DATA -> R.string.settings_priority_appearance_data
    SettingsSection.TOOLS_EXTENSIONS -> R.string.settings_priority_tools_extensions
    SettingsSection.PROMPTS_MEMORY -> R.string.settings_priority_prompts_memory
    SettingsSection.PERMISSIONS_DEVICES -> R.string.settings_priority_permissions_devices
    SettingsSection.SYSTEM_INTEGRATION -> R.string.settings_priority_system_integration
    SettingsSection.DIAGNOSTICS -> R.string.settings_priority_diagnostics
    SettingsSection.ABOUT_DOWNLOADS -> R.string.settings_priority_about_downloads
}

internal fun settingsSearchEntries(
    models: List<SettingsSearchModel> = emptyList(),
    selectedProviderId: String? = null,
    selectedModelId: String? = null,
    betaBuild: Boolean = false,
    frameworkConnected: Boolean = false,
    accessibilityProtectionSupported: Boolean = false,
): List<SettingsSearchEntry> {
    val selected = models.firstOrNull { it.providerId == selectedProviderId && it.modelId == selectedModelId }
    val providerRoute = selectedProviderId?.let { AppRoute.ModelProviderDetail(it) } ?: AppRoute.ModelProviders
    val fixed = SETTINGS_SEARCH_INDEX.filter { entry ->
        when (entry.id) {
            "diagnostics.privacy" -> betaBuild
            "permissions.accessibility_protection" -> frameworkConnected && accessibilityProtectionSupported
            "system.power", "system.auto_assistant", "system.vendor_models", "system.prefix" -> frameworkConnected
            else -> true
        }
    }.map { entry ->
        when (entry.id) {
            "models.current", "models.context_budget" -> entry.copy(
                destination = entry.destination.copy(route = providerRoute, modelId = selectedModelId),
                aliases = entry.aliases + " " + listOfNotNull(selected?.providerName, selected?.displayName).joinToString(" "),
            )
            else -> entry
        }
    }
    val dynamic = models.distinctBy { it.providerId to it.modelId }.map { model ->
        SettingsSearchEntry(
            id = "model:${model.providerId.length}:${model.providerId}:${model.modelId}",
            section = SettingsSection.MODELS_CONNECTIONS,
            title = R.string.settings_priority_current_model,
            aliases = "模型 model provider ${model.providerName} ${model.displayName}",
            destination = SettingsDestination(AppRoute.ModelProviderDetail(model.providerId), modelId = model.modelId),
            parents = listOf(R.string.settings_priority_provider_title),
            displayName = "${model.providerName} · ${model.displayName}",
        )
    }
    return (fixed + dynamic).sortedBy { it.section.ordinal }
}

/** NFKC handles full-width English; Locale.ROOT avoids device-locale-dependent IDs/matching. */
internal fun normalizedSettingsText(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

internal fun settingsSearchTerms(query: String): List<String> =
    normalizedSettingsText(query).split(Regex("[\\s\\p{Z}]+"))
        .filter(String::isNotEmpty).distinct()

internal fun settingsSearchPath(entry: SettingsSearchEntry, label: (Int) -> String): String =
    (listOf(settingsSectionTitle(entry.section)) + entry.parents).map(label)
        .plus(entry.displayName ?: label(entry.title)).joinToString(" › ")

/** AND applies inside one entry; words from unrelated settings never create a false hit. */
internal fun searchSettingsEntries(
    query: String,
    entries: List<SettingsSearchEntry>,
    label: (Int) -> String,
): List<SettingsSearchEntry> {
    val terms = settingsSearchTerms(query)
    if (terms.isEmpty()) return emptyList()
    return entries.filter { entry ->
        val text = normalizedSettingsText("${entry.aliases}\u0000${settingsSearchPath(entry, label)}")
        terms.all(text::contains)
    }
}

/**
 * Compatibility for the existing section browser while entry-result navigation is integrated.
 * Keep this typed as a map: SettingsScreen adds presentation-only dynamic model names to it.
 */
@Composable
internal fun rememberSettingsSearchHaystacks(): Map<SettingsSection, String> {
    val resources = rememberSettingsSearchResources()
    return SETTINGS_SEARCH_INDEX.groupBy(SettingsSearchEntry::section).mapValues { (_, entries) ->
        entries.joinToString("\u0000") { entry ->
            "${entry.aliases}\u0000${settingsSearchPath(entry, resources::getString)}"
        }
    }
}

@Composable
internal fun rememberSettingsSearchResources(): Resources = LocalResources.current
