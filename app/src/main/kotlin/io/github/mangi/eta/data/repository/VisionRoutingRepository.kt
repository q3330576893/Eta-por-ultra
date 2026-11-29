package io.github.mangi.eta.data.repository

import android.content.SharedPreferences
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.config.Prefs
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** An explicit opt-in; revision changes even if the same target is selected again. */
@Serializable
internal data class VisionRoutingSelection(val providerId: String, val entryId: String, val revision: String)

/** Non-recursive snapshot: the encoded target has no routing target of its own. Never log configJson. */
@Serializable
internal data class VisionRouteSnapshot(
    val selection: VisionRoutingSelection,
    val fingerprint: String,
    val configJson: String,
) {
    override fun toString(): String = "VisionRouteSnapshot(targetConfigured=true)"
}

/** Independent option only. It never changes the selected chat model or model capability overrides. */
internal class VisionRoutingRepository(
    private val preferences: SharedPreferences?,
    private val resolve: suspend (String, String) -> AgentModelClient.ModelConfig? = ::strictVisionConfig,
) {
    fun selection(): VisionRoutingSelection? = runCatching {
        preferences?.getString(KEY, null)?.takeIf { it.length <= 4_096 }
            ?.let { json.decodeFromString<VisionRoutingSelection>(it) }
            ?.takeIf { it.providerId.isNotBlank() && it.entryId.isNotBlank() && it.revision.isNotBlank() }
    }.getOrNull()

    suspend fun select(providerId: String, entryId: String): Boolean {
        val selected = VisionRoutingSelection(providerId, entryId, UUID.randomUUID().toString())
        val target = resolveExact(selected) ?: return false
        if (target.visionSupport != true) return false
        return preferences?.edit()?.putString(KEY, json.encodeToString(selected))?.commit() == true
    }

    fun clear(): Boolean = preferences?.edit()?.remove(KEY)?.commit() == true

    suspend fun currentTarget(): AgentModelClient.ModelConfig? = selection()?.let { resolveExact(it) }

    fun observeSelection(changed: () -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == KEY) changed() }
        preferences?.registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { preferences?.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Invalid selected target stays selected-but-unavailable. Never silently use the primary model. */
    suspend fun attach(primary: AgentModelClient.ModelConfig): AgentModelClient.ModelConfig {
        val selected = selection()
        if (selected == null) return primary.copy(visionRouteSelected = preferences?.contains(KEY) == true, visionRouteSnapshot = null)
        val target = resolveExact(selected)
        val snapshot = target?.takeIf { it.visionSupport == true }?.let {
            VisionRouteSnapshot(selected, fingerprint(it), json.encodeToString(it))
        }
        return primary.copy(visionRouteSelected = true, visionRouteSnapshot = snapshot)
    }

    suspend fun isCurrent(snapshot: VisionRouteSnapshot): Boolean {
        if (selection() != snapshot.selection) return false
        val target = resolveExact(snapshot.selection) ?: return false
        return target.visionSupport == true && fingerprint(target) == snapshot.fingerprint
    }

    /** Selection changes close HTTP immediately; enabled/connection edits are also observed while in flight. */
    fun watch(snapshot: VisionRouteSnapshot, invalidate: () -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY && selection() != snapshot.selection) invalidate()
        }
        preferences?.registerOnSharedPreferenceChangeListener(listener)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            ProviderRepository.providersFlow().collect {
                if (!isCurrent(snapshot)) invalidate()
            }
        }
        return AutoCloseable {
            preferences?.unregisterOnSharedPreferenceChangeListener(listener)
            scope.cancel()
        }
    }

    private suspend fun resolveExact(selected: VisionRoutingSelection): AgentModelClient.ModelConfig? =
        resolve(selected.providerId, selected.entryId)?.takeIf {
            it.providerId == selected.providerId && it.modelEntryId == selected.entryId && it.model.isNotBlank()
        }?.copy(visionRouteSelected = false, visionRouteSnapshot = null)

    companion object {
        private const val KEY = "eta_explicit_vision_route_v1"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun default(): VisionRoutingRepository = VisionRoutingRepository(Prefs.localAgentPreferences())

        fun decode(snapshot: VisionRouteSnapshot?): AgentModelClient.ModelConfig? = runCatching {
            snapshot ?: return@runCatching null
            if (snapshot.configJson.length > 131_072 || snapshot.fingerprint.length != 64) return@runCatching null
            json.decodeFromString<AgentModelClient.ModelConfig>(snapshot.configJson).takeIf {
                !it.visionRouteSelected && it.visionRouteSnapshot == null && it.visionSupport == true &&
                    it.providerId == snapshot.selection.providerId && it.modelEntryId == snapshot.selection.entryId &&
                    it.model.isNotBlank() && fingerprint(it) == snapshot.fingerprint
            }
        }.getOrNull()

        fun fingerprint(config: AgentModelClient.ModelConfig): String = MessageDigest.getInstance("SHA-256")
            .digest(json.encodeToString(config.copy(visionRouteSelected = false, visionRouteSnapshot = null)).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}

/** No fallback, ensureDefaults, repairSelection, API-model-name matching, or provider mutation. */
private suspend fun strictVisionConfig(providerId: String, entryId: String): AgentModelClient.ModelConfig? =
    ProviderRepository.mutationMutex.withLock {
        val provider = ProviderRepository.providerById(providerId)?.takeIf { it.id == providerId && it.isEnabled }
            ?: return@withLock null
        val entry = provider.models.singleOrNull { it.id == entryId && it.isEnabled && it.modelId.isNotBlank() }
            ?: return@withLock null
        RuntimeConfigRepository.buildRuntimeConfig(provider, entry)
    }
