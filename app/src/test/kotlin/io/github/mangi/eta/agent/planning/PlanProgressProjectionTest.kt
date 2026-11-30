package io.github.mangi.eta.agent.planning

import io.github.mangi.eta.agent.planning.PlanProgressProjection.StepInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA-18 纯数据投影的单测：不碰 Android、不碰文件、不碰 Compose。
 *
 * 历史顺序固定为 **新 → 旧**（`recentHistory[0]` 是计划里离当前步最近的一条）；
 * 下面 [historyIsTruncatedToLimitNewestFirst] 把这个约定写在断言里。
 */
class PlanProgressProjectionTest {

    @Test fun emptyPlanHasNoDenominatorAndNoPercent() {
        val model = PlanProgressProjection.project(steps = emptyList())

        assertNull(model.currentStepTitle)
        assertNull(model.currentStepId)
        assertNull(model.completedCount)
        assertNull(model.totalCount)
        assertNull(model.percent)
        assertNull(model.blockedReason)
        assertTrue(model.recentHistory.isEmpty())
        assertEquals(0, model.totalHistoryCount)
        assertFalse(model.hasRealDenominator)
        assertFalse(model.allStepsDone)
    }

    @Test fun onlyCurrentStepGivesTitleAndTrueDenominator() {
        val model = PlanProgressProjection.project(
            steps = listOf(step("s1", "读取工单", PlanProgressState.InProgress)),
            currentStepId = "s1",
        )

        assertEquals("读取工单", model.currentStepTitle)
        assertEquals("s1", model.currentStepId)
        assertEquals(PlanProgressState.InProgress, model.currentStepState)
        assertEquals(0, model.completedCount)
        assertEquals(1, model.totalCount)
        assertEquals(0, model.percent)
        assertTrue(model.recentHistory.isEmpty())
        assertEquals(0, model.totalHistoryCount)
        assertFalse(model.allStepsDone)
    }

    @Test fun partiallyCompletedPlanCountsAndListsHistory() {
        val model = PlanProgressProjection.project(
            steps = listOf(
                step("s1", "定位入口", PlanProgressState.Completed, note = "已确认设置页"),
                step("s2", "改投影", PlanProgressState.InProgress),
                step("s3", "跑测试", PlanProgressState.Pending),
                step("s4", "回归", PlanProgressState.Pending),
            ),
            currentStepId = "s2",
        )

        assertEquals("改投影", model.currentStepTitle)
        assertEquals(1, model.completedCount)
        assertEquals(4, model.totalCount)
        assertEquals(25, model.percent)
        assertEquals(1, model.totalHistoryCount)
        assertEquals("s1", model.recentHistory.single().stepId)
        assertEquals("已确认设置页", model.recentHistory.single().note)
        assertFalse(model.allStepsDone)
        assertTrue(model.hasRealDenominator)
    }

    @Test fun allCompletedPlanHasNoCurrentStepAndFullPercent() {
        val model = PlanProgressProjection.project(
            steps = listOf(
                step("s1", "第一步", PlanProgressState.Completed),
                step("s2", "第二步", PlanProgressState.Completed),
                step("s3", "第三步", PlanProgressState.Completed),
            ),
        )

        assertNull(model.currentStepTitle)
        assertNull(model.currentStepId)
        assertEquals(3, model.completedCount)
        assertEquals(3, model.totalCount)
        assertEquals(100, model.percent)
        assertTrue(model.allStepsDone)
        assertEquals(listOf("s3", "s2", "s1"), model.recentHistory.map { it.stepId })
    }

    @Test fun blockedReasonIsSurfacedAndFallsBackToTheBlockedStepNote() {
        val explicit = PlanProgressProjection.project(
            steps = listOf(
                step("s1", "截图", PlanProgressState.Blocked, note = "无障碍服务未连接"),
                step("s2", "收尾", PlanProgressState.Pending),
            ),
            currentStepId = "s1",
            blockedReason = "  用户拒绝授权  ",
        )
        assertEquals("用户拒绝授权", explicit.blockedReason)
        assertEquals(PlanProgressState.Blocked, explicit.currentStepState)

        val derived = PlanProgressProjection.project(
            steps = listOf(step("s1", "截图", PlanProgressState.Blocked, note = "无障碍服务未连接")),
            currentStepId = "s1",
        )
        assertEquals("无障碍服务未连接", derived.blockedReason)
        assertEquals(0, derived.completedCount)
        assertEquals(1, derived.totalCount)
    }

    @Test fun historyIsTruncatedToLimitNewestFirst() {
        // 8 个已完成 + 1 个当前步；默认只留最近 5 条，且顺序固定为 新 → 旧。
        val steps = (1..8).map { step("s$it", "步骤$it", PlanProgressState.Completed) } +
            step("s9", "当前步", PlanProgressState.InProgress)

        val model = PlanProgressProjection.project(steps = steps, currentStepId = "s9")

        assertEquals(PlanProgressProjection.DEFAULT_HISTORY_LIMIT, model.recentHistory.size)
        assertEquals(5, model.recentHistory.size)
        assertEquals(listOf("s8", "s7", "s6", "s5", "s4"), model.recentHistory.map { it.stepId })
        assertEquals(8, model.totalHistoryCount)
        assertTrue(model.historyTruncated)
    }

    @Test fun historyLimitZeroKeepsTheTotalButDropsTheRows() {
        val steps = (1..3).map { step("s$it", "步骤$it", PlanProgressState.Completed) }

        val model = PlanProgressProjection.project(steps = steps, historyLimit = 0)

        assertTrue(model.recentHistory.isEmpty())
        assertEquals(3, model.totalHistoryCount)
        assertTrue(model.historyTruncated)
    }

    @Test fun historyLimitIsClampedWhenCallerAsksForTooMany() {
        val steps = (1..30).map { step("s$it", "步骤$it", PlanProgressState.Completed) }

        val model = PlanProgressProjection.project(steps = steps, historyLimit = 500)

        assertEquals(20, model.recentHistory.size)
        assertEquals("s30", model.recentHistory.first().stepId)
        assertEquals(30, model.totalHistoryCount)
    }

    @Test fun currentStepIsExcludedFromHistory() {
        val model = PlanProgressProjection.project(
            steps = listOf(
                step("s1", "已完成", PlanProgressState.Completed),
                step("s2", "当前", PlanProgressState.Completed),
            ),
            currentStepId = "s2",
        )

        assertEquals("当前", model.currentStepTitle)
        assertEquals(listOf("s1"), model.recentHistory.map { it.stepId })
        assertEquals(1, model.totalHistoryCount)
    }

    @Test fun emptyPlanWithoutDenominatorNeverProducesPercent() {
        // 调用方只知道“完成了 2 步”，没有真实分母：计数可以显示，百分比字段必须缺席。
        val model = PlanProgressProjection.project(steps = emptyList(), reportedCompletedCount = 2)

        assertEquals(2, model.completedCount)
        assertNull(model.totalCount)
        assertNull(model.percent)
        assertFalse(model.hasRealDenominator)
    }

    @Test fun reportedCountsAreClampedByTheRealDenominator() {
        val model = PlanProgressProjection.project(
            steps = emptyList(),
            reportedCompletedCount = 9,
            reportedTotalCount = 4,
        )

        assertEquals(4, model.completedCount)
        assertEquals(4, model.totalCount)
        assertEquals(100, model.percent)
    }

    @Test fun stepEvidenceBecomesAJumpableMessageIdOnlyWithARunId() {
        val withRun = PlanProgressProjection.project(
            steps = listOf(
                step("s1", "有回执", PlanProgressState.Completed, evidence = listOf("call-1", "call-2")),
                step("s2", "无回执", PlanProgressState.Completed),
            ),
            runId = "run-1",
        )
        assertEquals("run-1-tool-call-1", withRun.recentHistory.first { it.stepId == "s1" }.evidenceMessageId)
        assertNull(withRun.recentHistory.first { it.stepId == "s2" }.evidenceMessageId)

        // 没有 runId 就拼不出消息 id → 不给可跳目标，UI 因此不给点击态。
        val withoutRun = PlanProgressProjection.project(
            steps = listOf(step("s1", "有回执", PlanProgressState.Completed, evidence = listOf("call-1"))),
        )
        assertNull(withoutRun.recentHistory.single().evidenceMessageId)
    }

    @Test fun currentStepFallsBackToInProgressThenPending() {
        val byInProgress = PlanProgressProjection.project(
            steps = listOf(
                step("s1", "已完成", PlanProgressState.Completed),
                step("s2", "进行中", PlanProgressState.InProgress),
                step("s3", "待开始", PlanProgressState.Pending),
            ),
            currentStepId = "missing",
        )
        assertEquals("s2", byInProgress.currentStepId)

        val byPending = PlanProgressProjection.project(
            steps = listOf(
                step("s1", "已完成", PlanProgressState.Completed),
                step("s2", "待开始", PlanProgressState.Pending),
            ),
            currentStepId = "missing",
        )
        assertEquals("s2", byPending.currentStepId)
    }

    @Test fun planStoreStatusesMapToOneToOneProgressStates() {
        assertEquals(PlanProgressState.Pending, TaskPlanStatus.PENDING.toProgressState())
        assertEquals(PlanProgressState.InProgress, TaskPlanStatus.IN_PROGRESS.toProgressState())
        assertEquals(PlanProgressState.Completed, TaskPlanStatus.COMPLETED.toProgressState())
        assertEquals(PlanProgressState.Blocked, TaskPlanStatus.BLOCKED.toProgressState())
        assertEquals(PlanProgressState.Failed, TaskPlanStatus.FAILED.toProgressState())
        assertEquals(PlanProgressState.Cancelled, TaskPlanStatus.CANCELLED.toProgressState())
    }

    private fun step(
        id: String,
        title: String,
        state: PlanProgressState,
        note: String = "",
        evidence: List<String> = emptyList(),
    ): StepInput = StepInput(
        id = id,
        title = title,
        state = state,
        completionNote = note,
        evidenceToolCallIds = evidence,
    )
}
