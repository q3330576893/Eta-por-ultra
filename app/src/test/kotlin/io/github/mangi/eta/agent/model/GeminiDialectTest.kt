package io.github.mangi.eta.agent.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** Gemini 方言选择：显式优先、官方端点与自定义网关默认走 generateContent。 */
class GeminiDialectTest {

    @Test
    fun explicitValueWinsOverAddress() {
        assertEquals(
            GeminiDialect.INTERACTIONS,
            GeminiDialect.resolve(config(baseUrl = "https://generativelanguage.googleapis.com/v1beta", dialect = "interactions")),
        )
        assertEquals(
            GeminiDialect.GENERATE_CONTENT,
            GeminiDialect.resolve(config(baseUrl = "https://aiplatform.googleapis.com/v1", dialect = " generate_content ")),
        )
    }

    @Test
    fun unknownExplicitValueFallsBackToAddress() {
        assertEquals(
            GeminiDialect.GENERATE_CONTENT,
            GeminiDialect.resolve(config(baseUrl = "https://generativelanguage.googleapis.com/v1beta", dialect = "bogus")),
        )
    }

    @Test
    fun interactionsAddressStaysInteractive() {
        assertEquals(
            GeminiDialect.INTERACTIONS,
            GeminiDialect.resolve("https://generativelanguage.googleapis.com/v1beta/interactions/"),
        )
    }

    @Test
    fun developerApiUsesGenerateContent() {
        assertEquals(GeminiDialect.GENERATE_CONTENT, GeminiDialect.resolve("https://generativelanguage.googleapis.com"))
        assertEquals(GeminiDialect.GENERATE_CONTENT, GeminiDialect.resolve("https://generativelanguage.googleapis.com/v1beta"))
        assertEquals(GeminiDialect.GENERATE_CONTENT, GeminiDialect.resolve("https://generativelanguage.googleapis.com/v1"))
    }

    @Test
    fun versionSegmentAndModelsSuffixUseGenerateContent() {
        assertEquals(GeminiDialect.GENERATE_CONTENT, GeminiDialect.resolve("https://proxy.invalid/v1beta"))
        assertEquals(GeminiDialect.GENERATE_CONTENT, GeminiDialect.resolve("https://proxy.invalid/v2alpha1"))
        assertEquals(GeminiDialect.GENERATE_CONTENT, GeminiDialect.resolve("https://gateway.invalid/v1/models"))
    }

    @Test
    fun vertexUsesInteractions() {
        assertEquals(
            GeminiDialect.INTERACTIONS,
            GeminiDialect.resolve("https://us-central1-aiplatform.googleapis.com/v1/projects/p/locations/l"),
        )
    }

    @Test
    fun bareGatewayPrefixPrefersGenerateContent() {
        assertEquals(GeminiDialect.GENERATE_CONTENT, GeminiDialect.resolve("https://proxy.invalid/google"))
        assertEquals(GeminiDialect.GENERATE_CONTENT, GeminiDialect.resolve("http://127.0.0.1:8080"))
    }

    @Test
    fun blankAddressKeepsLegacyInteractions() {
        assertEquals(GeminiDialect.INTERACTIONS, GeminiDialect.resolve("   "))
        assertEquals(GeminiDialect.INTERACTIONS, GeminiDialect.resolve(config(baseUrl = "", dialect = "")))
    }

    private fun config(baseUrl: String, dialect: String): AgentModelClient.ModelConfig =
        AgentModelClient.ModelConfig(
            baseUrl = baseUrl,
            apiKey = "k",
            model = "gemini-2.5-pro",
            systemPrompt = "",
            geminiDialect = dialect,
        )
}
