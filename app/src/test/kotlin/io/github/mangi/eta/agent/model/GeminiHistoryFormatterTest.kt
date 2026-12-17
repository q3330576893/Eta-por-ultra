package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gemini 原生 `contents` 投影的顺序约束矩阵。
 *
 * 覆盖：单调用配对、并行调用同回合、孤儿结果丢弃、缺结果补齐、相邻同 role 合并、
 * 空消息丢弃、签名透传、入参不可变、修复幂等、结构摘要。
 * 纯 JVM + JUnit4：不联网，不依赖 Android/Robolectric。
 */
class GeminiHistoryFormatterTest {

    @Test
    fun `single call and response stay in adjacent turns`() {
        val contents = GeminiHistoryFormatter.formatContents(
            listOf(
                message("system", "系统提示不进 contents"),
                message("user", "读一下 README"),
                message(
                    "assistant",
                    toolCalls = listOf(call("call_1", "read_file", "{\"path\":\"README.md\"}")),
                ),
                message("tool", "{\"ok\":true,\"text\":\"# Eta\"}", toolCallId = "call_1"),
            ),
        )
        assertEquals(3, contents.length())
        assertEquals("user", contents.getJSONObject(0).getString("role"))
        assertEquals(
            "读一下 README",
            contents.getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text"),
        )

        val model = contents.getJSONObject(1)
        assertEquals("model", model.getString("role"))
        val functionCall = model.getJSONArray("parts").getJSONObject(0).getJSONObject("functionCall")
        assertEquals("read_file", functionCall.getString("name"))
        assertEquals("README.md", functionCall.getJSONObject("args").getString("path"))

        val result = contents.getJSONObject(2)
        assertEquals("user", result.getString("role"))
        val functionResponse = result.getJSONArray("parts").getJSONObject(0).getJSONObject("functionResponse")
        assertEquals("read_file", functionResponse.getString("name"))
        assertTrue(functionResponse.getJSONObject("response").getBoolean("ok"))
    }

    @Test
    fun `parallel calls share one model content and both results land in one user content`() {
        val contents = GeminiHistoryFormatter.formatContents(
            listOf(
                message("user", "同时看两个地方"),
                message(
                    "assistant",
                    toolCalls = listOf(
                        call("call_1", "read_file", "{\"path\":\"a.txt\"}"),
                        call("call_2", "list_dir", "{\"path\":\".\"}"),
                    ),
                ),
                message("tool", "{\"ok\":true}", toolCallId = "call_1"),
                message("tool", "{\"ok\":true}", toolCallId = "call_2"),
                message("user", "继续"),
            ),
        )
        assertEquals(3, contents.length())

        val modelParts = contents.getJSONObject(1).getJSONArray("parts")
        assertEquals(2, modelParts.length())
        assertEquals(
            "read_file",
            modelParts.getJSONObject(0).getJSONObject("functionCall").getString("name"),
        )
        assertEquals(
            "list_dir",
            modelParts.getJSONObject(1).getJSONObject("functionCall").getString("name"),
        )

        val userParts = contents.getJSONObject(2).getJSONArray("parts")
        assertEquals(3, userParts.length())
        assertEquals(
            "read_file",
            userParts.getJSONObject(0).getJSONObject("functionResponse").getString("name"),
        )
        assertEquals(
            "list_dir",
            userParts.getJSONObject(1).getJSONObject("functionResponse").getString("name"),
        )
        assertEquals("继续", userParts.getJSONObject(2).getString("text"))
    }

    @Test
    fun `orphan response is dropped`() {
        val formatted = GeminiHistoryFormatter.formatContents(
            listOf(
                message("user", "开始"),
                message("tool", "{\"ok\":true}", toolCallId = "call_ghost"),
            ),
        )
        assertEquals(1, formatted.length())
        assertEquals("user", formatted.getJSONObject(0).getString("role"))

        val orphan = JSONArray().put(
            JSONObject().put("role", "user").put(
                "parts",
                JSONArray().put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject().put("name", "read_file")
                            .put("response", JSONObject().put("ok", true)),
                    ),
                ),
            ),
        )
        assertEquals(0, GeminiHistoryFormatter.repairToolCallOrdering(orphan).length())
    }

    @Test
    fun `missing response is filled with tool result missing`() {
        val contents = GeminiHistoryFormatter.formatContents(
            listOf(
                message("user", "读 README"),
                message("assistant", toolCalls = listOf(call("call_1", "read_file"))),
                message("user", "算了，先别读了"),
            ),
        )
        assertEquals(3, contents.length())
        val userParts = contents.getJSONObject(2).getJSONArray("parts")
        assertEquals(2, userParts.length())
        val functionResponse = userParts.getJSONObject(0).getJSONObject("functionResponse")
        assertEquals("read_file", functionResponse.getString("name"))
        assertEquals(
            "tool result missing",
            functionResponse.getJSONObject("response").getString("error"),
        )
        assertEquals("算了，先别读了", userParts.getJSONObject(1).getString("text"))
    }

    @Test
    fun `adjacent same role messages are merged`() {
        val contents = GeminiHistoryFormatter.formatContents(
            listOf(
                message("user", "第一句"),
                message("user", "第二句"),
                message("assistant", "好的"),
                message("assistant", "补充一句"),
            ),
        )
        assertEquals(2, contents.length())
        assertEquals(2, contents.getJSONObject(0).getJSONArray("parts").length())
        assertEquals(2, contents.getJSONObject(1).getJSONArray("parts").length())
        for (index in 0 until contents.length()) {
            assertTrue(contents.getJSONObject(index).getString("role") in setOf("user", "model"))
        }
    }

    @Test
    fun `empty messages are dropped`() {
        assertEquals(
            0,
            GeminiHistoryFormatter.formatContents(
                listOf(message("user", ""), message("assistant", "")),
            ).length(),
        )
        assertEquals(
            0,
            GeminiHistoryFormatter.formatContents(listOf(message("user", "   "))).length(),
        )

        val mixed = GeminiHistoryFormatter.formatContents(
            listOf(message("user", ""), message("user", "有效")),
        )
        assertEquals(1, mixed.length())
        assertEquals(1, mixed.getJSONObject(0).getJSONArray("parts").length())
    }

    @Test
    fun `summarize reports role and part kinds`() {
        val contents = GeminiHistoryFormatter.formatContents(
            listOf(
                message("user", "读 README"),
                message("assistant", toolCalls = listOf(call("call_1", "read_file"))),
                message("tool", "{\"ok\":true}", toolCallId = "call_1"),
            ),
        )
        assertEquals(
            "user:text,model:functionCall(read_file),user:functionResponse(read_file)",
            GeminiHistoryFormatter.summarize(contents),
        )
    }

    @Test
    fun `thought signature is passed through verbatim`() {
        val contents = GeminiHistoryFormatter.formatContents(
            listOf(
                message("user", "看一下"),
                message(
                    "assistant",
                    contentJson = "[{\"type\":\"text\",\"text\":\"先想一下\",\"thoughtSignature\":\"SIG-TEXT\"}]",
                    toolCalls = listOf(call("call_1", "read_file", signature = "SIG-CALL")),
                ),
                message("tool", "{\"ok\":true}", toolCallId = "call_1"),
            ),
        )
        val modelParts = contents.getJSONObject(1).getJSONArray("parts")
        assertEquals("先想一下", modelParts.getJSONObject(0).getString("text"))
        assertEquals("SIG-TEXT", modelParts.getJSONObject(0).getString("thoughtSignature"))
        assertEquals("SIG-CALL", modelParts.getJSONObject(1).getString("thoughtSignature"))
        assertEquals(
            "read_file",
            modelParts.getJSONObject(1).getJSONObject("functionCall").getString("name"),
        )
    }

    @Test
    fun `repair renames tool role and never mutates the caller array`() {
        val source = JSONArray()
            .put(
                JSONObject().put("role", "assistant").put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "functionCall",
                            JSONObject().put("name", "read_file").put("args", JSONObject()),
                        ),
                    ),
                ),
            )
            .put(
                JSONObject().put("role", "tool").put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "functionResponse",
                            JSONObject().put("name", "read_file")
                                .put("response", JSONObject().put("ok", true)),
                        ),
                    ),
                ),
            )
        val before = source.toString()
        val repaired = GeminiHistoryFormatter.repairToolCallOrdering(source)

        assertEquals(before, source.toString())
        assertEquals(2, repaired.length())
        assertEquals("model", repaired.getJSONObject(0).getString("role"))
        assertEquals("user", repaired.getJSONObject(1).getString("role"))

        // 结果对象图与入参不共享：改结果不回写原数组。
        repaired.getJSONObject(0).getJSONArray("parts").put(JSONObject().put("text", "污染"))
        assertEquals(before, source.toString())
    }

    @Test
    fun `repair is idempotent`() {
        val source = JSONArray()
            .put(
                JSONObject().put("role", "model").put(
                    "parts",
                    JSONArray()
                        .put(JSONObject().put("text", "我来看看"))
                        .put(
                            JSONObject().put(
                                "functionCall",
                                JSONObject().put("name", "read_file")
                                    .put("args", JSONObject().put("path", "a.txt")),
                            ),
                        ),
                ),
            )
            .put(
                JSONObject().put("role", "user").put(
                    "parts",
                    JSONArray()
                        .put(
                            JSONObject().put(
                                "functionResponse",
                                JSONObject().put("name", "read_file")
                                    .put("response", JSONObject().put("ok", true)),
                            ),
                        )
                        .put(JSONObject().put("text", "结果如上")),
                ),
            )
            .put(
                JSONObject().put("role", "user").put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "functionResponse",
                            JSONObject().put("name", "unknown_tool")
                                .put("response", JSONObject()),
                        ),
                    ),
                ),
            )

        val once = GeminiHistoryFormatter.repairToolCallOrdering(source)
        val twice = GeminiHistoryFormatter.repairToolCallOrdering(once)
        assertEquals(once.toString(), twice.toString())
        assertEquals(
            "model:text+functionCall(read_file),user:functionResponse(read_file)+text",
            GeminiHistoryFormatter.summarize(once),
        )
    }

    private fun message(
        role: String,
        content: String = "",
        toolCalls: List<JSONObject> = emptyList(),
        toolCallId: String = "",
        contentJson: String = "",
    ): AgentModelClient.ConversationMessage = AgentModelClient.ConversationMessage(
        role = role,
        content = content,
        contentJson = contentJson,
        toolCallId = toolCallId,
        toolCallsJson = if (toolCalls.isEmpty()) "" else JSONArray(toolCalls).toString(),
    )

    private fun call(
        id: String,
        name: String,
        arguments: String = "{}",
        signature: String? = null,
    ): JSONObject = JSONObject().put("id", id).put("type", "function").also { entry ->
        signature?.let { entry.put("thoughtSignature", it) }
        entry.put("function", JSONObject().put("name", name).put("arguments", arguments))
    }
}
