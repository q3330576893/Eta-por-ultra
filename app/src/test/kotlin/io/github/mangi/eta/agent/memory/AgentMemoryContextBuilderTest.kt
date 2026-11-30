package io.github.mangi.eta.agent.memory

import io.github.mangi.eta.data.repository.AgentMemorySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentMemoryContextBuilderTest {
    @Test
    fun coreBudgetTracksWindowWithSafeUnknownFallback() {
        assertEquals(8_000, AgentMemoryContextBuilder.coreBudgetChars(null))
        assertEquals(8_000, AgentMemoryContextBuilder.coreBudgetChars(128_000))
        assertEquals(16_000, AgentMemoryContextBuilder.coreBudgetChars(256_000))
        assertEquals(32_000, AgentMemoryContextBuilder.coreBudgetChars(1_000_000))
        assertEquals(4_000, AgentMemoryContextBuilder.coreBudgetChars(16_000))
    }

    @Test
    fun injectsOnlyCoreSectionAndBoundedHeadingIndex() {
        val content = "# 核心记忆\n长期偏好\n## 关系\n家人\n# 详细背景\n不应自动注入"
        val context = AgentMemoryContextBuilder.build(snapshot(content), 128_000)

        assertEquals("# 核心记忆\n长期偏好\n## 关系\n家人", context.coreContent)
        assertFalse(context.coreContent.contains("不应自动注入"))
        assertEquals("# 核心记忆\n## 关系\n# 详细背景", context.headingIndex)
        assertFalse(context.coreTruncated)
    }

    @Test
    fun oversizedCoreIsTruncatedWithoutDroppingRevision() {
        val content = "# 核心记忆\n" + "a".repeat(10_000)
        val snapshot = snapshot(content)
        val context = AgentMemoryContextBuilder.build(snapshot, null)

        assertEquals(8_000, context.coreContent.length)
        assertTrue(context.coreTruncated)
        assertEquals(snapshot.revision, context.revision)
    }

    @Test
    fun detailsWithoutCoreHeadingFallBackToTheFileHead() {
        val context = AgentMemoryContextBuilder.build(
            snapshot("# 项目\n只应按需读取的细节"),
            256_000,
        )

        // 没有「# 核心记忆」标题时按设计兜底取文件开头一段：早先静默返回空串，
        // 等于核心记忆一条都不注入，比多注入几行更危险。
        assertEquals("# 项目\n只应按需读取的细节", context.coreContent)
        assertEquals("# 项目", context.headingIndex)
    }

    @Test
    fun nestedPinnedSectionsArePrioritizedWithoutDuplicatingCoreSourceRanges() {
        val content = """
            # 核心记忆
            普通唯一

            ## ⛔ 硬约束
            固定唯一
            ### 子标题
            嵌套唯一

            ## 核心后续
            保留唯一
            # 详情
            不自动注入
        """.trimIndent()
        val context = AgentMemoryContextBuilder.build(snapshot(content), 128_000)
        val pinned = "## ⛔ 硬约束\n固定唯一\n### 子标题\n嵌套唯一"

        assertTrue(context.coreContent.startsWith("$MEMORY_CORE_HEADING\n$pinned"))
        listOf(MEMORY_CORE_HEADING, "普通唯一", "固定唯一", "嵌套唯一", "保留唯一").forEach { text ->
            assertEquals(text, 1, Regex(Regex.escape(text)).findAll(context.coreContent).count())
        }
        assertFalse(context.coreContent.contains("不自动注入"))
        assertEquals(pinned.length, context.pinnedChars)
        assertEquals(pinned.length, context.pinnedIncludedChars)
        assertEquals(context.coreContent.length, context.budgetReport?.usedChars)
        assertFalse(context.pinnedOverflow)
        assertFalse(context.coreTruncated)
    }

    @Test
    fun oversizedPinnedBodyKeepsStructuralHeaderAndReportsOnlyActualPinnedChars() {
        val content = "$MEMORY_CORE_HEADING\n普通核心未注入\n\n## ⛔ 硬约束\n" + "a".repeat(10_000)
        val source = snapshot(content)
        val context = AgentMemoryContextBuilder.build(source, 16_000)
        val report = requireNotNull(context.budgetReport)

        assertEquals(4_000, context.coreContent.length)
        assertTrue(context.coreContent.startsWith("$MEMORY_CORE_HEADING\n## ⛔ 硬约束\n"))
        assertFalse(context.coreContent.contains("普通核心未注入"))
        assertTrue(context.pinnedOverflow)
        assertEquals(report.availableChars, context.pinnedIncludedChars)
        assertEquals(context.coreContent.length, report.usedChars)
        assertEquals(context.pinnedIncludedChars, report.oversizedInjectedChars)
        assertEquals(content, source.content)
        assertEquals(source.byteSize, context.byteSize)
        assertEquals(source.revision, context.revision)
    }

    @Test
    fun surrogateBoundaryUsesTheExactSameClippedBodyAndCounters() {
        val prefix = "a".repeat(MemoryBudget.snapshot(16_000).availableChars - 1)
        val content = "$MEMORY_CORE_HEADING\n${prefix}😀tail"
        val context = AgentMemoryContextBuilder.build(snapshot(content), 16_000)
        val report = requireNotNull(context.budgetReport)

        assertEquals("$MEMORY_CORE_HEADING\n$prefix", context.coreContent)
        assertEquals(3_999, report.usedChars)
        assertEquals(prefix.length, report.oversizedInjectedChars)
        assertEquals(context.coreContent.length, report.usedChars)
        assertEquals(1, report.remainingChars)
        assertTrue(context.coreTruncated)
    }

    @Test
    fun absentCoreHeadingRetainsReservationButReportsOnlyRenderedFallback() {
        val content = "中😀".repeat(3_000)
        val context = AgentMemoryContextBuilder.build(snapshot(content), 16_000)
        val report = requireNotNull(context.budgetReport)

        assertTrue(context.usedFallbackCore)
        assertEquals(0, report.fixedInjectedChars)
        assertEquals(MemoryBudget.CORE_HEADING_CHARS, report.reservedUnusedChars)
        assertEquals(unicodePrefix(content, report.availableChars), context.coreContent)
        assertEquals(context.coreContent.length, report.usedChars)
        assertEquals(context.coreContent.length, report.oversizedInjectedChars)
        assertEquals(context.byteSize, content.toByteArray(Charsets.UTF_8).size)
        assertTrue(context.byteSize > content.length)
    }

    @Test
    fun emptyDocumentAndHeadingOnlyDocumentDoNotClaimUnrenderedStructure() {
        val empty = AgentMemoryContextBuilder.empty(16_000)
        assertEquals("", empty.coreContent)
        assertEquals(0, empty.budgetReport?.usedChars)
        assertEquals(7, empty.budgetReport?.reservedUnusedChars)
        assertFalse(empty.coreTruncated)

        val heading = AgentMemoryContextBuilder.build(snapshot(MEMORY_CORE_HEADING), 16_000)
        assertEquals(MEMORY_CORE_HEADING, heading.coreContent)
        assertEquals(MEMORY_CORE_HEADING.length, heading.budgetReport?.usedChars)
        assertEquals(1, heading.budgetReport?.reservedUnusedChars)
        assertFalse(heading.coreTruncated)
    }

    @Test
    fun normalizingBlankLinesDoesNotClaimContentWasTruncated() {
        val content = "$MEMORY_CORE_HEADING\n\n\n  一条  \n\n\n\n二条\n\n"
        val context = AgentMemoryContextBuilder.build(snapshot(content), 16_000)

        assertEquals("$MEMORY_CORE_HEADING\n一条\n\n二条", context.coreContent)
        assertEquals(context.coreContent.length, context.budgetReport?.usedChars)
        assertFalse(context.coreTruncated)
        assertFalse(requireNotNull(context.budgetReport).truncated)
    }

    @Test
    fun fallbackSelectsOnlyFirst260LinesWhileRetainingFullSourceAndIndex() {
        val content = (1..270).joinToString("\n") { "line-$it" } + "\n# 末尾详情\n原文保留"
        val source = snapshot(content)
        val context = AgentMemoryContextBuilder.build(source, 128_000)

        assertTrue(context.coreContent.endsWith("line-260"))
        assertFalse(context.coreContent.contains("line-261"))
        assertEquals("# 末尾详情", context.headingIndex)
        assertEquals(content, source.content)
        assertEquals(source.byteSize, context.byteSize)
        assertTrue(context.usedFallbackCore)
    }

    @Test
    fun headingIndexDoesNotEndWithHalfAnEmojiAtItsIndependentCap() {
        val core = "$MEMORY_CORE_HEADING\ncore"
        val detailHeading = "# " + "h".repeat(5_990) + "😀tail"
        val content = "$core\n$detailHeading\nsource-detail"
        val source = snapshot(content)
        val context = AgentMemoryContextBuilder.build(source, 16_000)

        assertEquals(core, context.coreContent)
        assertEquals(5_999, context.headingIndex.length)
        assertFalse(context.headingIndex.last().isHighSurrogate())
        assertTrue(context.headingIndexTruncated)
        assertFalse(context.coreTruncated)
        assertEquals(content, source.content)
    }

    private fun snapshot(content: String): AgentMemorySnapshot = AgentMemorySnapshot(
        content = content,
        revision = "a".repeat(64),
        byteSize = content.toByteArray(Charsets.UTF_8).size,
        lineCount = content.lines().size,
    )
}
