package io.github.mangi.eta.ui.settings

import android.app.Application
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import io.github.mangi.eta.ui.navigation.AppRoute
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsSearchConsumerTest {
    @Test
    fun aliasesFindSpecificEntriesAcrossAllThreeLocaleConfigurations() {
        val examples = mapOf(
            "assistant.virtual_screen.keyboard" to listOf("灵屏 键盘", "靈屏 鍵盤", "KEYBOARD virtual"),
            "models.context_budget" to listOf("上下文 预算", "上下文 預算", "context budget"),
            "tools.mcp.authentication" to listOf("MCP 认证", "MCP 認證", "ＭＣＰ TOKEN"),
        )
        for (language in listOf("zh-CN", "en-US", "zh-TW")) {
            val resources = resources(language)
            for ((id, queries) in examples) {
                for (query in queries) {
                    assertEquals("$language: $query", listOf(id),
                        searchSettingsEntries(query, settingsSearchEntries(), resources::getString).map { it.id })
                }
            }
        }
    }

    @Test
    fun andMatchingNeverBorrowsWordsFromAnotherSettingInTheSameSection() {
        val resources = resources("en-US")
        for (query in listOf("terminal overlay", "keyboard budget", "memory api key", "no_such_setting")) {
            assertTrue(query, searchSettingsEntries(query, settingsSearchEntries(), resources::getString).isEmpty())
        }
        assertTrue(searchSettingsEntries(" \n ", settingsSearchEntries(), resources::getString).isEmpty())
    }

    @Test
    fun actualNativeResultActionEmitsExactRouteAnchorLocalIdentityAndBreadcrumb() {
        val entries = settingsSearchEntries(
            models = listOf(SettingsSearchModel("provider-a", "Lab", "local-entry-a", "Shared name"),
                SettingsSearchModel("provider-b", "Lab", "local-entry-b", "Shared name")),
            selectedProviderId = "provider-b",
            selectedModelId = "local-entry-b",
        )
        val expected = mapOf(
            "assistant.virtual_screen.keyboard" to SettingsDestination(AppRoute.VirtualScreen, SettingsAnchor.VIRTUAL_SCREEN_USAGE),
            "models.context_budget" to SettingsDestination(AppRoute.ModelProviderDetail("provider-b"),
                SettingsAnchor.MODEL_CONTEXT_BUDGET, modelId = "local-entry-b"),
            "tools.mcp.authentication" to SettingsDestination(AppRoute.McpServers, SettingsAnchor.MCP_AUTHENTICATION),
            "permissions.device_tools" to SettingsDestination(AppRoute.Settings, settingId = "permissions.device_tools"),
            "model:10:provider-b:local-entry-b" to SettingsDestination(AppRoute.ModelProviderDetail("provider-b"), modelId = "local-entry-b"),
        )
        for (language in listOf("zh-CN", "en-US", "zh-TW")) {
            val resources = resources(language)
            for ((id, destination) in expected) {
                val entry = entries.single { it.id == id }
                val actions = mutableListOf<SettingsDestination>()
                SettingsComposeTestHost(fontScale = 2f) {
                    CompositionLocalProvider(LocalResources provides resources) {
                        SettingsSearchResultRow(entry) { actions += it }
                    }
                }.use { host ->
                    val row = host.nodes(merged = true).single {
                        it.config.getOrNull(SemanticsProperties.TestTag) == "settings_result:$id"
                    }
                    val text = row.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("\n") { it.text }
                    assertTrue("$language breadcrumb: $text", text.contains(settingsSearchPath(entry, resources::getString)))
                    host.performSemanticsClick(row)
                    assertEquals(listOf(destination), actions)
                    assertTrue("Native row has a usable touch target", row.boundsInRoot.height >= host.dp(44f) - 1f)
                }
            }
        }
    }

    @Test
    fun dynamicNamesStaySeparateWhenTwoProvidersHaveTheSameDisplayedModelName() {
        val entries = settingsSearchEntries(models = listOf(
            SettingsSearchModel("first", "Alpha", "local-one", "Shared"),
            SettingsSearchModel("second", "Beta", "local-two", "Shared"),
        ))
        val hits = searchSettingsEntries("Beta Shared", entries, resources("en-US")::getString)
        assertEquals(1, hits.size)
        assertEquals(SettingsDestination(AppRoute.ModelProviderDetail("second"), modelId = "local-two"), hits.single().destination)
    }

    private fun resources(language: String) = RuntimeEnvironment.getApplication().let { context ->
        context.createConfigurationContext(Configuration(context.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(language))
        }).resources
    }
}
