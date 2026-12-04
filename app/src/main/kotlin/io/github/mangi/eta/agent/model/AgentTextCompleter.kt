package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.core.AndroidAgentLogger
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一次性文本补全：把「system + user」直接发给当前模型取一段文本，不经 AgentLoop、不带工具。
 *
 * 用于翻译这类「把模型当纯函数用」的场景。`provider.complete` 是阻塞调用，
 * 调用方需要自己包一层 [withContext] 切到 IO。
 */
internal class AgentTextCompleter(
    private val config: AgentModelClient.ModelConfig,
    private val provider: AgentProviderClient = ProviderClientFactory.getClient(config),
) {
    suspend fun completeText(systemPrompt: String, userText: String, maxChars: Int): String {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))
            .put(AgentConversationCodec.userTextMessage(userText))
        val response = try {
            provider.complete(
                ProviderRequest(config, messages, JSONArray(), purpose = ProviderRequestPurpose.REPLY_REWRITE),
                AgentRunController(),
            )
        } catch (error: Exception) {
            AndroidAgentLogger.warn("一次性文本补全失败 type=${error.javaClass.simpleName} msg=${error.message}")
            throw error
        }
        val text = extractAssistantText(response.assistantMessage).trim()
        return text.takeUnless { it.isBlank() || it == "null" || it.length > maxChars }
            ?: throw IllegalStateException("模型未返回有效文本")
    }

    /** 不同家协议字段不一：content 字符串优先，其次 output/text 数组，最后整体转字符串。 */
    private fun extractAssistantText(message: JSONObject): String {
        message.optString("content").takeIf { it.isNotBlank() }?.let { return it }
        listOf("output", "text").forEach { field ->
            message.optJSONArray(field)?.let { array ->
                val parts = ArrayList<String>(array.length())
                for (index in 0 until array.length()) {
                    val item = array.opt(index)
                    parts.add(
                        when (item) {
                            is JSONObject -> item.optString("text").ifBlank { item.toString() }
                            is String -> item
                            else -> item.toString()
                        },
                    )
                }
                parts.joinToString("").takeIf { it.isNotBlank() }?.let { return stripCodeFence(it) }
            }
        }
        return message.toString()
    }

    /** 模型有时会多包一层代码围栏，剥掉只留正文。 */
    private fun stripCodeFence(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val body = trimmed.removePrefix("```").removeSuffix("```").trim()
        return body.ifBlank { trimmed }
    }
}

/** 翻译系统提示：目标语言缺省跟随系统语言；只输出译文本身。 */
internal fun translationSystemPrompt(targetLanguage: String): String =
    "你是翻译引擎。把用户给出的文本翻译成${targetLanguage}。" +
        "只输出译文本身：不解释、不加注释、不输出原文、不前后缀寒暄。" +
        "保留 Markdown 结构与链接；代码块内代码不翻译，代码注释随目标语言翻译。" +
        "原文少于 2 个字符时只回复「原文太短，无法翻译」。" +
        "译文总长度不超过 8000 字符。"

internal const val MAX_TRANSLATION_CHARS = 8_000
