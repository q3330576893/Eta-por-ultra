package io.github.mangi.eta.data.repository

import android.content.Context
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.model.ModelRetryPolicy
import io.github.mangi.eta.agent.model.ModelRetryPolicyStore
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.model.CustomProviderSetting
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RuntimeRetrySnapshotTest {
    private val provider = CustomProviderSetting(
        id = "retry-provider", name = "Retry fixture", baseUrl = "https://fixture.example/v1",
    )
    private val model = Model(id = "retry-model", modelId = "retry-model", displayName = "Retry fixture")
    private lateinit var previousPolicy: ModelRetryPolicy

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication() as Context
        Prefs.initLocal(context)
        previousPolicy = ModelRetryPolicyStore.load()
        Prefs.attachRemote(context.getSharedPreferences("runtime-retry-snapshot-fixture", Context.MODE_PRIVATE))
        assertTrue(ModelRetryPolicyStore.save(ModelRetryPolicy()))
    }

    @After
    fun tearDown() {
        ModelRetryPolicyStore.save(previousPolicy)
        Prefs.attachRemote(null)
    }

    @Test
    fun repositoryUsesTheSinglePersistedPolicyForAllFourFields() {
        val policy = ModelRetryPolicy(2, 125L, 750L, 12_000L)
        assertTrue(ModelRetryPolicyStore.save(policy))

        val snapshot = RuntimeConfigRepository.buildRuntimeConfig(provider, model)

        assertEquals(policy, ModelRetryPolicy.from(snapshot))
        assertEquals(provider.id, snapshot.providerId)
        assertEquals(model.id, snapshot.modelEntryId)
    }

    @Test
    fun policyEditsOnlyAffectLaterSnapshotsAndCopiesKeepTheFrozenValues() {
        val firstPolicy = ModelRetryPolicy(2, 125L, 750L, 12_000L)
        val laterPolicy = ModelRetryPolicy(0, 0L, 0L, 4_000L)
        assertTrue(ModelRetryPolicyStore.save(firstPolicy))
        val running = RuntimeConfigRepository.buildRuntimeConfig(provider, model)
        assertTrue(ModelRetryPolicyStore.save(laterPolicy))
        val later = RuntimeConfigRepository.buildRuntimeConfig(provider, model)

        assertEquals(firstPolicy, ModelRetryPolicy.from(running))
        assertEquals(firstPolicy, ModelRetryPolicy.from(running.copy(subagentTools = false)))
        assertEquals(laterPolicy, ModelRetryPolicy.from(later))
        assertEquals(0, ModelRetryPolicy.from(later).maxRetries)
    }

    @Test
    fun hookWithoutLocalPreferencesRetainsThePolicyFrozenInRemoteJson() {
        val policy = ModelRetryPolicy(3, 111L, 333L, 27_000L)
        assertTrue(ModelRetryPolicyStore.save(policy))
        val runtime = RuntimeConfigRepository.buildRuntimeConfig(provider, model.copy(visionOverride = false))
        val encoded = RuntimeConfigRepository.runtimeConfigJson(runtime)

        val hookSnapshot = AgentModelClient.loadConfig(encoded, localRetryPolicy = null)

        assertEquals(policy, ModelRetryPolicy.from(hookSnapshot))
        assertEquals(false, hookSnapshot.visionSupport)
        assertEquals(runtime.model, hookSnapshot.model)
        assertEquals(runtime.providerId, hookSnapshot.providerId)
    }

    @Test
    fun localPolicyOverridesStaleRemotePolicyAndIsNormalizedOnce() {
        val runtime = RuntimeConfigRepository.buildRuntimeConfig(provider, model)
        val encoded = RuntimeConfigRepository.runtimeConfigJson(runtime)
        val edited = ModelRetryPolicy(99, -4L, 999_999L, 0L)

        val snapshot = AgentModelClient.loadConfig(encoded, localRetryPolicy = edited)

        assertEquals(edited.normalized(), ModelRetryPolicy.from(snapshot))
        assertEquals(11, snapshot.retryMaxAttempts)
        assertEquals(0L, snapshot.retryBaseDelayMs)
        assertEquals(60_000L, snapshot.retryMaxDelayMs)
        assertEquals(ModelRetryPolicy.DEFAULT_TOTAL_BUDGET_MS, snapshot.retryTotalBudgetMs)
    }

    @Test
    fun builtinAndMalformedRuntimePathsUseTheSameLocalPolicyAndDefaults() {
        val policy = ModelRetryPolicy(1, 50L, 100L, 7_000L)
        listOf("", "{malformed fixture").forEach { runtimeJson ->
            val snapshot = AgentModelClient.loadConfig(runtimeJson, localRetryPolicy = policy)
            assertEquals(policy, ModelRetryPolicy.from(snapshot))
            assertEquals("builtin-openai", snapshot.providerId)
        }
        assertEquals(ModelRetryPolicy(), ModelRetryPolicy.from(AgentModelClient.loadConfig("", localRetryPolicy = null)))
    }

    @Test
    fun publicLoaderReadsTheCurrentStoreAndSerializedSnapshotRoundTrips() {
        val policy = ModelRetryPolicy(0, 0L, 0L, 9_000L)
        assertTrue(ModelRetryPolicyStore.save(policy))

        val snapshot = AgentModelClient.loadConfig()
        val restored = Json.decodeFromString<AgentModelClient.ModelConfig>(RuntimeConfigRepository.runtimeConfigJson(snapshot))
        assertTrue(ModelRetryPolicyStore.save(ModelRetryPolicy()))

        assertEquals(policy, ModelRetryPolicy.from(snapshot))
        assertEquals(policy, ModelRetryPolicy.from(restored))
        assertEquals(ModelRetryPolicy(), ModelRetryPolicy.from(AgentModelClient.loadConfig()))
    }
}
