package io.github.mangi.eta.ui.app

import io.github.mangi.eta.agent.planning.AgentTaskPlan
import io.github.mangi.eta.agent.planning.TaskPlanHistory
import io.github.mangi.eta.agent.planning.TaskPlanEvidence
import io.github.mangi.eta.agent.planning.TaskPlanSnapshot
import io.github.mangi.eta.agent.planning.TaskPlanStatus
import io.github.mangi.eta.agent.planning.TaskPlanStep
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi

/**
 * ETA18 计划进度投影：把 [TaskPlanSnapshot] 与同 run 的聊天消息折成可渲染的 [Model]。
 *
 * 证据规则（全部为确定性、无副作用）：
 * - runId 与快照不匹配 → null；
 * - 「已收到计划 / 进度事件」不等于「步骤成功」：状态只在同 run 的真实证据支撑时才升级；
 * - 证据仅引用同 run 成功消息或该 run 的持久回执，不引用历史 run 或模型的自述；
 * - 空 / 损坏快照安全降级，不抛异常；
 * - 输出不含工具参数原文（[ToolActivityMessageUi.argumentsSummary] / [ToolActivityMessageUi.command] 永不进入证据行）。
 */
internal object TaskPlanProjection {

    data class Evidence(val toolCallId: String, val toolName: String, val messageId: String?)

    /** 单个步骤的投影结果；[evidence] 仅含工具名，不含参数。 */
    data class Step(
        val id: String,
        val title: String,
        val status: TaskPlanStatus,
        /** 验证完成说明或阻塞、失败、取消原因。 */
        val note: String,
        /** 同 run 的证据短句列表（每条 ≤ [MAX_EVIDENCE_PER_STEP]），按消息顺序。 */
        val evidence: List<String>,
        val evidenceRefs: List<Evidence> = emptyList(),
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
        val previousPlan: TaskPlanHistory? = null,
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
        val receipts = collectReceipts(id, messages, snapshot.evidence)
        val projected = steps.map { step ->
            val evidenceIds = step.evidenceToolCallIds
                .asSequence()
                .filter { it.isNotBlank() }
                .distinct()
                .take(MAX_EVIDENCE_PER_STEP)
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
                note = if (status in setOf(TaskPlanStatus.COMPLETED, TaskPlanStatus.BLOCKED,
                    TaskPlanStatus.FAILED, TaskPlanStatus.CANCELLED)) clip(step.completionNote, MAX_NOTE) else "",
                evidence = matched.map { (_, receipt) -> evidenceLine(receipt.toolName) },
                evidenceRefs = matched.map { (_, receipt) -> receipt },
            )
        }
        val completed = projected.count { it.status == TaskPlanStatus.COMPLETED }
        val blocked = projected.any { it.status == TaskPlanStatus.BLOCKED || it.status == TaskPlanStatus.FAILED }
        val inProgress = projected.any { it.status == TaskPlanStatus.IN_PROGRESS }
        val overall = when {
            completed == projected.size -> TaskPlanStatus.COMPLETED
            blocked -> TaskPlanStatus.BLOCKED
            inProgress -> TaskPlanStatus.IN_PROGRESS
            projected.all { it.status == TaskPlanStatus.COMPLETED || it.status == TaskPlanStatus.CANCELLED } -> TaskPlanStatus.CANCELLED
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
            previousPlan = snapshot.previousPlan,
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

    /** Current-run persisted successes survive tail paging; visible non-successes never upgrade. */
    private fun collectReceipts(
        runId: String,
        messages: List<AgentChatMessageUi>,
        persisted: List<TaskPlanEvidence>,
    ): Map<String, Evidence> {
        val prefix = "$runId-tool-"
        val result = linkedMapOf<String, Evidence>()
        val observed = hashSetOf<String>()
        messages.forEach { message ->
            val tool = message as? ToolActivityMessageUi ?: return@forEach
            val callId = parseToolCallId(runId, tool.id, prefix) ?: return@forEach
            observed.add(callId)
            if (tool.status == ToolActivityStatusUi.Success) {
                result.putIfAbsent(callId, Evidence(callId, evidenceLine(tool.toolName), tool.id))
            }
        }
        // snapshot.plan.runId was checked above; previousPlan.receiptRefs are deliberately excluded.
        persisted.forEach { receipt ->
            if (receipt.toolCallId.isNotBlank() && receipt.tool.isNotBlank() && receipt.toolCallId !in observed) {
                result.putIfAbsent(receipt.toolCallId, Evidence(receipt.toolCallId, evidenceLine(receipt.tool), null))
            }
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
