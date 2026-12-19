package io.github.mangi.eta.agent.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactionHandoffTest {

    private fun doc(vararg sections: Pair<String, List<String>>) =
        HandoffDocument(sections.map { HandoffSection(it.first, it.second) })

    @Test
    fun rendersSectionsInOrder() {
        val text = CompactionHandoff.render(doc("已完成" to listOf("修完门禁"), "待办" to listOf("发版")))
        assertEquals("## 已完成\n- 修完门禁\n## 待办\n- 发版\n", text)
    }

    @Test
    fun skipsBlankSections() {
        val text = CompactionHandoff.render(doc("已完成" to listOf("a"), "  " to listOf("b"), "空" to emptyList()))
        assertEquals("## 已完成\n- a\n", text)
    }

    @Test
    fun trimsBulletsAndFlattensNewlines() {
        val text = CompactionHandoff.render(doc("事实" to listOf("  两行\n内容  ", "", "  ")))
        assertEquals("## 事实\n- 两行 内容\n", text)
    }

    @Test
    fun dropsWholeBulletsWhenOverBudget() {
        val document = doc("待办" to listOf("第一件事", "第二件事", "第三件事", "第四件事"))
        val text = CompactionHandoff.render(document, maxChars = 30)
        assertFalse(text.contains("第四件事"))
        assertTrue(text.contains("（另有 1 条未显示）"))
    }

    @Test
    fun truncatesSingleOversizedBullet() {
        val long = "很长的条目".repeat(20)
        val text = CompactionHandoff.render(doc("事实" to listOf(long)), maxChars = 30)
        assertTrue(text.length <= 30)
        assertTrue(text.contains("…"))
        assertFalse(text.contains(long))
    }

    @Test
    fun nonPositiveBudgetRendersEmpty() {
        assertEquals("", CompactionHandoff.render(doc("已完成" to listOf("a")), maxChars = 0))
    }

    @Test
    fun parseRoundTripsRenderedText() {
        val original = doc("已完成" to listOf("a", "b"), "待办" to listOf("c"))
        assertEquals(original, CompactionHandoff.parse(CompactionHandoff.render(original)))
    }

    @Test
    fun parseIgnoresNoiseLines() {
        val text = "前言随便写\n## 已完成\n- a\n普通行\n- b\n### 小标题\n- c\n"
        // `### 小标题` 不是 `## ` 段标题，它下面的 `- c` 仍归上一个段落。
        assertEquals(doc("已完成" to listOf("a", "b", "c")), CompactionHandoff.parse(text))
    }

    @Test
    fun parseReturnsEmptyDocumentForBlankText() {
        assertTrue(CompactionHandoff.parse("   ").isEmpty)
        assertTrue(CompactionHandoff.parse("").sections.isEmpty())
    }

    @Test
    fun mergeKeepsFirstTitleOrderAndDedupes() {
        val first = doc("已完成" to listOf("a"), "待办" to listOf("x"))
        val second = doc("待办" to listOf("x", "y"), "事实" to listOf("z"))
        val merged = CompactionHandoff.merge(listOf(first, second))
        assertEquals(listOf("已完成", "待办", "事实"), merged.sections.map { it.title })
        assertEquals(listOf("x", "y"), merged.sections[1].bullets)
    }

    @Test
    fun mergeDropsBlankTitles() {
        val merged = CompactionHandoff.merge(listOf(doc(" " to listOf("a")), doc("已完成" to listOf("b"))))
        assertEquals(listOf("已完成"), merged.sections.map { it.title })
    }

    @Test
    fun chineseBulletsSurviveRoundTrip() {
        val original = doc("交接" to listOf("终端 64 KB 滑窗待接线", "模型输出上限需 Room 迁移"))
        assertEquals(original, CompactionHandoff.parse(CompactionHandoff.render(original)))
    }
}
