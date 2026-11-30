package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.model.AgentSendDeliveryStatus
import io.github.mangi.eta.ui.model.AgentSendDeliveryUi
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AgentSendDeliveryBar(
    deliveries: List<AgentSendDeliveryUi>,
    onQuery: (String) -> Unit,
    onWithdraw: (String) -> Unit,
    onRestore: (String) -> Unit,
    onDismiss: (String) -> Unit,
) {
    if (deliveries.isEmpty()) return
    val cardShape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 164.dp)
            .verticalScroll(rememberScrollState())
            .testTag("agent_send_receipts"),
    ) {
        Text(
            text = stringResource(R.string.eta_taste_chat_receipts_title),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        deliveries.forEach { delivery ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(cardShape)
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .border(1.dp, MiuixTheme.colorScheme.outline.copy(alpha = 0.4f), cardShape)
                    .padding(12.dp)
                    .testTag("agent_send_receipt_${delivery.messageId}"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(when (delivery.status) {
                        AgentSendDeliveryStatus.RECEIVED -> R.string.eta_t17_receipt_received
                        AgentSendDeliveryStatus.APPLIED -> R.string.eta_t17_receipt_applied
                        AgentSendDeliveryStatus.PROMOTED_TO_NEW_RUN -> R.string.eta_t17_receipt_transferred
                        AgentSendDeliveryStatus.WITHDRAWN -> R.string.eta_t17_receipt_withdrawn
                        AgentSendDeliveryStatus.UNCONFIRMED -> R.string.eta_t17_receipt_unconfirmed
                        AgentSendDeliveryStatus.FAILED -> R.string.eta_t17_receipt_failed
                    }),
                    modifier = Modifier.fillMaxWidth(),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.primary,
                )
                Text(
                    text = delivery.content,
                    modifier = Modifier.fillMaxWidth(),
                    style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                // 状态与动作均按整行宽度测量，确保大字体换行后的文本布局与节点宽度一致。
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (delivery.status == AgentSendDeliveryStatus.RECEIVED || delivery.status == AgentSendDeliveryStatus.UNCONFIRMED) {
                        ReceiptAction(R.string.eta_t17_receipt_query, "receipt_query_${delivery.messageId}") { onQuery(delivery.messageId) }
                        ReceiptAction(R.string.eta_t17_receipt_withdraw, "receipt_withdraw_${delivery.messageId}") { onWithdraw(delivery.messageId) }
                    } else {
                        if (delivery.status == AgentSendDeliveryStatus.FAILED) {
                            ReceiptAction(R.string.eta_t17_receipt_restore, "receipt_restore_${delivery.messageId}") { onRestore(delivery.messageId) }
                        }
                        ReceiptAction(R.string.eta_t17_receipt_dismiss, "receipt_dismiss_${delivery.messageId}") { onDismiss(delivery.messageId) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiptAction(label: Int, tag: String, onClick: () -> Unit) {
    val text = stringResource(label)
    val shape = RoundedCornerShape(12.dp)
    Text(
        text,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.08f))
            .clickable(role = Role.Button, onClickLabel = text, onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .testTag(tag),
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.primary,
        maxLines = Int.MAX_VALUE,
        softWrap = true,
    )
}
