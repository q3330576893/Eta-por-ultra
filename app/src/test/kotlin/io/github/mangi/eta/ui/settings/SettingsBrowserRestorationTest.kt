package io.github.mangi.eta.ui.settings

import android.app.Application
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.SettingsSection
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import io.github.mangi.eta.ui.navigation.AppRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.basic.Text

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h700dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsBrowserRestorationTest {
    @Test
    fun inlineBackAndSaverPreserveQueryCategoryAndExactTarget() {
        val browser = SettingsBrowserState(query = "  device tools  ", category = SettingsSection.APPEARANCE_DATA.name)
        val target = SettingsDestination(AppRoute.Settings, settingId = "permissions.device_tools")
        assertFalse(browser.openInline(target.copy(route = AppRoute.Tools)))
        assertFalse(browser.openInline(target.copy(settingId = "missing")))
        assertTrue(browser.openInline(target))
        val saved = requireNotNull(with(SettingsBrowserState.Saver) { SaverScope { true }.save(browser) })
        val restored = requireNotNull(SettingsBrowserState.Saver.restore(saved))
        assertEquals(SettingsSection.PERMISSIONS_DEVICES, restored.focusedSection)
        assertEquals("permissions.device_tools", restored.focusedSettingId)
        assertTrue(restored.backToResults())
        assertEquals("  device tools  ", restored.query)
        assertEquals(SettingsSection.APPEARANCE_DATA.name, restored.category)
        assertNull(restored.focusedSettingId)
        assertFalse(restored.backToResults())
    }

    @Test
    fun pendingDestinationRestoresConsumesOnceAndIgnoresStaleAcknowledgements() {
        val first = SettingsDestination(AppRoute.VirtualScreen, SettingsAnchor.VIRTUAL_SCREEN_USAGE)
        val second = SettingsDestination(AppRoute.ModelProviderDetail("provider-a"),
            SettingsAnchor.MODEL_CONTEXT_BUDGET, modelId = "local-entry")
        val state = SettingsNavigationState(first)
        val saved = requireNotNull(with(SettingsNavigationState.Saver) { SaverScope { true }.save(state) })
        val restored = requireNotNull(SettingsNavigationState.Saver.restore(saved))
        assertEquals(first, restored.destinationFor(AppRoute.VirtualScreen))
        assertNull(restored.destinationFor(AppRoute.Settings))
        restored.request(second)
        restored.consume(first)
        assertEquals(second, restored.pending)
        restored.consume(second)
        assertNull(restored.pending)
        restored.consume(second)
        assertNull(restored.pending)
    }

    @Test
    fun nativeResultListRestoresPositionAfterDestinationAndRecreation() {
        var registry = SaveableStateRegistry(restoredValues = null, canBeSaved = { true })
        val showResults = mutableStateOf(true)
        val actions = mutableListOf<SettingsDestination>()
        lateinit var browser: SettingsBrowserState
        lateinit var list: LazyListState
        lateinit var scope: CoroutineScope
        val entries = settingsSearchEntries(models = (0 until 60).map {
            SettingsSearchModel("provider", "Lab", "entry-$it", "Model $it")
        })
        val content: @Composable () -> Unit = {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                val current = rememberSettingsBrowserState()
                val currentList = rememberLazyListState()
                browser = current
                list = currentList
                scope = rememberCoroutineScope()
                val resources = LocalResources.current
                if (showResults.value) {
                    LazyColumn(state = currentList) {
                        settingsSearchResults(searchSettingsEntries(current.query, entries, resources::getString)) {
                            actions += it
                            showResults.value = false
                        }
                    }
                } else Text("Destination")
            }
        }
        lateinit var saved: Map<String, List<Any?>>
        var firstIndex = -1
        var firstOffset = -1
        SettingsComposeTestHost(content = content).use { host ->
            browser.query = "model"
            browser.category = SettingsSection.APPEARANCE_DATA.name
            host.advance(20)
            scope.launch { list.scrollToItem(12, 23) }
            host.advance(20)
            firstIndex = list.firstVisibleItemIndex
            firstOffset = list.firstVisibleItemScrollOffset
            assertEquals(12, firstIndex)
            val row = host.nodes(merged = true).first {
                it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("settings_result:") == true &&
                    it.boundsInRoot.top >= 0f
            }
            val id = requireNotNull(row.config.getOrNull(SemanticsProperties.TestTag)).removePrefix("settings_result:")
            host.performSemanticsClick(row)
            assertEquals(listOf(entries.single { it.id == id }.destination), actions)
            saved = registry.performSave()
        }
        registry = SaveableStateRegistry(restoredValues = saved, canBeSaved = { true })
        showResults.value = true
        SettingsComposeTestHost(content = content).use { host ->
            host.advance(20)
            assertEquals("model", browser.query)
            assertEquals(SettingsSection.APPEARANCE_DATA.name, browser.category)
            assertEquals(firstIndex, list.firstVisibleItemIndex)
            assertEquals(firstOffset, list.firstVisibleItemScrollOffset)
            assertEquals(1, actions.size)
        }
    }
}
