package io.github.mangi.eta.ui.pages.providers

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.*
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.model.CustomProviderSetting
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.repository.ModelCapabilityProbeRepository
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w320dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ModelCapabilityProbePanelTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val source = AgentModelClient.ModelConfig(providerId = "probe-provider", modelEntryId = "probe-entry",
        baseUrl = "https://fixture.invalid", apiKey = "", model = "probe-model", systemPrompt = "")
    private val entry = Model("probe-entry", "probe-model", "Probe model")
    private val provider = CustomProviderSetting("probe-provider", "Probe provider", source.baseUrl, models = listOf(entry))

    @Test
    fun openingDoesNotCallProviderAndOnlyExplicitSelectedCapabilityRuns() {
        val calls = AtomicInteger()
        val repository = ModelCapabilityProbeRepository(null, { _, _ -> source }, probe(calls))
        SettingsComposeTestHost(fontScale = 2f) {
            ModelCapabilityProbePanel(provider, entry.id, entry.modelId, repositoryOverride = repository)
        }.use { host ->
            assertEquals(0, calls.get())
            assertTrue(text(host).contains(context.getString(R.string.capability_probe_count, 0)))
            click(host, context.getString(R.string.capability_probe_text))
            eventually(host) { host.nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == context.getString(R.string.capability_probe_start) } == true && it.config.getOrNull(SemanticsProperties.Disabled) == null } }
            assertTrue(text(host).contains(context.getString(R.string.capability_probe_count, 1)))
            click(host, context.getString(R.string.capability_probe_start))
            eventually(host) { text(host).contains(context.getString(R.string.capability_probe_verified)) }
            assertEquals(1, calls.get())
            assertTrue(text(host).contains("CHAT_COMPLETIONS"))
            host.captureIfRequested("model_capability_probe_selected_result")
        }
    }

    @Test
    fun editingConnectionMakesPriorVerifiedEvidenceStaleWithoutSendingAgain() {
        val calls = AtomicInteger()
        var current = source
        val providerState = mutableStateOf(provider)
        val prefs = context.getSharedPreferences("probe-panel-fixture", Context.MODE_PRIVATE)
        val repository = ModelCapabilityProbeRepository(prefs, { _, _ -> current }, probe(calls))
        kotlinx.coroutines.runBlocking {
            repository.run(source.providerId, source.modelEntryId, ModelCapabilityProbeRepository.connectionFingerprint(source),
                setOf(ModelCapabilityProbeKind.TEXT), AgentRunController())
        }
        SettingsComposeTestHost {
            ModelCapabilityProbePanel(providerState.value, entry.id, entry.modelId, repositoryOverride = repository)
        }.use { host ->
            eventually(host) { text(host).contains(context.getString(R.string.capability_probe_verified)) }
            current = source.copy(baseUrl = "https://another-fixture.invalid")
            providerState.value = provider.copy(baseUrl = current.baseUrl)
            eventually(host) { text(host).contains(context.getString(R.string.capability_probe_stale)) }
            assertFalse(text(host).contains(context.getString(R.string.capability_probe_verified)))
            assertEquals(1, calls.get())
        }
    }

    private fun probe(calls: AtomicInteger) = ModelCapabilityProbe({
        object : AgentProviderClient {
            override val id = "fixture"
            override val capabilities = OpenAiChatCompletionsProvider.capabilities
            override fun complete(request: ProviderRequest, runController: AgentRunController, onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                calls.incrementAndGet()
                assertEquals(source.providerId, request.config.providerId)
                assertEquals(source.modelEntryId, request.config.modelEntryId)
                assertEquals(0, request.tools.length())
                return ProviderResponse(JSONObject().put("role", "assistant").put("content", "ETA_PROBE_OK").put("finish_reason", "stop"))
            }
        }
    })

    private fun text(host: SettingsComposeTestHost) = host.nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString("\n") { it.text }
    private fun click(host: SettingsComposeTestHost, label: String) {
        val node = host.nodes(merged = true).first { candidate ->
            candidate.config.contains(SemanticsActions.OnClick) &&
                candidate.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
        }
        host.performSemanticsClick(node)
    }
    private fun eventually(host: SettingsComposeTestHost, condition: () -> Boolean) {
        val end = System.nanoTime() + 3_000_000_000L
        while (System.nanoTime() < end) {
            host.advance(4)
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("Expected probe UI state; text=${text(host)}", condition())
    }
}
