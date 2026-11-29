package io.github.mangi.eta.data.repository

import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.data.model.CustomProviderSetting
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelSource
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RuntimeVisionConfigTest {
    private val provider = CustomProviderSetting(
        id = "fixture-provider", name = "Fixture", baseUrl = "https://fixture.example/v1",
    )
    private val model = Model(id = "fixture-model", modelId = "fixture-model", displayName = "Fixture")

    @Test
    fun runtimeCarriesSupportedUnsupportedAndUnknownWithProvenance() {
        listOf(
            model,
            model.copy(attachment = true, source = ModelSource.CATALOG),
            model.copy(attachment = false, source = ModelSource.REMOTE),
            model.copy(visionOverride = true),
            model.copy(attachment = true, source = ModelSource.REMOTE, visionOverride = false),
        ).forEach { entry ->
            val config = RuntimeConfigRepository.buildRuntimeConfig(provider, entry)
            assertEquals(entry.effectiveVision, config.visionSupport)
            assertEquals(entry.visionCapabilitySource, config.visionCapabilitySource)
            assertEquals(entry.id, config.modelEntryId)
        }
    }

    @Test
    fun serializedRuntimePreservesFalseAndUnknownDistinctly() {
        listOf(null, false, true).forEach { capability ->
            val config = RuntimeConfigRepository.buildRuntimeConfig(provider, model.copy(visionOverride = capability))
            val encoded = RuntimeConfigRepository.runtimeConfigJson(config)
            val restored = Json.decodeFromString<AgentModelClient.ModelConfig>(encoded)
            assertEquals(capability, restored.visionSupport)
            assertEquals(config.visionCapabilitySource, restored.visionCapabilitySource)
        }
    }

    @Test
    fun legacyRuntimeJsonDefaultsToUnknownWithoutModelNameInference() {
        val restored = Json.decodeFromString<AgentModelClient.ModelConfig>(
            """{"baseUrl":"https://fixture.example/v1","apiKey":"","model":"vision-model-name","systemPrompt":""}""",
        )
        assertNull(restored.visionSupport)
        assertNull(restored.visionCapabilitySource)
    }

    @Test
    fun runningSnapshotDoesNotChangeWhenTheModelEntryIsEdited() {
        val original = model.copy(attachment = true, source = ModelSource.REMOTE)
        val running = RuntimeConfigRepository.buildRuntimeConfig(provider, original)
        val next = RuntimeConfigRepository.buildRuntimeConfig(provider, original.copy(visionOverride = false))
        assertEquals(true, running.visionSupport)
        assertEquals(ModelSource.REMOTE, running.visionCapabilitySource)
        assertEquals(false, next.visionSupport)
        assertEquals(ModelSource.MANUAL, next.visionCapabilitySource)
        assertEquals(running.visionSupport, running.copy(subagentTools = false).visionSupport)
    }
}
