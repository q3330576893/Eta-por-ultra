package io.github.mangi.eta.ui.navigation

import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavKey

@Serializable
sealed interface AppRoute : NavKey {
    @Serializable
    data object Home : AppRoute

    @Serializable
    data object Browser : AppRoute

    @Serializable
    data object Terminal : AppRoute

    @Serializable
    data object Tools : AppRoute

    @Serializable
    data object WebToolsSettings : AppRoute

    @Serializable
    data object Plugins : AppRoute

    /** 单个插件的详情页：连接状态、表面开关、Token 凭据与卸载。 */
    @Serializable
    data class PluginDetail(val pluginId: String) : AppRoute

    /** 插件声明的原生面板：由插件 JS 渲染的文档流。 */
    @Serializable
    data class PluginPanel(val pluginId: String, val panelId: String) : AppRoute

    @Serializable
    data object Skills : AppRoute

    @Serializable
    data object Subagents : AppRoute

    @Serializable
    data object Characters : AppRoute

    @Serializable
    data class CharacterDetail(val characterId: String) : AppRoute

    @Serializable
    data class CharacterEditor(val characterId: String? = null) : AppRoute

    @Serializable
    data object CharacterPersona : AppRoute

    @Serializable
    data class CharacterMemory(val characterId: String) : AppRoute

    @Serializable
    data object Permissions : AppRoute

    @Serializable
    data object SystemEnhance : AppRoute

    @Serializable
    data object Settings : AppRoute

    @Serializable
    data object AppearanceSettings : AppRoute

    /** 设置页「应用图标」入口：8 套内置自适应图标 + 自定义照片桌面快捷方式。 */
    @Serializable
    data object AppIconSettings : AppRoute

    @Serializable
    data object SpeechSettings : AppRoute

    @Serializable
    data object SpeechRecognition : AppRoute

    @Serializable
    data object SpeechSynthesis : AppRoute

    @Serializable
    data object SpeechOss : AppRoute

    @Serializable
    data object DataBackup : AppRoute

    /** 设置页「天气预报」入口：选择精确地点、开关「询问天气使用当前位置」。 */
    @Serializable
    data object WeatherSettings : AppRoute

    @Serializable
    data object Memory : AppRoute

    @Serializable
    data object Tasks : AppRoute

    @Serializable
    data object DataUsage : AppRoute

    @Serializable
    data object SelfCheck : AppRoute

    @Serializable
    data object DiagnosticsCenter : AppRoute

    /** 诊断巡检：从设置页巡检入口进入，必须参与导航返回栈的保存与恢复。 */
    @Serializable
    data object DiagnosticsPatrol : AppRoute

    /** 设置 → 诊断 → 自助排障与急救：一键脱敏体检 + 一键让 Eta 诊断（移植自 eta-flat v4.4.0）。 */
    @Serializable
    data object SelfHelpDoctor : AppRoute

    @Serializable
    data object MemoryDocument : AppRoute

    @Serializable
    data object PromptStudio : AppRoute

    @Serializable
    data object PromptEditor : AppRoute

    @Serializable
    data object PromptVersions : AppRoute

    @Serializable
    data object PromptTools : AppRoute

    @Serializable
    data object PromptPresets : AppRoute

    @Serializable
    data object PromptSnapshots : AppRoute

    @Serializable
    data class PromptSnapshotDetail(val fileName: String) : AppRoute

    @Serializable
    data class PromptPresetEditor(val name: String? = null) : AppRoute

    @Serializable
    data object PromptIntegrity : AppRoute

    @Serializable
    data object PromptEffective : AppRoute

    /** segment = -1 表示工具清单，>=0 表示第 N 段 system 消息。 */
    @Serializable
    data class PromptEffectiveItem(val segment: Int) : AppRoute

    @Serializable
    data object PromptToolGroups : AppRoute

    @Serializable
    data object ConversationCategories : AppRoute

    /** 分支图：以当前会话所在树的根为起点，全屏画布展示分叉关系。 */
    @Serializable
    data object ConversationBranches : AppRoute
    @Serializable
    data object VirtualScreen : AppRoute

    @Serializable
    data object LinuxEnvironment : AppRoute

    @Serializable
    data object SharedFolders : AppRoute

    @Serializable
    data object Workspace : AppRoute

    @Serializable
    data class LinuxFiles(val distribution: String) : AppRoute

    @Serializable
    data object ModelProviders : AppRoute

    @Serializable
    data object CommunityCatalog : AppRoute

    @Serializable
    data class CommunityCatalogProvider(val catalogId: String) : AppRoute

    @Serializable
    data object McpServers : AppRoute

    @Serializable
    data object GitHubAccount : AppRoute

    @Serializable
    data class McpServerDetail(val serverId: String) : AppRoute

    /** 本机 MCP 服务（手机作为服务端，供局域网内外部 Agent 连接）。 */
    @Serializable
    data object McpServerHost : AppRoute

    /** 本机 MCP 服务的最近调用记录。 */
    @Serializable
    data object McpServerCalls : AppRoute

    @Serializable
    data class ModelProviderDetail(val providerId: String) : AppRoute

    @Serializable
    data class ModelProviderNew(val providerType: NewProviderType) : AppRoute
}

@Serializable
enum class NewProviderType { OpenAiCompatible, Anthropic, Gemini }
