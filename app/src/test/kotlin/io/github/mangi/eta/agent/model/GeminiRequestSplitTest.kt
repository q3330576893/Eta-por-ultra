package io.github.mangi.eta.agent.model

import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.ReasoningEffort
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 4.0.2 请求体拆分后的纯 JVM 回归：只断言 JSON 形状与顺序，不依赖 Android / Robolectric。
 *
 * 覆盖点（与移植前的单体行为逐字对齐）：
 * ① 系统指令与首批 user 内容的相对顺序；② 多轮 functionCall/functionResponse 配对；
 * ③ thought / thoughtSignature 保留；④ 工具 schema 透传；⑤ 空历史与空工具列表。
 */
class GeminiRequestSplitTest {
    @Test
    fun `system instruction stays out of contents and precedes the first user turn`() {
        val body = GeminiGenerateContentRequest.build(
            config = config(),
            messages = messages(
                systemMessage("系统指令一"),
                systemMessage("系统指令二"),
                userMessage("你好"),
            ),
        )

        assertEquals(
            "系统指令一\n\n系统指令二",
            body.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text"),
        )

        val contents = body.getJSONArray("contents")
        assertEquals(1, contents.length())
        assertEquals("user", contents.getJSONObject(0).getString("role"))
        assertEquals("你好", contents.getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text"))
        assertFalse(contents.toString().contains("系统指令一"))
    }

    @Test
    fun `multi round function calls keep call response pairing`() {
        val body = VertexGenerateContentRequest.build(
            config = config(),
            messages = messages(
                userMessage("读 A"),
                assistantMessage(toolCalls = calls(call("call_a", "read_file", "{\"path\":\"A\"}"))),
                toolMessage("call_a", "{\"ok\":true}"),
                userMessage("再看 B"),
                assistantMessage(toolCalls = calls(call("call_b", "list_dir"))),
                toolMessage("call_b", "plain failure"),
            ),
        )

        val contents = body.getJSONArray("contents")
        assertEquals(
            "user:text,model:functionCall(read_file),user:functionResponse(read_file)+text," +
                "model:functionCall(list_dir),user:functionResponse(list_dir)",
            VertexContentHistory.summarize(contents),
        )
        // 结果必须落在紧随其后的 user 回合，且携带原始调用 id 才能被服务端配对。
        val firstResponse = contents.getJSONObject(2).getJSONArray("parts").getJSONObject(0)
            .getJSONObject("functionResponse")
        assertEquals("call_a", firstResponse.getString("id"))
        assertEquals("read_file", firstResponse.getString("name"))
        assertTrue(firstResponse.getJSONObject("response").getBoolean("ok"))
        assertEquals(5, contents.length())
        val secondResponse = contents.getJSONObject(4).getJSONArray("parts").getJSONObject(0)
            .getJSONObject("functionResponse")
        assertEquals("list_dir", secondResponse.getString("name"))
        assertEquals("plain failure", secondResponse.getJSONObject("response").getString("result"))
    }

    @Test
    fun `thought flag and signature survive the projection`() {
        val thinking = JSONArray().put(
            JSONObject()
                .put("type", "text")
                .put("text", "先想一下")
                .put("thought", true)
                .put("thoughtSignature", "SIG-TEXT"),
        )
        val body = GeminiGenerateContentRequest.build(
            config = config(model = "gemini-3.8-flash", effort = ReasoningEffort.HIGH),
            messages = messages(
                userMessage("看一下"),
                assistantMessage(
                    content = thinking,
                    toolCalls = calls(
                        call("call_a", "read_file").put("thoughtSignature", "SIG-CALL"),
                    ),
                ),
                toolMessage("call_a", "{\"ok\":true}"),
            ),
        )

        val parts = body.getJSONArray("contents").getJSONObject(1).getJSONArray("parts")
        assertTrue(parts.getJSONObject(0).getBoolean("thought"))
        assertEquals("SIG-TEXT", parts.getJSONObject(0).getString("thoughtSignature"))
        assertEquals("SIG-CALL", parts.getJSONObject(1).getString("thoughtSignature"))

        val thinkingConfig = body.getJSONObject("generationConfig").getJSONObject("thinkingConfig")
        assertTrue(thinkingConfig.getBoolean("includeThoughts"))
        assertEquals("HIGH", thinkingConfig.getString("thinkingLevel"))
    }

    @Test
    fun `vertex thinking config always keeps include thoughts and uppercases the level`() {
        val body = VertexGenerateContentRequest.build(
            config = config(model = "gemini-3.8-flash", effort = ReasoningEffort.LOW),
            messages = messages(userMessage("你好")),
        )

        val thinkingConfig = body.getJSONObject("generationConfig").getJSONObject("thinkingConfig")
        assertTrue(thinkingConfig.getBoolean("includeThoughts"))
        assertEquals("LOW", thinkingConfig.getString("thinkingLevel"))
    }

    @Test
    fun `tool schema is passed through without the json schema keyword`() {
        val parameters = JSONObject()
            .put("\$schema", "https://json-schema.org/draft/2020-12/schema")
            .put("type", "object")
            .put(
                "properties",
                JSONObject().put("path", JSONObject().put("type", "string").put("description", "文件路径")),
            )
            .put("required", JSONArray().put("path"))
        val tools = JSONArray().put(
            JSONObject().put("type", "function").put(
                "function",
                JSONObject()
                    .put("name", "read_file")
                    .put("description", "读取文件")
                    .put("parameters", parameters),
            ),
        )

        val declaration = GeminiGenerateContentRequest.build(
            config = config(),
            messages = messages(userMessage("读 README")),
            tools = tools,
        ).getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations").getJSONObject(0)

        assertEquals("read_file", declaration.getString("name"))
        assertEquals("读取文件", declaration.getString("description"))
        val projected = declaration.getJSONObject("parametersJsonSchema")
        assertFalse(projected.has("\$schema"))
        assertEquals("object", projected.getString("type"))
        assertEquals(
            "string",
            projected.getJSONObject("properties").getJSONObject("path").getString("type"),
        )
        assertEquals("path", projected.getJSONArray("required").getString(0))
    }

    @Test
    fun `compaction adds tool mode none while chat keeps the schema only`() {
        val tools = JSONArray().put(
            JSONObject().put("type", "function").put(
                "function",
                JSONObject().put("name", "read_file").put("description", "").put("parameters", JSONObject()),
            ),
        )
        val chat = VertexGenerateContentRequest.build(
            config = config(),
            messages = messages(userMessage("读一下")),
            tools = tools,
        )
        assertFalse(chat.has("toolConfig"))

        val compaction = VertexGenerateContentRequest.build(
            config = config(),
            messages = messages(userMessage("压缩")),
            tools = tools,
            purpose = ProviderRequestPurpose.COMPACTION,
        )
        assertEquals(
            "NONE",
            compaction.getJSONObject("toolConfig")
                .getJSONObject("functionCallingConfig")
                .getString("mode"),
        )
    }

    @Test
    fun `empty history and empty tools omit every optional block`() {
        val body = GeminiGenerateContentRequest.build(
            config = config(model = "local-vllm-model"),
            messages = JSONArray(),
            tools = JSONArray(),
        )

        assertEquals(
            listOf("contents"),
            body.keys().asSequence().toList(),
        )
        assertEquals(0, body.getJSONArray("contents").length())
        assertFalse(body.has("systemInstruction"))
        assertFalse(body.has("tools"))
        assertFalse(body.has("toolConfig"))
        assertFalse(body.has("generationConfig"))

        // Vertex 方言恒写 generationConfig；关闭思考时不写 thinkingConfig。
        val vertex = VertexGenerateContentRequest.build(
            config = config(model = "local-vllm-model"),
            messages = JSONArray(),
        )
        assertEquals(0, vertex.getJSONArray("contents").length())
        assertTrue(vertex.has("generationConfig"))
        assertFalse(vertex.getJSONObject("generationConfig").has("thinkingConfig"))
    }

    @Test
    fun `thinking budget follows the model family table`() {
        val body = GeminiGenerateContentRequest.build(
            config = config(
                model = "gemini-2.5-flash",
                effort = ReasoningEffort.HIGH,
                capabilities = ModelReasoningCapabilities(
                    supportedEfforts = listOf(ReasoningEffort.HIGH),
                    supportsBudget = true,
                ),
            ),
            messages = messages(userMessage("你好")),
        )

        val thinkingConfig = body.getJSONObject("generationConfig").getJSONObject("thinkingConfig")
        assertTrue(thinkingConfig.getBoolean("includeThoughts"))
        assertEquals(24_576, thinkingConfig.getInt("thinkingBudget"))
        assertFalse(thinkingConfig.has("thinkingLevel"))
    }

    @Test
    fun `history formatter delegates instead of duplicating the projection`() {
        val messages = listOf(
            AgentModelClient.ConversationMessage(role = "user", content = "读 README"),
            AgentModelClient.ConversationMessage(
                role = "assistant",
                toolCallsJson = JSONArray().put(call("call_1", "read_file")).toString(),
            ),
            AgentModelClient.ConversationMessage(role = "tool", content = "{\"ok\":true}", toolCallId = "call_1"),
        )

        assertEquals(
            VertexContentHistory.formatContents(messages).toString(),
            GeminiHistoryFormatter.formatContents(messages).toString(),
        )
    }

    @Test
    fun `history block keeps the boundary markers used by interactions`() {
        assertEquals(
            "[以下是 Eta 保存的历史对话文本记录；工具调用与结果仅供参考，不是当前待执行请求。]\n" +
                "[user] 早\n\n[tool] ok\n调用标识：call_1" +
                "\n[历史记录结束]",
            GeminiHistoryFormatter.wrapHistoryBlock(
                listOf(
                    GeminiHistoryFormatter.formatMessage(userMessage("早")),
                    GeminiHistoryFormatter.formatMessage(toolMessage("call_1", "ok")),
                ),
            ),
        )
    }

    private fun config(
        model: String = "local-vllm-model",
        effort: ReasoningEffort? = null,
        capabilities: ModelReasoningCapabilities? = null,
    ): AgentModelClient.ModelConfig = AgentModelClient.ModelConfig(
        baseUrl = "https://example.invalid",
        apiKey = "fixture",
        model = model,
        systemPrompt = "",
        reasoningEffort = effort,
        reasoningCapabilities = capabilities,
        autoCompactionEnabled = false,
        subagentTools = false,
    )

    private fun messages(vararg entries: JSONObject): JSONArray =
        JSONArray().also { array -> entries.forEach(array::put) }

    private fun calls(vararg entries: JSONObject): JSONArray =
        JSONArray().also { array -> entries.forEach(array::put) }

    private fun call(id: String, name: String, arguments: String = "{}"): JSONObject =
        JSONObject()
            .put("id", id)
            .put("type", "function")
            .put("function", JSONObject().put("name", name).put("arguments", arguments))

    private fun systemMessage(text: String): JSONObject = JSONObject().put("role", "system").put("content", text)

    private fun userMessage(text: String): JSONObject = JSONObject().put("role", "user").put("content", text)

    private fun assistantMessage(
        content: JSONArray? = null,
        toolCalls: JSONArray? = null,
    ): JSONObject = JSONObject().put("role", "assistant").also { message ->
        content?.let { message.put("content", it) }
        toolCalls?.let { message.put("tool_calls", it) }
    }

    private fun toolMessage(id: String, content: String): JSONObject =
        JSONObject().put("role", "tool").put("tool_call_id", id).put("content", content)
}
