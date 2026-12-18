package io.github.mangi.eta.agent.model

import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.provider.GeminiModelCapabilities
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Eta 会话消息 → Gemini 原生 `generateContent` 请求体（Vertex AI 方言）。
 *
 * 与 [GeminiGenerateContentRequest] 只共享 `contents` 投影（[VertexContentHistory]）、
 * 系统指令拼接与工具声明；两者在 `generationConfig.thinkingConfig` 上分歧：
 * Vertex AI 只认离散档位（`thinkingLevel` 大写），Gemini Developer API 还要按模型族
 * 在 `thinkingLevel` 与 `thinkingBudget` 之间二选一。
 *
 * 上游 4.0.2 的签名以 `AgentMessage` + `AgentToolDefinition` + `ProviderReplayState` 为输入；
 * 本地没有端点级原生回放设施，会话历史就是 OpenAI 形状的 wire 消息
 * （`role` / `content` / `content_json` / `tool_calls` / `tool_call_id`），因此这里只保留
 * 纯数据、纯 JSON 的构造逻辑，输入参数换成 wire `JSONArray`，不新建跨模块抽象。
 */
internal object VertexGenerateContentRequest {
    private val protectedFields = setOf(
        "contents", "systemInstruction", "system_instruction", "tools", "toolConfig", "tool_config",
        "continuationToken", "continuation_token",
    )

    /** 压缩请求不接受会话形状的键：它们只会覆盖本次压缩真正要发的内容。 */
    private val COMPACTION_EXTRA_BLOCKED_FIELDS = setOf("messages", "instructions", "system", "tool_choice")

    fun build(
        config: AgentModelClient.ModelConfig,
        messages: JSONArray,
        tools: JSONArray = JSONArray(),
        purpose: ProviderRequestPurpose = ProviderRequestPurpose.CHAT,
    ): JSONObject {
        val body = JSONObject()
        if (config.extraBodyJson.isNotBlank()) {
            val extra = JSONObject(config.extraBodyJson)
            for (key in extra.keys()) {
                if (key !in protectedFields &&
                    (purpose != ProviderRequestPurpose.COMPACTION || key !in COMPACTION_EXTRA_BLOCKED_FIELDS)
                ) {
                    body.put(key, extra.get(key))
                }
            }
        }
        RequestBodyMerge.mergeCustomBody(
            body,
            config.customBody.filterNot {
                it.key in protectedFields ||
                    (purpose == ProviderRequestPurpose.COMPACTION && it.key in COMPACTION_EXTRA_BLOCKED_FIELDS)
            },
        )

        body.put("contents", VertexContentHistory.contentsFromWireMessages(messages))

        val system = geminiSystemInstruction(messages)
        if (system.isNotBlank()) {
            body.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))),
            )
        }

        val declarations = geminiFunctionDeclarations(tools)
        if (declarations.length() > 0) {
            body.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", declarations)))
        }
        // 压缩不许模型自行挑工具：声明保留（保证 schema 合法），但强制 NONE。
        if (purpose == ProviderRequestPurpose.COMPACTION && declarations.length() > 0) {
            body.put(
                "toolConfig",
                JSONObject().put(
                    "functionCallingConfig",
                    JSONObject().put("mode", "NONE"),
                ),
            )
        }

        val generation = body.optJSONObject("generationConfig")
            ?: body.optJSONObject("generation_config")?.also { body.remove("generation_config") }
            ?: JSONObject()
        // 思考配置由运行参数统一控制，避免自定义 JSON 绕过模型能力与档位约束。
        generation.remove("thinkingConfig")
        generation.remove("thinking_config")
        val effort = config.effectiveReasoningEffort
        // 能力声明优先取运行配置（由目录解析后冻结），其次取内置目录；都没有时不猜、不拦。
        val declared = config.reasoningCapabilities?.supportedEfforts
            ?: GeminiModelCapabilities.reasoningCapabilities(config.model)?.supportedEfforts
        if (effort != ReasoningEffort.DEFAULT && declared != null) {
            require(effort in declared) {
                "当前 Vertex AI 模型不支持所选思考档位，请使用 Default 或模型支持的档位。"
            }
        }
        val thinking = when (effort) {
            ReasoningEffort.DEFAULT -> JSONObject().put("includeThoughts", true)
            // 关闭思考时不写 thinkingConfig：Vertex 没有 budget=0 的写法。
            ReasoningEffort.OFF -> null
            else -> JSONObject()
                .put("includeThoughts", true)
                .put("thinkingLevel", effort.wireValue.uppercase())
        }
        if (thinking != null) generation.put("thinkingConfig", thinking)
        body.put("generationConfig", generation)
        return body
    }
}

/**
 * Eta 持久会话 → Gemini `contents` 投影（两个 generateContent 方言共用）。
 *
 * 回合边界由数组决定，工具结果必须作为 `functionResponse` 落在**紧跟**对应
 * `functionCall` 的那条 `user` content 里。本地持久历史是 OpenAI 形状
 * （`AgentModelClient.ConversationMessage`：`role` + `content` + `tool_calls` +
 * `tool_call_id`），两者之间没有顺序约束，所以必须先投影再修复：
 *
 * 1. [formatContents] 只做「字段 → part」的无状态翻译，把每条消息各自写进一条 content，
 *    工具结果按 `tool_call_id` 回查调用名后先落到它原本的位置；
 * 2. [repairToolCallOrdering] 统一收敛 Gemini 的硬约束：同回合多个 `functionCall` 合并到同一条
 *    `model` content、对应 `functionResponse` 前移到紧随其后的同一条 `user` content、孤儿结果丢弃、
 *    缺结果补齐、相邻同 role 合并、空 parts 丢弃。
 *
 * 两条路径共用同一份修复实现，`formatContents` 的产物天然满足 `repair(repair(x)) == repair(x)`。
 * 全程纯 JVM：不引用 Android API，不触碰网络，入参只读（`repairToolCallOrdering` 先深拷贝）。
 */
internal object VertexContentHistory {
    private const val ROLE_USER = "user"
    private const val ROLE_MODEL = "model"

    /** 缺失工具结果时的占位文本；Gemini 只要求 `response` 是对象，拒绝空值。 */
    private const val MISSING_RESULT = "tool result missing"

    /** 原生协议的签名字段是 camelCase；下划线写法只在内部清洗时兼容。 */
    private const val SIGNATURE_KEY = "thoughtSignature"
    private val SIGNATURE_KEYS = listOf("thoughtSignature", "thought_signature")

    /** 一条 `contents` 元素：role 只有 user/model，parts 里允许文本、图片、调用与结果混排。 */
    private class Turn(val role: String) {
        val parts = ArrayList<JSONObject>()
    }

    /** 一轮模型回复里发出的调用；`response` 为 null 表示整轮结束后仍然缺结果。 */
    private class PendingCall(val name: String, val id: String) {
        var response: JSONObject? = null
    }

    /**
     * wire 会话消息 → `contents`。
     *
     * 只做稳定字段的投影：`_eta_gemini_steps` 之类的当轮临时状态由 Interactions 协议消费，
     * generateContent 不读取，也不据此伪造原生调用链。
     */
    fun contentsFromWireMessages(messages: JSONArray): JSONArray {
        val durable = ArrayList<AgentModelClient.ConversationMessage>(messages.length())
        for (index in 0 until messages.length()) {
            val message = messages.optJSONObject(index) ?: continue
            durable += AgentConversationCodec.fromJsonObject(message)
        }
        return formatContents(durable)
    }

    /**
     * 把会话消息投影为 `contents`。
     *
     * - `system` / `developer` 不进 `contents`：Gemini 把它们放在 `systemInstruction`；
     * - `assistant` → `model`：文本按 `contentJson` 的 parts 原样翻译（含 `thought` 标记与
     *   `thoughtSignature` 透传），`toolCallsJson` 里每个调用变成一条 `functionCall` part，
     *   同回合保持原始发出顺序；
     * - `tool` → 先按 `tool_call_id` 回查调用名，再作为 `functionResponse` 交给修复阶段定位；
     *   查不到调用名的（孤儿结果）直接丢弃，不伪造配对；
     * - `user` → `user`：只翻译文本与 data URL 图片。
     */
    fun formatContents(messages: List<AgentModelClient.ConversationMessage>): JSONArray {
        val naive = JSONArray()
        // tool 消息只携带 id，name 必须回查此前发出的 functionCall；按出现顺序覆盖写入。
        val callNames = HashMap<String, String>()
        for (message in messages) {
            when (message.role) {
                "user" -> {
                    val parts = textParts(message)
                    if (parts.length() > 0) {
                        naive.put(JSONObject().put("role", ROLE_USER).put("parts", parts))
                    }
                }
                "assistant" -> {
                    val parts = modelParts(message)
                    for (index in 0 until parts.length()) {
                        val call = parts.optJSONObject(index)?.optJSONObject("functionCall") ?: continue
                        val id = call.optString("id")
                        if (id.isNotBlank()) callNames[id] = call.optString("name")
                    }
                    if (parts.length() > 0) {
                        naive.put(JSONObject().put("role", ROLE_MODEL).put("parts", parts))
                    }
                }
                "tool" -> {
                    val name = callNames[message.toolCallId] ?: continue
                    naive.put(
                        JSONObject()
                            .put("role", ROLE_USER)
                            .put(
                                "parts",
                                JSONArray().put(
                                    functionResponsePart(name, message.toolCallId, message.content),
                                ),
                            ),
                    )
                }
                // system / developer：属于 systemInstruction，不占 contents 位。
            }
        }
        return repairToolCallOrdering(naive)
    }

    /**
     * 收敛 Gemini 的工具调用顺序约束，返回全新数组，入参不被读取以外的任何方式改动。
     *
     * 规则（顺序即实现顺序）：
     * 1. role 归一：`assistant`/`model` → `model`，其余（`user`/`tool`/`function`）→ `user`，
     *    未知 role（含 `system`）丢弃；
     * 2. 空 part、空 parts 丢弃，相邻同 role 先合并成一轮；
     * 3. 每轮 `model` 收集本轮发出的 `functionCall` 作为配对基准（按 parts 顺序）；
     * 4. 把各处的 `functionResponse` 摘下，配给「最近的、仍有未配对同名/同 id 调用的 `model` 轮」，
     *    配不上的按孤儿丢弃（`functionResponse` 出现在对应调用之前也算孤儿）；
     * 5. 每条带调用的 `model` content 后面紧跟一条 `user` content 承载结果：同回合多个结果放同一
     *    content 并按调用顺序排列；没有结果可用的调用补 `{"error":"tool result missing"}`；
     *    原本的 user 文本保留在该 content 里（结果在前、文本在后）；
     * 6. 收尾再合并一次相邻同 role，保证幂等。
     */
    fun repairToolCallOrdering(contents: JSONArray): JSONArray {
        val turns = mergeAdjacent(buildTurns(contents))

        val batches = HashMap<Int, MutableList<PendingCall>>()
        for (index in turns.indices) {
            if (turns[index].role != ROLE_MODEL) continue
            val batch = turns[index].parts.mapNotNull { part ->
                val call = part.optJSONObject("functionCall") ?: return@mapNotNull null
                PendingCall(name = call.optString("name"), id = call.optString("id"))
            }
            if (batch.isNotEmpty()) batches[index] = batch.toMutableList()
        }

        // 摘出 functionResponse：只保留能与「之前某轮调用」配上的，其余按孤儿丢弃。
        // 没有任何 functionCall 的数组也走这一步——否则残留的结果会被当成正文发给模型。
        for (index in turns.indices) {
            val turn = turns[index]
            if (turn.role != ROLE_USER) continue
            val responses = turn.parts.filter { it.has("functionResponse") }
            if (responses.isEmpty()) continue
            for (response in responses) {
                turn.parts.removeAll { it === response }
                val body = response.optJSONObject("functionResponse") ?: continue
                val owner = ownerOf(batches, index, body.optString("name"), body.optString("id")) ?: continue
                owner.response = response
            }
        }

        val rebuilt = ArrayList<Turn>(turns.size + batches.size)
        for (index in turns.indices) {
            val turn = turns[index]
            val responses = batches[index]
                ?.map { call -> call.response ?: missingResultPart(call) }
                .orEmpty()
            val following = turns.getOrNull(index + 1)
            if (responses.isNotEmpty() && following != null && following.role == ROLE_USER) {
                // 结果必须在文本之前：同一 content 内先声明自己回应了哪些调用。
                following.parts.addAll(0, responses.map { JSONObject(it.toString()) })
            }
            rebuilt += turn
            if (responses.isNotEmpty() && (following == null || following.role != ROLE_USER)) {
                // 模型回合后面直接跟模型回合（或本来就是最后一条）时补一条只装结果的 user content。
                rebuilt += Turn(ROLE_USER).also { created ->
                    responses.forEach { created.parts += JSONObject(it.toString()) }
                }
            }
        }
        return flatten(mergeAdjacent(rebuilt))
    }

    /**
     * 结构摘要，供日志与测试断言使用，不含任何正文或参数内容。
     *
     * 形状：`role:kind(+kind)*` 用 `,` 连接；调用与结果带工具名括号。
     * 例：`user:text,model:functionCall(read_file),user:functionResponse(read_file)+text`。
     */
    fun summarize(contents: JSONArray): String {
        val summary = ArrayList<String>(contents.length())
        for (index in 0 until contents.length()) {
            val content = contents.optJSONObject(index) ?: continue
            val role = normalizeRole(content.optString("role"))
                ?: content.optString("role").ifBlank { "?" }
            val parts = content.optJSONArray("parts") ?: continue
            val kinds = ArrayList<String>(parts.length())
            for (partIndex in 0 until parts.length()) {
                val part = parts.optJSONObject(partIndex) ?: continue
                kinds += partKind(part)
            }
            if (kinds.isEmpty()) continue
            summary += "$role:" + kinds.joinToString("+")
        }
        return summary.joinToString(",")
    }

    private fun buildTurns(contents: JSONArray): MutableList<Turn> {
        val turns = ArrayList<Turn>(contents.length())
        for (index in 0 until contents.length()) {
            val content = contents.optJSONObject(index) ?: continue
            val role = normalizeRole(content.optString("role")) ?: continue
            val parts = content.optJSONArray("parts") ?: continue
            val turn = Turn(role)
            for (partIndex in 0 until parts.length()) {
                val part = parts.optJSONObject(partIndex) ?: continue
                // 深拷贝：后续所有增删只作用于副本，入参对象图保持原样。
                val copy = JSONObject(part.toString())
                if (!isEmptyPart(copy)) turn.parts += copy
            }
            if (turn.parts.isNotEmpty()) turns += turn
        }
        return turns
    }

    private fun mergeAdjacent(turns: MutableList<Turn>): MutableList<Turn> {
        val merged = ArrayList<Turn>(turns.size)
        for (turn in turns) {
            if (turn.parts.isEmpty()) continue
            val last = merged.lastOrNull()
            if (last != null && last.role == turn.role) last.parts.addAll(turn.parts) else merged += turn
        }
        return merged
    }

    private fun flatten(turns: List<Turn>): JSONArray {
        val contents = JSONArray()
        for (turn in turns) {
            val parts = JSONArray()
            for (part in turn.parts) {
                if (!isEmptyPart(part)) parts.put(JSONObject(part.toString()))
            }
            if (parts.length() == 0) continue
            contents.put(JSONObject().put("role", turn.role).put("parts", parts))
        }
        return contents
    }

    /** 只认「最近的、仍未配对」的调用：id 精确优先，其次同名按发出顺序 FIFO。 */
    private fun ownerOf(
        batches: Map<Int, MutableList<PendingCall>>,
        before: Int,
        name: String,
        id: String,
    ): PendingCall? {
        for (index in before - 1 downTo 0) {
            val candidates = batches[index]?.filter { it.response == null } ?: continue
            if (candidates.isEmpty()) continue
            candidates.firstOrNull { id.isNotBlank() && it.id == id }?.let { return it }
            candidates.firstOrNull { name.isNotBlank() && it.name == name }?.let { return it }
        }
        return null
    }

    private fun normalizeRole(raw: String): String? = when (raw.trim().lowercase()) {
        ROLE_USER, "tool", "function" -> ROLE_USER
        ROLE_MODEL, "assistant" -> ROLE_MODEL
        else -> null
    }

    private fun isEmptyPart(part: JSONObject): Boolean {
        if (part.length() == 0) return true
        // 纯空文本不算 part；带签名或 thought 标记的空文本仍要保留，它们属于模型续写所需的不透明状态。
        if (part.has("text") && part.optString("text").isBlank()) {
            return !part.has(SIGNATURE_KEY) && !part.optBoolean("thought")
        }
        return false
    }

    private fun partKind(part: JSONObject): String = when {
        part.has("functionCall") ->
            "functionCall(${part.optJSONObject("functionCall")?.optString("name").orEmpty()})"
        part.has("functionResponse") ->
            "functionResponse(${part.optJSONObject("functionResponse")?.optString("name").orEmpty()})"
        part.has("inlineData") -> "inlineData"
        part.has("fileData") -> "fileData"
        part.has("text") -> "text"
        else -> "other"
    }

    /** 用户/历史侧：优先按 `contentJson` 的 parts 逐项翻译，退化时用纯文本字段。 */
    private fun textParts(message: AgentModelClient.ConversationMessage): JSONArray {
        val parts = translateContent(message.contentJson)
        if (parts.length() == 0 && message.content.isNotBlank()) {
            parts.put(JSONObject().put("text", message.content))
        }
        return parts
    }

    /** 模型侧：文本/思考 part 在前，本轮发出的 functionCall 按原顺序追加在后。 */
    private fun modelParts(message: AgentModelClient.ConversationMessage): JSONArray {
        val parts = translateContent(message.contentJson)
        if (parts.length() == 0 && message.content.isNotBlank()) {
            parts.put(JSONObject().put("text", message.content))
        }
        for (call in parseToolCalls(message.toolCallsJson)) {
            // 名字为空的调用没有可配对的名字，投影出来只会让后续 response 变孤儿。
            val part = functionCallPart(call) ?: continue
            parts.put(part)
        }
        return parts
    }

    private fun translateContent(raw: String): JSONArray {
        val parts = JSONArray()
        val source = parseContentJson(raw) ?: return parts
        for (index in 0 until source.length()) {
            val item = source.optJSONObject(index) ?: continue
            val part = contentPart(item) ?: continue
            parts.put(part)
        }
        return parts
    }

    private fun contentPart(item: JSONObject): JSONObject? = when (item.optString("type")) {
        "text", "input_text", "output_text" -> item.optString("text")
            .takeIf(String::isNotBlank)
            ?.let { text ->
                JSONObject().put("text", text).also { part ->
                    copyThoughtSignature(item, part)
                    copyThoughtFlag(item, part)
                }
            }
        "image_url" -> imagePart(item.optJSONObject("image_url")?.optString("url").orEmpty())
        "image", "input_image" -> imagePart(item.optString("url"))
        else -> null
    }

    /**
     * 图片：持久历史里的图片已被 codec 剥离成占位文本，能走到这里的只有 data URL。
     * 远程 URL 需要额外声明 mimeType，猜测会污染请求，因此不投影。
     */
    private fun imagePart(url: String): JSONObject? {
        if (!url.startsWith("data:", ignoreCase = true)) return null
        val comma = url.indexOf(',')
        if (comma <= 0) return null
        val header = url.substring(5, comma)
        if (!header.endsWith(";base64", ignoreCase = true)) return null
        val mimeType = header.substringBefore(';')
        if (mimeType.isBlank()) return null
        return JSONObject().put(
            "inlineData",
            JSONObject().put("mimeType", mimeType).put("data", url.substring(comma + 1)),
        )
    }

    private fun functionCallPart(call: JSONObject): JSONObject? {
        // 兼容 {"id":..,"function":{"name":..,"arguments":..}} 与直接平铺 {"name":..,"args":..}。
        val function = call.optJSONObject("function") ?: call
        val name = function.optString("name").trim()
        if (name.isBlank()) return null
        val body = JSONObject().put("name", name)
        val id = call.optString("id").ifBlank { function.optString("id") }
        if (id.isNotBlank()) body.put("id", id)
        body.put("args", parseArguments(function.opt("arguments")))
        return JSONObject().put("functionCall", body).also { part ->
            copyThoughtSignature(call, part)
            copyThoughtSignature(function, part)
        }
    }

    private fun functionResponsePart(name: String, id: String, content: String?): JSONObject {
        val body = JSONObject().put("name", name)
        if (id.isNotBlank()) body.put("id", id)
        body.put("response", responsePayload(content))
        return JSONObject().put("functionResponse", body)
    }

    private fun missingResultPart(call: PendingCall): JSONObject =
        functionResponsePart(call.name, call.id, null)

    /**
     * `response` 必须是对象：工具结果本身是 JSON 对象时直接铺开（上游 `ok`/`code`/`message`
     * 保持可读），否则包成 `{"result": <原文>}`；`null` 表示结果确实缺失，写 `error`。
     */
    private fun responsePayload(content: String?): JSONObject {
        if (content == null) return JSONObject().put("error", MISSING_RESULT)
        val parsed = runCatching {
            JSONTokener(content.trim()).nextValue() as? JSONObject
        }.getOrNull()
        return parsed?.let { JSONObject(it.toString()) } ?: JSONObject().put("result", content)
    }

    private fun parseArguments(raw: Any?): JSONObject = when (raw) {
        is JSONObject -> JSONObject(raw.toString())
        // 与 OpenAI 侧同一套兜底：空串、null、残缺 JSON 一律视为无参对象。
        is String -> runCatching {
            JSONObject(ProviderProtocolCompat.normalizeToolArguments(raw))
        }.getOrDefault(JSONObject())
        null, JSONObject.NULL -> JSONObject()
        else -> runCatching {
            JSONObject(ProviderProtocolCompat.normalizeToolArguments(raw.toString()))
        }.getOrDefault(JSONObject())
    }

    private fun parseToolCalls(raw: String): List<JSONObject> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()
        val array = runCatching { JSONTokener(text).nextValue() }.getOrNull() as? JSONArray
            ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val call = array.optJSONObject(index) ?: continue
                add(call)
            }
        }
    }

    /** `contentJson` 既可能是 parts 数组，也可能是单个 part 对象；`null` 字面量不算内容。 */
    private fun parseContentJson(raw: String): JSONArray? {
        val text = raw.trim()
        if (text.isEmpty() || text == "null") return null
        return when (val value = runCatching { JSONTokener(text).nextValue() }.getOrNull()) {
            is JSONArray -> value
            is JSONObject -> JSONArray().put(value)
            else -> null
        }
    }

    /** 签名只做透传：不解释、不拼接、不重新编码，后来的值不在这一层做替换决策。 */
    private fun copyThoughtSignature(source: JSONObject, target: JSONObject) {
        if (target.has(SIGNATURE_KEY)) return
        for (key in SIGNATURE_KEYS) {
            val value = source.opt(key)
            if (value is String && value.isNotBlank()) {
                target.put(SIGNATURE_KEY, value)
                return
            }
        }
    }

    /** `thought: true` 是模型思考摘要的显式标记，回放时必须原样带回。 */
    private fun copyThoughtFlag(source: JSONObject, target: JSONObject) {
        if (source.optBoolean("thought")) target.put("thought", true)
    }
}

/** `systemInstruction`：系统消息按出现顺序用空行拼接，没有系统消息时返回空串。 */
internal fun geminiSystemInstruction(messages: JSONArray): String =
    (0 until messages.length()).mapNotNull { index ->
        messages.optJSONObject(index)?.takeIf { it.optString("role") == "system" }
            ?.let { providerMessageText(it.opt("content")) }?.takeIf(String::isNotBlank)
    }.joinToString("\n\n")

/**
 * 工具 schema 透传：OpenAI 形状 `{type:function,function:{name,description,parameters}}`
 * → Gemini `functionDeclarations` 条目，`parametersJsonSchema` 去掉 `$schema`。
 */
internal fun geminiFunctionDeclarations(tools: JSONArray): JSONArray {
    val declarations = JSONArray()
    for (index in 0 until tools.length()) {
        val function = tools.optJSONObject(index)?.optJSONObject("function") ?: continue
        val name = function.optString("name").trim()
        if (name.isBlank()) continue
        val projected = GeminiToolSchema.project(
            function.optJSONObject("parameters") ?: JSONObject().put("type", "object"),
        ).apply { remove("\$schema") }
        declarations.put(
            JSONObject()
                .put("name", name)
                .put("description", function.optString("description"))
                .put("parametersJsonSchema", projected),
        )
    }
    return declarations
}
