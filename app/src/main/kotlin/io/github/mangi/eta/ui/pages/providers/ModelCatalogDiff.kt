package io.github.mangi.eta.ui.pages.providers

import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelSource
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.repository.normalizedModelId
import io.github.mangi.eta.data.repository.reconcileRemoteModels

internal data class ModelCatalogDiffEntry(
    val modelId: String,
    val incomingModel: Model?,
    val existingModel: Model?,
    val changedFields: List<String>,
)

internal data class ModelCatalogDiff(
    val added: List<ModelCatalogDiffEntry>,
    val updated: List<ModelCatalogDiffEntry>,
    val removed: List<ModelCatalogDiffEntry>,
) {
    val allEntries: List<ModelCatalogDiffEntry> get() = added + updated + removed
    val totalCount: Int get() = added.size + updated.size + removed.size
}

/** Exact values before and after the selected mutation. Offline entries retain their settings and become disabled. */
internal data class ModelImportSnapshot(
    val appliedIds: Set<String>,
    val overwritten: Map<String, Model>,
    val afterByEntryId: Map<String, Model?> = emptyMap(),
    val addedEntryIds: Set<String> = emptySet(),
)

internal data class SelectedModelImport(val models: List<Model>, val snapshot: ModelImportSnapshot)

/** Preview the actual merge, rather than remote defaults that would overwrite local controls. */
internal fun diffModelCatalog(
    local: List<Model>,
    remote: List<Model>,
    authMode: String = ProviderAuthModes.API_KEY,
): ModelCatalogDiff {
    val localById = local.associateBy { it.modelId.normalizedModelId() }
    val remoteById = remote.filter { it.modelId.isNotBlank() }.distinctBy { it.modelId.normalizedModelId() }
        .associateBy { it.modelId.normalizedModelId() }
    // An empty /models response is not evidence that every local model went offline.
    if (remoteById.isEmpty()) return ModelCatalogDiff(emptyList(), emptyList(), emptyList())
    val added = mutableListOf<ModelCatalogDiffEntry>()
    val updated = mutableListOf<ModelCatalogDiffEntry>()
    remoteById.forEach { (key, fetched) ->
        val stored = localById[key]
        val incoming = if (stored == null) {
            fetched.copy(
                modelId = fetched.modelId.trim(),
                displayName = fetched.displayName.trim().ifBlank { fetched.modelId.trim() },
                contextWindowOverride = fetched.contextWindow,
                source = ModelSource.REMOTE,
                isBuiltIn = false,
            )
        } else {
            val merged = reconcileRemoteModels(listOf(stored), listOf(fetched), emptySet(), authMode).models.single()
            merged.copy(
                sortOrder = stored.sortOrder,
                // A manually created entry owns its name, request parameters, overrides and identity.
                displayName = if (stored.source == ModelSource.MANUAL) stored.displayName else merged.displayName,
            )
        }
        if (stored == null) {
            added += ModelCatalogDiffEntry(incoming.modelId, incoming, null, emptyList())
        } else {
            val fields = modelCatalogChangedFields(stored, incoming)
            if (fields.isNotEmpty()) updated += ModelCatalogDiffEntry(incoming.modelId, incoming, stored, fields)
        }
    }
    val removed = local.filter {
        it.isEnabled && it.modelId.normalizedModelId() !in remoteById &&
            (it.source == ModelSource.REMOTE || (ProviderAuthModes.isOAuth(authMode) && it.source == ModelSource.CATALOG))
    }.map { ModelCatalogDiffEntry(it.modelId, null, it, emptyList()) }
    return ModelCatalogDiff(added, updated, removed)
}

/** Local-only controls are deliberately excluded; these names are also the UI field-label keys. */
internal fun modelCatalogChangedFields(old: Model, new: Model): List<String> = buildList {
    if (old.displayName != new.displayName) add("displayName")
    if (old.ownedBy != new.ownedBy) add("ownedBy")
    if (old.contextWindow != new.contextWindow) add("contextWindow")
    if (old.inputModalities != new.inputModalities) add("inputModalities")
    if (old.outputModalities != new.outputModalities) add("outputModalities")
    if (old.attachment != new.attachment) add("attachment")
    if (old.toolCall != new.toolCall) add("toolCall")
    if (old.reasoning != new.reasoning) add("reasoning")
    if (old.reasoningCapabilities != new.reasoningCapabilities) add("reasoningCapabilities")
    if (old.structuredOutput != new.structuredOutput) add("structuredOutput")
    if (old.supportsTemperature != new.supportsTemperature) add("supportsTemperature")
}

internal fun applyModelImport(diff: ModelCatalogDiff, selectedIds: Set<String>): ModelImportSnapshot {
    val selected = diff.allEntries.filter { it.modelId in selectedIds }
    return ModelImportSnapshot(
        appliedIds = selected.mapTo(mutableSetOf()) { it.modelId },
        overwritten = selected.mapNotNull { entry -> entry.existingModel?.let { entry.modelId to it } }.toMap(),
    )
}

/** Every unchecked entry stays byte-for-byte equal to its local model; ordering is not rewritten. */
internal fun applySelectedModelImport(
    local: List<Model>,
    diff: ModelCatalogDiff,
    selectedIds: Set<String>,
): SelectedModelImport {
    val chosen = diff.allEntries.filter { it.modelId in selectedIds }
    val byEntry = chosen.mapNotNull { entry -> entry.existingModel?.let { it.id to entry } }.toMap()
    val nextOrder = (local.maxOfOrNull { it.sortOrder } ?: -1) + 1
    val additions = chosen.filter { it.existingModel == null }.mapIndexed { index, entry ->
        requireNotNull(entry.incomingModel).copy(sortOrder = nextOrder + index)
    }
    val models = local.map { old ->
        val entry = byEntry[old.id]
        when {
            entry == null -> old
            entry.incomingModel != null -> entry.incomingModel
            else -> old.copy(isEnabled = false)
        }
    } + additions
    val after = chosen.associate { entry ->
        val id = entry.existingModel?.id ?: requireNotNull(entry.incomingModel).id
        id to models.firstOrNull { it.id == id }
    }
    return SelectedModelImport(models, applyModelImport(diff, selectedIds).copy(
        afterByEntryId = after,
        addedEntryIds = additions.mapTo(mutableSetOf()) { it.id },
    ))
}

internal fun undoModelImport(snapshot: ModelImportSnapshot): Map<String, Model> = snapshot.overwritten

/** Guard undo against later edits; unrelated models may change without blocking restoration. */
internal fun restoreSelectedModelImport(current: List<Model>, snapshot: ModelImportSnapshot): List<Model>? {
    val currentById = current.associateBy { it.id }
    if (snapshot.afterByEntryId.any { (id, after) -> currentById[id] != after }) return null
    val originals = snapshot.overwritten.values.associateBy { it.id }
    if (originals.values.any { original -> current.any {
            it.id != original.id && it.id !in snapshot.addedEntryIds &&
                it.modelId.normalizedModelId() == original.modelId.normalizedModelId()
        } }) return null
    val restored = current.filterNot { it.id in snapshot.addedEntryIds }.map { originals[it.id] ?: it }
    return (restored + originals.values.filter { old -> restored.none { it.id == old.id } }).sortedBy { it.sortOrder }
}
