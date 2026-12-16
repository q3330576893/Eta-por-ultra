package io.github.mangi.eta.agent.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomBodyFilterTest {
    @Test
    fun blankInputMeansNoCustomBody() {
        val result = CustomBodyFilter.parseJsonObject("   ")

        assertTrue(result is CustomBodyFilter.ParseResult.Valid)
        val valid = result as CustomBodyFilter.ParseResult.Valid
        assertEquals(emptyList<Any>(), valid.entries)
        assertFalse(valid.hasThinkingKeys)
        assertEquals("", CustomBodyFilter.formatJsonObject(valid.entries))
    }

    @Test
    fun parseAndFormatRoundTripKeepsValues() {
        val raw = """{"max_tokens":4096,"temperature":0.2,"top_k":40}"""

        val parsed = CustomBodyFilter.parseJsonObject(raw) as CustomBodyFilter.ParseResult.Valid
        assertEquals(listOf("max_tokens", "temperature", "top_k"), parsed.entries.map { it.key })
        assertFalse(parsed.hasThinkingKeys)

        val formatted = CustomBodyFilter.formatJsonObject(parsed.entries)
        val reparsed = CustomBodyFilter.parseJsonObject(formatted) as CustomBodyFilter.ParseResult.Valid
        assertEquals(parsed.entries, reparsed.entries)
    }

    @Test
    fun protectedKeysAreRejectedInsteadOfSilentlyDropped() {
        val error = CustomBodyFilter.parseJsonObject("""{"messages":[]}""")

        assertEquals(
            CustomBodyFilter.ParseResult.Invalid(
                CustomBodyFilter.CustomBodyValidationError.ProtectedKey("messages"),
            ),
            error,
        )
        assertTrue(CustomBodyFilter.isProtected("system"))
        assertFalse(CustomBodyFilter.isProtected("max_tokens"))
        assertEquals(
            listOf("temperature"),
            CustomBodyFilter.sanitize(
                listOf(
                    io.github.mangi.eta.data.model.CustomBody("temperature", kotlinx.serialization.json.JsonPrimitive(0.3)),
                    io.github.mangi.eta.data.model.CustomBody("tools", kotlinx.serialization.json.JsonArray(emptyList())),
                ),
            ).map { it.key },
        )
    }

    @Test
    fun malformedInputsReportSpecificErrors() {
        assertEquals(
            CustomBodyFilter.ParseResult.Invalid(CustomBodyFilter.CustomBodyValidationError.InvalidJson),
            CustomBodyFilter.parseJsonObject("""{"max_tokens":}"""),
        )
        assertEquals(
            CustomBodyFilter.ParseResult.Invalid(CustomBodyFilter.CustomBodyValidationError.NotJsonObject),
            CustomBodyFilter.parseJsonObject("""[1,2,3]"""),
        )
        assertEquals(
            CustomBodyFilter.ParseResult.Invalid(CustomBodyFilter.CustomBodyValidationError.BlankKey),
            CustomBodyFilter.parseJsonObject("""{"":1}"""),
        )
    }

    @Test
    fun oversizedBodyIsRejectedBeforeParsing() {
        val raw = """{"padding":"${"x".repeat(CustomBodyFilter.MAX_JSON_BYTES)}"}"""

        assertEquals(
            CustomBodyFilter.ParseResult.Invalid(CustomBodyFilter.CustomBodyValidationError.TooLarge),
            CustomBodyFilter.parseJsonObject(raw),
        )
    }

    @Test
    fun nestedThinkingKeysAreDetected() {
        val direct = CustomBodyFilter.parseJsonObject("""{"thinking":{"type":"enabled","budget_tokens":2048}}""")
        assertTrue((direct as CustomBodyFilter.ParseResult.Valid).hasThinkingKeys)

        val nested = CustomBodyFilter.parseJsonObject("""{"extra_body":{"reasoning_effort":"high"}}""")
        assertTrue((nested as CustomBodyFilter.ParseResult.Valid).hasThinkingKeys)

        val plain = CustomBodyFilter.parseJsonObject("""{"extra_body":{"seed":1}}""")
        assertFalse((plain as CustomBodyFilter.ParseResult.Valid).hasThinkingKeys)
    }
}
