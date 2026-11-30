package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA-02：空 reasoning_content 的出网投影矩阵。
 *
 * 网关对 `assistant.reasoning_content = ""` 常常直接 400，而本地记录必须保留“模型确实没给推理”
 * 这一事实，所以只在 Chat Completions 投影层剔空，历史本身不改写。
 */
class OpenAiRequestMessagesReasoningTest {

    private fun project(vararg messages: JSONObject): JSONArray =
        OpenAiRequestMessages.forChatCompletions(JSONArray().also { array ->
            messages.forEach(array::put)
        })

    private fun assistantWith(value: Any?): JSONObject = JSONObject().put("role", "assistant").put("content", "答案").also {
        when (value) {
            ABSENT -> Unit
            NULL -> it.put("reasoning_content", JSONObject.NULL)
            BLANK -> it.put("reasoning_content", "")
            WHITESPACE -> it.put("reasoning_content", "  \n\t ")
            else -> it.put("reasoning_content", value)
        }
    }

    @Test
    fun `missing reasoning key stays missing`() {
        val projected = project(assistantWith(ABSENT)).getJSONObject(0)
        assertFalse(projected.has("reasoning_content"))
    }

    @Test
    fun `null reasoning is stripped`() {
        val projected = project(assistantWith(NULL)).getJSONObject(0)
        assertFalse(projected.has("reasoning_content"))
    }

    @Test
    fun `empty reasoning is stripped`() {
        val projected = project(assistantWith(BLANK)).getJSONObject(0)
        assertFalse(projected.has("reasoning_content"))
    }

    @Test
    fun `whitespace reasoning is stripped`() {
        val projected = project(assistantWith(WHITESPACE)).getJSONObject(0)
        assertFalse(projected.has("reasoning_content"))
    }

    @Test
    fun `non blank reasoning is preserved verbatim`() {
        val projected = project(assistantWith("先分析，再回答。")).getJSONObject(0)
        assertEquals("先分析，再回答。", projected.getString("reasoning_content"))
    }

    @Test
    fun `projection is idempotent and leaves the source untouched`() {
        val source = JSONArray().put(assistantWith(BLANK)).put(
            JSONObject()
                .put("role", "assistant")
                .put("content", JSONObject.NULL)
                .put("reasoning_content", "")
                .put(
                    "tool_calls",
                    JSONArray().put(
                        JSONObject()
                            .put("id", "call_1")
                            .put("type", "function")
                            .put(
                                "function",
                                JSONObject().put("name", "read_file").put("arguments", "{}")
                            )
                    )
                )
        )
        val first = OpenAiRequestMessages.forChatCompletions(source)
        val second = OpenAiRequestMessages.forChatCompletions(source)
        assertFalse(first.getJSONObject(0).has("reasoning_content"))
        assertFalse(first.getJSONObject(1).has("reasoning_content"))
        assertTrue(first.getJSONObject(1).has("tool_calls"))
        assertEquals(second.toString(), first.toString())
        assertEquals("", source.getJSONObject(0).getString("reasoning_content"))
    }

    @Test
    fun `blank reasoning on a tool call turn is stripped but tool calls survive`() {
        val projected = project(
            JSONObject()
                .put("role", "assistant")
                .put("content", JSONObject.NULL)
                .put("reasoning_content", "")
                .put(
                    "tool_calls",
                    JSONArray().put(
                        JSONObject()
                            .put("id", "call_1")
                            .put("type", "function")
                            .put(
                                "function",
                                JSONObject().put("name", "list_dir").put("arguments", "{\"path\":\".\"}")
                            )
                    )
                ),
            JSONObject().put("role", "tool").put("tool_call_id", "call_1").put("content", "ok")
        )
        assertFalse(projected.getJSONObject(0).has("reasoning_content"))
        assertEquals("list_dir", projected.getJSONObject(0).getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
        assertEquals("call_1", projected.getJSONObject(1).getString("tool_call_id"))
    }

    @Test
    fun `non string reasoning payload is stripped instead of crashing`() {
        val projected = project(
            JSONObject()
                .put("role", "assistant")
                .put("content", "答案")
                .put("reasoning_content", JSONObject().put("unexpected", true))
        ).getJSONObject(0)
        assertFalse(projected.has("reasoning_content"))
    }

    private companion object {
        private const val ABSENT = "<absent>"
        private const val NULL = "<null>"
        private const val BLANK = "<blank>"
        private const val WHITESPACE = "<whitespace>"
    }
}
