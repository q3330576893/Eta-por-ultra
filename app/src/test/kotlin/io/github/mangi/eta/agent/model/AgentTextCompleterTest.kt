package io.github.mangi.eta.agent.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 翻译提示词是纯函数：目标语言必须落进提示词，且输出约束（只给译文、保留 Markdown）不随语言变化。
 */
class AgentTextCompleterTest {

    @Test
    fun translationPromptNamesTheTargetLanguage() {
        val prompt = translationSystemPrompt("日本語")
        assertTrue("目标语言必须出现在提示词里", prompt.contains("日本語"))
    }

    @Test
    fun translationPromptKeepsOutputContractStableAcrossLanguages() {
        val zh = translationSystemPrompt("中文")
        val en = translationSystemPrompt("English")
        val contract = "只输出译文本身"
        assertTrue(zh.contains(contract))
        assertTrue(en.contains(contract))
        // 两种语言下除目标语言名外，提示词其余部分完全一致。
        assertEquals(
            zh.replace("中文", ""),
            en.replace("English", ""),
        )
    }

    @Test
    fun translationCharLimitMatchesPromptClaim() {
        // 提示词里向模型承诺的上限与实际截断上限必须一致，否则长译文会被静默腰斩。
        assertTrue(translationSystemPrompt("中文").contains("8000"))
        assertEquals(8_000, MAX_TRANSLATION_CHARS)
    }
}
