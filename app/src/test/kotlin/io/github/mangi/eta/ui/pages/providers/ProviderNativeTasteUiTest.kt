package io.github.mangi.eta.ui.pages.providers

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelSource
import io.github.mangi.eta.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.eta.data.repository.RemoteModelCatalog
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProviderNativeTasteUiTest {
    @Test
    fun narrowLargeFontModelIdentityKeepsBothActionsBelowTheCompleteIdentity() {
        val model = Model(
            "entry", "organization/long-model-identifier-2026-11", "A model name that needs more than one line",
            contextWindow = 256_000, reasoning = true,
        )
        var editCount = 0
        var selectCount = 0
        SettingsComposeTestHost(fontScale = 2f) {
            ModelListItem(
                model = model, enabled = true, isSelected = true, selectionMode = false, checked = false,
                onToggleChecked = {}, onEnterSelection = {}, onEdit = { editCount++ },
                onSetCurrent = { selectCount++ },
            )
        }.use { host ->
            val nodes = host.nodes()
            val identity = nodes.single { it.config.getOrNull(SemanticsProperties.TestTag) == "provider_model_identity:entry" }
            val edit = nodes.single { it.config.getOrNull(SemanticsProperties.TestTag) == "provider_model_edit:entry" }
            val select = nodes.single { it.config.getOrNull(SemanticsProperties.TestTag) == "provider_model_select:entry" }
            assertTrue(edit.boundsInRoot.top >= identity.boundsInRoot.bottom)
            assertTrue(select.boundsInRoot.top >= identity.boundsInRoot.bottom)
            for (action in listOf(edit, select)) {
                assertTrue(action.boundsInRoot.width >= host.dp(48f) - 1f)
                assertTrue(action.boundsInRoot.height >= host.dp(48f) - 1f)
                assertTrue(action.boundsInRoot.right <= host.dp(320f))
            }
            val text = nodes.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
            assertTrue(model.displayName in text)
            assertTrue(model.modelId in text)
            host.performSemanticsClick(edit)
            host.performSemanticsClick(select)
            assertEquals(1, editCount)
            assertEquals(1, selectCount)
        }
    }

    @Test
    @Config(qualifiers = "w600dp-h1200dp-mdpi")
    fun regularWidthKeepsActionsBesideIdentityWithoutOverlap() {
        SettingsComposeTestHost {
            ModelListItem(
                model = Model("wide", "sample-model", "Sample model"),
                enabled = true, isSelected = false, selectionMode = false, checked = false,
                onToggleChecked = {}, onEnterSelection = {}, onEdit = {}, onSetCurrent = {},
            )
        }.use { host ->
            val identity = host.nodes().single { it.config.getOrNull(SemanticsProperties.TestTag) == "provider_model_identity:wide" }
            val edit = host.nodes().single { it.config.getOrNull(SemanticsProperties.TestTag) == "provider_model_edit:wide" }
            assertTrue(identity.boundsInRoot.right <= edit.boundsInRoot.left)
            assertTrue(edit.boundsInRoot.top < identity.boundsInRoot.bottom)
        }
    }

    @Test
    fun importDiffSeparatesUnknownBeforeFromDeclaredFalseAfterWithoutApplyingOnOpen() {
        val existing = Model("entry", "example", "Example", source = ModelSource.REMOTE)
        val incoming = existing.copy(toolCall = false)
        val provider = OpenAiCompatibleProviderSetting(
            id = "provider", name = "Provider", baseUrl = "https://example.invalid/v1", apiKey = "", models = listOf(existing),
        )
        val pending = RemoteModelImport(
            RemoteModelCatalog(listOf(incoming), provider, null), listOf(existing),
            diffModelCatalog(listOf(existing), listOf(incoming)),
        )
        var applied = false
        SettingsComposeTestHost(fontScale = 2f) {
            RemoteModelImportContent(pending) { applied = true }
        }.use { host ->
            val context = RuntimeEnvironment.getApplication()
            val text = host.nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
            assertTrue(context.getString(R.string.eta_taste_provider_import_before, context.getString(R.string.eta_t20_unknown)) in text)
            assertTrue(context.getString(R.string.eta_taste_provider_import_after, context.getString(R.string.eta_t20_unsupported)) in text)
            assertFalse(applied)
            assertEquals(listOf(existing), pending.localModels)
        }
    }
}
