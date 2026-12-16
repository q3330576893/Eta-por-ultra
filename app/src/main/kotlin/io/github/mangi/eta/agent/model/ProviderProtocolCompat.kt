package io.github.mangi.eta.agent.model

import io.github.mangi.eta.data.model.ProviderSourceTypes
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Provider 协议发送边界的纯函数集合：上游 Eta v4.0.2 里散落在各 Provider 的
 * 「工具调用顺序」「跨模型切换」「工具参数 400」三类修复，在此抽成不依赖网络、
 * 不依赖 Android API 的字符串/JSON 变换，便于单元测试与多端点复用。
 *
 * 对应上游实现（`app/src/main/kotlin/io/github/mangi/eta/agent/model/`）：
 *
 * 1. Gemini 工具调用顺序：`provider/gemini/VertexGenerateContentRequest.kt:168`
 *    （`activeBatchOrder` 声明）、`:204-225`（`flushActiveToolBatch` 按模型发出
 *    `functionCall` 的原始顺序回填 `functionResponse`）、`:246-259`（组装）。
 *    同样的排序语义出现在 `provider/openai/OpenAiChatCompletionsStream.kt:178/191/238`
 *    与 `provider/anthropic/AnthropicMessagesStream.kt:67/81`：按 `index` 稳定排序。
 * 2. Mistral 等接口跨模型切换：`provider/ProtocolCompat.kt:419`
 *    （Mistral/OpenRouter 不发 `stream_options`）、`:420-424`（Mistral 使用
 *    `OpenAiChatToolCallIdFormat.ALNUM_9`）、`model/AgentMessageTransforms.kt:58/79/179-186`
 *    （`stripForeignReplayState` 丢弃不属于目标 origin 的 reasoning/thinking 字段）、
 *    `:313-323`（`normalizeAlnum9ToolCallId` 的 SHA-256 → 62 进制 9 字符）。
 * 3. OpenAI 部分模型工具参数 400：`provider/openai/OpenAiToolSchema.kt:14-38`
 *    （根级 `oneOf`/`anyOf` 只声明 `required` 的简写分支展开成完整对象 Schema），
 *    调用点 `provider/openai/OpenAiChatCompletionsProvider.kt:139` 与
 *    `provider/openai/ResponsesRequestBuilder.kt:210`；以及 `arguments` 空值兜底
 *    `provider/openai/OpenAiRequestMessages.kt:169`、`ResponsesRequestBuilder.kt:164`、
 *    `OpenAiChatCompletionsStream.kt:261` 的 `arguments.ifBlank { "{}" }`。
 *
 * 只做发送侧的等价变换，不改工具校验与执行；调用方必须在构造请求体时使用返回值。
 */
internal object ProviderProtocolCompat {
    /** 无参工具在 OpenAI 协议族的等价参数：空对象字符串。 */
    private const val EMPTY_OBJECT = "{}"

    private const val EMPTY_ARRAY = "[]"

    /**
     * Mistral 在本地没有独立 sourceType（`ProviderSourceTypes` 无 `MISTRAL` 常量），
     * 接线方按 baseUrl 判定后以该字面量传入 [sanitizeForModelSwitch] / [supportsStreamUsageOptions]。
     */
    const val MISTRAL_SOURCE = "mistral"

    /** 这些端点接受 assistant 历史里自带的 reasoning 字段，跨模型时不应被抹掉。 */
    private val REASONING_AWARE_SOURCES = setOf(
        ProviderSourceTypes.OPENROUTER,
        ProviderSourceTypes.DEEPSEEK,
    )

    /** OpenAI 线格式里的 reasoning 扩展字段，转投非同类模型时会被严格校验拒绝。 */
    private val REASONING_FIELDS = listOf("reasoning_content", "reasoning", "reasoning_details")

    /** Anthropic 思维块的回放标记，脱离 Anthropic 端点后没有意义。 */
    private val THINKING_FIELDS = listOf("thinking", "signature", "redacted_thinking")

    private val ALNUM9 = Regex("^[A-Za-z0-9]{9}$")

    private const val ALNUM9_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"

    private val UNION_KEYS = listOf("oneOf", "anyOf")

    /**
     * 工具调用 `function.arguments` 的兜底归一化。
     *
     * 上游只做 `arguments.ifBlank { "{}" }`（`provider/openai/OpenAiRequestMessages.kt:169`）；
     * 本地历史里还会出现模型返回 `null`、`[]`、裸字面量或残缺 JSON 的情况，这些同样会被
     * 部分模型与兼容网关当作非法 JSON 参数拒绝（400），因此统一回退为空对象 `"{}"`。
     * 合法对象参数按原文（仅 trim）返回，避免重排键序或改写字节影响模型复现。
     */
    fun normalizeToolArguments(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return EMPTY_OBJECT
        val tokener = JSONTokener(text)
        runCatching { tokener.nextValue() as? JSONObject }.getOrNull() ?: return EMPTY_OBJECT
        // 对象后面还跟着垃圾（例如 `{"a":1}}`、`{}x`）同样视为不可用参数。
        val exhausted = runCatching { tokener.nextClean() == '\u0000' }.getOrDefault(false)
        return if (exhausted) text else EMPTY_OBJECT
    }

    /**
     * 工具参数 Schema 的发送侧归一化，端口自上游 `OpenAiToolSchema.normalize`
     * （`provider/openai/OpenAiToolSchema.kt:14-38`）。
     *
     * 仅当根级 `type == "object"`、不含 `$` 前缀引用或 `id` 锚点，且恰好存在一个
     * `oneOf`/`anyOf` 时，把「只声明 `required`」的简写分支展开成完整对象 Schema：
     * 公共部分（去掉 union 的副本）+ 根 `required` 与分支 `required` 合并去重（保持出现顺序）。
     * 任一分支不是只带 `required`，或参数含引用，则整体原样返回——
     * 复制含 `$ref`/`$id` 的 Schema 会改变引用解析作用域。
     *
     * 非对象或缺省参数返回 `"{}"`：OpenAI 协议族的 `function.parameters` 必须是对象 Schema。
     */
    fun normalizeToolParameters(raw: String?): String {
        val parameters = parseObject(raw) ?: return EMPTY_OBJECT
        return expandUnionRequiredShorthand(parameters).toString()
    }

    /**
     * 工具调用数组按 `index` 稳定排序并补齐缺省 index，对应上游
     * `provider/gemini/VertexGenerateContentRequest.kt:204-225` 的「按模型发出顺序配对」
     * 与各流式解析器里的 `sortedBy { it.index }`。
     *
     * 规则：
     * - 唯一的显式非负 `index` 保留；
     * - 缺省、非整数、负数或重复的 `index` 按出现顺序分配当前最小可用值；
     * - 每个对象都写入补齐后的 `index`，供后续按位置配对 `functionResponse`；
     * - 非对象元素（流式脏数据）保持原相对顺序追加到末尾。
     *
     * 非数组输入返回 `"[]"`。
     */
    fun orderToolCalls(callsJson: String?): String {
        val calls = parseArray(callsJson) ?: return EMPTY_ARRAY
        val objects = mutableListOf<JSONObject>()
        val others = mutableListOf<Any?>()
        for (index in 0 until calls.length()) {
            val call = calls.optJSONObject(index)
            if (call == null) others += calls.opt(index) else objects += JSONObject(call.toString())
        }
        if (objects.isEmpty()) return calls.toString()

        val assigned = IntArray(objects.size) { -1 }
        val used = mutableSetOf<Int>()
        objects.forEachIndexed { position, call ->
            val declared = call.declaredIndex()
            if (declared != null && used.add(declared)) assigned[position] = declared
        }
        var candidate = 0
        for (position in assigned.indices) {
            if (assigned[position] >= 0) continue
            while (!used.add(candidate)) candidate++
            assigned[position] = candidate
        }
        objects.forEachIndexed { position, call -> call.put("index", assigned[position]) }

        val ordered = JSONArray()
        objects.sortedBy { it.optInt("index") }.forEach { ordered.put(it) }
        others.forEach { ordered.put(it) }
        return ordered.toString()
    }

    /**
     * 跨模型切换时的历史消息清洗，对应上游
     * `model/AgentMessageTransforms.kt:58`（`stripForeignReplayState`）、`:79`（ALNUM_9 分配）
     * 与 `provider/ProtocolCompat.kt:420-424`（Mistral 的 tool call id 格式）。
     *
     * 目标不是 reasoning 友好端点（非 OpenRouter/DeepSeek）时，删除
     * `reasoning_content`、`reasoning`、`reasoning_details`；目标不是 Anthropic 时，
     * 删除 `thinking`、`signature`、`redacted_thinking` 回放标记。
     * 目标为 Mistral 时，把 `tool_calls[].id` 与 `tool_call_id` 归一到 `^[a-zA-Z0-9]{9}$`
     * 并保持两侧一致、全局不重复。
     *
     * 非数组输入返回 `"[]"`；其它字段一律原样保留。
     */
    fun sanitizeForModelSwitch(messagesJson: String?, targetSourceType: String?): String {
        val messages = parseArray(messagesJson) ?: return EMPTY_ARRAY
        val target = targetSourceType?.trim()?.lowercase().orEmpty()
        val keepsReasoning = target in REASONING_AWARE_SOURCES
        val keepsThinking = target == ProviderSourceTypes.ANTHROPIC
        val alnum9 = target == MISTRAL_SOURCE

        val entries = ArrayList<Any?>(messages.length())
        for (index in 0 until messages.length()) {
            val message = messages.optJSONObject(index)
            if (message == null) {
                entries += messages.opt(index)
                continue
            }
            val copy = JSONObject(message.toString())
            if (!keepsReasoning) REASONING_FIELDS.forEach(copy::remove)
            if (!keepsThinking) THINKING_FIELDS.forEach(copy::remove)
            entries += copy
        }
        if (!alnum9) return JSONArray(entries).toString()

        val mapping = mutableMapOf<String, String>()
        val reserved = mutableSetOf<String>()
        entries.filterIsInstance<JSONObject>().forEach { message ->
            message.optJSONArray("tool_calls")?.let { calls ->
                for (index in 0 until calls.length()) {
                    val call = calls.optJSONObject(index) ?: continue
                    call.put("id", assignedCallId(call.optString("id"), mapping, reserved))
                }
            }
        }
        entries.filterIsInstance<JSONObject>().forEach { message ->
            val current = message.optString("tool_call_id")
            if (current.isNotBlank()) {
                message.put("tool_call_id", assignedCallId(current, mapping, reserved))
            }
        }
        return JSONArray(entries).toString()
    }

    /**
     * 是否发送 `stream_options`，对应上游 `provider/ProtocolCompat.kt:419`：
     * OpenRouter 与 Mistral 都会因该字段报错，其余 OpenAI 兼容端点保留用量统计。
     *
     * 本地没有 Mistral 的 sourceType 常量，因此额外接受 baseUrl 判定。
     */
    fun supportsStreamUsageOptions(sourceType: String?, baseUrl: String? = null): Boolean {
        val source = sourceType?.trim()?.lowercase().orEmpty()
        if (source == ProviderSourceTypes.OPENROUTER || source == MISTRAL_SOURCE) return false
        return baseUrl?.contains(MISTRAL_SOURCE, ignoreCase = true) != true
    }

    private fun expandUnionRequiredShorthand(parameters: JSONObject): JSONObject {
        val result = JSONObject(parameters.toString())
        if (result.optString("type") != "object" || hasReferences(result)) return result
        val union = UNION_KEYS.singleOrNull { key -> result.has(key) } ?: return result
        val branches = result.optJSONArray(union) ?: return result
        if (branches.length() == 0) return result
        val requirements = (0 until branches.length()).map { index ->
            val branch = branches.optJSONObject(index) ?: return result
            if (branch.length() != 1) return result
            val required = branch.optJSONArray("required") ?: return result
            if ((0 until required.length()).any { required.opt(it) !is String }) return result
            required
        }
        val common = JSONObject(result.toString()).apply { remove(union) }
        val commonRequired = common.optJSONArray("required") ?: JSONArray()
        result.put(
            union,
            JSONArray().also { expanded ->
                for (required in requirements) {
                    val names = linkedSetOf<String>()
                    for (array in listOf(commonRequired, required)) {
                        for (index in 0 until array.length()) names += array.getString(index)
                    }
                    expanded.put(JSONObject(common.toString()).put("required", JSONArray(names.toList())))
                }
            },
        )
        return result
    }

    /** 引用或锚点的复制可能改变解析作用域，保留原样交给服务端解释。 */
    private fun hasReferences(value: Any?): Boolean = when (value) {
        is JSONObject -> value.keys().asSequence().any { key ->
            key.startsWith("\$") || key == "id" || hasReferences(value.opt(key))
        }
        is JSONArray -> (0 until value.length()).any { hasReferences(value.opt(it)) }
        else -> false
    }

    private fun JSONObject.declaredIndex(): Int? {
        if (!has("index") || isNull("index")) return null
        val value = when (val raw = opt("index")) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull()
            else -> null
        } ?: return null
        return value.takeIf { it >= 0 }
    }

    private fun assignedCallId(
        current: String,
        mapping: MutableMap<String, String>,
        reserved: MutableSet<String>,
    ): String {
        if (current.isBlank()) return reservedAlnum9(current, reserved)
        mapping[current]?.let { return it }
        val assigned = reservedAlnum9(current, reserved)
        mapping[current] = assigned
        return assigned
    }

    private fun reservedAlnum9(current: String, reserved: MutableSet<String>): String {
        if (ALNUM9.matches(current) && reserved.add(current)) return current
        var attempt = 0
        while (true) {
            val candidate = alnum9Digest(if (attempt == 0) current else "$current#$attempt")
            if (reserved.add(candidate)) return candidate
            attempt++
        }
    }

    private fun alnum9Digest(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(9) {
            for (index in 0 until 9) {
                append(ALNUM9_CHARS[(digest[index].toInt() and 0xFF) % ALNUM9_CHARS.length])
            }
        }
    }

    private fun parseObject(raw: String?): JSONObject? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return runCatching { JSONObject(text) }.getOrNull()
    }

    private fun parseArray(raw: String?): JSONArray? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return runCatching { JSONArray(text) }.getOrNull()
    }
}
