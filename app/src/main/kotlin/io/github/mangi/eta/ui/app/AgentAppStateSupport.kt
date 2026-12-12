package io.github.mangi.eta.ui.app

import android.content.Context
import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferencePolicy
import io.github.mangi.eta.agent.model.AgentFileReferencePromptCodec
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.planning.TaskContinuationRuntime
import io.github.mangi.eta.agent.runtime.AgentExternalArchivePayload
import io.github.mangi.eta.agent.runtime.AgentRunCheckpointStore
import io.github.mangi.eta.agent.runtime.AgentRuntimeWire
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.MessageReferenceUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.UserMessageUi

/** IO-only continuation transaction shared by dispatch and its RunStarted acknowledgement. */
internal class AgentChatContinuationStart(
    private val context: Context,
    private val conversationKey: String,
    private val newRunId: String,
    private val removeCheckpoint: (Context, String) -> Unit = AgentRunCheckpointStore::remove,
) {
    fun prepare(request: AgentRuntimeWire.RunRequest): AgentRuntimeWire.RunRequest? {
        require(request.runId == newRunId)
        return TaskContinuationRuntime.prepareRequest(context, conversationKey, request)
    }

    fun acknowledgeStarted(): Boolean {
        val acknowledged = TaskContinuationRuntime.acknowledgeAfterStart(context, conversationKey, newRunId)
            ?: return false
        // ACK is durable before the original checkpoint is removed; repeat calls finish cleanup safely.
        removeCheckpoint(context, acknowledged.originalRunId)
        return true
    }

    fun releaseStartFailure() {
        TaskContinuationRuntime.releaseAfterStartFailure(context, conversationKey, newRunId)
    }
}

internal data class MessageRevisionImpact(
    val laterTurnCount: Int,
)

internal data class ContentMatchCacheEntry(
    val query: String,
    val state: AgentChatHomeUiState,
    val matches: Boolean,
)

internal fun archiveConversationId(source: String, conversationKey: String): String =
    AgentExternalArchivePayload.conversationId(source, conversationKey)

/** 小布（Breeno）交付来源标识，与 hook 侧的 handoff.source 保持一致。 */
internal const val BREENO_HANDOFF_SOURCE = "breeno"

/** 外部入口来源 → 自动归属的会话分类名；不在此表里的来源保持未分类。 */
internal val externalSourceCategoryNames: Map<String, String> = mapOf(
    BREENO_HANDOFF_SOURCE to "小布",
)

/** 存档中的小布会话标题形态（BreenoHooks.archiveTitle 生成），仅用于给升级前的存量会话补归属。 */
internal fun String.isLegacyBreenoTitle(): Boolean {
    val trimmed = trim()
    return trimmed.startsWith("小布：") || trimmed == "小布对话"
}

internal const val CATEGORY_BACKFILL_PREFS = "eta_conversation_category_backfill"
internal const val CATEGORY_BACKFILL_KEY = "external_source_categories_backfilled_v1"

internal fun agentBooleanForUi(key: String): Boolean {
    return Prefs.isEnabled(key)
}

/** 单条引用最多内联的字数；超出的部分让模型用 conversation_history 去取。 */
internal const val MessageReferenceInlineLimit = 800

/** 一次最多引用几条，避免把上下文塞满。 */
internal const val MessageReferenceLimit = 3

private const val MAX_TITLE_CHARS = 24

internal fun List<PendingImageUi>.toHistoryImages(): List<AgentModelClient.ModelImage> =
    map { image ->
        AgentModelClient.ModelImage(
            reference = image.dataUrl,
            mimeType = image.mimeType,
            bytes = image.dataUrl.length,
            source = image.uri,
        )
    }

internal fun String.imageMimeType(): String =
    takeIf { startsWith("data:") }
        ?.substringAfter("data:")
        ?.substringBefore(';')
        ?.takeIf { it.startsWith("image/") }
        ?: "image/jpeg"

internal fun String.defaultConversationTitle(): String =
    lineSequence().firstOrNull().orEmpty().trim().take(MAX_TITLE_CHARS)

internal fun defaultConversationTitle(
    request: String,
    references: List<AgentFileReference>,
): String = AgentFileReferencePolicy
    .titleSource(request, references)
    .defaultConversationTitle()

internal fun String.defaultConversationTitleFromMessage(): String {
    val parsed = AgentFileReferencePromptCodec.parse(this)
    return defaultConversationTitle(parsed.request, parsed.references)
}

internal fun buildMessageReferenceBlock(
    references: List<MessageReferenceUi>,
    messages: List<AgentChatMessageUi>,
): String {
    if (references.isEmpty()) return ""
    val builder = StringBuilder()
    references.forEach { reference ->
        val text = messages.firstOrNull { it.id == reference.messageId }?.let { message ->
            when (message) {
                is UserMessageUi -> message.content
                is AgentMessageUi -> message.content
                else -> null
            }
        }?.trim().orEmpty()
        if (text.isEmpty()) return@forEach
        val clipped = if (text.length <= MessageReferenceInlineLimit) {
            text
        } else {
            text.take(MessageReferenceInlineLimit).trimEnd() + "…"
        }
        builder.append("[引用 #").append(reference.sequence)
            .append(if (reference.fromUser) " · 我" else " · Eta")
            .append("]「").append(clipped).append("」\n")
    }
    if (builder.isEmpty()) return ""
    // 被引用内容可能已经被上下文压缩摘掉了，给模型一条回到原文的路。
    builder.append("（引用的原文可能已被摘要，需要更多上下文时可用 conversation_history 按关键词检索）\n")
    return builder.toString()
}
