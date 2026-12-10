package io.github.mangi.eta.agent.planning

/**
 * ETA-18：把计划条目投影成「可渲染 + 可点击」的进度模型。
 *
 * 这里是纯数据投影：
 * - 不碰 Android / Compose / org.json，任何 JVM 单测都能直接跑；
 * - 只读输入，不做任何“补全”“推测”；
 * - **分母必须是真实的**：只有拿到真实步骤清单（或调用方明确传入的 total）才给
 *   [PlanProgressProjection.Model.totalCount] / [PlanProgressProjection.Model.percent]，
 *   否则这两个字段就是 null。绝不按模型自述或事件条数编百分比。
 *
 * 历史顺序固定为 **新 → 旧**（见 [PlanProgressProjection.Model.recentHistory]）：列表第一条是
 * 计划里离当前步最近的那一条，方便用户先看到刚刚发生了什么。
 */
public enum class PlanProgressState {
    Pending,
    InProgress,
    Completed,
    Blocked,
    Failed,
    Cancelled,
}

/**
 * 计划条目投影：`pending / inProgress / done / blocked`（另含 failed、cancelled）。
 */
public object PlanProgressProjection {

    /** 默认只展示最近 5 条历史，其余折叠掉。 */
    public const val DEFAULT_HISTORY_LIMIT: Int = 5

    /** 历史条数上限：再大也只当作「全量」，避免 UI 被超长列表拖住。 */
    private const val MAX_HISTORY_LIMIT: Int = 20
    private const val MAX_TITLE: Int = 160
    private const val MAX_NOTE: Int = 240
    private const val MAX_REASON: Int = 240

    /**
     * 投影的输入条目。字段与 [TaskPlanStep] 一一对应，但不依赖 plan store，
     * 便于在 UI 层或测试里构造。
     */
    public data class StepInput(
        val id: String,
        val title: String,
        val state: PlanProgressState,
        val completionNote: String = "",
        val evidenceToolCallIds: List<String> = emptyList(),
    )

    /**
     * 一条历史。可点击性由 [evidenceMessageId] 决定：
     * 有真实工具回执 → 给出聊天消息 id（沿用仓库现有 `onJump(messageId)` 跳转方式）；
     * 没有回执 → null，UI 不给点击态（不新造路由）。
     */
    public data class HistoryEntry(
        val stepId: String,
        val title: String,
        val state: PlanProgressState,
        val note: String,
        val evidenceMessageId: String?,
    )

    /**
     * 可直接渲染的进度模型。
     *
     * @property completedCount 已完成步骤数；`null` 表示「不知道」，UI 不显示任何数字。
     * @property totalCount 真实分母；`null` 表示算不出分母，此时 [percent] 必为 null。
     * @property percent 0..100；仅当 [totalCount] 与 [completedCount] 都真实存在时才给值。
     * @property recentHistory 最近 [DEFAULT_HISTORY_LIMIT] 条（新 → 旧）。
     * @property totalHistoryCount 历史总条数，用于「仅显示最近 N 条」的折叠提示。
     */
    public data class Model(
        val currentStepId: String?,
        val currentStepTitle: String?,
        val currentStepState: PlanProgressState?,
        val currentStepEvidenceMessageId: String?,
        val completedCount: Int?,
        val totalCount: Int?,
        val percent: Int?,
        val blockedReason: String?,
        val recentHistory: List<HistoryEntry>,
        val totalHistoryCount: Int,
        val allStepsDone: Boolean,
    ) {
        /** 有真实分母时才允许画「x/y」或进度条。 */
        public val hasRealDenominator: Boolean get() = totalCount != null && completedCount != null

        /** 历史是否被截断（折叠提示只在截断时出现）。 */
        public val historyTruncated: Boolean get() = recentHistory.size < totalHistoryCount
    }

    /**
     * 投影入口。
     *
     * @param steps 计划条目（顺序即计划顺序）。
     * @param currentStepId 当前步 id；找不到时回退到唯一的 in_progress，再回退到第一条 pending。
     * @param blockedReason 阻塞原因；为空时若某步状态为 BLOCKED，用该步的完成说明兜底。
     * @param reportedCompletedCount 仅当 [steps] 为空时使用：调用方确知的已完成计数。
     * @param reportedTotalCount 仅当 [steps] 为空时使用：调用方确知的真实分母（没有就别传）。
     * @param runId 用于拼工具证据的聊天消息 id；为空则该条历史不可点击。
     */
    public fun project(
        steps: List<StepInput>,
        currentStepId: String? = null,
        blockedReason: String? = null,
        reportedCompletedCount: Int? = null,
        reportedTotalCount: Int? = null,
        historyLimit: Int = DEFAULT_HISTORY_LIMIT,
        runId: String? = null,
    ): Model {
        val limit = historyLimit.coerceIn(0, MAX_HISTORY_LIMIT)
        val cleanRunId = runId?.trim()?.takeIf { it.isNotEmpty() }
        val current = steps.firstOrNull { it.id == currentStepId }
            ?: steps.firstOrNull { it.state == PlanProgressState.InProgress }
            ?: steps.firstOrNull { it.state == PlanProgressState.Pending }

        // 步骤清单在 → 只信清单；清单不在 → 只信调用方明确的计数，且分母缺失就不给百分比。
        val totalCount: Int?
        val completedCount: Int?
        if (steps.isNotEmpty()) {
            totalCount = steps.size
            completedCount = steps.count { it.state == PlanProgressState.Completed }
        } else {
            totalCount = reportedTotalCount?.takeIf { it > 0 }
            val reported = reportedCompletedCount?.takeIf { it >= 0 }
            completedCount = when {
                reported == null -> null
                totalCount == null -> reported
                else -> reported.coerceAtMost(totalCount)
            }
        }
        val percent = if (totalCount != null && completedCount != null && totalCount > 0) {
            (completedCount * 100) / totalCount
        } else {
            null
        }

        val currentId = current?.id
        val history = steps
            .filter { it.state != PlanProgressState.Pending && it.id != currentId }
            .map { step ->
                HistoryEntry(
                    stepId = step.id,
                    title = clip(step.title, MAX_TITLE) ?: step.id,
                    state = step.state,
                    note = clip(step.completionNote, MAX_NOTE).orEmpty(),
                    evidenceMessageId = evidenceMessageId(cleanRunId, step.evidenceToolCallIds),
                )
            }
        val totalHistoryCount = history.size
        // 新 → 旧：先取计划顺序的末尾（离当前步最近），再整体反转。
        val recent = history.takeLast(limit).asReversed()

        return Model(
            currentStepId = currentId,
            currentStepTitle = current?.let { clip(it.title, MAX_TITLE) },
            currentStepState = current?.state,
            currentStepEvidenceMessageId = current?.let { evidenceMessageId(cleanRunId, it.evidenceToolCallIds) },
            completedCount = completedCount,
            totalCount = totalCount,
            percent = percent,
            blockedReason = blockedReasonOrNote(steps, blockedReason),
            recentHistory = recent,
            totalHistoryCount = totalHistoryCount,
            allStepsDone = steps.isNotEmpty() && steps.all { it.state == PlanProgressState.Completed },
        )
    }

    /**
     * 从 plan store 的真实计划投影；计划为 null 时等价于空计划（不给分母、不给百分比）。
     */
    internal fun fromPlan(
        plan: AgentTaskPlan?,
        currentStepId: String? = null,
        blockedReason: String? = null,
        historyLimit: Int = DEFAULT_HISTORY_LIMIT,
    ): Model = project(
        steps = plan?.steps.orEmpty().map { it.toProgressInput() },
        currentStepId = currentStepId,
        blockedReason = blockedReason,
        historyLimit = historyLimit,
        runId = plan?.runId,
    )

    private fun blockedReasonOrNote(steps: List<StepInput>, blockedReason: String?): String? =
        clip(blockedReason, MAX_REASON)
            ?: steps.firstOrNull { it.state == PlanProgressState.Blocked }
                ?.let { clip(it.completionNote, MAX_REASON) }

    /** 只认第一条真实回执；没有回执就不给可跳目标。 */
    private fun evidenceMessageId(runId: String?, toolCallIds: List<String>): String? {
        if (runId == null) return null
        val callId = toolCallIds.firstOrNull { it.isNotBlank() } ?: return null
        return "$runId-tool-$callId"
    }

    private fun clip(value: String?, max: Int): String? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        return if (text.length <= max) text else text.take(max) + "…"
    }
}

/** plan store 的状态直接映射到展示状态；集中在这里，UI 不再自己 when。 */
internal fun TaskPlanStatus.toProgressState(): PlanProgressState = when (this) {
    TaskPlanStatus.PENDING -> PlanProgressState.Pending
    TaskPlanStatus.IN_PROGRESS -> PlanProgressState.InProgress
    TaskPlanStatus.COMPLETED -> PlanProgressState.Completed
    TaskPlanStatus.BLOCKED -> PlanProgressState.Blocked
    TaskPlanStatus.FAILED -> PlanProgressState.Failed
    TaskPlanStatus.CANCELLED -> PlanProgressState.Cancelled
}

internal fun TaskPlanStep.toProgressInput(): PlanProgressProjection.StepInput = PlanProgressProjection.StepInput(
    id = id.take(64), // 与 plan store 的 id 上限一致，避免超长 id 撑破 UI
    title = title,
    state = status.toProgressState(),
    completionNote = completionNote,
    evidenceToolCallIds = evidenceToolCallIds,
)
