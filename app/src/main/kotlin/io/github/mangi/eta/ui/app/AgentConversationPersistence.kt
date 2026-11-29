package io.github.mangi.eta.ui.app

import android.content.Context
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.roleplay.RoleplayBinding
import io.github.mangi.eta.agent.roleplay.RoleplayMessageState
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 只在事务提交后推进保存基线，不持有输入草稿、待发送图片等临时 UI 状态。 */
internal class AgentConversationPersistence(initial: AgentConversationStore.Snapshot? = null) {
    private val mutex = Mutex()
    private val stateLock = Any()
    private var hydrationVersion = 0L
    private val hydrationVersions = mutableMapOf<String, Long>()
    private var pendingRewriteIds = initial?.unalignedConversationIds.orEmpty()
    // Repairs stay outside the baseline; the store separately guards placeholder content.
    private var saved = initial?.let { snapshot -> project(snapshot) - pendingRewriteIds }.orEmpty()

    private data class SaveBaseline(
        val content: Map<String, Content>,
        val pendingRewriteIds: Set<String>,
        val hydrationVersions: Map<String, Long>,
    )

    data class PreparedSnapshot internal constructor(
        val snapshot: AgentConversationStore.Snapshot,
        internal val hydrationVersions: Map<String, Long>,
    )

    /** Capture on the content-owning thread before this snapshot waits behind an earlier save. */
    fun prepare(snapshot: AgentConversationStore.Snapshot): PreparedSnapshot = synchronized(stateLock) {
        PreparedSnapshot(snapshot, hydrationVersions.toMap())
    }

    suspend fun save(
        context: Context,
        snapshot: AgentConversationStore.Snapshot,
        categoryIds: Map<String, String>? = null,
    ) = save(context, prepare(snapshot), categoryIds)

    suspend fun save(
        context: Context,
        prepared: PreparedSnapshot,
        /** 见 [AgentConversationStore.saveChanges]：null 表示本次不改归属。 */
        categoryIds: Map<String, String>? = null,
    ) = mutex.withLock {
        val snapshot = prepared.snapshot
        val current = project(snapshot)
        val baseline = synchronized(stateLock) {
            SaveBaseline(saved - pendingRewriteIds, pendingRewriteIds, hydrationVersions.toMap())
        }
        val supersededIds = current.keys.filter { id ->
            prepared.hydrationVersions[id] != baseline.hydrationVersions[id]
        }.toSet()
        val partialIds = snapshot.partiallyLoadedConversationIds + supersededIds
        AgentConversationStore.saveChanges(
            context = context,
            selectedConversationId = snapshot.selectedConversationId,
            current = current,
            previous = baseline.content,
            partiallyLoadedConversationIds = partialIds,
            categoryIds = categoryIds,
        )
        synchronized(stateLock) {
            val unchanged = (saved.keys + current.keys + pendingRewriteIds).filter { id ->
                id !in supersededIds && hydrationVersions[id] == baseline.hydrationVersions[id]
            }.toSet()
            val committed = current.keys - partialIds
            // A hydration that completed during this transaction belongs to the next save.
            pendingRewriteIds = (pendingRewriteIds - (committed intersect unchanged intersect baseline.pendingRewriteIds)) +
                (committed - unchanged)
            saved = (saved - unchanged) + current.filterKeys { id ->
                id in unchanged && id !in pendingRewriteIds
            }
            // Even a superseded/placeholder snapshot committed its metadata. Retain the
            // latest hydrated body, but compare the next save with what actually reached DB.
            saved = saved.mapValues { (id, body) ->
                current[id]?.let { body.withMetadataFrom(it) } ?: body
            } - pendingRewriteIds
        }
    }

    /** Hydration changes the body baseline; only successful transactions commit metadata. */
    fun markLoaded(
        conversationId: String,
        state: AgentChatHomeUiState,
        title: String,
        updatedAt: Long,
        requiresRewrite: Boolean = false,
    ) = synchronized(stateLock) {
        hydrationVersions[conversationId] = ++hydrationVersion
        val committed = saved[conversationId]
        if (requiresRewrite || committed == null) pendingRewriteIds = pendingRewriteIds + conversationId
        saved = if (conversationId in pendingRewriteIds) saved - conversationId
            else saved + (conversationId to Content(state, title, updatedAt).withMetadataFrom(committed!!))
    }

    /** 会话被删除：解除占位保护，让保存路径真正删掉这一行。 */
    fun markDropped(conversationId: String) = synchronized(stateLock) {
        hydrationVersions[conversationId] = ++hydrationVersion
        pendingRewriteIds = pendingRewriteIds - conversationId
        saved = saved - conversationId
    }

    private fun project(snapshot: AgentConversationStore.Snapshot): Map<String, Content> =
        snapshot.conversationsById.mapValues { (id, state) ->
            Content(state, snapshot.titles[id].orEmpty(), snapshot.updatedAt[id] ?: 0L)
        }

    internal data class Content(
        val title: String,
        val updatedAt: Long,
        val reasoningEffort: ReasoningEffort,
        val appliedRuntimeRunIds: List<String>,
        val roleplay: RoleplayBinding?,
        val roleplayMessages: RoleplayMessageState,
        val modelId: String?,
        val messages: List<AgentChatMessageUi>,
        val history: List<AgentModelClient.ConversationMessage>,
        val journal: List<AgentModelClient.ConversationMessage>,
        val lastModelUsage: io.github.mangi.eta.ui.model.TokenUsageUi?,
    ) {
        constructor(state: AgentChatHomeUiState, title: String, updatedAt: Long) : this(
            title, updatedAt, state.reasoningEffort, state.appliedRuntimeRunIds,
            state.roleplay, if (state.roleplay == null) RoleplayMessageState() else state.roleplayMessages,
            state.modelId, state.messages, state.history, state.journal.ifEmpty { state.history },
            state.lastModelUsage,
        )

        fun withMetadataFrom(other: Content): Content = copy(
            title = other.title,
            updatedAt = other.updatedAt,
            reasoningEffort = other.reasoningEffort,
            appliedRuntimeRunIds = other.appliedRuntimeRunIds,
            roleplay = other.roleplay,
            roleplayMessages = other.roleplayMessages,
            modelId = other.modelId,
            lastModelUsage = other.lastModelUsage,
        )

        fun sameMetadata(other: Content): Boolean =
            title == other.title && updatedAt == other.updatedAt && reasoningEffort == other.reasoningEffort &&
                appliedRuntimeRunIds == other.appliedRuntimeRunIds && roleplay == other.roleplay &&
                roleplayMessages == other.roleplayMessages && modelId == other.modelId && lastModelUsage == other.lastModelUsage
    }
}
