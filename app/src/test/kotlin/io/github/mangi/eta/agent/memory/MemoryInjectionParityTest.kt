package io.github.mangi.eta.agent.memory

import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.model.AgentPromptBuilder
import io.github.mangi.eta.agent.skill.SkillContext
import io.github.mangi.eta.data.repository.AgentMemorySnapshot
import io.github.mangi.eta.ui.screens.memory.MemoryInjectionPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercise the production session-pin and final system-message path, not only the budget formula. */
class MemoryInjectionParityTest {
    @Test
    fun savedPreviewMatchesProductionBodyAndReportForSmallLargeAndUnknownWindows() {
        val content = "$MEMORY_CORE_HEADING\n" +
            (1..2_000).joinToString("\n\n") { "entry-$it 中😀 " + "事实".repeat(12) } +
            "\n# 详情\n按需读取"
        val snapshot = snapshot(content)
        val conversationId = "eta19-preview-runtime-parity"
        try {
            listOf<Int?>(16_000, 1_000_000, null, 0, -1, 127_999).forEach { window ->
                val runtime = ConversationMemoryPins.contextFor(conversationId, snapshot, window)
                val preview = MemoryInjectionPreview.build(content, enabled = true, contextWindow = window)
                val report = requireNotNull(preview.budgetReport)
                val message = systemTexts(runtime, window).single { it.contains("<memory_core>\n") }

                assertEquals(preview.budgetReport, runtime.budgetReport)
                assertEquals(preview.coreContent, runtime.coreContent)
                assertEquals(preview.headingIndex, runtime.headingIndex)
                assertEquals(preview.byteSize, runtime.byteSize)
                assertEquals(preview.coreContent.length, report.usedChars)
                assertTrue(message.contains("core_budget_chars=${report.totalChars}"))
                assertTrue(message.contains("bytes=${content.toByteArray(Charsets.UTF_8).size}"))
                assertTrue(message.contains("<memory_core>\n${preview.coreContent}\n"))
                assertTrue(message.contains("<memory_headings>\n${preview.headingIndex}\n</memory_headings>"))
                assertEquals(content, snapshot.content)
            }
        } finally {
            ConversationMemoryPins.forget(conversationId)
        }
    }

    @Test
    fun productionPromptContainsTheExactEmojiSafeOversizedPrefix() {
        val body = "a".repeat(MemoryBudget.snapshot(16_000).availableChars - 1) + "😀tail"
        val context = MemoryInjectionPreview.build("$MEMORY_CORE_HEADING\n$body", true, 16_000)
        val report = requireNotNull(context.budgetReport)
        val message = systemTexts(context, 16_000).single { it.contains("<memory_core>\n") }
        val renderedBody = message.substringAfter("<memory_core>\n")
            .substringBefore("\n[核心记忆超出自动注入预算")

        assertEquals(context.coreContent, renderedBody)
        assertEquals(renderedBody.length, report.usedChars)
        assertEquals(renderedBody.length - report.fixedInjectedChars, report.oversizedInjectedChars)
        assertEquals(3_999, report.usedChars)
        assertFalse(renderedBody.last().isHighSurrogate())
    }

    @Test
    fun disabledPreviewNeverReachesTheProductionMemorySystemMessage() {
        val disabled = MemoryInjectionPreview.build("$MEMORY_CORE_HEADING\n不应注入", false, 128_000)
        val messages = systemTexts(disabled, 128_000)

        assertEquals(AgentMemoryContext.DISABLED, disabled)
        assertFalse(messages.any { it.contains("<memory_core>") || it.contains("<memory_headings>") })
        assertFalse(messages.any { it.contains("revision=") || it.contains("不应注入") })
    }

    private fun systemTexts(context: AgentMemoryContext, window: Int?): List<String> {
        val messages = AgentPromptBuilder.buildSystemMessages(
            config = AgentModelClient.ModelConfig(
                baseUrl = "https://example.invalid/v1",
                apiKey = "test-key",
                model = "eta19-budget-test",
                systemPrompt = "",
                contextWindow = window,
            ),
            skillContext = SkillContext.EMPTY,
            memoryContext = context,
            rootAvailable = false,
        )
        return (0 until messages.length()).map { messages.getJSONObject(it).getString("content") }
    }

    private fun snapshot(content: String): AgentMemorySnapshot = AgentMemorySnapshot(
        content = content,
        revision = "f".repeat(64),
        byteSize = content.toByteArray(Charsets.UTF_8).size,
        lineCount = content.lines().size,
    )
}
