package io.github.mangi.eta.agent.mcp

import io.github.mangi.eta.data.model.McpServerSetting
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal enum class McpHealthStage { ENDPOINT, AUTHENTICATION, INITIALIZE, TOOLS_LIST }
internal enum class McpHealthStatus { RUNNING, PASSED, SKIPPED, FAILED, CANCELLED, INTERRUPTED }
internal enum class McpHealthOperation { TEST, REFRESH }

/** Events contain classifications only: never URLs, headers, response bodies or exception messages. */
internal fun interface McpDiscoveryObserver {
    fun stage(stage: McpHealthStage, status: McpHealthStatus)
}

internal data class McpHealthPhase(
    val stage: McpHealthStage,
    val status: McpHealthStatus,
    val startedAt: Long,
    val endedAt: Long? = null,
) {
    val durationMs: Long? get() = endedAt?.let { (it - startedAt).coerceAtLeast(0) }
}

internal data class McpHealthAttempt(
    val id: String,
    val connectionKey: String,
    val operation: McpHealthOperation,
    val startedAt: Long,
    val endedAt: Long? = null,
    val status: McpHealthStatus = McpHealthStatus.RUNNING,
    val phases: List<McpHealthPhase> = emptyList(),
    val failureKind: McpFailureKind? = null,
    val failureStage: McpHealthStage? = null,
    val protocolVersion: String? = null,
    val toolCount: Int? = null,
) {
    val durationMs: Long? get() = endedAt?.let { (it - startedAt).coerceAtLeast(0) }
    val running: Boolean get() = status == McpHealthStatus.RUNNING
}

internal data class McpHealthRecord(
    val latest: McpHealthAttempt,
    val lastSuccess: McpHealthAttempt? = null,
    val lastFailure: McpHealthAttempt? = null,
    val stale: Boolean = false,
)

/** Pure state machine. Attempt IDs fence late callbacks, cancellation and superseded results. */
internal class McpHealthJournal(
    initial: Map<String, McpHealthRecord> = emptyMap(),
    private val persist: (Map<String, McpHealthRecord>) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutableRecords = MutableStateFlow(initial.mapValues { (_, record) ->
        if (record.latest.running) record.copy(latest = terminal(record.latest, McpHealthStatus.INTERRUPTED))
        else record
    })
    val records: StateFlow<Map<String, McpHealthRecord>> = mutableRecords

    @Synchronized
    fun begin(serverId: String, connectionKey: String, operation: McpHealthOperation): McpHealthAttempt {
        val old = mutableRecords.value[serverId]
        check(old?.latest?.running != true) { "MCP connection check already running" }
        val attempt = McpHealthAttempt(UUID.randomUUID().toString(), connectionKey, operation, clock())
        val sameConnection = old?.latest?.connectionKey == connectionKey && !old.stale
        put(serverId, McpHealthRecord(attempt,
            old?.lastSuccess?.takeIf { sameConnection }, old?.lastFailure?.takeIf { sameConnection }))
        return attempt
    }

    /** Publish this attempt before source lookup; an empty key means no source has been resolved yet. */
    @Synchronized
    fun beginLookup(serverId: String, operation: McpHealthOperation): McpHealthAttempt =
        begin(serverId, mutableRecords.value[serverId]?.latest?.connectionKey.orEmpty(), operation)

    @Synchronized
    fun bindConnection(serverId: String, attemptId: String, connectionKey: String) {
        val record = current(serverId, attemptId) ?: return
        val sameConnection = record.latest.connectionKey == connectionKey && !record.stale
        put(serverId, record.copy(
            latest = record.latest.copy(connectionKey = connectionKey),
            lastSuccess = record.lastSuccess?.takeIf { sameConnection },
            lastFailure = record.lastFailure?.takeIf { sameConnection },
        ))
    }

    @Synchronized
    fun stage(serverId: String, attemptId: String, stage: McpHealthStage, status: McpHealthStatus) {
        val record = current(serverId, attemptId) ?: return
        val phases = record.latest.phases.toMutableList()
        val index = phases.indexOfLast { it.stage == stage && it.status == McpHealthStatus.RUNNING }
        val now = clock()
        if (status == McpHealthStatus.RUNNING && index >= 0) return
        if (index >= 0) phases[index] = phases[index].copy(status = status, endedAt = now)
        else phases += McpHealthPhase(stage, status, now, now.takeUnless { status == McpHealthStatus.RUNNING })
        put(serverId, record.copy(latest = record.latest.copy(phases = phases.takeLast(24))))
    }

    @Synchronized
    fun finish(
        serverId: String,
        attemptId: String,
        status: McpHealthStatus,
        failureKind: McpFailureKind? = null,
        protocolVersion: String? = null,
        toolCount: Int? = null,
    ) {
        require(status != McpHealthStatus.RUNNING)
        val record = current(serverId, attemptId) ?: return
        val latest = terminal(record.latest, status).copy(
            failureKind = failureKind,
            failureStage = if (status != McpHealthStatus.FAILED) null else when (failureKind) {
                McpFailureKind.AUTHENTICATION -> McpHealthStage.AUTHENTICATION
                McpFailureKind.NETWORK_UNREACHABLE, McpFailureKind.TLS_FAILURE -> McpHealthStage.ENDPOINT
                else -> record.latest.phases.lastOrNull { it.status == McpHealthStatus.FAILED }?.stage
                    ?: record.latest.phases.lastOrNull { it.status == McpHealthStatus.RUNNING }?.stage
            },
            // Only the protocol shape is retained, including unknown date versions negotiated by legacy.
            protocolVersion = protocolVersion?.takeIf { it.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) },
            toolCount = toolCount?.coerceAtLeast(0),
        )
        put(serverId, record.copy(
            latest = latest,
            lastSuccess = latest.takeIf { status == McpHealthStatus.PASSED } ?: record.lastSuccess,
            lastFailure = latest.takeIf { status == McpHealthStatus.FAILED } ?: record.lastFailure,
        ))
    }

    @Synchronized
    fun reconcile(serverId: String, connectionKey: String) {
        val record = mutableRecords.value[serverId] ?: return
        if (record.latest.connectionKey != connectionKey && !record.stale) put(serverId, record.copy(stale = true))
    }

    @Synchronized
    fun invalidate(serverId: String) {
        val record = mutableRecords.value[serverId] ?: return
        if (!record.stale) put(serverId, record.copy(stale = true))
    }

    @Synchronized
    fun remove(serverId: String) {
        mutableRecords.value = mutableRecords.value - serverId
        persist(mutableRecords.value)
    }

    private fun current(serverId: String, attemptId: String): McpHealthRecord? =
        mutableRecords.value[serverId]?.takeIf { it.latest.id == attemptId && it.latest.running }

    private fun terminal(attempt: McpHealthAttempt, status: McpHealthStatus): McpHealthAttempt {
        val now = clock()
        return attempt.copy(status = status, endedAt = now, phases = attempt.phases.map {
            if (it.status == McpHealthStatus.RUNNING) it.copy(status = status, endedAt = now) else it
        })
    }

    private fun put(serverId: String, record: McpHealthRecord) {
        mutableRecords.value = mutableRecords.value + (serverId to record)
        persist(mutableRecords.value)
    }
}

/** Length-delimited connection fields + secret digest; no plaintext identifier leaves this function. */
internal fun mcpHealthConnectionKey(server: McpServerSetting, token: String?): String {
    val fields = listOf(server.url.trim(), server.protocolMode, server.authorizationType, token.orEmpty().trim())
    val encoded = fields.joinToString("") { "${it.length}:$it" }
    return MessageDigest.getInstance("SHA-256").digest(encoded.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
