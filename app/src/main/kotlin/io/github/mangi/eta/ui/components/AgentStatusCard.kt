package io.github.mangi.eta.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.planning.PlanProgressProjection
import io.github.mangi.eta.agent.planning.PlanProgressState
import io.github.mangi.eta.ui.model.ActiveRunSummaryUi
import io.github.mangi.eta.ui.model.RunStatusUi
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 运行状态卡。
 *
 * ETA-18：卡上的进度全部来自 [PlanProgressProjection.Model]（纯数据投影），
 * 这里只负责渲染，不推算任何数字：
 * - 有真实分母才显示「已完成 x/y」；
 * - 没有分母只显示计数式描述，绝不出现百分比或假进度条；
 * - 阻塞原因有才显示；
 * - 历史默认折叠，最近 N 条可展开（展开态 [rememberSaveable]，旋转屏幕不丢）；
 * - 历史条目只有带真实工具回执（`evidenceMessageId != null`）才是可点的，
 *   点击交给宿主用现有 `onJump(messageId)` 跳证据；没有回执就没有点击态。
 */
@Composable
fun AgentStatusCard(
    activeRun: ActiveRunSummaryUi,
    onOpenRun: () -> Unit,
    onStopRun: () -> Unit,
    modifier: Modifier = Modifier,
    /** 点某条历史/当前步的证据：参数是聊天消息 id，沿用仓库现有跳转方式。 */
    onOpenEvidence: ((String) -> Unit)? = null,
) {
    val plan = activeRun.planProgress
    EtaCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        onClick = onOpenRun,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusIndicator(status = activeRun.status)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = activeRun.title,
                    modifier = Modifier.weight(1f),
                    style = MiuixTheme.textStyles.headline1,
                    color = MiuixTheme.colorScheme.onSurfaceContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            // 当前步：有计划就用计划里的标题，没有就退回原来的阶段文案。
            Text(
                text = plan?.currentStepTitle ?: activeRun.currentStep,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            plan?.blockedReason?.let { reason ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.eta_t18_blocked, reason),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
            // 计数行：有真实分母才给 x/y，只有计数就给「已完成 x 步」，都没有就不渲染。
            // 这里没有百分比，也不画进度条——算不出分母时不允许出现任何比例。
            val completed = plan?.completedCount
            val total = plan?.totalCount
            val progressText = when {
                completed != null && total != null -> stringResource(R.string.eta_t18_progress_ratio, completed, total)
                completed != null -> stringResource(R.string.eta_t18_progress_count, completed)
                else -> null
            }
            progressText?.let { label ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = label,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
            if (plan != null && plan.allStepsDone) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.eta_t18_all_done),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
            plan?.let { model ->
                if (model.totalHistoryCount > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    PlanHistorySection(model = model, onOpenEvidence = onOpenEvidence)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = activeRun.elapsedLabel,
                    modifier = Modifier.weight(1f),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
                if (activeRun.status == RunStatusUi.Running) {
                    TextButton(
                        text = stringResource(R.string.ui_stop_a17f70),
                        onClick = onStopRun,
                        colors = ButtonDefaults.textButtonColors(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanHistorySection(
    model: PlanProgressProjection.Model,
    onOpenEvidence: ((String) -> Unit)?,
) {
    var expanded by rememberSaveable(model.currentStepId, model.totalHistoryCount) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.eta_t18_history_title),
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
        )
        TextButton(
            text = stringResource(
                if (expanded) R.string.eta_t18_history_collapse else R.string.eta_t18_history_expand,
            ),
            onClick = { expanded = !expanded },
            colors = ButtonDefaults.textButtonColors(),
        )
    }
    if (!expanded) return
    if (model.recentHistory.isEmpty()) {
        Text(
            text = stringResource(R.string.eta_t18_history_empty),
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        return
    }
    model.recentHistory.forEach { entry ->
        val target = entry.evidenceMessageId
        val clickable = target != null && onOpenEvidence != null
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (clickable) {
                        Modifier.clickable { onOpenEvidence?.invoke(target!!) }
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = 4.dp),
        ) {
            Text(
                text = "${stateMark(entry.state)} ${entry.title}",
                modifier = Modifier.fillMaxWidth(),
                style = MiuixTheme.textStyles.footnote1,
                color = if (clickable) {
                    MiuixTheme.colorScheme.onSurfaceContainer
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.note.isNotBlank()) {
                Text(
                    text = entry.note,
                    modifier = Modifier.fillMaxWidth(),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (model.historyTruncated) {
        Text(
            text = stringResource(
                R.string.eta_t18_history_truncated,
                model.recentHistory.size,
                model.totalHistoryCount,
            ),
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
        )
    }
}

/** 历史行首的状态标记：只做视觉提示，不承担任何计数语义。 */
private fun stateMark(state: PlanProgressState): String = when (state) {
    PlanProgressState.Completed -> "✓"
    PlanProgressState.InProgress -> "•"
    PlanProgressState.Blocked -> "!"
    PlanProgressState.Failed -> "×"
    PlanProgressState.Cancelled -> "–"
    PlanProgressState.Pending -> "·"
}

@Composable
private fun StatusIndicator(status: RunStatusUi) {
    when (status) {
        RunStatusUi.Running -> InfiniteProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = MiuixTheme.colorScheme.primary,
        )
        RunStatusUi.Success -> Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MiuixTheme.colorScheme.primary,
        )
        RunStatusUi.Failed -> Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MiuixTheme.colorScheme.primary,
        )
        RunStatusUi.Cancelled -> Icon(
            imageVector = Icons.Rounded.MoreHoriz,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
        )
    }
}
