package io.github.mangi.eta.ui.app

import io.github.mangi.eta.ui.model.AgentChatMessageUi

/**
 * 会话摘要投影缓存。
 *
 * [AgentAppState.refreshConversationSummaries] 在流式回答期间约每 80ms 触发一次，
 * 且每个会话都要重算两件不便宜的事：把最后一条用户消息按结构化块解析一遍
 * （[io.github.mangi.eta.agent.model.AgentFileReferencePromptCodec.parse] 会切分、去技能块），
 * 以及格式化时间标签（[ConversationTimeLabels.label] 每次都要开 SimpleDateFormat 与日期对象）。
 *
 * 缓存只在「输入真的变了」时失效：
 * - 预览按最后一条消息的**实例**判断。消息是不可变数据类，流式增量每次都换新实例，
 *   因此实例相同即内容相同，用 `===` 比对比算哈希更准也更省。
 * - 时间标签按 (updatedAt, isStreaming, stateKey) 判断。`stateKey` 由调用方把当天日期、
 *   12/24 小时制与系统语言合成，跨过零点或用户改了这些设置时措辞与格式都会重算，
 *   不会把昨天的时间一直显示成今天，也不会停在旧的小时制/语言格式。
 *
 * 会话被删除后由 [retainOnly] 清掉对应条目，缓存不会随会话数无限增长。
 */
internal class ConversationSummaryProjection {

    private class PreviewEntry(val message: AgentChatMessageUi, val value: String)

    private class LabelEntry(
        val updatedAt: Long,
        val isStreaming: Boolean,
        val stateKey: String,
        val value: String,
    )

    private val previews = HashMap<String, PreviewEntry>()
    private val labels = HashMap<String, LabelEntry>()

    /** 取会话预览；同一个消息实例直接复用上次结果，否则重新计算并写入缓存。 */
    fun preview(
        conversationId: String,
        message: AgentChatMessageUi?,
        compute: () -> String,
    ): String {
        // 没有消息时预览来自占位快照（conversationPreviews），它与消息实例无关、
        // 会随快照载入独立变化，因此这种情况不缓存，直接按当前值计算。
        if (message == null) return compute()
        val cached = previews[conversationId]
        if (cached != null && cached.message === message) return cached.value
        val value = compute()
        previews[conversationId] = PreviewEntry(message, value)
        return value
    }

    /** 取会话时间标签；时间戳、流式状态与展示环境都没变时复用上次结果。 */
    fun timeLabel(
        conversationId: String,
        updatedAt: Long,
        isStreaming: Boolean,
        stateKey: String,
        compute: () -> String,
    ): String {
        val cached = labels[conversationId]
        if (cached != null &&
            cached.updatedAt == updatedAt &&
            cached.isStreaming == isStreaming &&
            cached.stateKey == stateKey
        ) {
            return cached.value
        }
        val value = compute()
        labels[conversationId] = LabelEntry(updatedAt, isStreaming, stateKey, value)
        return value
    }

    /** 只保留仍然存在的会话；删除会话后不留下悬空条目。 */
    fun retainOnly(conversationIds: Collection<String>) {
        val live = conversationIds.toSet()
        previews.keys.retainAll(live)
        labels.keys.retainAll(live)
    }

    /** 供测试断言缓存规模，运行期不读。 */
    internal fun cachedPreviewCount(): Int = previews.size

    internal fun cachedTimeLabelCount(): Int = labels.size
}
