package io.github.mangi.eta.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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

@Composable
internal fun AgentSendDeliveryBar(
    deliveries: List<AgentSendDeliveryUi>,
    onQuery: (String) -> Unit,
    onWithdraw: (String) -> Unit,
    onRestore: (String) -> Unit,
    onDismiss: (String) -> Unit,
) {
    // 只保留需要用户处理的状态：投递失败/状态待确认；其余回执全部静默，不再占用聊天界面。
    val visible = deliveries.filter {
        it.status == AgentSendDeliveryStatus.UNCONFIRMED ||
            it.status == AgentSendDeliveryStatus.FAILED
    }
    if (visible.isEmpty()) return
    Column(Modifier.fillMaxWidth().heightIn(max = 164.dp).verticalScroll(rememberScrollState())
        .testTag("agent_send_receipts")) {
        visible.forEach { delivery ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("agent_send_receipt_${delivery.messageId}")) {
                Text(stringResource(when (delivery.status) {
                    AgentSendDeliveryStatus.RECEIVED -> R.string.eta_t17_receipt_received
                    AgentSendDeliveryStatus.APPLIED -> R.string.eta_t17_receipt_applied
                    AgentSendDeliveryStatus.PROMOTED_TO_NEW_RUN -> R.string.eta_t17_receipt_transferred
                    AgentSendDeliveryStatus.WITHDRAWN -> R.string.eta_t17_receipt_withdrawn
                    AgentSendDeliveryStatus.UNCONFIRMED -> R.string.eta_t17_receipt_unconfirmed
                    AgentSendDeliveryStatus.FAILED -> R.string.eta_t17_receipt_failed
                }), modifier = Modifier.fillMaxWidth())
                Text(delivery.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    Text(
        text,
        modifier = Modifier.fillMaxWidth().testTag(tag)
            .clickable(role = Role.Button, onClickLabel = text, onClick = onClick)
            .padding(vertical = 10.dp),
        maxLines = Int.MAX_VALUE,
        softWrap = true,
    )
}
