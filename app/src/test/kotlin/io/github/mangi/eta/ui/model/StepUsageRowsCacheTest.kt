package io.github.mangi.eta.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class StepUsageRowsCacheTest {

    private fun assistant(id: String, usage: TokenUsageUi?, content: String = "答"): AgentMessageUi =
        AgentMessageUi(id = id, content = content, isStreaming = false, usage = usage)

    private fun user(id: String): UserMessageUi = UserMessageUi(id = id, content = "问")

    @Test
    fun emptyConversationReturnsEmptyRows() {
        val cache = StepUsageRowsCache()
        val rows = cache.rows(emptyList())
        assertEquals(0, rows.size)
        // 空表也必须可复用：流式第一帧之后紧跟下一帧，不该每次重建。
        assertSame(rows, cache.rows(emptyList()))
    }

    @Test
    fun sameUsageInstancesReuseTheRowList() {
        val cache = StepUsageRowsCache()
        val first = TokenUsageUi(inputTokens = 1_000, outputTokens = 200, cachedTokens = 400)
        val messages = listOf(user("u1"), assistant("a1", first))
        val rows = cache.rows(messages)
        assertEquals(1, rows.size)
        assertEquals(1_000L, rows[0].inputTokens)
        // 正文每个 token 都会换新列表实例，但 usage 引用没变 ⇒ 必须复用同一个结果。
        val streaming = listOf(user("u1"), assistant("a1", first, content = "答……"))
        assertSame(rows, cache.rows(streaming))
    }

    @Test
    fun appendedUsageRebuildsTheRows() {
        val cache = StepUsageRowsCache()
        val first = TokenUsageUi(inputTokens = 100, outputTokens = 10)
        val second = TokenUsageUi(inputTokens = 200, outputTokens = 20)
        cache.rows(listOf(assistant("a1", first)))
        val rows = cache.rows(listOf(assistant("a1", first), user("u2"), assistant("a2", second)))
        assertEquals(2, rows.size)
        assertEquals(1, rows[0].index)
        assertEquals(2, rows[1].index)
        assertEquals(200L, rows[1].inputTokens)
    }

    @Test
    fun replacedUsageRebuildsEvenWhenCountMatches() {
        val cache = StepUsageRowsCache()
        val first = TokenUsageUi(inputTokens = 100, outputTokens = 10)
        val replacement = TokenUsageUi(inputTokens = 900, outputTokens = 90)
        cache.rows(listOf(assistant("a1", first)))
        val rows = cache.rows(listOf(assistant("a1", replacement)))
        assertEquals(1, rows.size)
        assertEquals(900L, rows[0].inputTokens)
    }

    @Test
    fun rowsWithoutNumbersDoNotOccupyAStep() {
        val cache = StepUsageRowsCache()
        // 流式首包只带 contextTokens：不占步号，否则「第 1 步」会是空壳。
        val contextOnly = TokenUsageUi(contextTokens = 5_000)
        val real = TokenUsageUi(inputTokens = 300, outputTokens = 30)
        val rows = cache.rows(listOf(assistant("a1", contextOnly), assistant("a2", real)))
        assertEquals(1, rows.size)
        assertEquals(300L, rows[0].inputTokens)
        // 后续追踪到同一批 usage 时，也不能因为「有一行没数字」而重建。
        assertSame(rows, cache.rows(listOf(assistant("a1", contextOnly, content = "答…"), assistant("a2", real))))
    }
}
