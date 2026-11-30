package io.github.mangi.eta.data.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelVisionCapabilityTest {
    private val unknown = Model(id = "fixture", modelId = "fixture-model", displayName = "Fixture")

    @Test
    fun legacyTextDefaultRemainsUnknownRatherThanInventingLackOfVision() {
        assertNull(unknown.effectiveVision)
        assertNull(unknown.visionCapabilitySource)
        assertFalse(unknown.supportsVision)
        val restored = Json.decodeFromString<Model>(
            """{"id":"legacy","modelId":"text-only-name","displayName":"Legacy"}""",
        )
        assertNull(restored.effectiveVision)
        assertNull(restored.visionCapabilitySource)
    }

    @Test
    fun imageModalityOrAffirmativeAttachmentIsKnownSupport() {
        listOf(
            unknown.copy(inputModalities = listOf("TEXT", "IMAGE")),
            unknown.copy(attachment = true),
            unknown.copy(inputModalities = listOf("image"), attachment = false),
        ).forEach { model ->
            assertEquals(true, model.effectiveVision)
            assertTrue(model.supportsVision)
        }
    }

    @Test
    fun explicitNegativeAttachmentIsKnownUnsupportedOnlyWithoutImage() {
        val model = unknown.copy(attachment = false, source = ModelSource.REMOTE)
        assertEquals(false, model.effectiveVision)
        assertEquals(ModelSource.REMOTE, model.visionCapabilitySource)
        assertFalse(model.supportsVision)
    }

    @Test
    fun manualOverrideWinsInBothDirectionsWithoutErasingSourceMetadata() {
        val supported = unknown.copy(attachment = true, source = ModelSource.CATALOG)
        val disabled = supported.copy(visionOverride = false)
        assertEquals(false, disabled.effectiveVision)
        assertEquals(ModelSource.MANUAL, disabled.visionCapabilitySource)
        assertEquals(true, disabled.attachment)
        assertEquals(ModelSource.CATALOG, disabled.source)
        assertFalse(disabled.supportsVision)
        val enabled = unknown.copy(attachment = false, source = ModelSource.REMOTE, visionOverride = true)
        assertEquals(true, enabled.effectiveVision)
        assertEquals(ModelSource.MANUAL, enabled.visionCapabilitySource)
        assertTrue(enabled.supportsVision)
        assertEquals(true, disabled.copy(visionOverride = null).effectiveVision)
    }

    @Test
    fun legacyKnownCapabilityFallsBackToEntrySourceUntilMetadataRefresh() {
        ModelSource.entries.forEach { source ->
            val restored = Json.decodeFromString<Model>(
                """{"id":"legacy","modelId":"legacy","displayName":"Legacy","attachment":true,"source":"${source.name}"}""",
            )
            assertNull(restored.visionMetadataSource)
            assertEquals(source, restored.visionCapabilitySource)
            assertNull(unknown.copy(source = source).visionCapabilitySource)
        }
    }

    @Test
    fun explicitMetadataSourceIsIndependentOfEntryOrigin() {
        listOf(true, false).forEach { capability ->
            val model = unknown.copy(
                attachment = capability,
                source = ModelSource.MANUAL,
                visionMetadataSource = ModelSource.REMOTE,
            )
            assertEquals(capability, model.effectiveVision)
            assertEquals(ModelSource.MANUAL, model.source)
            assertEquals(ModelSource.REMOTE, model.visionCapabilitySource)
        }
    }

    @Test
    fun triStateOverrideKeepsManualAndRemoteProvenanceDistinct() {
        val refreshedManualEntry = unknown.copy(
            attachment = true,
            source = ModelSource.MANUAL,
            visionMetadataSource = ModelSource.REMOTE,
        )

        val auto = refreshedManualEntry.copy(visionOverride = null)
        assertEquals(true, auto.effectiveVision)
        assertEquals(ModelSource.REMOTE, auto.visionCapabilitySource)

        val forcedOff = refreshedManualEntry.copy(visionOverride = false)
        assertEquals(false, forcedOff.effectiveVision)
        assertEquals(ModelSource.MANUAL, forcedOff.visionCapabilitySource)

        val forcedOn = refreshedManualEntry.copy(visionOverride = true)
        assertEquals(true, forcedOn.effectiveVision)
        assertEquals(ModelSource.MANUAL, forcedOn.visionCapabilitySource)
    }

    @Test
    fun resettingManualOverrideRestoresMetadataProvenanceInBothDirections() {
        listOf(true, false).forEach { capability ->
            val overridden = unknown.copy(
                attachment = capability,
                source = ModelSource.MANUAL,
                visionMetadataSource = ModelSource.REMOTE,
                visionOverride = !capability,
            )
            assertEquals(!capability, overridden.effectiveVision)
            assertEquals(ModelSource.MANUAL, overridden.visionCapabilitySource)
            assertEquals(ModelSource.REMOTE, overridden.visionMetadataSource)
            val reset = overridden.copy(visionOverride = null)
            assertEquals(capability, reset.effectiveVision)
            assertEquals(ModelSource.REMOTE, reset.visionCapabilitySource)
            assertEquals(ModelSource.MANUAL, reset.source)
        }
    }

    @Test
    fun metadataSourceAloneDoesNotInventCapabilityAndOverrideResetReturnsToUnknown() {
        val model = unknown.copy(visionMetadataSource = ModelSource.REMOTE)
        assertNull(model.effectiveVision)
        assertNull(model.visionCapabilitySource)
        val overridden = model.copy(visionOverride = true)
        assertEquals(ModelSource.MANUAL, overridden.visionCapabilitySource)
        assertNull(overridden.copy(visionOverride = null).visionCapabilitySource)
    }

    @Test
    fun overrideRoundTripsWithoutSerializingComputedProperties() {
        val original = unknown.copy(
            // Runtime defaults are reevaluated during serialization; keep this fixture independent of the clock.
            createdAt = 1_700_000_000_000L,
            attachment = true,
            source = ModelSource.MANUAL,
            visionMetadataSource = ModelSource.REMOTE,
            visionOverride = false,
        )
        val encoded = Json.encodeToString(original)
        assertFalse(encoded.contains("effectiveVision"))
        assertFalse(encoded.contains("visionCapabilitySource"))
        val restored = Json.decodeFromString<Model>(encoded)
        assertEquals(original, restored)
        assertEquals(false, restored.effectiveVision)
        assertEquals(ModelSource.MANUAL, restored.visionCapabilitySource)
    }
}
