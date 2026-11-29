package io.github.mangi.eta.data.repository

import io.github.mangi.eta.data.model.CustomHeader
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.ModelSource
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ReasoningEffort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteModelReconciliationTest {
    @Test
    fun accountCatalogRemovesUnavailableAutomaticModelsAndPreservesMatchingLocalIdentity() {
        val kept = model("local-kept", "available", ModelSource.CATALOG).copy(
            isEnabled = false, contextWindowOverride = 64_000,
            customHeaders = listOf(CustomHeader("x-fixture", "fixture")),
            reasoningCapabilitiesOverride = ModelReasoningCapabilities(supportedEfforts = listOf(ReasoningEffort.LOW)),
        )
        val existing = listOf(
            kept,
            model("local-catalog", "old-api-model", ModelSource.CATALOG),
            model("local-remote", "old-account-model", ModelSource.REMOTE),
            model("local-manual", "manual", ModelSource.MANUAL),
        )
        val fetched = listOf(
            model("remote-kept", "available", ModelSource.REMOTE).copy(contextWindow = 128_000),
            model("remote-new", "new", ModelSource.REMOTE),
            model("remote-unpicked", "unpicked", ModelSource.REMOTE),
        )
        val merged = reconcileRemoteModels(existing, fetched, setOf("NEW"), ProviderAuthModes.OPENAI_CHATGPT)

        assertTrue(merged.result.applied)
        assertEquals(1, merged.result.addedCount)
        assertEquals(2, merged.result.removedCount)
        assertEquals(listOf("available", "manual", "new"), merged.models.map { it.modelId })
        val preserved = merged.models.first()
        assertEquals(kept.id, preserved.id)
        assertEquals(ModelSource.REMOTE, preserved.source)
        assertFalse(preserved.isEnabled)
        assertEquals(64_000, preserved.contextWindowOverride)
        assertEquals(128_000, preserved.contextWindow)
        assertEquals(kept.customHeaders, preserved.customHeaders)
        assertEquals(kept.reasoningCapabilitiesOverride, preserved.reasoningCapabilitiesOverride)
    }

    @Test
    fun latestCatalogReplacesPresetsAndRepeatedRefreshKeepsTheSelectedRemoteIdentity() {
        val selected = model("selected", "gpt-6.1-sol", ModelSource.REMOTE)
        val original = listOf(selected, model("old-preset", "gpt-5.5", ModelSource.CATALOG))
        val fetched = listOf(
            model("response-id", "gpt-6.1-sol", ModelSource.REMOTE),
            model("new-id", "future-model", ModelSource.REMOTE),
        )
        val first = reconcileRemoteModels(original, fetched, fetched.mapTo(mutableSetOf()) { it.modelId }, ProviderAuthModes.OPENAI_CHATGPT)
        assertEquals(listOf("gpt-6.1-sol", "future-model"), first.models.map { it.modelId })
        assertEquals(selected.id, first.models.first().id)
        assertTrue(first.models.all { it.source == ModelSource.REMOTE })
        val repeated = reconcileRemoteModels(first.models, fetched, fetched.mapTo(mutableSetOf()) { it.modelId }, ProviderAuthModes.OPENAI_CHATGPT)
        assertEquals(first.models, repeated.models)
    }

    @Test
    fun codexRemoteWindowReplacesThePublicApiPresetButPreservesCustomConfiguration() {
        val preset = model("preset", "gpt-6.1-sol", ModelSource.CATALOG)
            .copy(contextWindow = 1_050_000, contextWindowOverride = 1_050_000)
        val fetched = model("remote", preset.modelId, ModelSource.REMOTE).copy(contextWindow = 272_000)
        val adopted = setOf(fetched.modelId)
        val synchronized = reconcileRemoteModels(listOf(preset), listOf(fetched), adopted, ProviderAuthModes.OPENAI_CHATGPT)
        assertEquals(272_000, synchronized.models.single().effectiveContextWindow)
        assertEquals(preset.id, synchronized.models.single().id)
        val custom = preset.copy(contextWindowOverride = 64_000)
        val configured = reconcileRemoteModels(listOf(custom), listOf(fetched), adopted, ProviderAuthModes.OPENAI_CHATGPT)
        assertEquals(64_000, configured.models.single().effectiveContextWindow)
    }

    @Test
    fun validEmptyAccountCatalogRemovesAutomaticModelsButNotManualConfiguration() {
        val existing = listOf(
            model("catalog", "catalog", ModelSource.CATALOG),
            model("remote", "remote", ModelSource.REMOTE),
            model("manual", "manual", ModelSource.MANUAL),
        )
        val merged = reconcileRemoteModels(existing, emptyList(), emptySet(), ProviderAuthModes.XAI_GROK)

        assertTrue(merged.result.applied)
        assertEquals(0, merged.result.fetchedCount)
        assertEquals(2, merged.result.removedCount)
        assertEquals(listOf("manual"), merged.models.map { it.id })
    }

    @Test
    fun apiKeyEmptyCatalogRetainsItsExistingNonDestructiveContract() {
        val existing = listOf(model("catalog", "catalog", ModelSource.CATALOG))
        val merged = reconcileRemoteModels(existing, emptyList(), emptySet(), ProviderAuthModes.API_KEY)

        assertFalse(merged.result.applied)
        assertSame(existing, merged.models)
    }

    @Test
    fun remoteVisionMetadataHasRemoteProvenanceWithoutChangingManualEntryIdentity() {
        val stored = model("manual-id", "fixture", ModelSource.MANUAL).copy(createdAt = 123)
        listOf(
            model("fetched-id", "fixture", ModelSource.REMOTE).copy(attachment = true),
            model("fetched-id", "fixture", ModelSource.REMOTE).copy(attachment = false),
            model("fetched-id", "fixture", ModelSource.REMOTE).copy(inputModalities = listOf("TEXT", "IMAGE")),
        ).forEach { remote ->
            val merged = reconcileRemoteModels(listOf(stored), listOf(remote), emptySet(), ProviderAuthModes.API_KEY)
                .models.single()
            assertEquals(stored.id, merged.id)
            assertEquals(stored.createdAt, merged.createdAt)
            assertEquals(ModelSource.MANUAL, merged.source)
            assertNull(merged.visionOverride)
            assertEquals(remote.effectiveVision, merged.effectiveVision)
            assertEquals(ModelSource.REMOTE, merged.visionMetadataSource)
            assertEquals(ModelSource.REMOTE, merged.visionCapabilitySource)
        }
    }

    @Test
    fun refreshPreservesManualOverrideAndResetRevealsRemoteMetadataSource() {
        listOf(true, false).forEach { override ->
            val stored = model("manual-id", "fixture", ModelSource.MANUAL).copy(visionOverride = override)
            val remote = model("fetched-id", "fixture", ModelSource.REMOTE).copy(attachment = !override)
            val merged = reconcileRemoteModels(listOf(stored), listOf(remote), emptySet(), ProviderAuthModes.API_KEY)
                .models.single()
            assertEquals(override, merged.visionOverride)
            assertEquals(override, merged.effectiveVision)
            assertEquals(ModelSource.MANUAL, merged.source)
            assertEquals(ModelSource.MANUAL, merged.visionCapabilitySource)
            assertEquals(ModelSource.REMOTE, merged.visionMetadataSource)
            val reset = merged.copy(visionOverride = null)
            assertEquals(!override, reset.effectiveVision)
            assertEquals(ModelSource.REMOTE, reset.visionCapabilitySource)
        }
    }

    @Test
    fun metadataFreeRefreshClearsStaleProvenanceAndResetReturnsToUnknown() {
        val remote = model("fetched-id", "fixture", ModelSource.REMOTE)
        listOf(null, false, true).forEach { override ->
            val stored = model("manual-id", "fixture", ModelSource.MANUAL).copy(
                attachment = true,
                visionMetadataSource = ModelSource.REMOTE,
                visionOverride = override,
            )
            val merged = reconcileRemoteModels(listOf(stored), listOf(remote), emptySet(), ProviderAuthModes.API_KEY)
                .models.single()
            assertEquals(stored.id, merged.id)
            assertEquals(ModelSource.MANUAL, merged.source)
            assertEquals(override, merged.visionOverride)
            assertEquals(override, merged.effectiveVision)
            assertNull(merged.visionMetadataSource)
            assertEquals(override?.let { ModelSource.MANUAL }, merged.visionCapabilitySource)
            assertNull(merged.copy(visionOverride = null).effectiveVision)
            assertNull(merged.copy(visionOverride = null).visionCapabilitySource)
        }
    }

    @Test
    fun adoptedModelsRecordMetadataSourceOnlyForKnownVisionMetadata() {
        val fetched = listOf(
            model("known", "known", ModelSource.REMOTE).copy(attachment = false),
            model("unknown", "unknown", ModelSource.REMOTE),
            model("override-only", "override-only", ModelSource.REMOTE).copy(visionOverride = true),
            model("catalog", "catalog", ModelSource.REMOTE).copy(
                attachment = true,
                visionMetadataSource = ModelSource.CATALOG,
            ),
        )
        val merged = reconcileRemoteModels(
            emptyList(), fetched, fetched.mapTo(mutableSetOf()) { it.modelId }, ProviderAuthModes.API_KEY,
        ).models.associateBy { it.id }
        assertEquals(ModelSource.REMOTE, merged.getValue("known").visionMetadataSource)
        assertEquals(ModelSource.REMOTE, merged.getValue("known").visionCapabilitySource)
        assertNull(merged.getValue("unknown").visionMetadataSource)
        assertNull(merged.getValue("unknown").visionCapabilitySource)
        assertNull(merged.getValue("override-only").visionMetadataSource)
        assertEquals(ModelSource.MANUAL, merged.getValue("override-only").visionCapabilitySource)
        assertEquals(ModelSource.CATALOG, merged.getValue("catalog").visionMetadataSource)
        assertEquals(ModelSource.CATALOG, merged.getValue("catalog").visionCapabilitySource)
    }

    private fun model(id: String, modelId: String, source: ModelSource) =
        Model(id = id, modelId = modelId, displayName = modelId, source = source)
}
