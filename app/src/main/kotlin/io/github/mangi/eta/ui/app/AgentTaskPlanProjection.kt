package io.github.mangi.eta.ui.app

import io.github.mangi.eta.agent.planning.AgentTaskPlan
import io.github.mangi.eta.agent.planning.TaskPlanEvidence
import io.github.mangi.eta.agent.planning.TaskPlanSnapshot
import io.github.mangi.eta.agent.planning.TaskPlanStatus
import io.github.mangi.eta.agent.planning.TaskPlanStep
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi

/**
 * ETA18 计划进度投影：把 [TaskPlanSnapshot] 与同 run 的聊天消息折成可渲染的 [TaskPlanUiModel]。
 *
 * 证据规则（全部为确定性、无副作用）：
 * - runId 与快照不匹配 → null；
 * - 「已收到计划 / 进度事件」不等于「步骤成功」：状态只在同 run 的真实证据支撑时才升级；
 * - 证据文本只引用同 run 的消息，不引用其它会话、其它 run 或模型的自述；
 * - 空 / 损坏快照安全降级，不抛异常；
 * - 输出不含工具参数原文（[ToolActivityMessageUi.argumentsSummary] / [ToolActivityMessageUi.command] 永不进入证据行）。
 */
internal object TaskPlanProjection {

    /** 单个步骤的投影结果；[evidence] 已是可直接展示的短句，不含敏感参数。 */
    data class Step(
        val id: String,
        val title: String,
        val status: TaskPlanStatus,
        /** 步骤完成说明；仅 COMPLETED 且有证据时非空。 */
        val note: String,
        /** 同 run 的证据短句列表（每条 ≤ [MAX_EVIDENCE_PER_STEP]），按消息顺序。 */
        val evidence: List<String>,
    )

    /** 计划卡的整体投影。 */
    data class Model(
        val runId: String,
        val title: String,
        val revision: Long,
        val steps: List<Step>,
        /** 已完成步骤数。 */
        val completedCount: Int,
        /** 总步骤数（≥1）。 */
        val totalCount: Int,
        /** 0..100 的整体进度；仅 COMPLETED 计入，避免收到事件即显示假进度。 */
        val progressPercent: Int,
        /** 整体状态：全部完成 / 有阻塞或失败 / 进行中 / 待开始。 */
        val overall: TaskPlanStatus,
        /** 是否有任一步骤带证据（用于折叠卡是否显示「证据」区）。 */
        val hasEvidence: Boolean,
    )

    const val MAX_EVIDENCE_PER_STEP: Int = 4
    private const val MAX_STEPS: Int = 12
    private const val MAX_STEP_TITLE: Int = 160
    private const val MAX_NOTE: Int = 240
    private const val MAX_EVIDENCE_TEXT: Int = 200
    private const val MAX_TITLE: Int = 120

    /**
     * 投影入口。
     *
     * @param snapshot 计划快照；null / 无 plan / 损坏 → null
     * @param runId 当前会话展示的 run；与 [TaskPlanSnapshot.plan] 不一致 → null
     * @param messages 同会话的消息列表（时间顺序）；只取 id 形如 `<runId>-tool-<toolCallId>` 的工具活动消息作证据
     */
    fun project(
        snapshot: TaskPlanSnapshot?,
        runId: String?,
        messages: List<AgentChatMessageUi>,
    ): Model? {
        val plan = snapshot?.plan ?: return null
        val id = runId?.takeIf { it.isNotBlank() } ?: return null
        if (plan.runId != id) return null
        val steps = sanitizeSteps(plan.steps) ?: return null
        val title = sanitizeTitle(plan.title) ?: return null

        // 同 run 的工具回执：toolCallId → 成功的工具名（只有真实 Success 才算证据）
        val receipts = collectReceipts(id, messages)
        val projected = steps.map { step ->
            val evidenceIds = step.evidenceToolCallIds
                .asSequence()
                .filter { it.isNotBlank() }
                .distinct()
                .take(MAX_EVIDENCE_PER_STEP + 4)
                .toList()
            val matched = evidenceIds.mapNotNull { callId -> receipts[callId]?.let { callId to it } }
            val verified = matched.isNotEmpty()
            val status = when {
                // 模型声称完成但没有任何同 run 成功回执 → 不升级，按进行中处理
                step.status == TaskPlanStatus.COMPLETED && !verified -> TaskPlanStatus.IN_PROGRESS
                else -> step.status
            }
            Step(
                id = step.id,
                title = clip(step.title, MAX_STEP_TITLE),
                status = status,
                note = if (status == TaskPlanStatus.COMPLETED) clip(step.completionNote, MAX_NOTE) else "",
                evidence = matched.map { (_, tool) -> evidenceLine(tool) },
            )
        }
        val completed = projected.count { it.status == TaskPlanStatus.COMPLETED }
        val blocked = projected.any { it.status == TaskPlanStatus.BLOCKED || it.status == TaskPlanStatus.FAILED }
        val inProgress = projected.any { it.status == TaskPlanStatus.IN_PROGRESS }
        val overall = when {
            completed == projected.size -> TaskPlanStatus.COMPLETED
            blocked -> TaskPlanStatus.BLOCKED
            inProgress -> TaskPlanStatus.IN_PROGRESS
            else -> TaskPlanStatus.PENDING
        }
        val percent = if (projected.isEmpty()) 0 else (completed * 100) / projected.size
        return Model(
            runId = id,
            title = title,
            revision = plan.revision,
            steps = projected,
            completedCount = completed,
            totalCount = projected.size,
            progressPercent = percent,
            overall = overall,
            hasEvidence = projected.any { it.evidence.isNotEmpty() },
        )
    }

    private fun noteOrEmpty(step: TaskPlanStep, status: TaskPlanStatus): String =
        if (status == TaskPlanStatus.COMPLETED) step.completionNote.trim() else ""

    private fun sanitizeSteps(steps: List<TaskPlanStep>): List<TaskPlanStep>? {
        if (steps.isEmpty() || steps.size > MAX_STEPS) return null
        val ids = HashSet<String>(steps.size)
        steps.forEach { step ->
            val id = step.id.trim()
            if (id.isEmpty() || !ids.add(id)) return null
            if (step.title.isBlank()) return null
        }
        if (steps.count { it.status == TaskPlanStatus.IN_PROGRESS } > 1) return null
        return steps
    }

    private fun sanitizeTitle(title: String): String? = title.trim().takeIf { it.isNotEmpty() && it.length <= MAX_TITLE }

    /** toolCallId → toolName，仅收同 run 且状态为 Success 的工具活动消息。 */
    private fun collectReceipts(runId: String, messages: List<AgentChatMessageUi>): Map<String, String> {
        if (messages.isEmpty()) return emptyMap()
        val prefix = "$runId-tool-"
        val result = HashMap<String, String>(16)
        messages.forEach { message ->
            val tool = message as? ToolActivityMessageUi ?: return@forEach
            if (tool.status != ToolActivityStatusUi.Success) return@forEach
            val callId = parseToolCallId(runId, tool.id, prefix) ?: return@forEach
            result.putIfAbsent(callId, tool.toolName)
        }
        return result
    }

    /**
     * 解析 `<runId>-tool-<toolCallId>`；runId 本身可能含 "-"，所以用前缀 + 末段匹配：
     * 只要 id 以 `<runId>-tool-` 开头且后面非空，剩余整段就是 toolCallId（允许含 "-"）。
     */
    private fun parseToolCallId(runId: String, messageId: String, prefix: String): String? {
        if (!messageId.startsWith(prefix)) return null
        val rest = messageId.removePrefix(prefix).trim()
        if (rest.isEmpty()) {
            return null
        }
        return rest
    }

    private fun evidenceLine(tool: String): String = clip(tool.trim(), MAX_EVIDENCE_TEXT)

    private fun clip(value: String, max: Int): String {
        val text = value.trim()
        if (text.isEmpty()) return ""
        return if (text.length <= max) text else text.take(max) + "…"
    }
}
