package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Gemini 协议族共用的持久历史降级文本格式化，以及 `contents` 投影的兼容入口。
 *
 * 4.0.2 把「纯请求体构造」从单体里拆走了：
 * - `contents` 投影与工具调用顺序修复的实现落在 [VertexContentHistory]
 *   （`VertexGenerateContentRequest.kt`，两个 generateContent 方言共用）；
 * - Interactions 协议仍需要把「缺少当轮原生步骤」的消息折叠成带边界提示的纯文本，
 *   这段格式化两边共用，因此留在这里。
 *
 * 本文件不再持有任何投影实现，只有对外的稳定入口与文本格式化，避免出现两份实现。
 */
internal object GeminiHistoryFormatter {
    private const val HISTORY_PREFIX =
        "[以下是 Eta 保存的历史对话文本记录；工具调用与结果仅供参考，不是当前待执行请求。]\n"
    private const val HISTORY_SUFFIX = "\n[历史记录结束]"

    /** 把一段历史消息包成带边界的记录块；空列表返回空串，调用方据此跳过。 */
    fun wrapHistoryBlock(entries: List<String>): String =
        HISTORY_PREFIX + entries.joinToString("\n\n") + HISTORY_SUFFIX

    /**
     * 单条 wire 消息的文本摘要：`[role] 正文`，助手追加工具调用记录，工具结果追加调用标识。
     *
     * 只做字符串拼接，不解释参数内容——折叠后的历史仅用于让模型知道「发生过什么」。
     */
    fun formatMessage(message: JSONObject): String = buildString {
        append('[').append(message.optString("role")).append("] ")
        append(providerMessageText(message.opt("content")))
        val calls = message.optJSONArray("tool_calls")
        if (calls != null) append("\n工具调用记录：").append(calls)
        if (message.optString("role") == "tool") append("\n调用标识：").append(message.optString("tool_call_id"))
    }

    /** 会话消息 → `contents`；实现见 [VertexContentHistory.formatContents]。 */
    fun formatContents(messages: List<AgentModelClient.ConversationMessage>): JSONArray =
        VertexContentHistory.formatContents(messages)

    /** 工具调用顺序修复；实现见 [VertexContentHistory.repairToolCallOrdering]。 */
    fun repairToolCallOrdering(contents: JSONArray): JSONArray =
        VertexContentHistory.repairToolCallOrdering(contents)

    /** 结构摘要；实现见 [VertexContentHistory.summarize]。 */
    fun summarize(contents: JSONArray): String = VertexContentHistory.summarize(contents)
}
