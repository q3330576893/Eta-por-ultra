package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA2-015 P2：延迟目录快照按运行归属键隔离。
 *
 * 同一批可并行跑多个子代理（`AgentLoop` supervisorScope + async），后台复盘也在独立守护线程
 * 上与主运行并发，各运行工具集不同。本用例模拟两个运行交错组装目录，验证：
 * 1. 各运行只检索到自己名下收起的工具，不串台（搜不到自己没有的工具，也不漏掉自己的）；
 * 2. 两个线程并发 refresh 不会损坏索引；
 * 3. 指定归属键却查不到时返回空结果，不回落别的任务快照；不带归属键的旧调用方才兜底最近快照。
 */
class AgentToolDeferredIndexConcurrencyTest {

    @Test
    fun interleavedRunsKeepSeparateSnapshotsWithoutCrossTalk() {
        AgentToolDeferredIndex.clear()

        // 运行 A：本地通讯录检索 + MCP 天气。
        AgentToolDeferredIndex.refresh(
            key = "run-a",
            localTools = local("search_contacts", "通讯录联系人检索：按姓名查联系人"),
            keptNames = emptySet(),
            additionalTools = mcp("mcp_weather", "MCP 服务器「weather」提供的工具：查询城市天气"),
        )
        // 运行 B：本地闹钟 + MCP 日历。
        AgentToolDeferredIndex.refresh(
            key = "run-b",
            localTools = local("set_alarm", "设置闹钟：指定时间提醒"),
            keptNames = emptySet(),
            additionalTools = mcp("mcp_calendar", "MCP 服务器「calendar」提供的工具：查询日程"),
        )
        // 运行 A 再次组装（覆盖自己名下的快照），B 的快照必须原样保留。
        AgentToolDeferredIndex.refresh(
            key = "run-a",
            localTools = local("search_contacts", "通讯录联系人检索：按姓名查联系人"),
            keptNames = emptySet(),
            additionalTools = mcp("mcp_weather", "MCP 服务器「weather」提供的工具：查询城市天气"),
        )

        val namesA = AgentToolDeferredIndex.all("run-a").map { it.name }.toSet()
        assertEquals(
            "运行 A 只应看到自己收起的工具",
            setOf("search_contacts", "mcp_weather"),
            namesA,
        )
        val namesB = AgentToolDeferredIndex.all("run-b").map { it.name }.toSet()
        assertEquals(
            "运行 B 只应看到自己收起的工具",
            setOf("set_alarm", "mcp_calendar"),
            namesB,
        )

        // 交叉查找：A 名下不能出现 B 的工具，反之亦然。
        assertNull("运行 A 不应检索到运行 B 的 MCP 工具", AgentToolDeferredIndex.lookup("mcp_calendar", "run-a"))
        assertNull("运行 B 不应检索到运行 A 的 MCP 工具", AgentToolDeferredIndex.lookup("mcp_weather", "run-b"))
        assertNull("运行 A 不应检索到运行 B 的本地工具", AgentToolDeferredIndex.lookup("set_alarm", "run-a"))
        assertNull("运行 B 不应检索到运行 A 的本地工具", AgentToolDeferredIndex.lookup("search_contacts", "run-b"))

        // 不带归属键的旧调用方：回落到最近一次快照（这里是 run-a）兜底，不崩、不返空。
        val fallback = AgentToolDeferredIndex.all(null)
        assertTrue("缺键时应兜底到最近快照，而不是空列表", fallback.isNotEmpty())
        assertEquals("兜底快照应包含最近运行 A 的工具", setOf("search_contacts", "mcp_weather"), fallback.map { it.name }.toSet())
    }

    @Test
    fun unknownRunKeyReturnsEmptyWithoutFallingBackToAnotherTask() {
        AgentToolDeferredIndex.clear()
        AgentToolDeferredIndex.refresh(
            key = "run-a",
            localTools = local("search_contacts", "通讯录联系人检索：按姓名查联系人"),
            keptNames = emptySet(),
            additionalTools = mcp("mcp_weather", "MCP 服务器「weather」提供的工具：查询城市天气"),
        )

        // 指定了归属键却没有该运行的快照：返回空，绝不回落 run-a 的快照串到别的任务。
        assertTrue("未知归属键应返回空列表", AgentToolDeferredIndex.all("run-unknown").isEmpty())
        assertFalse("未知归属键不应被认定为有快照", AgentToolDeferredIndex.hasSnapshot("run-unknown"))
        assertNull("未知归属键查找任何工具都应为空", AgentToolDeferredIndex.lookup("mcp_weather", "run-unknown"))

        // 不带归属键才走最近快照兜底。
        assertTrue("空归属键仍兜底最近快照", AgentToolDeferredIndex.all("").isNotEmpty())
        assertTrue("空归属键认定有快照", AgentToolDeferredIndex.hasSnapshot(""))
    }

    @Test
    fun concurrentRefreshFromTwoThreadsDoesNotCorruptIndex() {
        AgentToolDeferredIndex.clear()

        val threads = (0 until 8).map { id ->
            Thread {
                val key = "run-$id"
                repeat(20) {
                    AgentToolDeferredIndex.refresh(
                        key = key,
                        localTools = local("tool_$id", "运行 $id 的本地延迟工具：编号 $id"),
                        keptNames = emptySet(),
                        additionalTools = mcp("mcp_$id", "MCP 服务器「srv-$id」提供的工具：编号 $id"),
                    )
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }

        (0 until 8).forEach { id ->
            val names = AgentToolDeferredIndex.all("run-$id").map { it.name }.toSet()
            assertEquals(
                "并发组装后运行 $id 的快照仍完整",
                setOf("tool_$id", "mcp_$id"),
                names,
            )
            assertNull("并发组装后运行 $id 不应串到其他运行", AgentToolDeferredIndex.lookup("tool_${(id + 1) % 8}", "run-$id"))
        }
    }

    private fun local(name: String, description: String): JSONArray = JSONArray().put(
        JSONObject().put("type", "function").put(
            "function",
            JSONObject().put("name", name).put("description", description),
        ),
    )

    private fun mcp(name: String, description: String): JSONArray = JSONArray().put(
        JSONObject().put("type", "function").put(
            "function",
            JSONObject().put("name", name).put("description", description)
                .put("parameters", JSONObject().put("type", "object")),
        ),
    )
}
