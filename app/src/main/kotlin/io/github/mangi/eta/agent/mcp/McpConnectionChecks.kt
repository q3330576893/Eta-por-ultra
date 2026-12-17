package io.github.mangi.eta.agent.mcp

import android.content.Context
import io.github.mangi.eta.agent.mcp.auth.McpOAuthCoordinator
import io.github.mangi.eta.agent.mcp.auth.OAuthRefresher
import io.github.mangi.eta.data.model.McpAuthorizationType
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
    /** 401 之后的令牌续期入口；运行时绑定到 [McpOAuthCoordinator]，测试可以注入替身。 */
    private val oauthRefresher: OAuthRefresher = McpOAuthCoordinator.refresher(context),
) {
    private val authRetry = McpAuthRetry(oauthRefresher)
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
                var source = sourceLookup(serverId)
                currentCoroutineContext().ensureActive()
                journal.bindConnection(serverId, attempt.id, mcpHealthConnectionKey(source.server, source.bearerToken))
                val observer = McpDiscoveryObserver { stage, status -> journal.stage(serverId, attempt.id, stage, status) }
                val onClient: (McpHttpClient) -> Unit = { client ->
                    task.client = client
                    if (task.cancelled) client.close()
                }
                var emptyCatalog: McpEmptyCatalogException? = null
                val result = try {
                    authRetry.run(
                        source = source,
                        // 新令牌只能从仓库重新读：identity 与连接 version 必须跟着一起换，
                        // 否则下面的发布阶段会把「自己刚续期出来的结果」判成配置已变更而丢弃。
                        reload = { sourceLookup(serverId) },
                        onRetrySource = { refreshed ->
                            source = refreshed
                            journal.bindConnection(serverId, attempt.id,
                                mcpHealthConnectionKey(refreshed.server, refreshed.bearerToken))
                        },
                    ) { attemptSource ->
                        if (operation == McpHealthOperation.TEST) {
                            McpServerManager.discover(attemptSource.server, attemptSource.bearerToken,
                                allowEmptyCatalog = true, discoveryIdentity = attemptSource.identity,
                                observer = observer, clientReady = onClient)
                        } else {
                            McpServerManager.refresh(serverId, observer = observer,
                                clientReady = onClient, capturedSource = attemptSource)
                        }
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

/**
 * 认证失败后的一次性自愈，供 [McpConnectionChecks] 的连接 / 发现路径复用。
 *
 * 只有两个条件同时成立才动手：失败类别是 [McpFailureKind.AUTHENTICATION]，且服务器声明
 * `authorizationType == oauth`（静态 Bearer Token 无法刷新，重试只会再吃一次 401）。
 * 动作固定为「强制刷新令牌 → 重新读连接源 → 重试一次」，没有循环，因此不会无限重试。
 *
 * 刷新失败、重新读源失败都以**最初那次失败**为准原样抛出：失败分类与提示文案不变，
 * 用户看到的仍然是「请检查 Bearer Token」，而不是被续期失败盖掉的第二种原因。
 * 依赖只有 [OAuthRefresher]，所以本类可以脱离 Android 在纯 JVM 上测试。
 */
internal class McpAuthRetry(private val refresher: OAuthRefresher) {

    suspend fun <T> run(
        source: McpDiscoverySource,
        reload: suspend () -> McpDiscoverySource,
        onRetrySource: (McpDiscoverySource) -> Unit = {},
        attempt: suspend (McpDiscoverySource) -> T,
    ): T = try {
        attempt(source)
    } catch (failure: Throwable) {
        if (failure is CancellationException) throw failure
        val recoverable = classifyFailure(failure) == McpFailureKind.AUTHENTICATION &&
            source.server.authorizationType == McpAuthorizationType.OAUTH
        if (!recoverable) throw failure
        if (!refresher.refreshNow(source.server)) throw failure
        val refreshed = try {
            reload()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // 拿不到新连接源就等于这次自愈没成功，原始 401 才是用户该看到的原因。
            throw failure
        }
        onRetrySource(refreshed)
        attempt(refreshed)
    }
}
