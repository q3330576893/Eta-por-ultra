package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ProviderProtocolCompat] 的纯 JVM 回归测试（无 Robolectric）。
 *
 * 每个用例对应上游 Eta v4.0.2 的一条发送边界行为，见各测试方法内的文件与行号注释。
 */
class ProviderProtocolCompatTest {
    // ---- normalizeToolArguments：上游 `arguments.ifBlank { "{}" }` ----

    @Test
    fun blankToolArgumentsFallBackToEmptyObject() {
        listOf(null, "", "   ", "\t\n").forEach { raw ->
            assertEquals("{}", ProviderProtocolCompat.normalizeToolArguments(raw))
        }
    }

    @Test
    fun objectToolArgumentsArePreservedVerbatim() {
        val city = """{"city":"北京","days":3}"""
        assertEquals(city, ProviderProtocolCompat.normalizeToolArguments(city))
        assertEquals(city, ProviderProtocolCompat.normalizeToolArguments("  $city  "))

        val nested = """{"query":{"text":"eta","limit":5},"tags":["a","b"]}"""
        assertEquals(nested, ProviderProtocolCompat.normalizeToolArguments(nested))
        assertEquals("{}", ProviderProtocolCompat.normalizeToolArguments("{}"))
    }

    @Test
    fun nonObjectToolArgumentsFallBackToEmptyObject() {
        listOf("[]", "[1,2]", "null", "42", "\"text\"", "true", "{oops", """{"a":1}}""", "{}x").forEach { raw ->
            assertEquals(raw, "{}", ProviderProtocolCompat.normalizeToolArguments(raw))
        }
    }

    // ---- normalizeToolParameters：上游 OpenAiToolSchema.normalize ----

    @Test
    fun requiredOnlyUnionBranchesExpandIntoCompleteObjectSchemas() {
        val source = """{"type":"object","properties":{"a":{"type":"string"},"b":{"type":"string"}},""" +
            """"additionalProperties":false,"oneOf":[{"required":["a"]},{"required":["b"]}]}"""
        val normalized = JSONObject(ProviderProtocolCompat.normalizeToolParameters(source))

        assertEquals("object", normalized.getString("type"))
        assertFalse(normalized.getBoolean("additionalProperties"))
        val branches = normalized.getJSONArray("oneOf")
        assertEquals(2, branches.length())
        assertEquals(listOf("a"), strings(branches.getJSONObject(0).getJSONArray("required")))
        assertEquals(listOf("b"), strings(branches.getJSONObject(1).getJSONArray("required")))
        assertEquals(
            setOf("a", "b"),
            keysOf(branches.getJSONObject(0).getJSONObject("properties")),
        )
        assertTrue(branches.getJSONObject(0).has("additionalProperties"))
        assertFalse(branches.getJSONObject(0).getBoolean("additionalProperties"))
        assertFalse(branches.getJSONObject(0).has("oneOf"))

        // 源对象不被修改（上游同样对副本操作）。
        assertEquals(1, JSONObject(source).getJSONArray("oneOf").getJSONObject(0).length())
    }

    @Test
    fun rootRequiredMergesWithBranchRequiredWithoutDuplicates() {
        val source = """{"type":"object","required":["a"],"properties":{"a":{"type":"string"},"b":{}},""" +
            """"anyOf":[{"required":["a","b"]},{"required":["b"]}]}"""
        val branches = JSONObject(ProviderProtocolCompat.normalizeToolParameters(source))
            .getJSONArray("anyOf")
        assertEquals(2, branches.length())
        assertEquals(listOf("a", "b"), strings(branches.getJSONObject(0).getJSONArray("required")))
        assertEquals(listOf("a", "b"), strings(branches.getJSONObject(1).getJSONArray("required")))
    }

    @Test
    fun completeBranchesAndReferencedSchemasAreLeftUntouched() {
        val fixtures = listOf(
            // 分支已带 type/properties，不是只声明 required 的简写。
            """{"type":"object","properties":{"a":{}},"oneOf":[{"type":"object","required":["a"],""" +
                """"properties":{"a":{}}},{"type":"object","required":["b"]}]}""",
            // union 在嵌套层，不在根级。
            """{"type":"object","properties":{"v":{"anyOf":[{"type":"string"},{"type":"number"}]}}}""",
            // 含 `${'$'}ref`：复制会改变引用解析作用域。
            """{"type":"object","properties":{"a":{"${'$'}ref":"#/${'$'}defs/x"}},"oneOf":[{"required":["a"]}]}""",
            // 含 `${'$'}defs` 锚点。
            """{"type":"object","${'$'}defs":{"x":{}},"oneOf":[{"required":["a"]}]}""",
            // 根级不是 object。
            """{"type":"array","items":{"oneOf":[{"required":["a"]}]}}""",
            // 空 union。
            """{"type":"object","properties":{"a":{}},"oneOf":[]}""",
        )
        fixtures.forEach { fixture ->
            val canonical = JSONObject(fixture).toString()
            assertEquals(canonical, ProviderProtocolCompat.normalizeToolParameters(fixture))
        }
    }

    @Test
    fun missingOrNonObjectParametersBecomeEmptyObjectSchema() {
        listOf(null, "", "   ", "[1]", "\"x\"", "{oops", "null").forEach { raw ->
            assertEquals(raw, "{}", ProviderProtocolCompat.normalizeToolParameters(raw))
        }
    }

    // ---- orderToolCalls：上游 Vertex 按发出顺序配对 + 流式 sortedBy(index) ----

    @Test
    fun outOfOrderIndexesAreSortedAndMissingIndexIsFilled() {
        val calls = JSONArray()
            .put(JSONObject().put("id", "fifth").put("index", 5))
            .put(JSONObject().put("id", "missing"))
            .put(JSONObject().put("id", "second").put("index", 2))
        val ordered = JSONArray(ProviderProtocolCompat.orderToolCalls(calls.toString()))

        assertEquals(3, ordered.length())
        assertEquals(listOf("missing", "second", "fifth"), ids(ordered))
        assertEquals(listOf(0, 2, 5), indexes(ordered))
    }

    @Test
    fun callsWithoutAnyIndexKeepTheirOrderAndGetSequentialIndexes() {
        val calls = JSONArray()
            .put(JSONObject().put("id", "first"))
            .put(JSONObject().put("id", "second"))
            .put(JSONObject().put("id", "third").put("index", "not-a-number"))
        val ordered = JSONArray(ProviderProtocolCompat.orderToolCalls(calls.toString()))

        assertEquals(listOf("first", "second", "third"), ids(ordered))
        assertEquals(listOf(0, 1, 2), indexes(ordered))
    }

    @Test
    fun duplicateIndexesAreReassignedToTheNextFreeSlot() {
        val calls = JSONArray()
            .put(JSONObject().put("id", "winner").put("index", 1))
            .put(JSONObject().put("id", "duplicate").put("index", 1))
            .put(JSONObject().put("id", "negative").put("index", -4))
        val ordered = JSONArray(ProviderProtocolCompat.orderToolCalls(calls.toString()))

        // 重复的 1 与越界的 -4 都被重排到最小可用槽位，按出现顺序取 0 与 2。
        assertEquals(listOf("duplicate", "winner", "negative"), ids(ordered))
        assertEquals(listOf(0, 1, 2), indexes(ordered))
        assertEquals("winner", ordered.getJSONObject(1).getString("id"))
    }

    @Test
    fun nonObjectEntriesKeepTheirOrderAtTheTail() {
        val calls = JSONArray()
            .put(JSONObject().put("id", "late").put("index", 3))
            .put(7)
            .put(JSONObject().put("id", "early").put("index", 1))
            .put("junk")
        val ordered = JSONArray(ProviderProtocolCompat.orderToolCalls(calls.toString()))

        assertEquals(4, ordered.length())
        assertEquals("early", ordered.getJSONObject(0).getString("id"))
        assertEquals("late", ordered.getJSONObject(1).getString("id"))
        assertEquals(7, ordered.get(2))
        assertEquals("junk", ordered.get(3))
    }

    @Test
    fun nonArrayInputYieldsEmptyArray() {
        listOf(null, "", "{}", "not json", "\"x\"").forEach { raw ->
            assertEquals(raw, "[]", ProviderProtocolCompat.orderToolCalls(raw))
        }
    }

    // ---- sanitizeForModelSwitch：上游 stripForeignReplayState + ALNUM_9 ----

    @Test
    fun reasoningFieldsAreDroppedForOpenAiFamilyTargets() {
        val messages = JSONArray()
            .put(
                JSONObject()
                    .put("role", "assistant")
                    .put("content", "答复")
                    .put("reasoning_content", "思考")
                    .put("reasoning", JSONObject().put("summary", "思考"))
                    .put("reasoning_details", JSONArray().put(JSONObject().put("type", "text"))),
            )
        val sanitized = JSONArray(
            ProviderProtocolCompat.sanitizeForModelSwitch(messages.toString(), "openai"),
        ).getJSONObject(0)

        assertEquals("答复", sanitized.getString("content"))
        assertFalse(sanitized.has("reasoning_content"))
        assertFalse(sanitized.has("reasoning"))
        assertFalse(sanitized.has("reasoning_details"))
    }

    @Test
    fun reasoningFieldsSurviveForReasoningAwareSources() {
        listOf("deepseek", "openrouter", " DeepSeek ").forEach { target ->
            val messages = JSONArray()
                .put(
                    JSONObject()
                        .put("role", "assistant")
                        .put("content", "")
                        .put("reasoning_content", "思考"),
                )
            val sanitized = JSONArray(
                ProviderProtocolCompat.sanitizeForModelSwitch(messages.toString(), target),
            ).getJSONObject(0)
            assertEquals(target, "思考", sanitized.getString("reasoning_content"))
        }
    }

    @Test
    fun anthropicThinkingFieldsAreDroppedOnlyForForeignTargets() {
        val messages = JSONArray()
            .put(
                JSONObject()
                    .put("role", "assistant")
                    .put("content", "答复")
                    .put("thinking", "思维链")
                    .put("signature", "sig-1")
                    .put("redacted_thinking", "redacted"),
            )

        val foreign = JSONArray(
            ProviderProtocolCompat.sanitizeForModelSwitch(messages.toString(), "openai"),
        ).getJSONObject(0)
        assertFalse(foreign.has("thinking"))
        assertFalse(foreign.has("signature"))
        assertFalse(foreign.has("redacted_thinking"))

        val anthropic = JSONArray(
            ProviderProtocolCompat.sanitizeForModelSwitch(messages.toString(), "anthropic"),
        ).getJSONObject(0)
        assertEquals("思维链", anthropic.getString("thinking"))
        assertEquals("sig-1", anthropic.getString("signature"))
    }

    @Test
    fun mistralTargetsReceiveAlnum9ToolCallIdsThatStayPaired() {
        val valid = "abc123XYZ"
        val messages = JSONArray()
            .put(
                JSONObject()
                    .put("role", "assistant")
                    .put(
                        "tool_calls",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("id", valid)
                                    .put("type", "function")
                                    .put("function", JSONObject().put("name", "keep").put("arguments", "{}")),
                            )
                            .put(
                                JSONObject()
                                    .put("id", "toolu_01|weird id")
                                    .put("type", "function")
                                    .put("function", JSONObject().put("name", "rename").put("arguments", "{}")),
                            ),
                    ),
            )
            .put(JSONObject().put("role", "tool").put("tool_call_id", "toolu_01|weird id").put("content", "ok"))
            .put(JSONObject().put("role", "tool").put("tool_call_id", valid).put("content", "ok"))

        val sanitized = JSONArray(
            ProviderProtocolCompat.sanitizeForModelSwitch(messages.toString(), "mistral"),
        )
        val callIds = sanitized.getJSONObject(0).getJSONArray("tool_calls")
        val kept = callIds.getJSONObject(0).getString("id")
        val renamed = callIds.getJSONObject(1).getString("id")

        assertEquals(valid, kept)
        assertTrue(renamed, ALNUM9.matches(renamed))
        assertNotEquals("toolu_01|weird id", renamed)
        assertEquals(renamed, sanitized.getJSONObject(1).getString("tool_call_id"))
        assertEquals(kept, sanitized.getJSONObject(2).getString("tool_call_id"))
    }

    @Test
    fun unrelatedFieldsArePreservedAcrossSanitization() {
        val messages = JSONArray()
            .put(
                JSONObject()
                    .put("role", "user")
                    .put("content", "hi")
                    .put("meta", JSONObject().put("k", 1)),
            )
            .put(JSONObject().put("role", "assistant").put("content", "hello"))
        val sanitized = JSONArray(
            ProviderProtocolCompat.sanitizeForModelSwitch(messages.toString(), "openai"),
        )

        assertEquals(2, sanitized.length())
        assertEquals(1, sanitized.getJSONObject(0).getJSONObject("meta").getInt("k"))
        assertEquals("hello", sanitized.getJSONObject(1).getString("content"))
    }

    @Test
    fun nonArrayMessageInputYieldsEmptyArray() {
        listOf(null, "", "{}", "not json").forEach { raw ->
            assertEquals(raw, "[]", ProviderProtocolCompat.sanitizeForModelSwitch(raw, "openai"))
        }
    }

    // ---- supportsStreamUsageOptions：上游 ProtocolCompat 的 Mistral/OpenRouter 例外 ----

    @Test
    fun openRouterAndMistralOmitStreamUsageOptions() {
        assertFalse(ProviderProtocolCompat.supportsStreamUsageOptions("openrouter"))
        assertFalse(ProviderProtocolCompat.supportsStreamUsageOptions(" OPENROUTER ", null))
        assertFalse(ProviderProtocolCompat.supportsStreamUsageOptions("mistral"))
    }

    @Test
    fun mistralBaseUrlIsDetectedWithoutADedicatedSourceType() {
        assertFalse(
            ProviderProtocolCompat.supportsStreamUsageOptions("custom", "https://api.mistral.ai/v1"),
        )
        assertFalse(
            ProviderProtocolCompat.supportsStreamUsageOptions(
                "custom",
                "https://proxy.example.com/mistral/v1",
            ),
        )
        assertTrue(
            ProviderProtocolCompat.supportsStreamUsageOptions("custom", "https://gateway.example.com/v1"),
        )
    }

    @Test
    fun otherSourcesKeepStreamUsageOptions() {
        listOf("openai", "deepseek", "siliconflow", "custom", null).forEach { source ->
            assertTrue(source.toString(), ProviderProtocolCompat.supportsStreamUsageOptions(source))
        }
    }

    private fun strings(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }

    private fun keysOf(json: JSONObject): Set<String> =
        buildSet {
            val iterator = json.keys()
            while (iterator.hasNext()) add(iterator.next())
        }

    private fun ids(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getJSONObject(it).getString("id") }

    private fun indexes(array: JSONArray): List<Int> =
        (0 until array.length()).map { array.getJSONObject(it).getInt("index") }

    private companion object {
        val ALNUM9 = Regex("^[a-zA-Z0-9]{9}$")
    }
}
