package io.github.mangi.eta.agent.tool

import io.github.mangi.eta.agent.model.AgentToolDeferredIndex
import io.github.mangi.eta.agent.model.AgentToolDirectory
import io.github.mangi.eta.agent.model.LocalToolProfile
import io.github.mangi.eta.agent.prompt.AgentToolPolicy
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `tool_search` 执行侧离线单测：参数校验与回执拼装。
 * 注意：本文件未运行，等组织者统一编译。
 */
class AgentToolSearchExecutorTest {

    @Test
    fun blankQueryReturnsStructuredError() {
        val result = AgentToolSearchExecutor.execute(JSONObject().put("query", "   "))
        val payload = JSONObject(result.content)
        assertEquals(false, payload.getBoolean("ok"))
        assertEquals("BAD_ARGUMENTS", payload.getString("code"))
    }

    @Test
    fun missingRunSnapshotReturnsNoDirectoryReceipt() {
        AgentToolDeferredIndex.clear()
        val result = AgentToolSearchExecutor.execute(
            JSONObject()
                .put("query", "联系人")
                .put(AgentToolDeferredIndex.RUN_KEY_ARG, "no-such-run"),
        )
        val payload = JSONObject(result.content)
        assertEquals(true, payload.getBoolean("ok"))
        assertEquals(0, payload.getInt("count"))
        assertEquals(0, payload.getJSONArray("matches").length())
        assertEquals(0, payload.getJSONArray("tool_docs").length())
        assertTrue(payload.getString("message").contains("没有可检索的工具目录"))
    }

    @Test
    fun validQueryReturnsSearchReceipt() {
        // 刷新延迟索引，模拟本次运行目录组装后的状态。
        AgentToolDirectory.build(
            terminalTools = true,
            browserTools = true,
            deviceDirectTools = true,
            deviceSensitiveReadTools = true,
            deviceSensitiveActionTools = true,
            skillGitHubDiscovery = true,
            skillGitHubInstall = true,
            memoryTools = true,
            memoryWritable = true,
            capabilities = AgentToolCapabilities(rootAvailable = true),
            localWebSearch = true,
            localProfile = LocalToolProfile.AUTO,
            policy = AgentToolPolicy(),
            prompt = "通用任务",
        )
        assertTrue("延迟索引不应为空", AgentToolDeferredIndex.all().isNotEmpty())

        val result = AgentToolSearchExecutor.execute(
            JSONObject().put("query", "联系人").put("max_results", 5),
        )
        val payload = JSONObject(result.content)
        assertEquals(true, payload.getBoolean("ok"))
        val matches = payload.getJSONArray("matches")
        assertTrue("回执应带候选清单", matches.length() >= 1)
        val first = matches.getJSONObject(0)
        assertTrue("候选项应带工具名 tool 字段（供闸口解锁）", first.optString("tool").isNotBlank())
    }
}
