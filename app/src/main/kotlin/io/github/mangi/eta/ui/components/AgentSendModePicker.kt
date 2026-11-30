package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.model.AgentSendIntent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** A separate, wrapping row keeps the input and its action buttons at their existing widths. */
@Composable
internal fun AgentSendModePicker(
    intent: AgentSendIntent,
    onIntentChange: (AgentSendIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val label = agentSendIntentLabel(intent)
    val title = stringResource(R.string.eta_chat_send_mode_title)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("agent_send_mode_picker")
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = title) { expanded = true }
            .semantics { stateDescription = label }
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.eta_chat_send_mode_selected, label),
            modifier = Modifier.weight(1f).testTag("agent_send_mode_label"),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Icon(
            imageVector = Icons.Rounded.ArrowDropDown,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }

    if (expanded) {
        val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.8f
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .heightIn(max = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
                    .testTag("agent_send_mode_list"),
            ) {
                Text(
                    text = title,
                    modifier = Modifier.padding(12.dp).semantics { heading() },
                    style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.eta_chat_send_mode_hint),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                AgentSendIntent.entries.forEach { option ->
                    val selected = option == intent
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("agent_send_mode_${option.name}")
                            .clip(RoundedCornerShape(12.dp))
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = {
                                    onIntentChange(option)
                                    expanded = false
                                },
                            )
                            .defaultMinSize(minHeight = 48.dp)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = agentSendIntentLabel(option),
                            modifier = Modifier.weight(1f),
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                                tint = MiuixTheme.colorScheme.primary,
                            )
                        } else {
                            Spacer(Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun agentSendIntentLabel(intent: AgentSendIntent): String = stringResource(
    when (intent) {
        AgentSendIntent.WAIT_FOR_CURRENT_RUN -> R.string.eta_chat_send_mode_wait
        AgentSendIntent.APPEND_TO_NEXT_TURN -> R.string.eta_chat_send_mode_append
        AgentSendIntent.STOP_AND_SEND_NOW -> R.string.eta_chat_send_mode_stop
    },
)
