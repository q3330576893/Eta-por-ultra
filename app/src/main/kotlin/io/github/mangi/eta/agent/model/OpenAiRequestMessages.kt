package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.roleplay.RoleplayRunContext
import org.json.JSONArray
import org.json.JSONObject

/** 将 Eta 会话消息投影为 OpenAI-compatible 请求所需的系统指令结构。 */
internal object OpenAiRequestMessages {
    fun forChatCompletions(source: JSONArray): JSONArray {
        // 一次遍历同时完成三件事：收集 system 指令、复制会被修复逻辑改写的消息、保留原始索引。
        val instructions = ArrayList<String>(2)
        val copied = JSONArray()
        for (index in 0 until source.length()) {
            val item = source.opt(index)
            if (item !is JSONObject) {
                copied.put(item)
                continue
            }
            if (item.optString("role") in SYSTEM_ROLES) {
                providerMessageText(item.opt("content"))
                    .trim()
                    .takeIf(String::isNotEmpty)
                    ?.let(instructions::add)
                // 这条消息稍后会被合并成单条 system 并从请求里移除，且修复逻辑不会改写它，
                // 所以直接保留原对象：省掉一次「序列化 + 重新解析」的深拷贝。
                copied.put(item)
            } else {
                copied.put(JSONObject(item.toString()))
            }
        }
        val system = instructions.joinToString("\n\n")
        // system 合并前保留原始边界，不能把跨消息的工具结果误配为完整批次。
        ChatToolCallHistory.repairCompleteBatches(copied)
        return JSONArray().also { messages ->
            if (system.isNotBlank()) {
                messages.put(JSONObject().put("role", "system").put("content", system))
            }
            for (index in 0 until copied.length()) {
                val message = copied.optJSONObject(index) ?: continue
                if (message.optString("role") !in SYSTEM_ROLES) messages.put(message.apply {
                    stripBlankReasoning()
                    normalizeToolCalls()
                    remove("_eta_context_summary")
                    remove("_eta_compacted_users")
                    remove("_eta_summary_through_user")
                    remove("_eta_observation")
                    remove("_eta_message_id")
                    remove("_eta_character_profile")
                    remove(RoleplayRunContext.DEPTH_USER_MARKER)
                })
            }
        }
    }

    fun responsesInstructions(source: JSONArray): String =
        collectInstructions(source, RESPONSES_INSTRUCTION_ROLES)

    private fun collectInstructions(source: JSONArray, roles: Set<String>): String =
        buildList {
            for (index in 0 until source.length()) {
                val message = source.optJSONObject(index) ?: continue
                if (message.optString("role") !in roles) continue
                providerMessageText(message.opt("content"))
                    .trim()
                    .takeIf(String::isNotEmpty)
                    ?.let(::add)
            }
        }.joinToString("\n\n")

    /**
     * 出网幂等兜底：很多 OpenAI-compatible 网关对 `role=assistant` 上的空 `reasoning_content`
     * （`null`、`""`、纯空白）直接 400，而某些适配器会把上游 reasoning 原样带回历史。
     * 因此投影层统一剔空，非空推理保持原样（部分推理模型需要回放才能续写）。
     * 缺失该键不做任何写入，避免给非推理模型凭空添字段。
     */
    private fun JSONObject.stripBlankReasoning() {
        if (!has("reasoning_content")) return
        // 只保留非空字符串：null / JSON null / 空串 / 纯空白 / 非字符串（历史脏数据）一律剔除。
        val reasoning = opt("reasoning_content")
        if (reasoning !is String || reasoning.isBlank()) remove("reasoning_content")
    }

    /**
     * 出网前的工具调用整形：Mistral 等严格网关会因为 `arguments` 为空串直接 400。
     * 只修参数体，不补 `index`、不重排数组——OpenAI 侧的顺序由数组本身决定，
     * 额外写入字段会让历史消息与落库内容不再一致。
     */
    private fun JSONObject.normalizeToolCalls() {
        val calls = optJSONArray("tool_calls") ?: return
        for (index in 0 until calls.length()) {
            val function = calls.optJSONObject(index)?.optJSONObject("function") ?: continue
            function.put(
                "arguments",
                ProviderProtocolCompat.normalizeToolArguments(function.optString("arguments", "")),
            )
        }
    }

    private val SYSTEM_ROLES = setOf("system")
    private val RESPONSES_INSTRUCTION_ROLES = setOf("system", "developer")
}
