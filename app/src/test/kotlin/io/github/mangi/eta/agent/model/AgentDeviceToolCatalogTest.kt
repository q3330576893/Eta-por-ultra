package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.tool.AgentConsolidatedTools
import org.json.JSONArray
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentDeviceToolCatalogTest {
    @Test
    fun riskGroupsExposeOnlyTheirOwnTools() {
        val none = names(false, false, false)
        val direct = names(true, false, false)
        val reads = names(false, true, false)
        val actions = names(false, false, true)

        // 三个设备开关全关时，任何归并设备工具都不应出现。
        assertFalse("device_info" in none)
        assertFalse("device_control" in none)
        assertFalse("calendar" in none)
        assertFalse("alarm" in none)
        assertFalse("personal_search" in none)
        assertFalse("read_credentials" in none)

        // direct 档只保留 DIRECT 风险子动作。
        assertTrue("device_info" in direct)
        assertTrue("device_control" in direct)
        assertTrue("alarm" in direct)
        assertFalse("calendar" in direct)
        assertFalse("note" in direct)
        assertFalse("personal_search" in direct)
        assertFalse("personal_activity" in direct)
        assertFalse("read_credentials" in direct)

        // reads 档保留 SENSITIVE_READ 子动作；device_control 无 READ 子动作，整项不出现。
        assertTrue("device_info" in reads)
        assertFalse("device_control" in reads)
        assertTrue("calendar" in reads)
        assertTrue("alarm" in reads)
        assertTrue("note" in reads)
        assertTrue("personal_search" in reads)
        assertTrue("personal_activity" in reads)
        assertTrue("read_credentials" in reads)

        // actions 档保留 SENSITIVE_ACTION 子动作；纯 READ 归并项不出现。
        assertTrue("device_control" in actions)
        assertTrue("calendar" in actions)
        assertTrue("alarm" in actions)
        assertTrue("note" in actions)
        assertFalse("personal_search" in actions)
        assertFalse("personal_activity" in actions)
        assertFalse("read_credentials" in actions)

        // 全开档：遗留拆分子工具不应再出现在模型目录（全部经归并工具暴露）。
        val all = names(true, true, true)
        AgentConsolidatedTools.legacyToolNames.forEach { legacy ->
            assertFalse("遗留拆分子工具不应再出现在模型目录：$legacy", legacy in all)
        }
        assertFalse("search_coloros_notes" in all)
        assertFalse("search_coloros_memories" in all)
        assertFalse("read_image" in all)
        assertFalse("send_message" in all)
        assertFalse("personal_context" in all)
    }

    private fun names(
        direct: Boolean,
        reads: Boolean,
        actions: Boolean,
    ): Set<String> {
        val tools = AgentToolCatalog.build(
            terminalTools = false,
            browserTools = false,
            deviceDirectTools = direct,
            deviceSensitiveReadTools = reads,
            deviceSensitiveActionTools = actions,
        )
        return tools.toolNames()
    }

    private fun JSONArray.toolNames(): Set<String> =
        (0 until length()).mapTo(mutableSetOf()) { index ->
            getJSONObject(index).getJSONObject("function").getString("name")
        }
}
