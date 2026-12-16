package io.github.mangi.eta.ui.pages.providers

import androidx.compose.runtime.saveable.SaverScope
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Plain JVM tests over the tri-state override write-back and probe mapping used by
 * [ModelVisionCapabilityPanel.kt]. Everything here is pure: no Compose runtime, no Robolectric.
 */
class ModelVisionCapabilityPanelTest {

    private fun model(
        source: ModelSource = ModelSource.REMOTE,
        attachment: Boolean? = null,
        inputModalities: List<String> = listOf(Model.TEXT_MODALITY),
        visionOverride: Boolean? = null,
    ) = Model(
        id = "entry-a",
        modelId = "remote-a",
        displayName = "Model A",
        sortOrder = 0,
        source = source,
        attachment = attachment,
        inputModalities = inputModalities,
        visionOverride = visionOverride,
    )

    // ---- tri-state write-back through the draft ------------------------------------------------

    @Test
    fun autoModeWritesNullOverrideAndFollowsMetadata() {
        val base = model(attachment = true, visionOverride = false)
        val draft = ModelEditorDraft.from(base, borrowedVendor = false).copy(visionOverride = null)
        val saved = draft.toModel(base, nativeGemini = false, borrowedVendor = false)

        assertNull(saved.visionOverride)
        assertEquals(true, saved.effectiveVision)
        assertEquals(ModelSource.REMOTE, saved.visionCapabilitySource)
    }

    @Test
    fun forceOnWritesTrueOverrideAndWinsOverMetadata() {
        val base = model(attachment = false)
        val draft = ModelEditorDraft.from(base, borrowedVendor = false).copy(visionOverride = true)
        val saved = draft.toModel(base, nativeGemini = false, borrowedVendor = false)

        assertEquals(true, saved.visionOverride)
        assertEquals(true, saved.effectiveVision)
        // Manual override always reports MANUAL as the source, even if the model came from a catalog.
        assertEquals(ModelSource.MANUAL, saved.visionCapabilitySource)
    }

    @Test
    fun forceOffWritesFalseOverrideAndWinsOverMetadata() {
        val base = model(attachment = true)
        val draft = ModelEditorDraft.from(base, borrowedVendor = false).copy(visionOverride = false)
        val saved = draft.toModel(base, nativeGemini = false, borrowedVendor = false)

        assertEquals(false, saved.visionOverride)
        assertEquals(false, saved.effectiveVision)
        assertEquals(false, saved.supportsVision)
        assertEquals(ModelSource.MANUAL, saved.visionCapabilitySource)
    }

    @Test
    fun autoModeOnUnknownMetadataStaysUnknown() {
        val base = model(attachment = null)
        val draft = ModelEditorDraft.from(base, borrowedVendor = false).copy(visionOverride = null)
        val saved = draft.toModel(base, nativeGemini = false, borrowedVendor = false)

        assertNull(saved.visionOverride)
        assertNull(saved.effectiveVision)
        assertNull(saved.visionCapabilitySource)
    }

    @Test
    fun draftRoundTripsExistingOverrideFromModel() {
        val forcedOn = ModelEditorDraft.from(model(visionOverride = true), borrowedVendor = false)
        val forcedOff = ModelEditorDraft.from(model(visionOverride = false), borrowedVendor = false)
        val auto = ModelEditorDraft.from(model(attachment = true), borrowedVendor = false)

        assertEquals(true, forcedOn.visionOverride)
        assertEquals(false, forcedOff.visionOverride)
        assertNull(auto.visionOverride)
    }

    @Test
    fun imageModalityAloneCountsAsSupported() {
        val base = model(inputModalities = listOf(Model.TEXT_MODALITY, Model.IMAGE_MODALITY))
        assertEquals(true, base.effectiveVision)
        assertEquals(ModelSource.REMOTE, base.visionCapabilitySource)
    }

    @Test
    fun toModelLeavesEveryNonVisionFieldUntouched() {
        val base = model(attachment = true).copy(contextWindow = 32_000, isEnabled = true)
        val draft = ModelEditorDraft.from(base, borrowedVendor = false).copy(visionOverride = true)
        val saved = draft.toModel(base, nativeGemini = false, borrowedVendor = false)

        assertEquals(base.id, saved.id)
        assertEquals(base.modelId, saved.modelId)
        assertEquals(base.displayName, saved.displayName)
        assertEquals(base.contextWindow, saved.contextWindow)
        assertEquals(base.isEnabled, saved.isEnabled)
        assertEquals(base.source, saved.source)
        assertEquals(base.attachment, saved.attachment)
    }

    @Test
    fun autoPreviewRemovesAnOldForcedOffValueAndItsManualSource() {
        val base = model(attachment = true, visionOverride = false)
            .copy(source = ModelSource.MANUAL, visionMetadataSource = ModelSource.REMOTE)
        val draft = ModelEditorDraft.from(base, borrowedVendor = false).copy(visionOverride = null)
        val preview = draft.visionPreview(base)
        assertEquals(true, preview.effectiveVision)
        assertEquals(ModelSource.REMOTE, preview.visionCapabilitySource)
        assertEquals(false, base.visionOverride)
        assertEquals(false, base.effectiveVision)
    }

    @Test
    fun autoPreviewRemovesAnOldForcedOnValueForNegativeAndUnknownMetadata() {
        for (metadata in listOf(false, null)) {
            val base = model(attachment = metadata, visionOverride = true)
                .copy(visionMetadataSource = ModelSource.CATALOG)
            val draft = ModelEditorDraft.from(base, borrowedVendor = false).copy(visionOverride = null)
            val preview = draft.visionPreview(base)
            assertEquals(metadata, preview.effectiveVision)
            assertEquals(if (metadata == null) null else ModelSource.CATALOG, preview.visionCapabilitySource)
            assertEquals(true, base.visionOverride)
        }
    }

    @Test
    fun unsavedForcedPreviewUsesManualProvenanceInBothDirections() {
        for (override in listOf(true, false)) {
            val base = model(attachment = !override)
            val draft = ModelEditorDraft.from(base, borrowedVendor = false).copy(visionOverride = override)
            val preview = draft.visionPreview(base)
            assertEquals(override, preview.effectiveVision)
            assertEquals(ModelSource.MANUAL, preview.visionCapabilitySource)
            assertNull(base.visionOverride)
        }
    }

    // ---- pure display mappings ----------------------------------------------------------------

    @Test
    fun effectiveStateMapsTrueFalseNull() {
        assertEquals(VisionEffectiveState.SUPPORTED, visionEffectiveState(true))
        assertEquals(VisionEffectiveState.UNSUPPORTED, visionEffectiveState(false))
        assertEquals(VisionEffectiveState.UNKNOWN, visionEffectiveState(null))
    }

    @Test
    fun modeForMapsOverrideToMode() {
        assertEquals(VisionMode.AUTO, visionModeFor(null))
        assertEquals(VisionMode.FORCE_ON, visionModeFor(true))
        assertEquals(VisionMode.FORCE_OFF, visionModeFor(false))
    }

    @Test
    fun everyModeCarriesTheOverrideItPromises() {
        assertNull(VisionMode.AUTO.override)
        assertEquals(true, VisionMode.FORCE_ON.override)
        assertEquals(false, VisionMode.FORCE_OFF.override)
        // The enum is the single source of truth for both the chip and the write-back value.
        assertEquals(3, VisionMode.entries.size)
    }

    // ---- saver shape: the 9th slot is the vision tri-state, the 10th is custom body JSON -------

    @Test
    fun saverRoundTripsAllThreeOverrideValues() {
        val saver = modelEditorStateSaver("provider-a")
        val base = model(attachment = true)
        listOf(null, true, false).forEach { override ->
            val draft = ModelEditorDraft.from(base, borrowedVendor = false).copy(visionOverride = override)
            val saved = requireNotNull(with(saver) { SaverScope { it is String }.save(ModelEditorState(draft)) })
            @Suppress("UNCHECKED_CAST")
            val strings = saved as List<String>
            assertEquals(10, strings.size)
            assertEquals(
                when (override) {
                    null -> "auto"
                    true -> "on"
                    false -> "off"
                },
                strings[8],
            )
            assertEquals(draft.customBodyJson, strings[9])
            assertEquals(draft, saver.restore(saved)?.draft)
        }
    }

    @Test
    fun saverTreatsLegacyEightSlotStateAsUnrecoverableRatherThanGuessing() {
        val saver = modelEditorStateSaver("provider-a")
        val draft = ModelEditorDraft.from(model(), borrowedVendor = false)
        val saved = requireNotNull(with(saver) { SaverScope { it is String }.save(ModelEditorState(draft)) })
        @Suppress("UNCHECKED_CAST")
        val legacy = (saved as List<String>).subList(0, 8)
        // A pre-upgrade 8-slot bundle has no vision slot; dropping it (closed editor) is safer than a wrong override.
        assertNull(saver.restore(legacy)?.draft)
    }

    @Test
    fun saverTreatsUnknownVisionTokenAsAuto() {
        val saver = modelEditorStateSaver("provider-a")
        val draft = ModelEditorDraft.from(model(), borrowedVendor = false)
        val saved = requireNotNull(with(saver) { SaverScope { it is String }.save(ModelEditorState(draft)) })
        @Suppress("UNCHECKED_CAST")
        val mutated = (saved as List<String>).toMutableList().also { it[8] = "someday-new-mode" }
        assertEquals(null, saver.restore(mutated)?.draft?.visionOverride)
    }

    // ---- probe mapping through the real preflight ---------------------------------------------

    @Test
    fun probeReportsOkWhenEffectiveVisionIsTrue() {
        val outcome = probeVisionCapability("provider-a", "remote-a", effectiveVision = true, source = ModelSource.REMOTE)
        assertEquals(VisionProbeOutcome.Ok, outcome)
    }

    @Test
    fun probeReportsUnsupportedWithPreflightCodeWhenEffectiveVisionIsFalse() {
        val outcome = probeVisionCapability("provider-a", "remote-a", effectiveVision = false, source = ModelSource.CATALOG)
        assertEquals(VisionProbeOutcome.Unsupported("MODEL_VISION_UNSUPPORTED"), outcome)
    }

    @Test
    fun probeReportsUnknownWithPreflightCodeWhenEffectiveVisionIsNull() {
        val outcome = probeVisionCapability("provider-a", "remote-a", effectiveVision = null, source = null)
        assertEquals(VisionProbeOutcome.Unknown("MODEL_VISION_UNKNOWN"), outcome)
    }

    @Test
    fun probeMirrorsManualOverrideRegardlessOfMetadataSource() {
        // Forced-off model that the catalog says supports images: preflight must see the override, not the catalog.
        val outcome = probeVisionCapability("provider-a", "remote-a", effectiveVision = false, source = ModelSource.MANUAL)
        assertEquals(VisionProbeOutcome.Unsupported("MODEL_VISION_UNSUPPORTED"), outcome)
    }

    // ---- VisionPanelState saver ----------------------------------------------------------------

    @Test
    fun probeOutcomeSaverRoundTripsAllBranches() {
        val saver = VisionPanelState.Saver
        val branches = listOf(
            null,
            VisionProbeOutcome.Ok,
            VisionProbeOutcome.Unsupported("MODEL_VISION_UNSUPPORTED"),
            VisionProbeOutcome.Unknown("MODEL_VISION_UNKNOWN"),
        )
        branches.forEach { outcome ->
            val state = VisionPanelState().apply { probeOutcome = outcome }
            val saved = requireNotNull(with(saver) { SaverScope { it is String }.save(state) })
            assertEquals(outcome, saver.restore(saved)?.probeOutcome)
        }
    }

    @Test
    fun probeOutcomeSaverRestoresNothingFromGarbage() {
        val saver = VisionPanelState.Saver
        assertNull(saver.restore(listOf("garbage"))?.probeOutcome)
        assertNull(saver.restore(emptyList<String>())?.probeOutcome)
        // "unsupported" without a code falls back to the canonical code instead of crashing.
        assertEquals(
            VisionProbeOutcome.Unsupported("MODEL_VISION_UNSUPPORTED"),
            saver.restore(listOf("unsupported"))?.probeOutcome,
        )
    }
}
