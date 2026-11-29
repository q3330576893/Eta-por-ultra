package io.github.mangi.eta.data.repository

import android.content.SharedPreferences
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.model.ModelCapabilityProbe
import io.github.mangi.eta.agent.model.ModelCapabilityProbeKind
import io.github.mangi.eta.agent.model.ModelCapabilityProbeResult
import io.github.mangi.eta.agent.model.ModelCapabilityProbeStatus
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class ModelCapabilityProbeRecord(
    val fingerprint: String,
    val results: List<ModelCapabilityProbeResult>,
)

/** Stores only allowlisted outcomes in a separate store; never writes provider settings or selection. */
internal class ModelCapabilityProbeRepository(
    private val preferences: SharedPreferences?,
    private val resolve: suspend (String, String) -> AgentModelClient.ModelConfig? = ::strictProbeConfig,
    private val probe: ModelCapabilityProbe = ModelCapabilityProbe(),
) {
    suspend fun fingerprint(providerId: String, entryId: String, expectedModelId: String? = null): String? = withContext(Dispatchers.IO) {
        resolve(providerId, entryId)?.takeIf { it.providerId == providerId && it.modelEntryId == entryId &&
            (expectedModelId == null || it.model == expectedModelId) }
            ?.let(::connectionFingerprint)
    }

    fun load(providerId: String, entryId: String): ModelCapabilityProbeRecord? = runCatching {
        preferences?.getString(key(providerId, entryId), null)?.takeIf { it.length <= 8_192 }
            ?.let { json.decodeFromString<ModelCapabilityProbeRecord>(it) }
            ?.takeIf { it.fingerprint.matches(Regex("[a-f0-9]{64}")) && it.results.size <= 3 }
    }.getOrNull()

    suspend fun run(
        providerId: String,
        entryId: String,
        expectedFingerprint: String,
        selected: Set<ModelCapabilityProbeKind>,
        controller: AgentRunController,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): ModelCapabilityProbeRecord = coroutineScope {
        // Await is cancellable even while the IO child is in a blocking provider call. Its finally closes HTTP.
        val work = async(Dispatchers.IO) {
            val kinds = ModelCapabilityProbeKind.entries.filter { it in selected }
            require(kinds.isNotEmpty())
            val config = resolve(providerId, entryId)?.takeIf {
                it.providerId == providerId && it.modelEntryId == entryId && connectionFingerprint(it) == expectedFingerprint
            }
            val results = mutableListOf<ModelCapabilityProbeResult>()
            for (kind in kinds) {
                if (controller.isCancelled) break
                val current = resolve(providerId, entryId)
                val currentMatches = current != null && current.providerId == providerId && current.modelEntryId == entryId &&
                    connectionFingerprint(current) == expectedFingerprint
                if (config == null || !currentMatches) {
                    results += ModelCapabilityProbeResult(kind, "unresolved", System.currentTimeMillis(), 0,
                        if (current == null) ModelCapabilityProbeStatus.UNAVAILABLE else ModelCapabilityProbeStatus.STALE)
                    break
                }
                var result = probe.probe(config, kind, controller)
                // Re-read after HTTP: a late result belongs to its old connection, never to a changed one.
                val after = resolve(providerId, entryId)
                if (after == null || after.providerId != providerId || after.modelEntryId != entryId ||
                    connectionFingerprint(after) != expectedFingerprint) {
                    result = result.copy(status = ModelCapabilityProbeStatus.STALE)
                }
                results += result
                onProgress(results.size, kinds.size)
                if (result.status in setOf(ModelCapabilityProbeStatus.CANCELLED, ModelCapabilityProbeStatus.STALE,
                        ModelCapabilityProbeStatus.AUTH_FAILED, ModelCapabilityProbeStatus.RATE_LIMITED,
                        ModelCapabilityProbeStatus.TIMED_OUT)) break
            }
            ModelCapabilityProbeRecord(expectedFingerprint, results).also { save(providerId, entryId, it) }
        }
        try {
            work.await()
        } catch (cancelled: CancellationException) {
            controller.cancel()
            throw cancelled
        } finally {
            if (!work.isCompleted) controller.cancel()
        }
    }

    private fun save(providerId: String, entryId: String, record: ModelCapabilityProbeRecord) {
        val store = preferences ?: return
        // Bounded last-result cache. No provider source values, exception strings or request data are encoded.
        val editor = store.edit()
        val existing = store.all.keys.filter { it.startsWith("probe_") && it != key(providerId, entryId) }.sorted()
        if (existing.size >= 64) existing.take(existing.size - 63).forEach(editor::remove)
        editor.putString(key(providerId, entryId), json.encodeToString(record)).commit()
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun connectionFingerprint(config: AgentModelClient.ModelConfig): String = sha256(json.encodeToString(config))

        fun visibleResults(record: ModelCapabilityProbeRecord?, currentFingerprint: String?): List<ModelCapabilityProbeResult> =
            record?.results.orEmpty().map { result ->
                if (currentFingerprint == null || record?.fingerprint != currentFingerprint) result.copy(status = ModelCapabilityProbeStatus.STALE)
                else result
            }

        private fun key(providerId: String, entryId: String) = "probe_${sha256("$providerId\u0000$entryId") }"
        private fun sha256(value: String) = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}

/** No ensureDefaults/repairSelection/runtimeConfigFor fallback and no settings mutation. */
private suspend fun strictProbeConfig(providerId: String, entryId: String): AgentModelClient.ModelConfig? =
    ProviderRepository.mutationMutex.withLock {
        if (providerId.isBlank() || entryId.isBlank()) return@withLock null
        val provider = ProviderRepository.providerById(providerId)?.takeIf { it.id == providerId && it.isEnabled }
            ?: return@withLock null
        val model = provider.models.singleOrNull { it.id == entryId && it.isEnabled && it.modelId.isNotBlank() }
            ?: return@withLock null
        RuntimeConfigRepository.buildRuntimeConfig(provider, model).takeIf {
            it.providerId == providerId && it.modelEntryId == entryId && it.model == model.modelId.trim()
        }
    }
