package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Versioned storage markers are history, never executable function arguments. */
internal object SensitiveHistoryProjection {
    private const val VERSION_KEY = "_eta_private_tool_history"
    private const val VERSION = 1
    const val OMITTED = "[敏感工具参数与原始结果仅供当前回合使用，未写入持久会话]"

    fun argumentsMarker(): String = JSONObject().put("redacted", true)
        .put(VERSION_KEY, VERSION).toString()

    fun isArgumentsMarker(arguments: Any?): Boolean {
        val value = when (arguments) {
            is JSONObject -> arguments
            is String -> runCatching { JSONObject(arguments) }.getOrNull()
            else -> null
        } ?: return false
        // Old checkpoints used exactly {redacted:true}; recognize without treating arbitrary
        // ordinary arguments containing a field named redacted as a private history record.
        return value.optBoolean("redacted") &&
            (value.has(VERSION_KEY) || value.length() == 1)
    }

    fun resultMarker(content: Any?): String = JSONObject()
        .put(VERSION_KEY, VERSION).put("status", status(content)).put("notice", OMITTED).toString()

    private fun status(content: Any?): String {
        val value = when (content) {
            is JSONObject -> content
            is String -> runCatching { JSONObject(content) }.getOrNull()
            else -> null
        } ?: return "unknown"
        if (value.has(VERSION_KEY)) return value.optString("status").takeIf { it in STATUSES } ?: "unknown"
        return when {
            value.optBoolean("isError") || (value.has("ok") && !value.optBoolean("ok")) ||
                (value.has("success") && !value.optBoolean("success")) -> "failed"
            value.optBoolean("ok") || value.optBoolean("success") -> "success"
            else -> value.optString("status").takeIf { it in STATUSES } ?: "unknown"
        }
    }

    fun forModel(history: List<AgentModelClient.ConversationMessage>): List<AgentModelClient.ConversationMessage> {
        val raw = JSONArray()
        history.forEach { item ->
            runCatching { AgentConversationCodec.toJsonObject(item) }.getOrNull()?.let(raw::put)
        }
        val projected = forModel(raw)
        return (0 until projected.length()).map { AgentConversationCodec.fromJsonObject(projected.getJSONObject(it)) }
    }

    fun forModel(source: JSONArray): JSONArray {
        val redactedIds = mutableSetOf<String>()
        val names = mutableMapOf<String, String>()
        val statuses = mutableMapOf<String, String>()
        for (index in 0 until source.length()) {
            val message = source.optJSONObject(index) ?: continue
            val calls = message.optJSONArray("tool_calls")
            for (callIndex in 0 until (calls?.length() ?: 0)) {
                val call = calls?.optJSONObject(callIndex) ?: continue
                val function = call.optJSONObject("function") ?: continue
                if (isArgumentsMarker(function.opt("arguments"))) {
                    val id = call.optString("id")
                    redactedIds += id
                    names[id] = function.optString("name")
                }
            }
            if (message.optString("role") == "tool") {
                val content = message.opt("content")
                statuses[message.optString("tool_call_id")] = status(content)
                val marker = (content as? String)?.let { runCatching { JSONObject(it) }.getOrNull() }
                if (marker?.has(VERSION_KEY) == true || content == OMITTED) {
                    redactedIds += message.optString("tool_call_id")
                }
            }
        }
        return JSONArray().also { target ->
            for (index in 0 until source.length()) {
                val message = source.optJSONObject(index) ?: continue
                val copy = JSONObject(message.toString())
                normalizeReasoning(copy)
                if (copy.optString("role") == "tool" && copy.optString("tool_call_id") in redactedIds) continue
                val calls = copy.optJSONArray("tool_calls")
                val kept = JSONArray()
                val notices = mutableListOf<String>()
                for (callIndex in 0 until (calls?.length() ?: 0)) {
                    val call = calls?.optJSONObject(callIndex) ?: continue
                    val id = call.optString("id")
                    if (id in redactedIds) {
                        notices += "Private tool history v$VERSION: id=${JSONObject.quote(id)}, " +
                            "tool=${JSONObject.quote(names[id].orEmpty())}, status=${statuses[id] ?: "unknown"}; " +
                            "arguments and raw result omitted. This is a historical record."
                    } else kept.put(call)
                }
                if (notices.isNotEmpty()) {
                    if (kept.length() == 0) copy.remove("tool_calls") else copy.put("tool_calls", kept)
                    val previous = copy.opt("content")
                    copy.put("content", if (previous is JSONArray) {
                        previous.put(JSONObject().put("type", "text").put("text", notices.joinToString("\n")))
                    } else {
                        listOf((previous as? String).orEmpty(), notices.joinToString("\n"))
                            .filter(String::isNotBlank).joinToString("\n")
                    })
                    // Native provider carry-over may contain the original tool arguments.
                    copy.keys().asSequence().filter { it.startsWith("_eta_") &&
                        (it.contains("responses") || it.contains("anthropic") || it.contains("gemini")) }
                        .toList().forEach(copy::remove)
                }
                target.put(copy)
            }
        }
    }

    fun normalizeReasoning(message: JSONObject) {
        val value = message.opt("reasoning_content") as? String
        if (value.isNullOrBlank()) message.remove("reasoning_content")
    }

    private val STATUSES = setOf("success", "failed", "cancelled", "pending", "unknown")
}
