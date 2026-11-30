package io.github.mangi.eta.ui.pages.providers

import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain JVM tests over [diffModelCatalog], [modelCatalogChangedFields],
 * [applyModelImport] and [undoModelImport].  Everything here is pure: no
 * Compose runtime, no Android resources, no I/O.
 */
class ModelCatalogDiffTest {

    // ---- fixture helpers ---------------------------------------------------------------

    private fun model(
        modelId: String,
        displayName: String = "Model $modelId",
        ownedBy: String? = "acme",
        isEnabled: Boolean = true,
        sortOrder: Int = 0,
        contextWindow: Int? = 128_000,
        inputModalities: List<String> = listOf(Model.TEXT_MODALITY),
        outputModalities: List<String> = listOf(Model.TEXT_MODALITY),
        attachment: Boolean? = null,
        toolCall: Boolean? = null,
        reasoning: Boolean? = null,
        structuredOutput: Boolean? = null,
        supportsTemperature: Boolean? = null,
        source: ModelSource = ModelSource.REMOTE,
    ) = Model(
        id = "entry-$modelId",
        modelId = modelId,
        displayName = displayName,
        ownedBy = ownedBy,
        isEnabled = isEnabled,
        sortOrder = sortOrder,
        contextWindow = contextWindow,
        inputModalities = inputModalities,
        outputModalities = outputModalities,
        attachment = attachment,
        toolCall = toolCall,
        reasoning = reasoning,
        structuredOutput = structuredOutput,
        supportsTemperature = supportsTemperature,
        source = source,
    )

    // ---- three-classification: 新增 / 更新 / 下线 ---------------------------------------

    @Test
    fun addedModelsAppearInAddedGroupWithNoExistingModel() {
        val local = listOf(model("local-1"))
        val remote = listOf(model("remote-1"), model("local-1"))

        val diff = diffModelCatalog(local, remote)

        assertEquals(1, diff.added.size)
        assertEquals("remote-1", diff.added[0].modelId)
        assertNull(diff.added[0].existingModel)
        assertNotNull(diff.added[0].incomingModel)
        assertTrue(diff.added[0].changedFields.isEmpty())
    }

    @Test
    fun updatedModelsAppearInUpdatedGroupWithChangedFields() {
        val local = listOf(model("m1", displayName = "Old Name", contextWindow = 32_000))
        val remote = listOf(model("m1", displayName = "New Name", contextWindow = 128_000))

        val diff = diffModelCatalog(local, remote)

        assertEquals(0, diff.added.size)
        assertEquals(1, diff.updated.size)
        assertEquals("m1", diff.updated[0].modelId)
        assertEquals(listOf("displayName", "contextWindow"), diff.updated[0].changedFields)
    }

    @Test
    fun removedModelsAppearInRemovedGroupWithNoIncomingModel() {
        val local = listOf(model("keep-1"), model("gone-1"))
        val remote = listOf(model("keep-1"))

        val diff = diffModelCatalog(local, remote)

        assertEquals(0, diff.added.size)
        assertEquals(0, diff.updated.size)
        assertEquals(1, diff.removed.size)
        assertEquals("gone-1", diff.removed[0].modelId)
        assertNull(diff.removed[0].incomingModel)
        assertNotNull(diff.removed[0].existingModel)
    }

    @Test
    fun identicalModelsAreOmittedFromUpdated() {
        val local = listOf(model("m1", displayName = "Same"))
        val remote = listOf(model("m1", displayName = "Same"))

        val diff = diffModelCatalog(local, remote)

        assertTrue(diff.added.isEmpty())
        assertTrue(diff.updated.isEmpty())
        assertTrue(diff.removed.isEmpty())
        assertEquals(0, diff.totalCount)
    }

    @Test
    fun mixedCatalogProducesAllThreeGroups() {
        val local = listOf(
            model("keep", displayName = "Keep"),
            model("update", displayName = "Old"),
            model("remove"),
        )
        val remote = listOf(
            model("keep", displayName = "Keep"),
            model("update", displayName = "New"),
            model("add"),
        )

        val diff = diffModelCatalog(local, remote)

        assertEquals(1, diff.added.size)
        assertEquals("add", diff.added[0].modelId)
        assertEquals(1, diff.updated.size)
        assertEquals("update", diff.updated[0].modelId)
        assertEquals(listOf("displayName"), diff.updated[0].changedFields)
        assertEquals(1, diff.removed.size)
        assertEquals("remove", diff.removed[0].modelId)
        assertEquals(3, diff.totalCount)
    }

    // ---- changed fields: every comparable field is detected -----------------------------

    @Test
    fun changedFieldsDetectsEveryComparableField() {
        val old = model("m", displayName = "A", ownedBy = "x", isEnabled = true, sortOrder = 0,
            contextWindow = 1000, inputModalities = listOf("text"), outputModalities = listOf("text"),
            attachment = null, toolCall = null, reasoning = null, structuredOutput = null,
            supportsTemperature = null)
        val new = model("m", displayName = "B", ownedBy = "y", isEnabled = false, sortOrder = 1,
            contextWindow = 2000, inputModalities = listOf("text", "image"), outputModalities = listOf("text", "image"),
            attachment = true, toolCall = true, reasoning = true, structuredOutput = true,
            supportsTemperature = true)

        val changed = modelCatalogChangedFields(old, new)

        assertEquals(listOf(
            "displayName", "ownedBy", "contextWindow",
            "inputModalities", "outputModalities", "attachment", "toolCall",
            "reasoning", "structuredOutput", "supportsTemperature",
        ), changed)
    }

    @Test
    fun changedFieldsIgnoresIdentityAndOverrideFields() {
        val old = model("m", displayName = "A").copy(
            id = "old-id", createdAt = 1000L, source = ModelSource.MANUAL,
            visionOverride = true, visionMetadataSource = ModelSource.REMOTE,
        )
        val new = model("m", displayName = "A").copy(
            id = "new-id", createdAt = 2000L, source = ModelSource.CATALOG,
            visionOverride = false, visionMetadataSource = ModelSource.CATALOG,
        )

        // Only displayName matches; identity and override fields are excluded.
        assertTrue(modelCatalogChangedFields(old, new).isEmpty())
    }

    @Test
    fun changedFieldsDetectsModalityListDifference() {
        val old = model("m", inputModalities = listOf(Model.TEXT_MODALITY))
        val new = model("m", inputModalities = listOf(Model.TEXT_MODALITY, Model.IMAGE_MODALITY))

        assertEquals(listOf("inputModalities"), modelCatalogChangedFields(old, new))
    }

    @Test
    fun changedFieldsDetectsNullToNonNullTransition() {
        val old = model("m", attachment = null)
        val new = model("m", attachment = true)

        assertEquals(listOf("attachment"), modelCatalogChangedFields(old, new))
    }

    // ---- selection: selectedIds --------------------------------------------------------

    @Test
    fun applyModelImportRecordsOnlySelectedUpdatedEntries() {
        val local = listOf(model("m1", displayName = "Old"), model("m2", displayName = "Old2"))
        val remote = listOf(model("m1", displayName = "New"), model("m2", displayName = "New2"))
        val diff = diffModelCatalog(local, remote)

        val snapshot = applyModelImport(diff, selectedIds = setOf("m1"))

        assertEquals(setOf("m1"), snapshot.appliedIds)
        assertEquals(1, snapshot.overwritten.size)
        assertEquals("Old", snapshot.overwritten["m1"]!!.displayName)
        assertNull(snapshot.overwritten["m2"])
    }

    @Test
    fun applyModelImportRecordsRemovedEntriesWhenSelected() {
        val local = listOf(model("keep"), model("gone"))
        val remote = listOf(model("keep"))
        val diff = diffModelCatalog(local, remote)

        val snapshot = applyModelImport(diff, selectedIds = setOf("gone"))

        assertEquals(setOf("gone"), snapshot.appliedIds)
        assertEquals(1, snapshot.overwritten.size)
        assertNotNull(snapshot.overwritten["gone"])
    }

    @Test
    fun applyModelImportWithEmptySelectionRecordsNothing() {
        val local = listOf(model("m1", displayName = "Old"))
        val remote = listOf(model("m1", displayName = "New"))
        val diff = diffModelCatalog(local, remote)

        val snapshot = applyModelImport(diff, selectedIds = emptySet())

        assertTrue(snapshot.appliedIds.isEmpty())
        assertTrue(snapshot.overwritten.isEmpty())
    }

    // ---- undo: restore overwritten old values ------------------------------------------

    @Test
    fun undoModelImportRestoresExactPreviousState() {
        val local = listOf(
            model("m1", displayName = "Old1", contextWindow = 32_000),
            model("m2", displayName = "Old2", contextWindow = 64_000),
        )
        val remote = listOf(
            model("m1", displayName = "New1", contextWindow = 128_000),
            model("m2", displayName = "New2", contextWindow = 256_000),
        )
        val diff = diffModelCatalog(local, remote)
        val snapshot = applyModelImport(diff, selectedIds = setOf("m1", "m2"))

        val restored = undoModelImport(snapshot)

        assertEquals(2, restored.size)
        assertEquals("Old1", restored["m1"]!!.displayName)
        assertEquals(32_000, restored["m1"]!!.contextWindow)
        assertEquals("Old2", restored["m2"]!!.displayName)
        assertEquals(64_000, restored["m2"]!!.contextWindow)
    }

    @Test
    fun undoModelImportOnAddedOnlyReturnsEmpty() {
        val local = listOf(model("keep"))
        val remote = listOf(model("keep"), model("new"))
        val diff = diffModelCatalog(local, remote)
        val snapshot = applyModelImport(diff, selectedIds = setOf("new"))

        assertTrue(undoModelImport(snapshot).isEmpty())
    }

    @Test
    fun undoModelImportIsIdempotent() {
        val local = listOf(model("m1", displayName = "Old"))
        val remote = listOf(model("m1", displayName = "New"))
        val diff = diffModelCatalog(local, remote)
        val snapshot = applyModelImport(diff, selectedIds = setOf("m1"))

        val first = undoModelImport(snapshot)
        val second = undoModelImport(snapshot)

        assertEquals(first, second)
    }

    @Test
    fun uncheckedChangesKeepExistingInstancesAndSelectedOfflineOnlyDisables() {
        val keep = model("keep", displayName = "Local value")
        val gone = model("gone").copy(contextWindowOverride = 8192, visionOverride = true)
        val local = listOf(keep, gone)
        val diff = diffModelCatalog(local, listOf(model("keep", displayName = "Remote value"), model("new")))
        val result = applySelectedModelImport(local, diff, setOf("gone"))
        assertEquals(2, result.models.size)
        assertTrue(result.models.first() === keep)
        assertEquals(gone.copy(isEnabled = false), result.models.last())
        assertEquals(local, restoreSelectedModelImport(result.models, result.snapshot))
    }

    @Test
    fun selectedAddUpdateAndOfflineUndoRestoresEveryOverwrittenValue() {
        val local = listOf(model("update", displayName = "Old", sortOrder = 0), model("offline", sortOrder = 1))
        val diff = diffModelCatalog(local, listOf(model("update", displayName = "New"), model("added")))
        val result = applySelectedModelImport(local, diff, setOf("update", "offline", "added"))
        assertEquals("New", result.models.first().displayName)
        assertEquals(false, result.models.single { it.modelId == "offline" }.isEnabled)
        assertNotNull(result.models.singleOrNull { it.modelId == "added" })
        assertEquals(local, restoreSelectedModelImport(result.models, result.snapshot))
    }

    @Test
    fun laterEditToImportedEntryBlocksUndoWhileUnrelatedEditsSurvive() {
        val local = listOf(model("target", displayName = "Old"), model("other"))
        val diff = diffModelCatalog(local, listOf(model("target", displayName = "New"), model("other")))
        val result = applySelectedModelImport(local, diff, setOf("target"))
        val altered = result.models.map { if (it.modelId == "target") it.copy(displayName = "Manual later") else it }
        assertNull(restoreSelectedModelImport(altered, result.snapshot))
        val unrelated = result.models.map { if (it.modelId == "other") it.copy(displayName = "Unrelated later") else it }
        val restored = requireNotNull(restoreSelectedModelImport(unrelated, result.snapshot))
        assertEquals("Old", restored.first().displayName)
        assertEquals("Unrelated later", restored.last().displayName)
    }

    @Test
    fun emptyCatalogDoesNotDisableEveryModelAndManualEntriesNeverGoOffline() {
        val manual = model("manual", source = ModelSource.MANUAL)
        assertEquals(0, diffModelCatalog(listOf(manual, model("remote")), emptyList()).totalCount)
        val diff = diffModelCatalog(listOf(manual, model("remote")), listOf(model("other")))
        assertEquals(listOf("remote"), diff.removed.map { it.modelId })
    }

    @Test
    fun selectedMetadataRefreshPreservesIdentityAndManualControls() {
        val local = model("m", displayName = "Personal name", isEnabled = false, source = ModelSource.MANUAL)
            .copy(contextWindowOverride = 4096, visionOverride = false, reasoningOverride = true)
        val remote = model("m", displayName = "Remote name", contextWindow = 256_000, attachment = true)
        val diff = diffModelCatalog(listOf(local), listOf(remote))
        val refreshed = applySelectedModelImport(listOf(local), diff, setOf("m")).models.single()
        assertEquals(local.id, refreshed.id)
        assertEquals("Personal name", refreshed.displayName)
        assertEquals(false, refreshed.isEnabled)
        assertEquals(4096, refreshed.contextWindowOverride)
        assertEquals(false, refreshed.visionOverride)
        assertEquals(true, refreshed.reasoningOverride)
        assertEquals(256_000, refreshed.contextWindow)
    }

    @Test
    fun previewDoesNotOfferAnotherOfflineChangeForAnAlreadyDisabledEntry() {
        val diff = diffModelCatalog(listOf(model("gone", isEnabled = false)), listOf(model("active")))
        assertTrue(diff.removed.isEmpty())
    }
}
