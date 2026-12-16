package io.github.mangi.eta.ui.components.chat

import io.github.mangi.eta.agent.model.AgentModelClient

/**
 * 兼容升级前已压缩的历史会话：升级前落库的压缩通知没有 [io.github.mangi.eta.ui.model.SystemNoticeMessageUi.summaryText]，
 * 胶囊点不开。这里从当前会话持久历史里的 `_eta_context_summary=true` 消息反查摘要正文，
 * 让老记录点开也能看到内容。本地历史消息没有 archiveId 字段，改按覆盖轮次索引，
 * 未标记轮次的旧通知回退到最新一条摘要。
 */
internal data class CompactionHistoryEntry(
    val summaryText: String,
    val coveredUserTurns: Int,
)

internal data class CompactionHistoryIndex(
    val byCoveredTurns: Map<Int, CompactionHistoryEntry> = emptyMap(),
    val latest: CompactionHistoryEntry? = null,
) {
    /**
     * 按通知携带的覆盖轮次取摘要；轮次缺失或无精确匹配时回退到最新一条。
     * 与上游 v4.5.0 的 latestFallback 语义一致：多次压缩的旧会话只有最后一条能精确回看。
     */
    fun resolve(coveredUserTurns: Int?): CompactionHistoryEntry? = when {
        coveredUserTurns != null && coveredUserTurns > 0 -> byCoveredTurns[coveredUserTurns] ?: latest
        else -> latest
    }

    companion object {
        val Empty = CompactionHistoryIndex()
    }
}

/**
 * 从会话历史反查压缩摘要：收集 `_eta_context_summary=true` 消息的摘要正文，
 * 按覆盖轮次建索引并记录最新一条，供压缩胶囊在 summaryText 缺失时回退展示。
 */
internal fun extractCompactionHistorySummaries(
    history: List<AgentModelClient.ConversationMessage>,
): CompactionHistoryIndex {
    if (history.isEmpty()) return CompactionHistoryIndex.Empty
    val byCoveredTurns = linkedMapOf<Int, CompactionHistoryEntry>()
    var latest: CompactionHistoryEntry? = null
    history.forEach { message ->
        if (!message.contextSummary) return@forEach
        val body = stripCompactionMachineHeader(message.content)
        if (body.isBlank()) return@forEach
        val turns = message.compactedUserTurns
        val entry = CompactionHistoryEntry(summaryText = body, coveredUserTurns = turns)
        if (turns > 0) byCoveredTurns[turns] = entry
        latest = entry
    }
    return CompactionHistoryIndex(byCoveredTurns = byCoveredTurns, latest = latest)
}

/**
 * 剥离注入给模型阅读的「[Eta 上下文摘要…]」机器头，只留可读摘要正文。
 * 与 [io.github.mangi.eta.agent.model.AgentContextSession] 的 summaryTextOf 提取方式一致。
 */
internal fun stripCompactionMachineHeader(content: String): String {
    val trimmed = content.trim()
    if (!trimmed.startsWith(COMPACTION_HEADER_PREFIX)) return trimmed
    return trimmed.substringAfter('\n', trimmed).trim()
}

private const val COMPACTION_HEADER_PREFIX = "[Eta 上下文摘要"
