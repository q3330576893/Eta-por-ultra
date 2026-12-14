package io.github.mangi.eta.ui.navigation

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class AppRouteSerializationTest {
    @Test
    fun allRoutesRoundTripWithMiuixNavJsonConfiguration() {
        val routes = allRoutes()
        val json = Json { ignoreUnknownKeys = true }

        val encoded = json.encodeToString(routes)

        assertEquals(routes, json.decodeFromString<List<AppRoute>>(encoded))
    }

    /**
     * 编译期穷尽守卫：新增 AppRoute 子类而不在这里登记时，此 when 不再穷尽，编译直接失败，
     * 强制把新路由加进 [allRoutes] 做 save/restore 往返验证，避免再次出现
     * "Serializer for subclass ... is not found in the polymorphic scope" 的线上崩溃。
     */
    @Suppress("UNUSED_EXPRESSION")
    @Test
    fun routeSubclassListIsExhaustiveAgainstSealedHierarchy() {
        val sample: AppRoute = AppRoute.Home
        when (sample) {
            is AppRoute.Home -> Unit
            is AppRoute.Browser -> Unit
            is AppRoute.Terminal -> Unit
            is AppRoute.Tools -> Unit
            is AppRoute.WebToolsSettings -> Unit
            is AppRoute.Skills -> Unit
            is AppRoute.Subagents -> Unit
            is AppRoute.Characters -> Unit
            is AppRoute.CharacterDetail -> Unit
            is AppRoute.CharacterEditor -> Unit
            is AppRoute.CharacterPersona -> Unit
            is AppRoute.CharacterMemory -> Unit
            is AppRoute.Permissions -> Unit
            is AppRoute.SystemEnhance -> Unit
            is AppRoute.Settings -> Unit
            is AppRoute.AppearanceSettings -> Unit
            is AppRoute.AppIconSettings -> Unit
            is AppRoute.SpeechSettings -> Unit
            is AppRoute.SpeechRecognition -> Unit
            is AppRoute.SpeechSynthesis -> Unit
            is AppRoute.SpeechOss -> Unit
            is AppRoute.DataBackup -> Unit
            is AppRoute.WeatherSettings -> Unit
            is AppRoute.Memory -> Unit
            is AppRoute.Tasks -> Unit
            is AppRoute.DataUsage -> Unit
            is AppRoute.SelfCheck -> Unit
            is AppRoute.DiagnosticsCenter -> Unit
            is AppRoute.DiagnosticsPatrol -> Unit
            is AppRoute.SelfHelpDoctor -> Unit
            is AppRoute.MemoryDocument -> Unit
            is AppRoute.PromptStudio -> Unit
            is AppRoute.PromptEditor -> Unit
            is AppRoute.PromptVersions -> Unit
            is AppRoute.PromptTools -> Unit
            is AppRoute.PromptPresets -> Unit
            is AppRoute.PromptSnapshots -> Unit
            is AppRoute.PromptSnapshotDetail -> Unit
            is AppRoute.PromptPresetEditor -> Unit
            is AppRoute.PromptIntegrity -> Unit
            is AppRoute.PromptEffective -> Unit
            is AppRoute.PromptEffectiveItem -> Unit
            is AppRoute.PromptToolGroups -> Unit
            is AppRoute.ConversationCategories -> Unit
            is AppRoute.ConversationBranches -> Unit
            is AppRoute.VirtualScreen -> Unit
            is AppRoute.LinuxEnvironment -> Unit
            is AppRoute.SharedFolders -> Unit
            is AppRoute.Workspace -> Unit
            is AppRoute.LinuxFiles -> Unit
            is AppRoute.ModelProviders -> Unit
            is AppRoute.CommunityCatalog -> Unit
            is AppRoute.CommunityCatalogProvider -> Unit
            is AppRoute.McpServers -> Unit
            is AppRoute.GitHubAccount -> Unit
            is AppRoute.McpServerDetail -> Unit
            is AppRoute.McpServerHost -> Unit
            is AppRoute.McpServerCalls -> Unit
            is AppRoute.ModelProviderDetail -> Unit
            is AppRoute.ModelProviderNew -> Unit
            is AppRoute.Plugins -> Unit
            is AppRoute.PluginDetail -> Unit
            is AppRoute.PluginPanel -> Unit
        }
    }

    private fun allRoutes(): List<AppRoute> = listOf(
        AppRoute.Home,
        AppRoute.Browser,
        AppRoute.Terminal,
        AppRoute.Tools,
        AppRoute.WebToolsSettings,
        AppRoute.Skills,
        AppRoute.Subagents,
        AppRoute.Characters,
        AppRoute.CharacterDetail("character"),
        AppRoute.CharacterEditor(),
        AppRoute.CharacterEditor("character"),
        AppRoute.CharacterPersona,
        AppRoute.CharacterMemory("character"),
        AppRoute.Permissions,
        AppRoute.SystemEnhance,
        AppRoute.Settings,
        AppRoute.AppearanceSettings,
        AppRoute.AppIconSettings,
        AppRoute.SpeechSettings,
        AppRoute.SpeechRecognition,
        AppRoute.SpeechSynthesis,
        AppRoute.SpeechOss,
        AppRoute.DataBackup,
        AppRoute.WeatherSettings,
        AppRoute.Memory,
        AppRoute.Tasks,
        AppRoute.DataUsage,
        AppRoute.SelfCheck,
        AppRoute.DiagnosticsCenter,
        AppRoute.DiagnosticsPatrol,
        AppRoute.SelfHelpDoctor,
        AppRoute.MemoryDocument,
        AppRoute.PromptStudio,
        AppRoute.PromptEditor,
        AppRoute.PromptVersions,
        AppRoute.PromptTools,
        AppRoute.PromptPresets,
        AppRoute.PromptSnapshots,
        AppRoute.PromptSnapshotDetail("snapshot.json"),
        AppRoute.PromptPresetEditor(),
        AppRoute.PromptPresetEditor("preset"),
        AppRoute.PromptIntegrity,
        AppRoute.PromptEffective,
        AppRoute.PromptEffectiveItem(-1),
        AppRoute.PromptEffectiveItem(2),
        AppRoute.PromptToolGroups,
        AppRoute.ConversationCategories,
        AppRoute.ConversationBranches,
        AppRoute.VirtualScreen,
        AppRoute.LinuxEnvironment,
        AppRoute.SharedFolders,
        AppRoute.Workspace,
        AppRoute.LinuxFiles("alpine"),
        AppRoute.ModelProviders,
        AppRoute.CommunityCatalog,
        AppRoute.CommunityCatalogProvider("provider"),
        AppRoute.McpServers,
        AppRoute.GitHubAccount,
        AppRoute.McpServerDetail("mcp-server"),
        AppRoute.McpServerHost,
        AppRoute.McpServerCalls,
        AppRoute.ModelProviderDetail("provider"),
        AppRoute.ModelProviderNew(NewProviderType.OpenAiCompatible),
        AppRoute.ModelProviderNew(NewProviderType.Anthropic),
        AppRoute.ModelProviderNew(NewProviderType.Gemini),
        AppRoute.Plugins,
        AppRoute.PluginDetail("plugin"),
        AppRoute.PluginPanel("plugin", "panel"),
    )
}
