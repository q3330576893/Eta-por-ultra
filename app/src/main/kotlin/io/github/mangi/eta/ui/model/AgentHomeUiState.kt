package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable
import io.github.mangi.eta.agent.planning.PlanProgressProjection

/**
 * 首屏 AgentChatHome 的状态。
 * 当前与 AgentChatUiState 结构相同，保留独立类型以便后续扩展首页专属字段。
 */
internal typealias AgentChatHomeUiState = AgentChatUiState

@Immutable
data class ActiveRunSummaryUi(
    val runId: String,
    val status: RunStatusUi,
    val title: String,
    val elapsedLabel: String,
    val currentStep: String,
    /**
     * ETA-18 计划进度投影；null 表示这次运行没有可展示的计划
     * （此时卡片只显示 [currentStep]，不显示任何计数或百分比）。
     */
    val planProgress: PlanProgressProjection.Model? = null,
)

@Immutable
data class RunSummaryUi(
    val runId: String,
    val status: RunStatusUi,
    val title: String,
    val timeLabel: String,
    val toolCount: Int,
    val durationLabel: String,
)

@Immutable
enum class RunStatusUi {
    Running,
    Success,
    Failed,
    Cancelled,
}
