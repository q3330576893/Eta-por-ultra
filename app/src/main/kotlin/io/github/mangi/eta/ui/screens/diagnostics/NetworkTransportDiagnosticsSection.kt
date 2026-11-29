package io.github.mangi.eta.ui.screens.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.diagnostics.AndroidNetworkProbeEnvironment
import io.github.mangi.eta.agent.diagnostics.NetworkEnvironmentSnapshot
import io.github.mangi.eta.agent.diagnostics.NetworkProbeController
import io.github.mangi.eta.agent.model.ProviderRequestPurpose
import io.github.mangi.eta.ui.components.EtaPreference
import io.github.mangi.eta.ui.components.EtaPreferenceDivider
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaPreferenceGroupTitle
import io.github.mangi.eta.ui.components.EtaTextButton
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

/** Actual settings consumer: explicit start -> cloned transport -> cancellation/result/redacted export. */
@Composable
internal fun NetworkTransportDiagnosticsSection(
    modifier: Modifier = Modifier,
    suppliedController: NetworkProbeController? = null,
    onCopy: ((String) -> Unit)? = null,
    observeEnvironment: (((NetworkEnvironmentSnapshot) -> Unit) -> AutoCloseable)? = null,
) {
    val context = LocalContext.current.applicationContext
    val environment = remember(context) { AndroidNetworkProbeEnvironment(context) }
    val controller = suppliedController ?: remember(environment) { NetworkProbeController.forEnvironment(environment) }
    val state by controller.state.collectAsState()
    val scope = rememberCoroutineScope()
    DisposableEffect(controller, environment, suppliedController, observeEnvironment) {
        val onChanged: (NetworkEnvironmentSnapshot) -> Unit = {
            controller.environmentChanged(it, observedChange = true)
        }
        val observer = when {
            observeEnvironment != null -> observeEnvironment(onChanged)
            suppliedController == null -> environment.observe(onChanged)
            else -> null
        }
        onDispose {
            controller.dispose()
            observer?.close()
        }
    }
    val copyLabel = stringResource(R.string.eta_network_probe_copy)
    val copy: (String) -> Unit = onCopy ?: { text ->
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(copyLabel, text))
    }
    EtaPreferenceGroupTitle(stringResource(R.string.eta_network_probe_title), modifier)
    EtaPreferenceGroup {
        EtaPreference(
            title = stringResource(R.string.eta_network_probe_scope),
            summary = stringResource(R.string.eta_network_probe_scope_detail),
        )
        EtaPreferenceDivider(hasLeading = true)
        EtaPreference(
            title = stringResource(R.string.eta_network_probe_environment),
            summary = stringResource(
                R.string.eta_network_probe_environment_detail,
                state.environment.activeNetwork, state.environment.transports.sorted().joinToString("/"), state.environment.vpn,
            ) + "\n" + stringResource(
                R.string.eta_network_probe_system_proxy,
                state.environment.systemProxy.name, state.environment.systemProxyHost,
                state.environment.systemProxyPort?.toString() ?: "UNKNOWN", state.environment.pacHost,
            ),
        )
        listOf(ProviderRequestPurpose.CHAT, ProviderRequestPurpose.COMPACTION).forEach { purpose ->
            EtaPreferenceDivider(hasLeading = true)
            EtaPreference(
                title = stringResource(if (purpose == ProviderRequestPurpose.CHAT) R.string.eta_network_probe_chat else R.string.eta_network_probe_compaction),
                summary = if (state.running == purpose) stringResource(R.string.eta_network_probe_running) else null,
                endActions = {
                    EtaTextButton(
                        text = stringResource(R.string.eta_network_probe_start),
                        enabled = state.running == null,
                        modifier = Modifier.testTag("network-probe-${purpose.name}"),
                        onClick = { scope.launch { controller.run(purpose) } },
                    )
                },
            )
        }
        if (state.running != null) {
            EtaPreferenceDivider(hasLeading = true)
            EtaPreference(
                title = stringResource(R.string.eta_network_probe_cancel_title),
                endActions = {
                    EtaTextButton(
                        text = stringResource(R.string.eta_network_probe_cancel),
                        modifier = Modifier.testTag("network-probe-cancel"),
                        onClick = controller::cancel,
                    )
                },
            )
        }
    }
    val result = state.result
    if (result != null) {
        EtaPreferenceGroupTitle(stringResource(R.string.eta_network_probe_result))
        EtaPreferenceGroup {
            EtaPreference(
                title = stringResource(if (result.stale) R.string.eta_network_probe_stale else R.string.eta_network_probe_snapshot),
                summary = stringResource(
                    R.string.eta_network_probe_result_detail,
                    DateFormat.getDateTimeInstance().format(Date(result.finishedAtMillis)), result.purpose.name,
                    result.host, result.durationMs, result.failure.name, result.httpCode?.toString() ?: "UNKNOWN",
                ),
            )
            EtaPreferenceDivider(hasLeading = true)
            EtaPreference(
                title = stringResource(R.string.eta_network_probe_route),
                summary = stringResource(
                    R.string.eta_network_probe_route_detail,
                    result.configuredProxy.name, result.route.proxy.name, result.route.evidence.name,
                    result.route.proxyHost, result.route.proxyPort?.toString() ?: "UNKNOWN",
                    result.proxyCandidates.joinToString("/") { it.name }.ifEmpty { "UNKNOWN" },
                ),
            )
            result.phases.forEach { phase ->
                EtaPreferenceDivider(hasLeading = true)
                EtaPreference(
                    title = phase.stage.name,
                    summary = stringResource(
                        R.string.eta_network_probe_phase_detail,
                        phase.status.name, phase.elapsedMs, phase.durationMs?.toString() ?: "UNKNOWN", phase.failure.name,
                    ),
                )
            }
            EtaPreferenceDivider(hasLeading = true)
            EtaPreference(
                title = stringResource(R.string.eta_network_probe_limits),
                summary = stringResource(R.string.eta_network_probe_limits_detail),
                endActions = {
                    EtaTextButton(
                        text = copyLabel,
                        modifier = Modifier.testTag("network-probe-copy"),
                        onClick = { copy(result.exportText()) },
                    )
                },
            )
        }
    }
}
