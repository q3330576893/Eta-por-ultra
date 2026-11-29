package io.github.mangi.eta.ui.settings

import io.github.mangi.eta.ui.navigation.AppRoute
import kotlinx.serialization.Serializable

/** A navigation request, never a readiness claim or an instruction to retry a task. */
@Serializable
internal data class SettingsDestination(
    val route: AppRoute,
    val anchor: SettingsAnchor? = null,
    val modelId: String? = null,
    val settingId: String? = null,
)

@Serializable
internal enum class SettingsAnchor {
    VIRTUAL_SCREEN_USAGE,
    MODEL_CONTEXT_BUDGET,
    MCP_AUTHENTICATION,
}

/** Missing prerequisites are supplied by the existing self-check/runtime, not inferred here. */
internal enum class SettingsRepairIssue {
    CHAT_MODEL, TOOL_MODEL, TOOL_ACCESS, SCREEN_PERMISSION, MCP_CONNECTION, DEVICE_STATUS,
}

internal data class SettingsRepairRequest(
    val issue: SettingsRepairIssue,
    val providerId: String? = null,
    val modelId: String? = null,
    val serverId: String? = null,
)

/** Pure routing: callers retain their draft, attachments and task; returning never auto-runs it. */
internal fun settingsRepairDestination(request: SettingsRepairRequest): SettingsDestination = when (request.issue) {
    SettingsRepairIssue.CHAT_MODEL, SettingsRepairIssue.TOOL_MODEL -> SettingsDestination(
        route = request.providerId?.let(AppRoute::ModelProviderDetail) ?: AppRoute.ModelProviders,
        modelId = request.modelId,
    )
    SettingsRepairIssue.TOOL_ACCESS -> SettingsDestination(
        route = AppRoute.Settings,
        settingId = "permissions.device_tools",
    )
    SettingsRepairIssue.SCREEN_PERMISSION -> SettingsDestination(
        route = AppRoute.VirtualScreen,
        anchor = SettingsAnchor.VIRTUAL_SCREEN_USAGE,
    )
    SettingsRepairIssue.MCP_CONNECTION -> SettingsDestination(
        route = request.serverId?.let(AppRoute::McpServerDetail) ?: AppRoute.McpServers,
        anchor = SettingsAnchor.MCP_AUTHENTICATION,
    )
    SettingsRepairIssue.DEVICE_STATUS -> SettingsDestination(route = AppRoute.SelfCheck)
}
