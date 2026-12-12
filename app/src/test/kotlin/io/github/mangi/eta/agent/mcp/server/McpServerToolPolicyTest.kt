package io.github.mangi.eta.agent.mcp.server

import io.github.mangi.eta.agent.model.AgentFileToolCatalog
import io.github.mangi.eta.agent.model.AgentTerminalToolCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 工具分级映射：分级归属、敏感分级需确认、未登记工具不对外开放。 */
class McpServerToolPolicyTest {

    @Test
    fun basicReadonlyToolsStayInBasicTier() {
        assertEquals(McpExposureTier.BASIC, McpServerToolPolicy.tierOf("get_current_context"))
        assertEquals(McpExposureTier.BASIC, McpServerToolPolicy.tierOf("search_apps"))
        val tier = McpServerToolPolicy.tierOf("device_status")
        assertEquals(McpExposureTier.BASIC, tier)
    }

    @Test
    fun deviceControlToolsAreSeparatedFromPersonalData() {
        assertEquals(McpExposureTier.DEVICE_CONTROL, McpServerToolPolicy.tierOf("set_alarm"))
        assertEquals(McpExposureTier.DEVICE_CONTROL, McpServerToolPolicy.tierOf("launch_app"))
        assertEquals(McpExposureTier.PERSONAL, McpServerToolPolicy.tierOf("search_contacts"))
    }

    @Test
    fun screenObservationAndControlAreInScreenTier() {
        assertEquals(McpExposureTier.SCREEN, McpServerToolPolicy.tierOf("observe_screen"))
        assertEquals(McpExposureTier.SCREEN, McpServerToolPolicy.tierOf("tap_smart"))
        assertEquals(McpExposureTier.SCREEN, McpServerToolPolicy.tierOf("type_text"))
    }

    @Test
    fun credentialsAndSystemModificationRequireConfirmation() {
        assertEquals(McpExposureTier.CREDENTIALS, McpServerToolPolicy.tierOf("read_sms_code"))
        assertEquals(McpExposureTier.CREDENTIALS, McpServerToolPolicy.tierOf("wifi_credentials"))
        assertEquals(McpExposureTier.SYSTEM_MODIFY, McpServerToolPolicy.tierOf("delete_alarm"))
        assertTrue(McpExposureTier.CREDENTIALS.requiresConfirmation)
        assertTrue(McpExposureTier.SYSTEM_MODIFY.requiresConfirmation)
        assertTrue(McpExposureTier.PERSONAL.requiresConfirmation)
    }

    @Test
    fun openUriNeedsConfirmationAndIsNotPlainDeviceControl() {
        // open_uri 可跳转外部应用/深链，本地工具路径没有 scheme 白名单拦截，归入需确认的系统修改档
        assertEquals(McpExposureTier.SYSTEM_MODIFY, McpServerToolPolicy.tierOf("open_uri"))
        assertFalse(McpServerToolPolicy.tierOf("open_uri") == McpExposureTier.DEVICE_CONTROL)
        assertTrue(requireNotNull(McpServerToolPolicy.tierOf("open_uri")).requiresConfirmation)
    }

    @Test
    fun terminalAndFileToolsAreGroupedInTerminalTierAndRequireConfirmation() {
        assertEquals(McpExposureTier.TERMINAL, McpServerToolPolicy.tierOf("read_image"))
        // 终端命令与文件写入必须手机上确认，未确认不执行
        assertTrue(McpExposureTier.TERMINAL.requiresConfirmation)
        AgentTerminalToolCatalog.names.forEach { name ->
            assertEquals("terminal tool $name", McpExposureTier.TERMINAL, McpServerToolPolicy.tierOf(name))
        }
        AgentFileToolCatalog.names.forEach { name ->
            assertEquals("file tool $name", McpExposureTier.TERMINAL, McpServerToolPolicy.tierOf(name))
            assertTrue(requireNotNull(McpServerToolPolicy.tierOf(name)).requiresConfirmation)
        }
    }

    @Test
    fun webToolsAreGroupedInWebTier() {
        assertEquals(McpExposureTier.WEB, McpServerToolPolicy.tierOf("web_search"))
        assertEquals(McpExposureTier.WEB, McpServerToolPolicy.tierOf("fetch_url"))
    }

    @Test
    fun unregisteredToolsAreNotExposed() {
        assertNull(McpServerToolPolicy.tierOf("run_subagent"))
        assertNull(McpServerToolPolicy.tierOf("memory_write"))
        assertNull(McpServerToolPolicy.tierOf("generate_image"))
        assertFalse(McpServerToolPolicy.classifiedToolNames.contains("run_subagent"))
    }

    @Test
    fun everyClassifiedToolMapsToExactlyOneKnownTier() {
        McpServerToolPolicy.classifiedToolNames.forEach { name ->
            val tier = McpServerToolPolicy.tierOf(name)
            assertTrue("tool $name must map to a tier", tier != null)
        }
    }

    @Test
    fun defaultEnabledTiersMatchExposureFlags() {
        assertTrue(McpExposureTier.BASIC.defaultEnabled)
        assertTrue(McpExposureTier.DEVICE_CONTROL.defaultEnabled)
        assertFalse(McpExposureTier.SCREEN.defaultEnabled)
        assertFalse(McpExposureTier.TERMINAL.defaultEnabled)
        assertEquals(
            setOf(McpExposureTier.BASIC, McpExposureTier.DEVICE_CONTROL),
            McpExposureTier.defaults,
        )
    }

    @Test
    fun personalDataWritesAreInConfirmTier() {
        val writes = listOf(
            "create_calendar_event", "create_calendar_events", "update_calendar_event",
            "update_alarm_time", "set_alarm_enabled", "create_note",
        )
        writes.forEach { name ->
            val tier = McpServerToolPolicy.tierOf(name)
            assertNotNull("$name 必须分级", tier)
            assertEquals("$name 应归入 PERSONAL 档", McpExposureTier.PERSONAL, tier)
            assertTrue("$name 必须手机确认", tier!!.requiresConfirmation)
        }
    }

    @Test
    fun plainDeviceControlReadsAndSwitchesStayWithoutConfirm() {
        listOf("set_alarm", "launch_app", "set_volume", "media_control").forEach { name ->
            val tier = McpServerToolPolicy.tierOf(name)
            assertNotNull(tier)
            assertTrue("$name 不应在需确认档", !tier!!.requiresConfirmation)
        }
    }
}
