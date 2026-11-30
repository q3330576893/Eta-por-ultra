package io.github.mangi.eta.ui.screens.mcp

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.mcp.McpFailureKind
import io.github.mangi.eta.agent.mcp.McpHealthAttempt
import io.github.mangi.eta.agent.mcp.McpHealthOperation
import io.github.mangi.eta.agent.mcp.McpHealthRecord
import io.github.mangi.eta.agent.mcp.McpHealthStage
import io.github.mangi.eta.agent.mcp.McpHealthStatus
import io.github.mangi.eta.ui.components.EtaDesign
import io.github.mangi.eta.ui.components.InlineAlert
import io.github.mangi.eta.ui.components.InlineAlertLevel
import java.text.DateFormat
import java.util.Date
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Flowing text and wrapping actions remain reachable at 320dp / fontScale 2. */
@Composable
internal fun McpConnectionHealthPanel(
    record: McpHealthRecord?,
    catalogCount: Int,
    catalogUpdatedAt: Long?,
    busy: Boolean = false,
    onTest: () -> Unit,
    onRefresh: () -> Unit,
    onCancel: () -> Unit,
    onCredentials: () -> Unit,
    onCopy: () -> Unit,
) {
    val resources = LocalResources.current
    val running = record?.latest?.running == true
    val authenticationFailure = !running && record?.latest?.failureKind == McpFailureKind.AUTHENTICATION
    val retry = record?.latest?.status in setOf(
        McpHealthStatus.FAILED, McpHealthStatus.CANCELLED, McpHealthStatus.INTERRUPTED,
    )
    val noteStyle = MiuixTheme.textStyles.footnote2.copy(fontSize = 13.sp)
    val noteColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Column(
        verticalArrangement = Arrangement.spacedBy(EtaDesign.Space.MD),
        modifier = Modifier.fillMaxWidth().padding(EtaDesign.Space.LG).testTag("mcp-health-panel"),
    ) {
        Text(
            text = stringResource(R.string.mcp_health_title),
            style = MiuixTheme.textStyles.body1.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        )
        if (record == null) {
            InlineAlert(stringResource(R.string.mcp_health_not_tested), level = InlineAlertLevel.Info)
        } else {
            if (record.stale) InlineAlert(stringResource(R.string.mcp_health_stale), level = InlineAlertLevel.Warning)
            Text(
                text = healthRecovery(resources, record.latest),
                style = MiuixTheme.textStyles.body2.copy(fontSize = 16.sp),
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
        // The next useful action comes first; running checks always retain a visible cancel action.
        McpPrimaryButton(
            text = stringResource(when {
                running -> R.string.mcp_health_cancel
                authenticationFailure -> R.string.mcp_health_fix_credentials
                retry -> R.string.mcp_health_retry
                else -> R.string.mcp_health_test
            }),
            onClick = when {
                running -> onCancel
                authenticationFailure -> onCredentials
                else -> onTest
            },
            enabled = running || !busy,
            modifier = Modifier.testTag("mcp-health-primary"),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(EtaDesign.Space.SM),
            verticalArrangement = Arrangement.spacedBy(EtaDesign.Space.SM),
        ) {
            if (!running) {
                if (authenticationFailure) {
                    McpSecondaryButton(
                        text = stringResource(R.string.mcp_health_retry),
                        enabled = !busy,
                        onClick = onTest,
                        modifier = Modifier.testTag("mcp-health-test"),
                    )
                }
                McpSecondaryButton(
                    text = stringResource(R.string.mcp_health_refresh),
                    enabled = !busy,
                    onClick = onRefresh,
                    modifier = Modifier.testTag("mcp-health-refresh"),
                )
            }
            if (record != null) {
                McpSecondaryButton(
                    text = stringResource(R.string.mcp_health_copy),
                    onClick = onCopy,
                    modifier = Modifier.testTag("mcp-health-copy"),
                )
            }
        }
        Text(stringResource(R.string.mcp_health_test_hint), style = noteStyle, color = noteColor)
        Text(
            text = stringResource(
                R.string.mcp_health_catalog, catalogCount,
                catalogUpdatedAt?.let(::healthTime) ?: stringResource(R.string.mcp_health_never),
            ),
            style = noteStyle,
            color = noteColor,
        )
        if (record != null) {
            Text(
                text = stringResource(R.string.eta_taste_mcp_diagnostics_section),
                style = MiuixTheme.textStyles.body2.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                modifier = Modifier.padding(top = EtaDesign.Space.SM),
            )
            Text(healthAttemptSummary(resources, record.latest), style = noteStyle, color = noteColor)
            record.lastSuccess?.let {
                Text(stringResource(R.string.mcp_health_last_success, healthTime(it.endedAt ?: it.startedAt)),
                    style = noteStyle, color = noteColor)
            }
            record.lastFailure?.let {
                Text(stringResource(R.string.mcp_health_last_failure, healthTime(it.endedAt ?: it.startedAt)),
                    style = noteStyle, color = noteColor)
            }
            record.latest.phases.forEach { phase ->
                Text(
                    text = stringResource(
                        R.string.mcp_health_phase,
                        resources.getString(healthStageLabel(phase.stage)),
                        resources.getString(healthStatusLabel(phase.status)),
                        phase.durationMs?.toString() ?: "—",
                    ),
                    style = noteStyle,
                    color = noteColor,
                )
            }
        }
    }
}

/** Deliberately allowlisted report: no exception text, URL, token, tool names or server-provided strings. */
internal fun mcpHealthSafeReport(resources: Resources, record: McpHealthRecord): String = buildString {
    appendLine(resources.getString(R.string.mcp_health_title))
    if (record.stale) appendLine(resources.getString(R.string.mcp_health_stale))
    appendLine(healthAttemptSummary(resources, record.latest))
    appendLine(healthRecovery(resources, record.latest))
    record.lastSuccess?.let { appendLine(resources.getString(R.string.mcp_health_last_success, healthTime(it.endedAt ?: it.startedAt))) }
    record.lastFailure?.let { appendLine(resources.getString(R.string.mcp_health_last_failure, healthTime(it.endedAt ?: it.startedAt))) }
    record.latest.phases.forEach { phase ->
        appendLine(resources.getString(R.string.mcp_health_phase, resources.getString(healthStageLabel(phase.stage)),
            resources.getString(healthStatusLabel(phase.status)), phase.durationMs?.toString() ?: "—"))
    }
}.trim()

private fun healthAttemptSummary(resources: Resources, attempt: McpHealthAttempt): String = buildString {
    append(resources.getString(if (attempt.operation == McpHealthOperation.TEST) R.string.mcp_health_test else R.string.mcp_health_refresh))
    append(" · ").append(resources.getString(healthStatusLabel(attempt.status)))
    append('\n').append(resources.getString(R.string.mcp_health_started, healthTime(attempt.startedAt)))
    attempt.endedAt?.let { append('\n').append(resources.getString(R.string.mcp_health_ended, healthTime(it), attempt.durationMs ?: 0)) }
    attempt.protocolVersion?.let { append('\n').append(resources.getString(R.string.mcp_health_protocol, it)) }
    attempt.toolCount?.let { append('\n').append(resources.getString(R.string.mcp_health_discovered, it)) }
    attempt.failureStage?.let { append('\n').append(resources.getString(R.string.mcp_health_failed_stage, resources.getString(healthStageLabel(it)))) }
}

private fun healthRecovery(resources: Resources, attempt: McpHealthAttempt): String = resources.getString(when {
    attempt.status == McpHealthStatus.CANCELLED -> R.string.mcp_health_cancelled_hint
    attempt.status == McpHealthStatus.INTERRUPTED -> R.string.mcp_health_interrupted_hint
    attempt.status == McpHealthStatus.RUNNING -> R.string.mcp_health_running_hint
    attempt.status == McpHealthStatus.PASSED && attempt.toolCount == 0 -> R.string.mcp_health_zero_hint
    attempt.status == McpHealthStatus.PASSED -> R.string.mcp_health_success_hint
    else -> when (attempt.failureKind) {
        McpFailureKind.AUTHENTICATION -> R.string.mcp_health_auth_hint
        McpFailureKind.TIMEOUT -> R.string.mcp_health_timeout_hint
        McpFailureKind.NETWORK_UNREACHABLE -> R.string.mcp_health_network_hint
        McpFailureKind.TLS_FAILURE -> R.string.mcp_health_tls_hint
        McpFailureKind.ENDPOINT_NOT_FOUND, McpFailureKind.UNSAFE_REDIRECT -> R.string.mcp_health_endpoint_hint
        McpFailureKind.PROTOCOL_INCOMPATIBLE, McpFailureKind.MALFORMED_RESPONSE -> R.string.mcp_health_protocol_hint
        McpFailureKind.RATE_LIMITED -> R.string.mcp_health_rate_hint
        else -> R.string.mcp_health_failure_hint
    }
})

private fun healthTime(time: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(time))
private fun healthStageLabel(stage: McpHealthStage): Int = when (stage) {
    McpHealthStage.ENDPOINT -> R.string.mcp_health_stage_endpoint
    McpHealthStage.AUTHENTICATION -> R.string.mcp_health_stage_auth
    McpHealthStage.INITIALIZE -> R.string.mcp_health_stage_initialize
    McpHealthStage.TOOLS_LIST -> R.string.mcp_health_stage_tools
}
private fun healthStatusLabel(status: McpHealthStatus): Int = when (status) {
    McpHealthStatus.RUNNING -> R.string.mcp_health_status_running
    McpHealthStatus.PASSED -> R.string.mcp_health_status_passed
    McpHealthStatus.SKIPPED -> R.string.mcp_health_status_skipped
    McpHealthStatus.FAILED -> R.string.mcp_health_status_failed
    McpHealthStatus.CANCELLED -> R.string.mcp_health_status_cancelled
    McpHealthStatus.INTERRUPTED -> R.string.mcp_health_status_interrupted
}
