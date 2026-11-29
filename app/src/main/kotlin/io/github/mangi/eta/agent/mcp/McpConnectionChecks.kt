package io.github.mangi.eta.agent.mcp

import android.content.Context
import io.github.mangi.eta.data.repository.McpDiscoverySource
import io.github.mangi.eta.data.repository.McpServerRepository
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Process-owned checks continue across navigation; cancel closes the actual OkHttp call. */
internal class McpConnectionChecks internal constructor(
    context: Context,
    private val sourceLookup: suspend (String) -> McpDiscoverySource = McpServerRepository::discoverySource,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val preferences = context.applicationContext.getSharedPreferences("eta_mcp_health_v1", Context.MODE_PRIVATE)
    val journal = McpHealthJournal(readRecords(), ::persistRecords)
    val records get() = journal.records
    private class Active {
        @Volatile var client: McpHttpClient? = null
        @Volatile var cancelled = false
        @Volatile var attemptId: String? = null
        lateinit var job: Job
    }
    private val active = ConcurrentHashMap<String, Active>()
    private val mutableEmptyCatalogs = MutableStateFlow<Map<String, McpEmptyCatalogException>>(emptyMap())
    val emptyCatalogs: StateFlow<Map<String, McpEmptyCatalogException>> = mutableEmptyCatalogs

    init { persistRecords(journal.records.value) }

    @Synchronized
    fun start(serverId: String, operation: McpHealthOperation): Boolean {
        if (active.containsKey(serverId)) return false
        val task = Active()
        val attempt = journal.beginLookup(serverId, operation)
        task.attemptId = attempt.id
        clearEmptyCatalog(serverId)
        task.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val source = sourceLookup(serverId)
                currentCoroutineContext().ensureActive()
                journal.bindConnection(serverId, attempt.id, mcpHealthConnectionKey(source.server, source.bearerToken))
                val observer = McpDiscoveryObserver { stage, status -> journal.stage(serverId, attempt.id, stage, status) }
                val onClient: (McpHttpClient) -> Unit = { client ->
                    task.client = client
                    if (task.cancelled) client.close()
                }
                var emptyCatalog: McpEmptyCatalogException? = null
                val result = try {
                    if (operation == McpHealthOperation.TEST) {
                        McpServerManager.discover(source.server, source.bearerToken, allowEmptyCatalog = true,
                            discoveryIdentity = source.identity, observer = observer, clientReady = onClient)
                    } else {
                        McpServerManager.refresh(serverId, observer = observer, clientReady = onClient, capturedSource = source)
                    }
                } catch (empty: McpEmptyCatalogException) {
                    emptyCatalog = empty
                    empty.pending
                }
                currentCoroutineContext().ensureActive()
                McpServerRepository.withCurrentDiscoverySource(serverId) { current ->
                    // Keep validation and publication in the settings mutation boundary, including ABA changes.
                    synchronized(this@McpConnectionChecks) {
                        if (active[serverId] === task && !task.cancelled && task.job.isActive) {
                            val record = journal.records.value[serverId]
                            if (record?.latest?.id == attempt.id && record.latest.running) {
                                if (!source.identity.sameConnectionAs(current.identity) || record.stale) {
                                    clearEmptyCatalog(serverId)
                                    journal.invalidate(serverId)
                                    journal.finish(serverId, attempt.id, McpHealthStatus.INTERRUPTED)
                                } else {
                                    emptyCatalog?.let { setEmptyCatalog(serverId, it) }
                                    journal.finish(serverId, attempt.id, McpHealthStatus.PASSED,
                                        protocolVersion = result.lastProtocolVersion, toolCount = result.tools.size)
                                }
                            }
                        }
                    }
                }
            } catch (failure: Throwable) {
                val cancelled = task.cancelled || failure is CancellationException || !task.job.isActive
                journal.finish(serverId, attempt.id,
                    if (cancelled) McpHealthStatus.CANCELLED else McpHealthStatus.FAILED,
                    failureKind = if (cancelled) null else classifyFailure(failure))
            } finally {
                task.client?.close()
                active.remove(serverId, task)
            }
        }
        active[serverId] = task
        task.job.invokeOnCompletion { failure ->
            // A scope can be cancelled before the lazy body enters its try/finally.
            if (failure is CancellationException) journal.finish(serverId, attempt.id, McpHealthStatus.CANCELLED)
            active.remove(serverId, task)
        }
        task.job.start()
        return true
    }

    @Synchronized
    fun cancel(serverId: String) {
        val task = active[serverId] ?: return
        task.cancelled = true
        task.attemptId?.let { journal.finish(serverId, it, McpHealthStatus.CANCELLED) }
        task.client?.close()
        task.job.cancel()
        active.remove(serverId, task)
    }

    suspend fun reconcile(serverId: String) {
        val source = runCatching { McpServerRepository.discoverySource(serverId) }.getOrNull() ?: return
        journal.reconcile(serverId, mcpHealthConnectionKey(source.server, source.bearerToken))
    }

    fun invalidate(serverId: String) { journal.invalidate(serverId) }

    @Synchronized
    private fun setEmptyCatalog(serverId: String, empty: McpEmptyCatalogException) {
        mutableEmptyCatalogs.value = mutableEmptyCatalogs.value + (serverId to empty)
    }

    @Synchronized
    fun clearEmptyCatalog(serverId: String) { mutableEmptyCatalogs.value = mutableEmptyCatalogs.value - serverId }

    fun forget(serverId: String) { cancel(serverId); clearEmptyCatalog(serverId); journal.remove(serverId) }

    private fun persistRecords(records: Map<String, McpHealthRecord>) {
        // This store has no fields for endpoint, credentials, names, descriptions or remote errors.
        val json = JSONObject()
        records.forEach { (id, record) -> json.put(id, JSONObject()
            .put("latest", record.latest.json()).put("success", record.lastSuccess?.json())
            .put("failure", record.lastFailure?.json()).put("stale", record.stale)) }
        preferences.edit().putString("records", json.toString()).apply()
    }

    private fun readRecords(): Map<String, McpHealthRecord> = runCatching {
        val root = JSONObject(preferences.getString("records", "{}").orEmpty())
        buildMap {
            root.keys().forEach { id ->
                runCatching {
                    val value = root.getJSONObject(id)
                    put(id, McpHealthRecord(value.getJSONObject("latest").attempt(),
                        value.optJSONObject("success")?.attempt(), value.optJSONObject("failure")?.attempt(),
                        value.optBoolean("stale")))
                }
            }
        }
    }.getOrDefault(emptyMap())

    private fun McpHealthAttempt.json(): JSONObject = JSONObject()
        .put("id", id).put("key", connectionKey).put("operation", operation.name)
        .put("start", startedAt).put("end", endedAt).put("status", status.name)
        .put("kind", failureKind?.name).put("stage", failureStage?.name)
        .put("protocol", protocolVersion).put("count", toolCount)
        .put("phases", JSONArray().also { array -> phases.forEach { phase -> array.put(JSONObject()
            .put("stage", phase.stage.name).put("status", phase.status.name)
            .put("start", phase.startedAt).put("end", phase.endedAt)) } })

    private fun JSONObject.attempt() = McpHealthAttempt(
        id = getString("id"), connectionKey = getString("key"),
        operation = McpHealthOperation.valueOf(getString("operation")), startedAt = getLong("start"),
        endedAt = if (has("end")) getLong("end") else null,
        status = McpHealthStatus.valueOf(getString("status")),
        failureKind = optString("kind").takeIf(String::isNotBlank)?.let(McpFailureKind::valueOf),
        failureStage = optString("stage").takeIf(String::isNotBlank)?.let(McpHealthStage::valueOf),
        protocolVersion = optString("protocol").takeIf(String::isNotBlank),
        toolCount = if (has("count")) getInt("count") else null,
        phases = getJSONArray("phases").let { array -> (0 until array.length()).map { index ->
            val phase = array.getJSONObject(index)
            McpHealthPhase(McpHealthStage.valueOf(phase.getString("stage")),
                McpHealthStatus.valueOf(phase.getString("status")), phase.getLong("start"),
                if (phase.has("end")) phase.getLong("end") else null)
        } },
    )

    companion object {
        @Volatile private var instance: McpConnectionChecks? = null
        fun get(context: Context): McpConnectionChecks = instance ?: synchronized(this) {
            instance ?: McpConnectionChecks(context).also { instance = it }
        }
    }
}
