package io.github.mangi.eta.ui.model

import io.github.mangi.eta.ui.settings.SETTINGS_SEARCH_INDEX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain JVM tests over [failureToRepairTargets].  Verifies that known failure
 * reasons map to the correct [RepairTarget] variants, that unknown reasons
 * return an empty list, and that every Settings repair target's settingId
 * matches a real entry in [SETTINGS_SEARCH_INDEX].
 */
class RepairTargetTest {

    /** Extract the set of setting IDs from [SETTINGS_SEARCH_INDEX] for assertions. */
    private val knownSettingIds: Set<String> = SETTINGS_SEARCH_INDEX.map { it.id }.toSet()

    // ---- permission missing -----------------------------------------------------------

    @Test
    fun overlayPermissionMissingMapsToOverlaySetting() {
        val targets = failureToRepairTargets("悬浮窗权限缺失")
        assertEquals(1, targets.size)
        val target = targets.single() as RepairTarget.AppPermission
        assertEquals("permissions.overlay", target.permission)
        assertTrue(target.permission in knownSettingIds)
    }

    @Test
    fun overlayPermissionMissingEnglishMapsToOverlaySetting() {
        val targets = failureToRepairTargets("overlay permission missing")
        assertEquals(1, targets.size)
        assertEquals("permissions.overlay", (targets.single() as RepairTarget.AppPermission).permission)
    }

    // ---- accessibility not enabled -----------------------------------------------------

    @Test
    fun accessibilityNotEnabledMapsToAccessibilitySetting() {
        val targets = failureToRepairTargets("无障碍未开")
        assertEquals(1, targets.size)
        val target = targets.single() as RepairTarget.AppPermission
        assertEquals("permissions.accessibility", target.permission)
        assertTrue(target.permission in knownSettingIds)
    }

    @Test
    fun accessibilityNotEnabledEnglishMapsToAccessibilitySetting() {
        val targets = failureToRepairTargets("accessibility service not enabled")
        assertEquals(1, targets.size)
        assertEquals("permissions.accessibility", (targets.single() as RepairTarget.AppPermission).permission)
    }

    // ---- notification permission -------------------------------------------------------

    @Test
    fun notificationPermissionMissingMapsToNotificationSetting() {
        val targets = failureToRepairTargets("通知权限缺失")
        assertEquals(1, targets.size)
        val target = targets.single() as RepairTarget.AppPermission
        assertEquals("permissions.fluid_downgrade", target.permission)
        assertTrue(target.permission in knownSettingIds)
    }

    @Test
    fun notificationPermissionMissingEnglishMapsToNotificationSetting() {
        val targets = failureToRepairTargets("notification permission missing")
        assertEquals(1, targets.size)
        assertEquals("permissions.fluid_downgrade", (targets.single() as RepairTarget.AppPermission).permission)
    }

    // ---- MCP auth failure --------------------------------------------------------------

    @Test
    fun mcpAuthFailureMapsToMcpConnectionTarget() {
        val targets = failureToRepairTargets("MCP 认证失败: server-alice", knownServerId = "server-alice")
        assertEquals(1, targets.size)
        val target = targets.single() as RepairTarget.McpConnection
        assertEquals("server-alice", target.serverId)
    }

    @Test
    fun mcpAuthFailureEnglishMapsToMcpConnectionTarget() {
        val targets = failureToRepairTargets("MCP authentication failed for server-bob", knownServerId = "server-bob")
        assertEquals(1, targets.size)
        assertEquals("server-bob", (targets.single() as RepairTarget.McpConnection).serverId)
    }

    // ---- MCP timeout ------------------------------------------------------------------

    @Test
    fun mcpTimeoutMapsToMcpConnectionTarget() {
        val targets = failureToRepairTargets("MCP 连接超时: server-charlie", knownServerId = "server-charlie")
        assertEquals(1, targets.size)
        val target = targets.single() as RepairTarget.McpConnection
        assertEquals("server-charlie", target.serverId)
    }

    @Test
    fun mcpTimeoutEnglishMapsToMcpConnectionTarget() {
        val targets = failureToRepairTargets("MCP connection timed out for server-dave", knownServerId = "server-dave")
        assertEquals(1, targets.size)
        assertEquals("server-dave", (targets.single() as RepairTarget.McpConnection).serverId)
    }

    @Test
    fun freeTextNeverInventsAnMcpConnectionIdentity() {
        assertTrue(failureToRepairTargets("MCP authentication failed: server-invented").isEmpty())
        assertTrue(failureToRepairTargets("MCP timeout: https://example.invalid/private-token").isEmpty())
        assertEquals(
            listOf(RepairTarget.McpConnection("saved-id")),
            failureToRepairTargets("MCP auth failed: server-invented", knownServerId = "saved-id"),
        )
    }

    // ---- unknown reason returns empty list ---------------------------------------------

    @Test
    fun unknownReasonReturnsEmptyList() {
        assertTrue(failureToRepairTargets("something else went wrong").isEmpty())
    }

    @Test
    fun emptyReasonReturnsEmptyList() {
        assertTrue(failureToRepairTargets("").isEmpty())
    }

    @Test
    fun unrelatedErrorReturnsEmptyList() {
        assertTrue(failureToRepairTargets("database corruption").isEmpty())
    }

    // ---- all Settings repair targets have valid settingIds ----------------------------

    @Test
    fun allSettingsRepairTargetsHaveValidSettingIds() {
        // Every AppPermission target produced by known reasons must reference
        // a real entry in SETTINGS_SEARCH_INDEX.
        val reasons = listOf(
            "悬浮窗权限缺失",
            "无障碍未开",
            "通知权限缺失",
        )
        reasons.forEach { reason ->
            val targets = failureToRepairTargets(reason)
            targets.forEach { target ->
                if (target is RepairTarget.AppPermission) {
                    assertTrue(
                        "settingId '${target.permission}' must exist in SETTINGS_SEARCH_INDEX",
                        target.permission in knownSettingIds,
                    )
                }
            }
        }
    }

    // ---- display labels ---------------------------------------------------------------

    @Test
    fun repairTargetDisplayLabels() {
        assertEquals("去设置：permissions.overlay", RepairTarget.Settings("permissions.overlay").displayLabel)
        assertEquals("去修复 MCP：server-x", RepairTarget.McpConnection("server-x").displayLabel)
        assertEquals("去授权：permissions.accessibility", RepairTarget.AppPermission("permissions.accessibility").displayLabel)
        assertEquals("去开启：capability-x", RepairTarget.DeviceCapability("capability-x").displayLabel)
    }
}
