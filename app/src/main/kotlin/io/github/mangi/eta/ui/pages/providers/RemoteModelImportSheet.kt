package io.github.mangi.eta.ui.pages.providers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.repository.RemoteModelCatalog
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.model.ModelSearchQuery
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The exact local snapshot and bound remote response that the user is reviewing. */
internal data class RemoteModelImport(
    val catalog: RemoteModelCatalog,
    val localModels: List<Model>,
    val diff: ModelCatalogDiff,
)

@Composable
internal fun RemoteModelImportSheet(
    pending: RemoteModelImport?,
    onDismissRequest: () -> Unit,
    onConfirm: (RemoteModelImport, Set<String>) -> Unit,
    enabled: Boolean = true,
) {
    OverlayBottomSheet(
        show = pending != null,
        title = stringResource(R.string.remote_model_import_title),
        onDismissRequest = { if (enabled) onDismissRequest() },
        insideMargin = DpSize(0.dp, 0.dp),
    ) {
        var shown by remember { mutableStateOf(pending) }
        if (pending != null) shown = pending
        shown?.let { current ->
            key(current) {
                RemoteModelImportContent(current, enabled) { selected -> onConfirm(current, selected) }
            }
        }
    }
}

@Composable
internal fun RemoteModelImportContent(
    pending: RemoteModelImport,
    enabled: Boolean = true,
    onConfirm: (Set<String>) -> Unit,
) {
    val entries = pending.diff.allEntries
    var query by rememberSaveable(pending) { mutableStateOf("") }
    var selectedIds by rememberSaveable(pending) { mutableStateOf(arrayListOf<String>()) }
    val selected = selectedIds.toSet()
    val visible = remember(entries, query) {
        val search = ModelSearchQuery(query)
        entries.filter { entry ->
            val model = entry.incomingModel ?: entry.existingModel
            search.matches(model?.displayName.orEmpty(), entry.modelId)
        }
    }
    val allVisibleSelected = visible.isNotEmpty() && visible.all { it.modelId in selected }
    val density = LocalDensity.current
    val sheetHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.72f
    Column(Modifier.fillMaxWidth().height(sheetHeight).navigationBarsPadding().testTag("catalog_diff_preview")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.eta_t20_catalog_counts, pending.diff.added.size, pending.diff.updated.size, pending.diff.removed.size),
                style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = stringResource(R.string.eta_taste_provider_import_summary),
                style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            TextButton(
                text = stringResource(if (allVisibleSelected) R.string.page_select_none_ba20eb else R.string.page_select_all_3e44b2),
                onClick = {
                    val ids = visible.mapTo(mutableSetOf()) { it.modelId }
                    selectedIds = ArrayList(if (allVisibleSelected) selected - ids else selected + ids)
                },
                enabled = enabled && visible.isNotEmpty(), minWidth = 0.dp, minHeight = 48.dp,
                modifier = Modifier.align(Alignment.End),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        InputField(
            query = query, onQueryChange = { query = it }, onSearch = {}, expanded = false,
            onExpandedChange = {}, label = stringResource(R.string.ui_search_model_df5586),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 6.dp),
        )
        LazyColumn(contentPadding = PaddingValues(vertical = 4.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (visible.isEmpty()) item(key = "empty") {
                Text(
                    text = stringResource(R.string.page_no_matching_model_found_ae7e96),
                    style = MiuixTheme.textStyles.body2, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 48.dp),
                )
            }
            items(visible, key = { it.modelId }) { entry ->
                val checked = entry.modelId in selected
                RemoteModelDiffRow(entry, checked, enabled) {
                    selectedIds = ArrayList(if (checked) selected - entry.modelId else selected + entry.modelId)
                }
            }
        }
        EtaTextButton(
            text = if (selected.isEmpty()) stringResource(R.string.remote_model_import_pick_hint)
                else stringResource(R.string.eta_t20_catalog_apply_selection, selected.size),
            onClick = { onConfirm(selected) }, enabled = enabled && selected.isNotEmpty(),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 12.dp),
        )
    }
}

@Composable
private fun RemoteModelDiffRow(entry: ModelCatalogDiffEntry, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val model = requireNotNull(entry.incomingModel ?: entry.existingModel)
    val kind = stringResource(when {
        entry.existingModel == null -> R.string.eta_t20_catalog_added
        entry.incomingModel == null -> R.string.eta_t20_catalog_offline
        else -> R.string.eta_t20_catalog_updated
    })
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(model.displayName.ifBlank { entry.modelId }, style = MiuixTheme.textStyles.body1)
            FlowRow(Modifier.padding(top = 8.dp, bottom = 8.dp)) { TagChip(kind) }
            Text(entry.modelId, style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            if (entry.incomingModel == null) {
                Text(stringResource(R.string.eta_t20_catalog_offline_hint), style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp))
            }
            entry.changedFields.forEach { field ->
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(catalogFieldLabel(field), style = MiuixTheme.textStyles.body1)
                    Text(
                        stringResource(R.string.eta_taste_provider_import_before, catalogFieldValue(entry.existingModel, field)),
                        style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Text(
                        stringResource(R.string.eta_taste_provider_import_after, catalogFieldValue(entry.incomingModel, field)),
                        style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Checkbox(state = if (checked) ToggleableState.On else ToggleableState.Off, enabled = enabled, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), onClick = { if (enabled) onToggle() })
    }
}

@Composable
private fun catalogFieldLabel(field: String): String = stringResource(when (field) {
    "displayName" -> R.string.eta_t20_field_name
    "ownedBy" -> R.string.eta_t20_field_owner
    "contextWindow" -> R.string.eta_t20_field_context
    "inputModalities" -> R.string.eta_t20_field_input
    "outputModalities" -> R.string.eta_t20_field_output
    "attachment" -> R.string.eta_t20_field_vision
    "toolCall" -> R.string.eta_t20_field_tools
    "reasoning" -> R.string.eta_t20_field_reasoning
    "reasoningCapabilities" -> R.string.eta_t20_field_reasoning_options
    "structuredOutput" -> R.string.eta_t20_field_structured
    else -> R.string.eta_t20_field_temperature
})

@Composable
private fun catalogFieldValue(model: Model?, field: String): String {
    val value: Any? = when (field) {
        "displayName" -> model?.displayName
        "ownedBy" -> model?.ownedBy
        "contextWindow" -> model?.contextWindow
        "inputModalities" -> model?.inputModalities?.joinToString(", ")
        "outputModalities" -> model?.outputModalities?.joinToString(", ")
        "attachment" -> model?.attachment
        "toolCall" -> model?.toolCall
        "reasoning" -> model?.reasoning
        "reasoningCapabilities" -> model?.reasoningCapabilities
        "structuredOutput" -> model?.structuredOutput
        else -> model?.supportsTemperature
    }
    return when (value) {
        null -> stringResource(R.string.eta_t20_unknown)
        true -> stringResource(R.string.eta_t20_supported)
        false -> stringResource(R.string.eta_t20_unsupported)
        else -> value.toString().ifBlank { stringResource(R.string.eta_t20_unknown) }
    }
}
