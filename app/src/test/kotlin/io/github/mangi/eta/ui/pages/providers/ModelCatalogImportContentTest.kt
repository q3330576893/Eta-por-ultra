package io.github.mangi.eta.ui.pages.providers

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelSource
import io.github.mangi.eta.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.eta.data.repository.RemoteModelCatalog
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ModelCatalogImportContentTest {
    @Test
    fun openingTheRealPreviewAppliesNothingAndOnlyTheSelectedEntryIsConfirmedAtLargeFont() {
        val local = listOf(Model("old-entry", "old", "Old model", source = ModelSource.REMOTE))
        val remote = listOf(
            local.single().copy(contextWindow = 128_000),
            Model("new-entry", "fresh", "Fresh model", source = ModelSource.REMOTE),
        )
        val provider = OpenAiCompatibleProviderSetting(
            id = "provider", name = "Catalog test", baseUrl = "https://example.invalid/v1", apiKey = "", models = local,
        )
        val pending = RemoteModelImport(RemoteModelCatalog(remote, provider, null), local, diffModelCatalog(local, remote))
        val confirmed = mutableListOf<Set<String>>()
        SettingsComposeTestHost(fontScale = 2f) {
            RemoteModelImportContent(pending) { confirmed += it }
        }.use { host ->
            assertTrue(confirmed.isEmpty())
            assertEquals(local, pending.localModels)
            val row = host.nodes(merged = true).first { node ->
                node.config.contains(SemanticsActions.OnClick) &&
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.contains("Fresh model") } == true
            }
            host.performSemanticsClick(row)
            host.performSemanticsClick(host.nodes(merged = true).last { it.config.contains(SemanticsActions.OnClick) })
            assertEquals(listOf(setOf("fresh")), confirmed)
            assertEquals(local, pending.localModels)
        }
    }

    @Test
    fun provenancePanelKeepsUnknownSeparateFromADeclaredFalse() {
        val model = Model("entry", "example", "Example", toolCall = false, source = ModelSource.REMOTE)
        SettingsComposeTestHost(fontScale = 2f) { ModelCapabilityProvenancePanel(model) }.use { host ->
            val allText = host.nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString { it.text }
            val context = org.robolectric.RuntimeEnvironment.getApplication()
            assertTrue(allText.contains(context.getString(io.github.mangi.eta.R.string.eta_t20_unknown)))
            assertTrue(allText.contains(context.getString(io.github.mangi.eta.R.string.eta_t20_unsupported)))
            assertTrue(allText.contains(context.getString(io.github.mangi.eta.R.string.eta_t20_source_server)))
        }
    }
}
