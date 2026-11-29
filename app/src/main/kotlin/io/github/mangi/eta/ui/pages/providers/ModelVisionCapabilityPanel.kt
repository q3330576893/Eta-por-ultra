package io.github.mangi.eta.ui.pages.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.tool.AgentVisionPreflight
import io.github.mangi.eta.data.model.ModelSource
import io.github.mangi.eta.ui.components.EtaChoiceChip
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Pure description of what the panel currently shows, so the mapping is unit-testable without Compose. */
internal enum class VisionEffectiveState { SUPPORTED, UNSUPPORTED, UNKNOWN }

/** Where the effective value came from: MANUAL wins over the model's own source when an override exists. */
internal enum class VisionSourceLabel { MANUAL, REMOTE, CATALOG, NONE }

/** Result of one probe, as a sealed value the UI maps to text. [code] is the preflight failure code (MODEL_VISION_*). */
internal sealed interface VisionProbeOutcome {
    data object Ok : VisionProbeOutcome
    data class Unsupported(val code: String) : VisionProbeOutcome
    data class Unknown(val code: String) : VisionProbeOutcome
}

internal fun visionEffectiveState(effectiveVision: Boolean?): VisionEffectiveState = when (effectiveVision) {
    true -> VisionEffectiveState.SUPPORTED
    false -> VisionEffectiveState.UNSUPPORTED
    null -> VisionEffectiveState.UNKNOWN
}

/**
 * Preflight and map: given the effective value and the source label, run the real preflight and translate its
 * Failure (or null) into a [VisionProbeOutcome]. Kept as a plain function so tests can cover the three branches
 * with hand-built [AgentModelClient.ModelConfig]s; the composable only renders the result.
 */
internal fun probeVisionCapability(
    providerId: String,
    modelId: String,
    effectiveVision: Boolean?,
    source: ModelSource?,
): VisionProbeOutcome {
    val config = AgentModelClient.ModelConfig(
        providerId = providerId,
        baseUrl = "",
        apiKey = "",
        model = modelId,
        systemPrompt = "",
        visionSupport = effectiveVision,
        visionCapabilitySource = source,
    )
    return when (val failure = AgentVisionPreflight.failure(config)) {
        null -> VisionProbeOutcome.Ok
        else -> when (failure.code) {
            "MODEL_VISION_UNSUPPORTED" -> VisionProbeOutcome.Unsupported(failure.code)
            else -> VisionProbeOutcome.Unknown(failure.code)
        }
    }
}

/** The three choices the user can pick; [override] is what gets written back to Model.visionOverride. */
internal enum class VisionMode(val override: Boolean?) {
    AUTO(null),
    FORCE_ON(true),
    FORCE_OFF(false),
}

/** Show [override]'s mode as selected, but fall back to AUTO when it is null (the default). */
internal fun visionModeFor(override: Boolean?): VisionMode = when (override) {
    null -> VisionMode.AUTO
    true -> VisionMode.FORCE_ON
    false -> VisionMode.FORCE_OFF
}

/** Persisted UI state across rotation: last probe result and whether the hint has been acknowledged. */
internal class VisionPanelState {
    var probeOutcome by mutableStateOf<VisionProbeOutcome?>(null)

    companion object {
        val Saver = listSaver<VisionPanelState, String>(
            save = { state ->
                val outcome = state.probeOutcome
                when (outcome) {
                    null -> listOf("none")
                    is VisionProbeOutcome.Ok -> listOf("ok")
                    is VisionProbeOutcome.Unsupported -> listOf("unsupported", outcome.code)
                    is VisionProbeOutcome.Unknown -> listOf("unknown", outcome.code)
                }
            },
            restore = { values ->
                VisionPanelState().apply {
                    probeOutcome = when (values.firstOrNull()) {
                        "ok" -> VisionProbeOutcome.Ok
                        "unsupported" -> VisionProbeOutcome.Unsupported(values.getOrNull(1) ?: "MODEL_VISION_UNSUPPORTED")
                        "unknown" -> VisionProbeOutcome.Unknown(values.getOrNull(1) ?: "MODEL_VISION_UNKNOWN")
                        else -> null
                    }
                }
            },
        )
    }
}

@Composable
internal fun rememberVisionPanelState(): VisionPanelState =
    rememberSaveable(saver = VisionPanelState.Saver) { VisionPanelState() }

/**
 * Compact vision capability panel for the model edit dialog.
 *
 * Shows the effective capability (true/false/unknown), where it came from (manual override / remote metadata /
 * built-in catalog / nothing), and three chips that write [Model.visionOverride] via [onOverrideChange]:
 * AUTO = null (follow metadata), FORCE_ON = true, FORCE_OFF = false. Metadata and manual overrides stay
 * separate from measured evidence. The adjacent ModelCapabilityProbePanel owns explicit network tests;
 * this panel never treats a local preflight or restored legacy result as a completed network probe.
 */
@Composable
internal fun ModelVisionCapabilityPanel(
    visionOverride: Boolean?,
    effectiveVision: Boolean?,
    source: ModelSource?,
    providerId: String,
    modelId: String,
    onOverrideChange: (Boolean?) -> Unit,
    modifier: Modifier = Modifier,
    state: VisionPanelState = rememberVisionPanelState(),
) {
    val effective = visionEffectiveState(effectiveVision)
    val sourceLabel = when {
        visionOverride != null -> VisionSourceLabel.MANUAL
        effectiveVision == null -> VisionSourceLabel.NONE
        source == ModelSource.MANUAL -> VisionSourceLabel.MANUAL
        source == ModelSource.REMOTE -> VisionSourceLabel.REMOTE
        source == ModelSource.CATALOG -> VisionSourceLabel.CATALOG
        else -> VisionSourceLabel.NONE
    }
    val mode = visionModeFor(visionOverride)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.model_settings_vision_title),
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = when (effective) {
                VisionEffectiveState.SUPPORTED -> stringResource(R.string.model_settings_vision_effective_supported)
                VisionEffectiveState.UNSUPPORTED -> stringResource(R.string.model_settings_vision_effective_unsupported)
                VisionEffectiveState.UNKNOWN -> stringResource(R.string.model_settings_vision_effective_unknown)
            },
            style = MiuixTheme.textStyles.body2,
            color = when (effective) {
                VisionEffectiveState.SUPPORTED -> StatusSuccess
                VisionEffectiveState.UNSUPPORTED -> StatusError
                VisionEffectiveState.UNKNOWN -> MiuixTheme.colorScheme.onSurfaceVariantSummary
            },
        )
        Text(
            text = when (sourceLabel) {
                VisionSourceLabel.MANUAL -> stringResource(R.string.model_settings_vision_source_manual)
                VisionSourceLabel.REMOTE -> stringResource(R.string.model_settings_vision_source_remote)
                VisionSourceLabel.CATALOG -> stringResource(R.string.model_settings_vision_source_catalog)
                VisionSourceLabel.NONE -> stringResource(R.string.model_settings_vision_source_unknown)
            },
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = when (sourceLabel) {
                VisionSourceLabel.MANUAL -> stringResource(R.string.model_settings_vision_source_detail_manual)
                VisionSourceLabel.REMOTE -> stringResource(R.string.model_settings_vision_source_detail_remote)
                VisionSourceLabel.CATALOG -> stringResource(R.string.model_settings_vision_source_detail_catalog)
                VisionSourceLabel.NONE -> stringResource(R.string.model_settings_vision_source_detail_unknown)
            },
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = stringResource(R.string.model_settings_vision_mode_label),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 2.dp),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            VisionMode.entries.forEach { candidate ->
                val selected = candidate == mode
                EtaChoiceChip(
                    text = when (candidate) {
                        VisionMode.AUTO -> stringResource(R.string.model_settings_vision_mode_auto)
                        VisionMode.FORCE_ON -> stringResource(R.string.model_settings_vision_mode_force_on)
                        VisionMode.FORCE_OFF -> stringResource(R.string.model_settings_vision_mode_force_off)
                    },
                    selected = selected,
                    onClick = { onOverrideChange(candidate.override) },
                    modifier = Modifier.semantics {
                        contentDescription = when (candidate) {
                            VisionMode.AUTO -> "按元数据判定图片能力"
                            VisionMode.FORCE_ON -> "强制支持图片"
                            VisionMode.FORCE_OFF -> "强制不支持图片"
                        }
                    },
                )
            }
        }
        // Network evidence is rendered by ModelCapabilityProbePanel for an exact saved provider/local entry.
        // Legacy preflight saver data is retained for compatibility, but is never presented as a measured result.
    }
}
