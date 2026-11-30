package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA-03：脱敏后的历史必须是「不可执行的历史记录」，不能被当成本轮的真实工具调用。
 */
class SensitiveHistoryProjectionTest {
    private fun assistantWithCall(id: String, name: String, arguments: String) = JSONObject()
        .put("role", "assistant")
        .put("content", "")
        .put("tool_calls", JSONArray().put(
            JSONObject()
                .put("id", id)
                .put("type", "function")
                .put("function", JSONObject().put("name", name).put("arguments", arguments)),
        ))

    private fun toolResult(id: String, content: String) = JSONObject()
        .put("role", "tool")
        .put("tool_call_id", id)
        .put("content", content)

    @Test
    fun argumentsMarkerIsRecognizedAsJsonAndAsString() {
        val marker = SensitiveHistoryProjection.argumentsMarker()
        assertTrue(SensitiveHistoryProjection.isArgumentsMarker(marker))
        assertTrue(SensitiveHistoryProjection.isArgumentsMarker(JSONObject(marker)))
        // 老 checkpoint 只写了 {redacted:true}，仍然要能认出来。
        assertTrue(SensitiveHistoryProjection.isArgumentsMarker("{\"redacted\":true}"))
    }

    @Test
    fun ordinaryArgumentsThatMentionRedactedAreNotMarkers() {
        assertFalse(
            SensitiveHistoryProjection.isArgumentsMarker(
                "{\"redacted\":true,\"path\":\"/sdcard/a.txt\"}",
            ),
        )
        assertFalse(SensitiveHistoryProjection.isArgumentsMarker("{\"redacted\":false}"))
        assertFalse(SensitiveHistoryProjection.isArgumentsMarker("not json"))
        assertFalse(SensitiveHistoryProjection.isArgumentsMarker(null))
    }

    @Test
    fun resultMarkerCarriesVersionStatusAndNotice() {
        val marker = JSONObject(SensitiveHistoryProjection.resultMarker("{\"ok\":false}"))
        assertEquals("failed", marker.optString("status"))
        assertEquals(SensitiveHistoryProjection.OMITTED, marker.optString("notice"))
        assertTrue(marker.has("_eta_private_tool_history"))
    }

    @Test
    fun projectionDropsTheCallAndItsResultAndLeavesAVersionedNotice() {
        val history = JSONArray()
            .put(JSONObject().put("role", "user").put("content", "读一下这个文件"))
            .put(assistantWithCall("call_1", "read_file", SensitiveHistoryProjection.argumentsMarker()))
            .put(toolResult("call_1", SensitiveHistoryProjection.resultMarker("{\"ok\":true,\"data\":\"secret\"}")))

        val projected = SensitiveHistoryProjection.forModel(history)
        assertEquals(2, projected.length())
        val assistant = projected.getJSONObject(1)
        assertFalse(assistant.has("tool_calls"))
        val notice = assistant.optString("content")
        assertTrue(notice, notice.contains("Private tool history v1"))
        assertTrue(notice, notice.contains("call_1"))
        assertTrue(notice, notice.contains("read_file"))
        assertTrue(notice, notice.contains("success"))
        assertTrue(notice, notice.contains("historical record"))
        // 原始参数与原始结果一个字都不能留下。
        val rendered = projected.toString()
        assertFalse(rendered.contains("secret"))
        assertEquals(-1, rendered.indexOf("redacted"))
    }

    @Test
    fun unredactedCallsSurviveTheProjection() {
        val history = JSONArray()
            .put(assistantWithCall("call_1", "read_file", "{\"path\":\"/sdcard/a.txt\"}"))
            .put(toolResult("call_1", "{\"ok\":true}"))
        val projected = SensitiveHistoryProjection.forModel(history)
        assertEquals(2, projected.length())
        assertEquals(
            "read_file",
            projected.getJSONObject(0).getJSONArray("tool_calls").getJSONObject(0)
                .getJSONObject("function").optString("name"),
        )
    }

    @Test
    fun mixedRoundsKeepTheOrdinaryCallAndRedactOnlyTheSensitiveOne() {
        val calls = JSONArray()
            .put(
                JSONObject().put("id", "call_ok").put("type", "function")
                    .put("function", JSONObject().put("name", "list_files").put("arguments", "{\"dir\":\"/sdcard\"}")),
            )
            .put(
                JSONObject().put("id", "call_secret").put("type", "function")
                    .put("function", JSONObject().put("name", "read_file").put("arguments", SensitiveHistoryProjection.argumentsMarker())),
            )
        val history = JSONArray()
            .put(JSONObject().put("role", "assistant").put("content", "").put("tool_calls", calls))
            .put(toolResult("call_ok", "{\"ok\":true}"))
            .put(toolResult("call_secret", SensitiveHistoryProjection.resultMarker("{\"ok\":true}")))

        val projected = SensitiveHistoryProjection.forModel(history)
        val assistant = projected.getJSONObject(0)
        val kept = assistant.getJSONArray("tool_calls")
        assertEquals(1, kept.length())
        assertEquals("call_ok", kept.getJSONObject(0).optString("id"))
        assertTrue(projected.toString().contains("call_secret"))
        assertEquals(2, projected.length())
    }

    @Test
    fun providerCarryOverKeysAreRemovedFromRedactedMessages() {
        val message = assistantWithCall("call_1", "read_file", SensitiveHistoryProjection.argumentsMarker())
            .put("_eta_openai_responses", "{\"arguments\":\"raw secret\"}")
            .put("_eta_anthropic", "{\"input\":{\"path\":\"secret\"}}")
        val history = JSONArray().put(message)
        val rendered = SensitiveHistoryProjection.forModel(history).toString()
        assertFalse(rendered.contains("_eta_openai_responses"))
        assertFalse(rendered.contains("_eta_anthropic"))
        assertFalse(rendered.contains("secret"))
    }

    @Test
    fun projectionIsIdempotent() {
        val history = JSONArray()
            .put(assistantWithCall("call_1", "read_file", SensitiveHistoryProjection.argumentsMarker()))
            .put(toolResult("call_1", SensitiveHistoryProjection.resultMarker("{\"ok\":true}")))
        val once = SensitiveHistoryProjection.forModel(history)
        val twice = SensitiveHistoryProjection.forModel(once)
        assertEquals(once.toString(), twice.toString())
    }

    @Test
    fun blankReasoningIsStrippedAndRealReasoningIsKept() {
        val blank = JSONObject().put("role", "assistant").put("content", "hi").put("reasoning_content", "   ")
        SensitiveHistoryProjection.normalizeReasoning(blank)
        assertNull(blank.opt("reasoning_content"))

        val real = JSONObject().put("role", "assistant").put("reasoning_content", "先看目录再读文件")
        SensitiveHistoryProjection.normalizeReasoning(real)
        assertEquals("先看目录再读文件", real.optString("reasoning_content"))
    }
}
