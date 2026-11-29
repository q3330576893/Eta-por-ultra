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
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.AgentModelPickerUiState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Attachments are live state. Private input text needs an input-bar signal before it can opt in. */
internal fun contextualChatModelRepair(
    chat: AgentChatHomeUiState,
    models: AgentModelPickerUiState,
): SettingsRepairRequest? {
    val hasModelInput = chat.pendingImages.isNotEmpty() || chat.pendingFileReferences.isNotEmpty()
    if (!hasModelInput || !models.loaded || models.hasUsableModel || chat.isStreaming || chat.isCompacting
    ) return null
    return SettingsRepairRequest(
        issue = SettingsRepairIssue.CHAT_MODEL,
        providerId = models.selectedModel?.providerId,
        // A selected model with no usable connection needs the provider configuration tab.
        // Model identity stays in the live picker; navigation does not change it.
        modelId = null,
    )
}

/** Optional and dismissible. Navigation preserves the caller's state and never submits a task. */
@Composable
internal fun ContextualChatModelRepair(
    conversationId: String?,
    request: SettingsRepairRequest?,
    onNavigate: (SettingsDestination) -> Unit,
) {
    var dismissed by rememberSaveable(conversationId, request) { mutableStateOf(false) }
    if (request == null || dismissed) return
    EtaPreferenceGroup(modifier = Modifier.testTag("settings_contextual_chat_model")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                text = stringResource(R.string.eta_settings_repair_model_hint),
                style = MiuixTheme.textStyles.footnote1,
            )
            FlowRow {
                EtaTextButton(
                    text = stringResource(R.string.eta_settings_repair_open_model),
                    onClick = { onNavigate(settingsRepairDestination(request)) },
                )
                EtaTextButton(
                    text = stringResource(R.string.eta_settings_repair_later),
                    onClick = { dismissed = true },
                )
            }
        }
    }
}
