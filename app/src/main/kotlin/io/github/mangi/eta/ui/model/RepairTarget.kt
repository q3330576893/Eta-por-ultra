package io.github.mangi.eta.ui.model

/**
 * A repairable target that the user can navigate to when a feature fails.
 *
 * Each variant carries the identifier needed to deep-link into the relevant
 * settings screen, so the UI can offer a one-tap "去修复" action without
 * guessing which screen to open.
 */
internal sealed interface RepairTarget {
    /** Human-readable label for the repair action button. */
    val displayLabel: String

    /** The user should open the Settings screen and scroll to [settingId]. */
    data class Settings(val settingId: String) : RepairTarget {
        override val displayLabel: String get() = "去设置：$settingId"
    }

    /** The user should open the MCP server detail for [serverId]. */
    data class McpConnection(val serverId: String) : RepairTarget {
        override val displayLabel: String get() = "去修复 MCP：$serverId"
    }

    /** The user should grant the Android permission identified by [permission]. */
    data class AppPermission(val permission: String) : RepairTarget {
        override val displayLabel: String get() = "去授权：$permission"
    }

    /** The user should enable the device capability identified by [capability]. */
    data class DeviceCapability(val capability: String) : RepairTarget {
        override val displayLabel: String get() = "去开启：$capability"
    }
}

/** A saved catalog supplies MCP identity; error prose never supplies navigation identifiers. */
internal fun failureToRepairTargets(reason: String, knownServerId: String? = null): List<RepairTarget> {
    val lower = reason.lowercase()
    if ("overlay" in lower || "悬浮窗" in reason || "显示在其他应用" in reason) {
        return listOf(RepairTarget.AppPermission("permissions.overlay"))
    }
    if ("accessibility" in lower || "无障碍" in reason) {
        return listOf(RepairTarget.AppPermission("permissions.accessibility"))
    }
    if (("notification" in lower && "permission" in lower) || "通知权限" in reason || "post_notifications" in lower) {
        return listOf(RepairTarget.AppPermission("permissions.fluid_downgrade"))
    }
    if ("mcp" in lower && !knownServerId.isNullOrBlank()) {
        val repairable = "auth" in lower || "认证" in reason || "credential" in lower ||
            "token" in lower || "timeout" in lower || "超时" in reason || "timed out" in lower ||
            "401" in lower || "403" in lower || "connection" in lower
        if (repairable) return listOf(RepairTarget.McpConnection(knownServerId))
    }
    return emptyList()
}
