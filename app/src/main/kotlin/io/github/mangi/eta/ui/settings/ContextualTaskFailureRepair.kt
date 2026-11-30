package io.github.mangi.eta.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.mcp.McpSnapshotPolicy
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.RepairTarget
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import io.github.mangi.eta.ui.model.failureToRepairTargets
import io.github.mangi.eta.ui.navigation.AppRoute
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class ContextualTaskRepairUi(
    val messageId: String,
    val toolName: String,
    val targets: List<RepairTarget>,
)

/** Only the latest actual tool failure in this conversation can offer a repair. */
internal fun contextualTaskRepair(
    chat: AgentChatHomeUiState,
    servers: List<McpServerSetting>,
): ContextualTaskRepairUi? {
    if (chat.isStreaming || chat.isCompacting) return null
    val latest = chat.messages.filterIsInstance<ToolActivityMessageUi>().lastOrNull() ?: return null
    if (latest.status != ToolActivityStatusUi.Failed) return null
    val reason = latest.resultSummary?.takeIf(String::isNotBlank) ?: return null
    // Runtime uses this exact naming function too. Never extract a server ID from error prose.
    val server = servers.singleOrNull { candidate ->
        candidate.tools.any { McpSnapshotPolicy.modelToolName(candidate.id, it.name) == latest.toolName }
    }
    val targets = failureToRepairTargets(
        reason = if (server == null) reason else "MCP $reason",
        knownServerId = server?.id,
    ).distinct()
    if (targets.isEmpty()) return null
    return ContextualTaskRepairUi(latest.id, latest.toolName, targets)
}

internal fun taskRepairDestination(target: RepairTarget): SettingsDestination = when (target) {
    is RepairTarget.Settings -> SettingsDestination(AppRoute.Settings, settingId = target.settingId)
    is RepairTarget.AppPermission -> SettingsDestination(AppRoute.Settings, settingId = target.permission)
    is RepairTarget.McpConnection -> settingsRepairDestination(
        SettingsRepairRequest(SettingsRepairIssue.MCP_CONNECTION, serverId = target.serverId),
    )
    is RepairTarget.DeviceCapability -> SettingsDestination(AppRoute.SelfCheck)
}

/** Optional navigation only: no permission grant, retry, draft mutation or task submission. */
@Composable
internal fun ContextualTaskFailureRepair(
    conversationId: String?,
    repair: ContextualTaskRepairUi?,
    onNavigate: (SettingsDestination) -> Unit,
) {
    var dismissed by rememberSaveable(conversationId, repair?.messageId) { mutableStateOf(false) }
    if (repair == null || dismissed) return
    EtaPreferenceGroup(modifier = Modifier.testTag("settings_contextual_task_repair")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                text = stringResource(R.string.eta_t21_task_repair_hint, repair.toolName),
                style = MiuixTheme.textStyles.footnote1,
            )
            FlowRow {
                repair.targets.forEach { target ->
                    val label = when (target) {
                        is RepairTarget.McpConnection -> R.string.eta_t21_task_repair_mcp
                        is RepairTarget.DeviceCapability -> R.string.eta_t21_task_repair_device
                        else -> R.string.eta_t21_task_repair_settings
                    }
                    EtaTextButton(
                        text = stringResource(label),
                        onClick = { onNavigate(taskRepairDestination(target)) },
                    )
                }
                EtaTextButton(
                    text = stringResource(R.string.eta_settings_repair_later),
                    onClick = { dismissed = true },
                )
            }
        }
    }
}
