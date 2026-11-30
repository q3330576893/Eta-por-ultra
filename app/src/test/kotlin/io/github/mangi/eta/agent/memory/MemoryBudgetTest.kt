package io.github.mangi.eta.agent.memory

import io.github.mangi.eta.data.repository.AgentMemorySnapshot
import io.github.mangi.eta.ui.screens.memory.MemoryInjectionPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA-19 需求 1：预算口径唯一。
 *
 * 这里锁死三件事：
 * 1. 预算是上下文窗口的纯函数，裁剪区间不变（4k–32k）；
 * 2. 单位显式（UTF-16 字符），固定段先扣；
 * 3. 预览与运行时读到的是同一个快照对象的内容——不是"两套算法碰巧算出同一个数"。
 */
class MemoryBudgetTest {
    @Test
    fun budgetTracksContextWindowWithinSafeClamp() {
        // 未知窗口按 128k 兜底；已知窗口按 window/16 夹到 4000..32000。
        assertEquals(8_000, MemoryBudget.snapshot(null).totalChars)
        assertEquals(8_000, MemoryBudget.snapshot(128_000).totalChars)
        assertEquals(7_999, MemoryBudget.snapshot(127_999).totalChars)
        assertEquals(8_000, MemoryBudget.snapshot(0).totalChars)
        assertEquals(8_000, MemoryBudget.snapshot(-1).totalChars)
        assertEquals(16_000, MemoryBudget.snapshot(256_000).totalChars)
        assertEquals(32_000, MemoryBudget.snapshot(1_000_000).totalChars)
        assertEquals(4_000, MemoryBudget.snapshot(16_000).totalChars)
        assertEquals(4_000, MemoryBudget.snapshot(1).totalChars)
    }

    @Test
    fun unitIsExplicitUtf16Characters() {
        assertEquals(MemoryBudgetUnit.UTF16_CHARS, MemoryBudget.snapshot(null).unit)
        // 单位必须与 unicodePrefix 一致：中文 1 字、emoji（代理对）2 字。
        assertEquals(3, "中文字".length)
        assertEquals(2, "😀".length)
    }

    @Test
    fun fixedSegmentIsDeductedBeforeEntries() {
        val budget = MemoryBudget.snapshot(256_000)

        assertEquals(16_000, budget.totalChars)
        assertEquals(MemoryBudget.CORE_HEADING_ID, budget.fixedSegments.single().id)
        assertEquals(MemoryBudget.CORE_HEADING_CHARS, budget.fixedChars)
        assertEquals(16_000 - MemoryBudget.CORE_HEADING_CHARS, budget.availableChars)
        assertTrue(budget.availableChars < budget.totalChars)
    }

    @Test
    fun fixedSegmentsNeverMakeAvailableCharsNegative() {
        val budget = MemoryBudgetSnapshot.of(10, MemoryFixedSegment("core_heading", 40))

        assertEquals(40, budget.fixedChars)
        assertEquals(0, budget.availableChars)
    }

    @Test
    fun snapshotIsAPureFunctionOfTheWindow() {
        // 同一窗口反复取快照必须相等：快照不接受记忆内容作为输入，
        // 所以内容变了预算也不会变，预览不可能和运行时算出两套数字。
        assertEquals(MemoryBudget.snapshot(256_000), MemoryBudget.snapshot(256_000))
        assertTrue(MemoryBudget.snapshot(256_000) == MemoryBudget.snapshot(256_000))
    }

    @Test
    fun previewAndRuntimeShareOneBudgetSnapshot() {
        val content = "# 核心记忆\n" + (1..2_000).joinToString("\n\n") { "E$it@" + "记忆片段".repeat(10) }
        val snapshot = AgentMemorySnapshot(
            content = content,
            revision = "r".repeat(64),
            byteSize = content.toByteArray(Charsets.UTF_8).size,
            lineCount = content.lines().size,
        )

        val shared = MemoryBudget.snapshot(16_000)
        val runtime = AgentMemoryContextBuilder.build(snapshot, 16_000)
        val preview = MemoryInjectionPreview.build(content, enabled = true, contextWindow = 16_000)

        // 需求 4 的"共用同一函数"断言：三方拿到的都是同一个快照内容。
        assertEquals(shared, runtime.budgetReport?.budget)
        assertEquals(shared, preview.budgetReport?.budget)
        assertEquals(shared.totalChars, runtime.coreBudgetChars)
        assertEquals(shared.totalChars, preview.coreBudgetChars)
        // 同一份内容 + 同一窗口 → 连截断报告都是同一份，不存在预览乐观、运行时保守。
        assertEquals(runtime.budgetReport, preview.budgetReport)
        assertEquals(runtime.coreContent, preview.coreContent)
        assertTrue(runtime.budgetReport?.truncated == true)
    }

    @Test
    fun disabledPreviewReportsNoBudgetUsage() {
        val preview = MemoryInjectionPreview.build("任意内容", enabled = false, contextWindow = 256_000)

        assertFalse(preview.enabled)
        assertNull(preview.budgetReport)
        assertEquals("", preview.coreContent)
    }
}
