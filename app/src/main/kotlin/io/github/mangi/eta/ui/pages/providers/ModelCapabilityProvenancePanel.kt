package io.github.mangi.eta.ui.pages.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.ui.components.EtaPreferenceDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Metadata source and nullable support remain separate from the real probe results below. */
@Composable
internal fun ModelCapabilityProvenancePanel(model: Model) {
    Column(
        Modifier.fillMaxWidth().testTag("model_capability_provenance"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProviderFieldHeading(stringResource(R.string.eta_t20_provenance_title))
        CapabilityField.entries.forEachIndexed { index, field ->
            val provenance = capabilityProvenance(model, field)
            val label = stringResource(when (field) {
                CapabilityField.VISION -> R.string.eta_t20_field_vision
                CapabilityField.REASONING -> R.string.eta_t20_field_reasoning
                CapabilityField.TOOLS -> R.string.eta_t20_field_tools
                CapabilityField.STRUCTURED_OUTPUT -> R.string.eta_t20_field_structured
            })
            val support = stringResource(when (provenance.value) {
                CapabilityTriState.TRUE -> R.string.eta_t20_supported
                CapabilityTriState.FALSE -> R.string.eta_t20_unsupported
                CapabilityTriState.UNKNOWN -> R.string.eta_t20_unknown
            })
            val source = stringResource(when (provenance.source) {
                CapabilitySource.MEASURED -> R.string.eta_t20_source_measured
                CapabilitySource.MANUAL -> R.string.eta_t20_source_manual
                CapabilitySource.SERVER_CATALOG -> R.string.eta_t20_source_server
                CapabilitySource.OFFICIAL_DECLARATION -> R.string.eta_t20_source_official
                CapabilitySource.INFERENCE -> R.string.eta_t20_source_inferred
                null -> R.string.eta_t20_source_unknown
            })
            if (index > 0) EtaPreferenceDivider(hasLeading = false)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = MiuixTheme.textStyles.body1)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TagChip(support)
                    Text(
                        source,
                        style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}
