package io.github.mangi.eta.agent.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA2-015 第二轮：闸口放行与跨轮解锁状态的离线单测。
 *
 * 覆盖：
 * - 未检索过的延迟工具被闸口拦截；检索解锁后放行；
 * - 解锁集合在同一运行的后续轮次保持可用（状态对象不重置）；
 * - 运行结束清空解锁集合，清空后再次被拦截；
 * - 空名/空白名不进入解锁集合。
 *
 * 注意：本文件未运行，等组织者统一编译。
 */
class AgentToolUnlockStateTest {

    @Test
    fun unlockedDeferredToolPassesGateButUnknownDeferredBlocked() {
        val state = AgentToolUnlockState()
        val available = setOf("ask_user", "get_current_context", "tool_search")

        // 没检索过的延迟工具：闸口拦截。
        assertFalse("未检索的延迟工具不应放行", state.allows("set_alarm", available))
        assertFalse("未检索的 MCP 工具不应放行", state.allows("mcp_weather", available))

        // tool_search 回执把命中工具登记进解锁集合。
        state.unlockAll(listOf("set_alarm", "mcp_weather"))

        assertTrue("已解锁的延迟工具应放行", state.allows("set_alarm", available))
        assertTrue("已解锁的 MCP 工具应放行", state.allows("mcp_weather", available))
        assertTrue("常驻核心工具始终放行", state.allows("ask_user", available))
    }

    @Test
    fun unlockPersistsAcrossRoundsWithinSameRun() {
        val state = AgentToolUnlockState()
        val available = setOf("tool_search")

        // 第一轮：检索解锁。
        state.unlock("terminal")
        assertTrue("第一轮解锁后应放行", state.allows("terminal", available))

        // 第二轮：状态对象沿用，不重新初始化，工具仍保持可调用。
        assertTrue("跨轮后解锁工具仍应放行", state.allows("terminal", available))
    }

    @Test
    fun clearEmptiesUnlockSetAtRunEnd() {
        val state = AgentToolUnlockState()
        val available = emptySet<String>()

        state.unlockAll(listOf("grep_files", "search_contacts"))
        assertTrue("清空前应放行", state.allows("grep_files", available))

        state.clear()
        assertTrue("清空后解锁集合应为空", state.snapshot().isEmpty())
        assertFalse("清空后延迟工具应再次被拦截", state.allows("grep_files", available))
        assertFalse("清空后另一个延迟工具也应被拦截", state.allows("search_contacts", available))
    }

    @Test
    fun blankNamesAreIgnored() {
        val state = AgentToolUnlockState()
        state.unlockAll(listOf("", "   ", "real_tool"))
        assertTrue("有效工具应被解锁", state.isUnlocked("real_tool"))
        assertFalse("空名不应进入集合", state.isUnlocked(""))
        assertTrue("解锁集合不含空白名", state.snapshot().none { it.isBlank() })
    }
}
