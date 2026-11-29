package io.github.mangi.eta.data.repository

import android.content.Context
import io.github.mangi.eta.agent.model.*
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.model.CustomHeader
import io.github.mangi.eta.data.model.CustomProviderSetting
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ModelCapabilityProbeRepositoryTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        EtaDatabase.closeForTests()
        context.deleteDatabase("eta.db")
        SettingsDataStore.init(context)
        ProviderRepository.init(context)
    }

    @After
    fun closeDatabase() { EtaDatabase.closeForTests() }

    @Test
    fun strictResolverUsesExplicitProviderAndLocalEntryWithoutRepairingSelection() = runBlocking {
        val first = CustomProviderSetting("probe-a", "A", "https://fixture.invalid/a", models = listOf(Model("entry-a", "shared-api-model", "A")))
        val second = CustomProviderSetting("probe-b", "B", "https://fixture.invalid/b", models = listOf(
            Model("entry-b", "shared-api-model", "B"), Model("disabled-entry", "disabled-model", "Disabled", isEnabled = false)))
        ProviderRepository.addProvider(first)
        ProviderRepository.addProvider(second)
        SettingsDataStore.setSelection(first.id, "entry-a")
        val selection = ProviderRepository.settings()
        val repository = ModelCapabilityProbeRepository(context.getSharedPreferences("probe-fixture", Context.MODE_PRIVATE))
        assertEquals(ModelCapabilityProbeRepository.connectionFingerprint(RuntimeConfigRepository.buildRuntimeConfig(second, second.models[0])),
            repository.fingerprint(second.id, "entry-b"))
        assertNull(repository.fingerprint(first.id, "entry-b"))
        assertNull(repository.fingerprint(second.id, "disabled-entry"))
        assertNull(repository.fingerprint("missing", "entry-a"))
        ProviderRepository.updateProvider(second.copy(isEnabled = false))
        val selectedAfterExplicitEdit = ProviderRepository.settings()
        assertNull(repository.fingerprint(second.id, "entry-b"))
        assertEquals(selection.selectedProviderId, selectedAfterExplicitEdit.selectedProviderId)
        assertEquals(selectedAfterExplicitEdit, ProviderRepository.settings())
    }

    @Test
    fun outcomesPersistSeparatelyAndContainNoCredentialsRequestsOrExceptionText() = runBlocking {
        val source = AgentModelClient.ModelConfig(providerId = "exact-provider", modelEntryId = "exact-entry",
            baseUrl = "https://fixture.invalid?private-query", apiKey = "fixture-private-token", model = "model-a", systemPrompt = "fixture-private-prompt",
            customHeaders = listOf(CustomHeader("X-Private", "fixture-private-header")))
        val prefs = context.getSharedPreferences("probe-outcome-fixture", Context.MODE_PRIVATE)
        val requests = AtomicInteger()
        val failing = object : AgentProviderClient {
            override val id = "fixture"
            override val capabilities = OpenAiChatCompletionsProvider.capabilities
            override fun complete(request: ProviderRequest, runController: AgentRunController, onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                requests.incrementAndGet()
                onEvent(ProviderEvent.ResponseHeaders(401))
                throw AgentModelFailure("HTTP_401", false, "fixture-private-exception")
            }
        }
        val repository = ModelCapabilityProbeRepository(prefs, { _, _ -> source }, ModelCapabilityProbe({ failing }))
        val initial = source.copy()
        val fingerprint = requireNotNull(repository.fingerprint(source.providerId, source.modelEntryId))
        val output = repository.run(source.providerId, source.modelEntryId, fingerprint, ModelCapabilityProbeKind.entries.toSet(), AgentRunController())
        assertEquals(1, requests.get())
        assertEquals(ModelCapabilityProbeStatus.AUTH_FAILED, output.results.single().status)
        assertEquals(initial, source)
        assertEquals(output, repository.load(source.providerId, source.modelEntryId))
        val persisted = prefs.all.toString()
        for (privateValue in listOf("private-token", "private-query", "private-prompt", "private-header", "private-exception", "Authorization")) {
            assertFalse(privateValue, persisted.contains(privateValue))
        }
        val reloaded = ModelCapabilityProbeRepository(prefs, { _, _ -> source.copy(apiKey = "changed") })
        assertEquals(ModelCapabilityProbeStatus.STALE, ModelCapabilityProbeRepository.visibleResults(reloaded.load(source.providerId, source.modelEntryId),
            reloaded.fingerprint(source.providerId, source.modelEntryId)).single().status)
    }
}
