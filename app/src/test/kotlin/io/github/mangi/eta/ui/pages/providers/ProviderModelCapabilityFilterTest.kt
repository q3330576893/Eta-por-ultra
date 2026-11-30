package io.github.mangi.eta.ui.pages.providers

import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelSource
import io.github.mangi.eta.ui.model.ModelSearchQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM coverage of the same filter used by the provider model search field. */
class ProviderModelCapabilityFilterTest {
    @Test
    fun eachCapabilityKeepsTrueFalseAndUnknownSeparate() {
        for (capability in listOf("vision", "reasoning", "tool", "structured")) {
            val models = listOf(
                withCapability(model("supported"), capability, true),
                withCapability(model("unsupported"), capability, false),
                withCapability(model("unknown"), capability, null),
            )
            for ((value, expectedId) in listOf(
                "yes" to "supported",
                "no" to "unsupported",
                "unknown" to "unknown",
            )) {
                assertEquals(
                    "$capability:$value must select exactly its own state",
                    listOf(expectedId),
                    filterProviderModels(models, "$capability:$value").map { it.id },
                )
            }
        }
    }

    @Test
    fun nameAndMultipleCapabilityFiltersMustAllMatch() {
        val target = model("target", "qwen/v4.1-flash", "Qwen V4.1 Flash").copy(
            attachment = true,
            toolCall = true,
            reasoning = null,
            structuredOutput = false,
        )
        val models = listOf(
            target,
            target.copy(id = "no-tools", toolCall = false),
            target.copy(id = "unknown-vision", attachment = null),
            target.copy(id = "known-reasoning", reasoning = false),
            target.copy(id = "has-structured", structuredOutput = true),
            target.copy(id = "different-name", displayName = "Other", modelId = "other"),
        )

        assertEquals(
            listOf(target),
            filterProviderModels(models, "qwen v4flash vision:yes tool:yes reasoning:unknown structured:no"),
        )
        assertEquals(listOf(target), filterProviderModels(models, "qwen/v4.1-flash tools:yes vision:yes reasoning:unknown structured_output:no"))
    }

    @Test
    fun effectiveManualOverridesWinOverCatalogMetadata() {
        val disabled = model("disabled").copy(
            source = ModelSource.CATALOG,
            attachment = true,
            inputModalities = listOf(Model.TEXT_MODALITY, Model.IMAGE_MODALITY),
            reasoning = true,
            visionOverride = false,
            reasoningOverride = false,
        )
        val enabled = model("enabled").copy(
            source = ModelSource.REMOTE,
            attachment = false,
            reasoning = false,
            visionOverride = true,
            reasoningOverride = true,
        )
        val models = listOf(disabled, enabled)

        assertEquals(listOf(disabled), filterProviderModels(models, "vision:no reasoning:no"))
        assertEquals(listOf(enabled), filterProviderModels(models, "vision:yes reasoning:yes"))
        assertTrue(filterProviderModels(models, "vision:unknown").isEmpty())
        assertEquals(
            listOf(enabled.copy(visionOverride = null, reasoningOverride = null)),
            filterProviderModels(listOf(enabled.copy(visionOverride = null, reasoningOverride = null)), "vision:no reasoning:no"),
        )
    }

    @Test
    fun missingManualMetadataDoesNotInferCapabilitiesFromTheName() {
        val manual = model("manual", "vision-reasoning-tool-json", "Vision Reasoning Tool JSON")

        assertEquals(
            listOf(manual),
            filterProviderModels(listOf(manual), "vision:unknown reasoning:unknown tool:unknown structured:unknown"),
        )
        for (query in listOf("vision:no", "reasoning:no", "tool:no", "structured:no")) {
            assertTrue(query, filterProviderModels(listOf(manual), query).isEmpty())
        }
    }

    @Test
    fun unsupportedTokenKeysAndValuesRemainOrdinaryFuzzyQueries() {
        for (query in listOf("tool:maybe", "vision:perhaps", "reasoning:", "structured:yes:extra", "audio:yes")) {
            val literalName = model("literal", displayName = query).copy(toolCall = null)
            val knownFalse = model("known-false").copy(
                attachment = false,
                reasoning = false,
                toolCall = false,
                structuredOutput = false,
            )
            assertEquals(
                query,
                listOf(literalName),
                filterProviderModels(listOf(knownFalse, literalName), query),
            )
        }
    }

    @Test
    fun ordinaryQueryAndSortOrderStayIdenticalToLegacyFuzzyMatching() {
        val models = listOf(
            model("qwen", "qwen/v3.5", "Qwen V3.5").copy(sortOrder = 8),
            model("flash", "deepseek-v4.1-flash", "DeepSeek V4.1 Flash").copy(sortOrder = 2),
            model("manual", "custom/model", "My Custom Model").copy(sortOrder = 2),
        )
        for (query in listOf("", "  ", "qwen-v3", "v4flash", "deepseek-v4", "custom / model", "missing")) {
            val legacyQuery = ModelSearchQuery(query)
            val expected = models.sortedBy { it.sortOrder }.filter {
                legacyQuery.matches(it.displayName, it.modelId)
            }
            assertEquals(query, expected, filterProviderModels(models, query))
        }
    }

    @Test
    fun capabilityOnlySearchPreservesStableOrderAndOriginalManualIdentities() {
        val manual = model("manual-entry", "shared-model", "My Renamed Model").copy(
            sortOrder = 1,
            source = ModelSource.MANUAL,
            isEnabled = false,
            visionOverride = true,
        )
        val remote = model("remote-entry", "shared-model", "Remote Model").copy(
            sortOrder = 1,
            source = ModelSource.REMOTE,
            attachment = true,
        )
        val first = model("first").copy(sortOrder = -1, attachment = true)
        val unknown = model("unknown").copy(sortOrder = 0)
        val models = mutableListOf(manual, unknown, remote, first)
        val original = models.toList()
        val result = filterProviderModels(models, "vision:yes")

        assertEquals(listOf(first, manual, remote), result)
        assertEquals(original, models)
        assertSame(first, result[0])
        assertSame(manual, result[1])
        assertSame(remote, result[2])
        assertEquals("manual-entry", result[1].id)
        assertEquals("shared-model", result[1].modelId)
        assertEquals("My Renamed Model", result[1].displayName)
        assertEquals(ModelSource.MANUAL, result[1].source)
    }

    @Test
    fun capabilityTokensAllowCaseAndWhitespaceAndContradictionsMatchNothing() {
        val model = model("one").copy(toolCall = true, structuredOutput = false)

        assertEquals(listOf(model), filterProviderModels(listOf(model), " \tTOOL:YES\nSTRUCTURED-OUTPUT:NO  "))
        assertEquals(listOf(model), filterProviderModels(listOf(model), "tool:yes tools:yes"))
        assertTrue(filterProviderModels(listOf(model), "tool:yes tool:no").isEmpty())
        assertTrue(filterProviderModels(listOf(model), "tool:yes tool:unknown").isEmpty())
    }

    private fun model(
        id: String,
        modelId: String = id,
        displayName: String = id,
    ) = Model(id = id, modelId = modelId, displayName = displayName, createdAt = 1L)

    private fun withCapability(model: Model, capability: String, value: Boolean?): Model = when (capability) {
        "vision" -> model.copy(attachment = value)
        "reasoning" -> model.copy(reasoning = value)
        "tool" -> model.copy(toolCall = value)
        "structured" -> model.copy(structuredOutput = value)
        else -> error("Unexpected test capability: $capability")
    }
}
