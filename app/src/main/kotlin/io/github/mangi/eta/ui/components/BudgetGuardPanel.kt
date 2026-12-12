package io.github.mangi.eta.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 预算护栏面板的展示状态：由上层把预算事件投影成这个数据类传进来。
 *
 * @property round 当前轮次
 * @property toolCalls 本段预算内的工具调用次数
 * @property dimension 触达 / 临近的维度，取 [io.github.mangi.eta.agent.model.BudgetDimension.name]
 * @property exhausted true 表示已达上限并暂停，需要用户选继续 / 停止；false 只是临近提醒
 * @property ratio 当前用量占该维度上限的比例（0~1）
 */
internal data class BudgetGuardUiState(
    val round: Int,
    val toolCalls: Int,
    val dimension: String,
    val exhausted: Boolean,
    val ratio: Float = 0f,
)

/**
 * 主循环预算护栏小组件：显示「第 N 轮 · 工具 N 次」和触达维度，
 * 提供「继续」（恢复运行、重新计数）和「停止」（结束本次运行）两个动作。
 *
 * 自身不订阅事件、不改运行状态，只负责展示和回调，方便放在聊天页任意位置。
 */
@Composable
internal fun BudgetGuardPanel(
    state: BudgetGuardUiState?,
    onContinue: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state == null) return

    Column(
        modifier = modifier.padding(
            horizontal = EtaDesign.Space.MD,
            vertical = EtaDesign.Space.SM,
        ),
        verticalArrangement = Arrangement.spacedBy(EtaDesign.Space.SM),
    ) {
        Text(
            text = stringResource(R.string.budget_guard_title),
            style = MiuixTheme.textStyles.subtitle,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.budget_guard_round_tools, state.round, state.toolCalls),
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        val message = if (state.exhausted) {
            stringResource(R.string.budget_guard_exhausted_message)
        } else {
            stringResource(R.string.budget_guard_approaching_message, (state.ratio * 100).toInt())
        }
        Text(
            text = "${dimensionLabel(state.dimension)}：$message",
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            EtaTextButton(
                text = stringResource(R.string.budget_guard_stop),
                onClick = onStop,
            )
            EtaTextButton(
                text = stringResource(R.string.action_continue),
                onClick = onContinue,
            )
        }
    }
}

@Composable
private fun dimensionLabel(dimension: String): String = when (dimension) {
    "ROUNDS" -> stringResource(R.string.budget_dimension_rounds)
    "TOOL_CALLS" -> stringResource(R.string.budget_dimension_tool_calls)
    "DURATION_MS" -> stringResource(R.string.budget_dimension_duration)
    "TOKENS" -> stringResource(R.string.budget_dimension_tokens)
    else -> dimension
}
