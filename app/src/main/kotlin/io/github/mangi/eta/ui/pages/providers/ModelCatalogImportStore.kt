package io.github.mangi.eta.ui.pages.providers

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import io.github.mangi.eta.agent.auth.ProviderAuthException
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.repository.ProviderCredentialRepository
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RemoteModelCatalog
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Kept in the route's ViewModel across Activity recreation; never serializes connection credentials. */
internal class CatalogImportState : ViewModel() {
    var pending by mutableStateOf<RemoteModelImport?>(null)
    var undo by mutableStateOf<CatalogImportReceipt?>(null)
}

internal data class CatalogImportReceipt(
    val catalog: RemoteModelCatalog,
    val snapshot: ModelImportSnapshot,
    val selectedBefore: String?,
    val selectedAfter: String?,
)

/** UI transaction adapter: all mutations use the repository's existing connection/session lock. */
internal object ModelCatalogImportStore {
    suspend fun preview(catalog: RemoteModelCatalog): RemoteModelImport = withContext(Dispatchers.IO) {
        ProviderRepository.mutationMutex.withLock {
            val current = requireCurrent(catalog)
            RemoteModelImport(catalog, current.models, diffModelCatalog(current.models, catalog.models, current.authMode))
        }
    }

    suspend fun apply(pending: RemoteModelImport, selectedIds: Set<String>): CatalogImportReceipt = withContext(Dispatchers.IO) {
        val previous = SettingsDataStore.settings().selectedModelId
        val snapshot = ProviderRepository.mutationMutex.withLock {
            val current = requireCurrent(pending.catalog)
            require(current.models == pending.localModels) { "CATALOG_PREVIEW_CHANGED" }
            val applied = applySelectedModelImport(current.models, pending.diff, selectedIds)
            require(applied.snapshot.appliedIds.isNotEmpty()) { "CATALOG_SELECTION_EMPTY" }
            ProviderRepository.replaceModels(current.id, applied.models)
            applied.snapshot
        }
        val after = ProviderRepository.repairSelection().selectedModelId
        CatalogImportReceipt(pending.catalog, snapshot, previous, after)
    }

    suspend fun undo(receipt: CatalogImportReceipt): Boolean = withContext(Dispatchers.IO) {
        val restored = ProviderRepository.mutationMutex.withLock {
            val current = requireCurrent(receipt.catalog)
            val models = restoreSelectedModelImport(current.models, receipt.snapshot) ?: return@withLock false
            ProviderRepository.replaceModels(current.id, models)
            true
        }
        if (restored) {
            // Only restore automatic selection repair; a later explicit user selection wins.
            if (SettingsDataStore.settings().selectedModelId == receipt.selectedAfter && receipt.selectedBefore != null) {
                RuntimeConfigRepository.setSelectedModelId(receipt.selectedBefore)
            } else {
                ProviderRepository.repairSelection()
            }
        }
        restored
    }

    private suspend fun requireCurrent(catalog: RemoteModelCatalog): ProviderSetting {
        val current = requireNotNull(ProviderRepository.providerById(catalog.connection.id)) { "CATALOG_CONNECTION_CHANGED" }
        require(catalog.matches(current)) { "CATALOG_CONNECTION_CHANGED" }
        if (ProviderAuthModes.isOAuth(current.authMode)) {
            val binding = catalog.accountBinding
            if (binding == null || binding.providerId != current.id || binding.authMode != current.authMode ||
                !ProviderCredentialRepository.isCurrent(binding)) {
                throw ProviderAuthException("oauth_session_changed", "CATALOG_CONNECTION_CHANGED")
            }
        } else {
            require(catalog.accountBinding == null) { "CATALOG_CONNECTION_CHANGED" }
        }
        return current
    }
}
