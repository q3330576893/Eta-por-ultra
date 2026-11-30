package io.github.mangi.eta.ui.pages.providers

import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Plain JVM tests over [capabilityProvenance], [CapabilitySource] priority,
 * and the tri-state unknown rule.  Everything here is pure: no Compose runtime.
 */
class ModelCapabilityProvenanceTest {

    // ---- fixture helpers ---------------------------------------------------------------

    private fun model(
        source: ModelSource = ModelSource.CATALOG,
        attachment: Boolean? = null,
        inputModalities: List<String> = listOf(Model.TEXT_MODALITY),
        visionOverride: Boolean? = null,
        visionMetadataSource: ModelSource? = null,
        toolCall: Boolean? = null,
        reasoning: Boolean? = null,
        reasoningOverride: Boolean? = null,
        structuredOutput: Boolean? = null,
    ) = Model(
        id = "entry-a",
        modelId = "model-a",
        displayName = "Model A",
        source = source,
        attachment = attachment,
        inputModalities = inputModalities,
        visionOverride = visionOverride,
        visionMetadataSource = visionMetadataSource,
        toolCall = toolCall,
        reasoning = reasoning,
        reasoningOverride = reasoningOverride,
        structuredOutput = structuredOutput,
    )

    // ---- unknown is neither true nor false ---------------------------------------------

    @Test
    fun unknownVisionStaysUnknownNotTrueOrFalse() {
        val m = model(attachment = null, inputModalities = listOf(Model.TEXT_MODALITY))
        val provenance = capabilityProvenance(m, CapabilityField.VISION)

        assertEquals(CapabilityTriState.UNKNOWN, provenance.value)
    }

    @Test
    fun unknownToolsStaysUnknownNotTrueOrFalse() {
        val m = model(toolCall = null)
        val provenance = capabilityProvenance(m, CapabilityField.TOOLS)

        assertEquals(CapabilityTriState.UNKNOWN, provenance.value)
    }

    @Test
    fun unknownReasoningStaysUnknownNotTrueOrFalse() {
        val m = model(reasoning = null, reasoningOverride = null)
        val provenance = capabilityProvenance(m, CapabilityField.REASONING)

        assertEquals(CapabilityTriState.UNKNOWN, provenance.value)
    }

    @Test
    fun unknownStructuredOutputStaysUnknownNotTrueOrFalse() {
        val m = model(structuredOutput = null)
        val provenance = capabilityProvenance(m, CapabilityField.STRUCTURED_OUTPUT)

        assertEquals(CapabilityTriState.UNKNOWN, provenance.value)
    }

    @Test
    fun nullMetadataIsNeverCoercedToFalse() {
        // A model with no metadata at all must not be reported as "不支持".
        val m = model(
            attachment = null,
            toolCall = null,
            reasoning = null,
            structuredOutput = null,
        )
        assertEquals(CapabilityTriState.UNKNOWN, capabilityProvenance(m, CapabilityField.VISION).value)
        assertEquals(CapabilityTriState.UNKNOWN, capabilityProvenance(m, CapabilityField.TOOLS).value)
        assertEquals(CapabilityTriState.UNKNOWN, capabilityProvenance(m, CapabilityField.REASONING).value)
        assertEquals(CapabilityTriState.UNKNOWN, capabilityProvenance(m, CapabilityField.STRUCTURED_OUTPUT).value)
    }

    // ---- true / false values -----------------------------------------------------------

    @Test
    fun visionTrueWhenAttachmentIsTrue() {
        val m = model(attachment = true)
        assertEquals(CapabilityTriState.TRUE, capabilityProvenance(m, CapabilityField.VISION).value)
    }

    @Test
    fun visionTrueWhenImageModalityPresent() {
        val m = model(inputModalities = listOf(Model.TEXT_MODALITY, Model.IMAGE_MODALITY))
        assertEquals(CapabilityTriState.TRUE, capabilityProvenance(m, CapabilityField.VISION).value)
    }

    @Test
    fun visionFalseWhenAttachmentIsFalse() {
        val m = model(attachment = false)
        assertEquals(CapabilityTriState.FALSE, capabilityProvenance(m, CapabilityField.VISION).value)
    }

    @Test
    fun visionOverrideTrueWinsOverFalseMetadata() {
        val m = model(attachment = false, visionOverride = true)
        assertEquals(CapabilityTriState.TRUE, capabilityProvenance(m, CapabilityField.VISION).value)
    }

    @Test
    fun visionOverrideFalseWinsOverTrueMetadata() {
        val m = model(attachment = true, visionOverride = false)
        assertEquals(CapabilityTriState.FALSE, capabilityProvenance(m, CapabilityField.VISION).value)
    }

    @Test
    fun toolsTrueWhenToolCallIsTrue() {
        val m = model(toolCall = true)
        assertEquals(CapabilityTriState.TRUE, capabilityProvenance(m, CapabilityField.TOOLS).value)
    }

    @Test
    fun toolsFalseWhenToolCallIsFalse() {
        val m = model(toolCall = false)
        assertEquals(CapabilityTriState.FALSE, capabilityProvenance(m, CapabilityField.TOOLS).value)
    }

    @Test
    fun reasoningTrueWhenReasoningIsTrue() {
        val m = model(reasoning = true)
        assertEquals(CapabilityTriState.TRUE, capabilityProvenance(m, CapabilityField.REASONING).value)
    }

    @Test
    fun reasoningOverrideTrueWinsOverNullMetadata() {
        val m = model(reasoning = null, reasoningOverride = true)
        assertEquals(CapabilityTriState.TRUE, capabilityProvenance(m, CapabilityField.REASONING).value)
    }

    @Test
    fun reasoningOverrideFalseWinsOverTrueMetadata() {
        val m = model(reasoning = true, reasoningOverride = false)
        assertEquals(CapabilityTriState.FALSE, capabilityProvenance(m, CapabilityField.REASONING).value)
    }

    @Test
    fun structuredOutputTrueWhenTrue() {
        val m = model(structuredOutput = true)
        assertEquals(CapabilityTriState.TRUE, capabilityProvenance(m, CapabilityField.STRUCTURED_OUTPUT).value)
    }

    // ---- source provenance -------------------------------------------------------------

    @Test
    fun visionManualOverrideMapsToManualSource() {
        val m = model(attachment = true, visionOverride = true)
        assertEquals(CapabilitySource.MANUAL, capabilityProvenance(m, CapabilityField.VISION).source)
    }

    @Test
    fun visionFromCatalogMapsToServerCatalogSource() {
        val m = model(attachment = true, source = ModelSource.CATALOG, visionMetadataSource = ModelSource.CATALOG)
        assertEquals(CapabilitySource.SERVER_CATALOG, capabilityProvenance(m, CapabilityField.VISION).source)
    }

    @Test
    fun visionFromRemoteMapsToServerCatalogSource() {
        val m = model(attachment = true, source = ModelSource.REMOTE, visionMetadataSource = ModelSource.REMOTE)
        assertEquals(CapabilitySource.SERVER_CATALOG, capabilityProvenance(m, CapabilityField.VISION).source)
    }

    @Test
    fun unknownVisionHasNullSourceWhenNoMetadata() {
        val m = model(attachment = null)
        assertNull(capabilityProvenance(m, CapabilityField.VISION).source)
    }

    @Test
    fun toolsSourceMapsFromModelSource() {
        val m = model(toolCall = true, source = ModelSource.CATALOG)
        assertEquals(CapabilitySource.SERVER_CATALOG, capabilityProvenance(m, CapabilityField.TOOLS).source)
    }

    @Test
    fun toolsSourceNullWhenModelSourceIsManualAndNoOverride() {
        // MANUAL source means the model was manually created; the toolCall field
        // itself is still the source of truth, but the provenance source is MANUAL.
        val m = model(toolCall = true, source = ModelSource.MANUAL)
        assertEquals(CapabilitySource.MANUAL, capabilityProvenance(m, CapabilityField.TOOLS).source)
    }

    @Test
    fun unknownToolsHasNullSource() {
        val m = model(toolCall = null)
        assertNull(capabilityProvenance(m, CapabilityField.TOOLS).source)
    }

    // ---- source priority ---------------------------------------------------------------

    @Test
    fun measuredHasHighestPriority() {
        assertEquals(CapabilitySource.MEASURED, CapabilitySource.highest(
            CapabilitySource.INFERENCE,
            CapabilitySource.OFFICIAL_DECLARATION,
            CapabilitySource.MEASURED,
            CapabilitySource.MANUAL,
        ))
    }

    @Test
    fun manualBeatsServerCatalog() {
        assertEquals(CapabilitySource.MANUAL, CapabilitySource.highest(
            CapabilitySource.SERVER_CATALOG,
            CapabilitySource.MANUAL,
        ))
    }

    @Test
    fun serverCatalogBeatsOfficialDeclaration() {
        assertEquals(CapabilitySource.SERVER_CATALOG, CapabilitySource.highest(
            CapabilitySource.OFFICIAL_DECLARATION,
            CapabilitySource.SERVER_CATALOG,
        ))
    }

    @Test
    fun officialDeclarationBeatsInference() {
        assertEquals(CapabilitySource.OFFICIAL_DECLARATION, CapabilitySource.highest(
            CapabilitySource.INFERENCE,
            CapabilitySource.OFFICIAL_DECLARATION,
        ))
    }

    @Test
    fun highestReturnsNullWhenAllNull() {
        assertNull(CapabilitySource.highest(null, null, null))
    }

    @Test
    fun highestReturnsNonNullWhenOneNonNull() {
        assertEquals(CapabilitySource.INFERENCE, CapabilitySource.highest(null, CapabilitySource.INFERENCE, null))
    }

    @Test
    fun priorityOrderIsStrictlyDescending() {
        val priorities = CapabilitySource.entries.map { it.priority }
        // Verify the enum is declared in descending priority order.
        assertEquals(listOf(5, 4, 3, 2, 1), priorities)
    }

    // ---- display labels ----------------------------------------------------------------

    @Test
    fun triStateDisplayLabels() {
        assertEquals("支持", CapabilityTriState.TRUE.displayLabel())
        assertEquals("不支持", CapabilityTriState.FALSE.displayLabel())
        assertEquals("未知", CapabilityTriState.UNKNOWN.displayLabel())
    }

    @Test
    fun sourceDisplayLabels() {
        assertEquals("实测", CapabilitySource.MEASURED.displayLabel)
        assertEquals("手动设置", CapabilitySource.MANUAL.displayLabel)
        assertEquals("服务端目录", CapabilitySource.SERVER_CATALOG.displayLabel)
        assertEquals("官方声明", CapabilitySource.OFFICIAL_DECLARATION.displayLabel)
        assertEquals("推断", CapabilitySource.INFERENCE.displayLabel)
    }

    @Test
    fun nullSourceDisplayLabelIsNull() {
        assertNull((null as CapabilitySource?).displayLabelOrNull())
    }
}
