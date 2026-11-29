package io.github.mangi.eta.ui.screens.terminal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxCapabilityItem
import io.github.mangi.eta.agent.terminal.LinuxCapabilityDiagnostic
import io.github.mangi.eta.agent.terminal.LinuxCapabilityEvidence
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.ui.components.EtaCard
import io.github.mangi.eta.ui.components.EtaPreference
import io.github.mangi.eta.ui.components.EtaPreferenceDefaults
import io.github.mangi.eta.ui.components.EtaPreferenceDivider
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaPreferenceGroupTitle
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.EtaWindowSpinnerPreference
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun LinuxEnvironmentStatusCard(
    title: String,
    mode: String,
    summary: String,
    busy: Boolean,
    message: String?,
    actionText: String?,
    actionEnabled: Boolean,
    onAction: () -> Unit,
) {
    EtaCard(
        modifier = Modifier
            .padding(horizontal = EtaPreferenceDefaults.SidePadding)
            .padding(top = 8.dp, bottom = EtaPreferenceDefaults.GroupSpacing),
        insideMargin = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = title, style = MiuixTheme.textStyles.headline1)
                Text(
                    text = mode,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (busy) InfiniteProgressIndicator(size = 20.dp)
                Text(
                    text = summary,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.weight(1f),
                )
            }
            message?.let {
                Text(
                    text = it,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            actionText?.let {
                EtaTextButton(
                    text = it,
                    enabled = actionEnabled,
                    onClick = onAction,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

@Composable
internal fun LinuxEnvironmentConfiguration(
    distribution: LinuxDistribution,
    backend: LinuxExecutionBackend,
    rootGranted: Boolean,
    enabled: Boolean,
    onDistributionSelected: (LinuxDistribution) -> Unit,
    onBackendSelected: (LinuxExecutionBackend) -> Unit,
) {
    val distributions = LinuxDistribution.entries
    val backends = listOf(LinuxExecutionBackend.PROOT, LinuxExecutionBackend.CHROOT)
    EtaPreferenceGroup {
        EtaWindowSpinnerPreference(
            title = stringResource(R.string.linux_distribution_title),
            items = distributions.map {
                DropdownItem(
                    text = it.displayName(),
                    summary = stringResource(
                        when (it) {
                            LinuxDistribution.ALPINE -> R.string.linux_distribution_alpine_summary
                            LinuxDistribution.DEBIAN -> R.string.linux_distribution_debian_summary
                        },
                    ),
                )
            },
            selectedIndex = distributions.indexOf(distribution),
            enabled = enabled,
            onSelectedIndexChange = { onDistributionSelected(distributions[it]) },
        )
        if (rootGranted || backend == LinuxExecutionBackend.CHROOT) {
            EtaPreferenceDivider(hasLeading = false)
            EtaWindowSpinnerPreference(
                title = stringResource(R.string.capability_linux_backend),
                items = backends.map {
                    DropdownItem(
                        text = it.displayName(),
                        summary = stringResource(
                            when (it) {
                                LinuxExecutionBackend.PROOT -> R.string.capability_linux_proot_summary
                                LinuxExecutionBackend.CHROOT -> R.string.capability_linux_chroot_summary
                            },
                        ),
                        enabled = it == LinuxExecutionBackend.PROOT || rootGranted,
                    )
                },
                selectedIndex = backends.indexOf(backend),
                enabled = enabled,
                onSelectedIndexChange = { onBackendSelected(backends[it]) },
            )
        } else {
            EtaPreferenceDivider(hasLeading = false)
            EtaPreference(
                title = stringResource(R.string.capability_linux_backend),
                endActions = {
                    Text(
                        text = backend.displayName(),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                },
            )
        }
    }
}

@Composable
internal fun LinuxDistribution.displayName(): String = stringResource(
    when (this) {
        LinuxDistribution.ALPINE -> R.string.linux_distribution_alpine
        LinuxDistribution.DEBIAN -> R.string.linux_distribution_debian
    },
)

@Composable
internal fun LinuxExecutionBackend.displayName(): String = stringResource(
    when (this) {
        LinuxExecutionBackend.PROOT -> R.string.capability_linux_proot
        LinuxExecutionBackend.CHROOT -> R.string.capability_linux_chroot
    },
)

@Composable
internal fun LinuxCapabilitySection(
    items: List<LinuxCapabilityItem>,
    checking: Boolean,
) {
    if (items.isEmpty() && !checking) return
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        EtaPreferenceGroupTitle(stringResource(R.string.eta_linux_capability_group))
        EtaPreferenceGroup {
            if (checking && items.isEmpty()) {
                EtaPreference(
                    title = stringResource(R.string.eta_linux_capability_checking),
                    summary = stringResource(R.string.eta_linux_capability_checking_summary),
                )
            }
            items.forEachIndexed { index, item ->
                if (index > 0) EtaPreferenceDivider(hasLeading = false)
                val backendEvidence = item.evidence == LinuxCapabilityEvidence.BACKEND_COMMAND_CHECK
                val verifiedReady = backendEvidence && item.ready && item.diagnostic == LinuxCapabilityDiagnostic.READY
                val status = when {
                    verifiedReady -> R.string.eta_linux_capability_available
                    backendEvidence && item.diagnostic == LinuxCapabilityDiagnostic.MISSING_COMMAND -> R.string.eta_linux_capability_missing
                    backendEvidence && item.diagnostic == LinuxCapabilityDiagnostic.MISSING_DEPENDENCY -> R.string.eta_linux_capability_dependency
                    else -> R.string.eta_linux_capability_unverified
                }
                val diagnostic = when (item.diagnostic) {
                    LinuxCapabilityDiagnostic.READY -> stringResource(
                        if (verifiedReady) R.string.eta_linux_capability_ready_detail
                        else R.string.eta_linux_capability_unverified_detail,
                    )
                    LinuxCapabilityDiagnostic.MISSING_COMMAND -> listOfNotNull(
                        stringResource(
                            R.string.eta_linux_capability_missing_detail,
                            item.missingCommands.joinToString(", "),
                        ),
                        item.missingDependencies.takeIf { it.isNotEmpty() }?.let {
                            stringResource(
                                R.string.eta_linux_capability_dependency_detail,
                                it.joinToString(", "),
                            )
                        },
                    ).joinToString("\n")
                    LinuxCapabilityDiagnostic.MISSING_DEPENDENCY -> listOfNotNull(
                        stringResource(
                            R.string.eta_linux_capability_dependency_detail,
                            item.missingDependencies.joinToString(", "),
                        ),
                        item.missingCommands.takeIf { it.isNotEmpty() }?.let {
                            stringResource(
                                R.string.eta_linux_capability_missing_detail,
                                it.joinToString(", "),
                            )
                        },
                    ).joinToString("\n")
                    LinuxCapabilityDiagnostic.ENVIRONMENT_NOT_READY -> stringResource(R.string.eta_linux_capability_environment_not_ready)
                    LinuxCapabilityDiagnostic.PROBE_TIMEOUT -> stringResource(R.string.eta_linux_capability_timeout)
                    LinuxCapabilityDiagnostic.PROBE_START_FAILED -> stringResource(R.string.eta_linux_capability_start_failed)
                    LinuxCapabilityDiagnostic.PROBE_FAILED -> stringResource(R.string.eta_linux_capability_probe_failed)
                    LinuxCapabilityDiagnostic.PROBE_INVALID_RESPONSE -> stringResource(R.string.eta_linux_capability_invalid_response)
                }
                val staticHint = if (!backendEvidence) stringResource(
                    if (item.installedEvidence) R.string.eta_linux_capability_static_found
                    else R.string.eta_linux_capability_static_not_found,
                ) else null
                EtaPreference(
                    title = item.title,
                    summary = listOfNotNull(item.purpose, diagnostic, staticHint).joinToString("\n"),
                    endActions = {
                        Text(
                            text = stringResource(status),
                            style = MiuixTheme.textStyles.footnote1,
                            color = if (verifiedReady) MiuixTheme.colorScheme.primary
                            else MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    },
                )
            }
        }
    }
}
