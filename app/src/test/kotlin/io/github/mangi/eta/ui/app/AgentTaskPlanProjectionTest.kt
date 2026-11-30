package io.github.mangi.eta.ui.app

import io.github.mangi.eta.agent.planning.AgentTaskPlan
import io.github.mangi.eta.agent.planning.TaskPlanEvidence
import io.github.mangi.eta.agent.planning.TaskPlanSnapshot
import io.github.mangi.eta.agent.planning.TaskPlanStatus
import io.github.mangi.eta.agent.planning.TaskPlanStep
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import io.github.mangi.eta.ui.model.UserMessageUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskPlanProjectionTest {
    @Test
    fun matchingRunProjectsPlanIdentityAndPendingSteps() {
        val model = project(snapshot(steps = listOf(step("first"), step("second"))))

        assertEquals(RunId, model.runId)
        assertEquals("Test plan", model.title)
        assertEquals(3L, model.revision)
        assertEquals(listOf("first", "second"), model.steps.map { it.id })
        assertEquals(2, model.totalCount)
        assertEquals(0, model.completedCount)
        assertEquals(0, model.progressPercent)
        assertEquals(TaskPlanStatus.PENDING, model.overall)
        assertFalse(model.hasEvidence)
    }

    @Test
    fun mismatchedBlankOrMissingRunNeverProjectsAnotherRun() {
        val snapshot = snapshot()
        for (runId in listOf("other-run", "", "  ", null)) {
            assertNull(TaskPlanProjection.project(snapshot, runId, emptyList()))
        }
        assertNull(TaskPlanProjection.project(null, RunId, emptyList()))
        assertNull(TaskPlanProjection.project(TaskPlanSnapshot(null, emptyList()), RunId, emptyList()))
    }

    @Test
    fun receivedPlanAndModelCompletionTextAreNotSuccessfulReceipts() {
        val claimed = snapshot(steps = listOf(step("first", TaskPlanStatus.COMPLETED, listOf("receipt"))))
        val messages = listOf<AgentChatMessageUi>(
            AgentMessageUi("$RunId-received", "Plan received; all steps completed"),
            UserMessageUi("$RunId-user", "received"),
            tool("receipt", status = ToolActivityStatusUi.Running),
            tool("unknown", status = ToolActivityStatusUi.Unknown),
        )

        val model = project(claimed, messages)

        assertEquals(TaskPlanStatus.IN_PROGRESS, model.steps.single().status)
        assertEquals("", model.steps.single().note)
        assertTrue(model.steps.single().evidence.isEmpty())
        assertEquals(0, model.progressPercent)
    }

    @Test
    fun emptyMessagesKeepClaimedCompletionUnverified() {
        val model = project(snapshot(steps = listOf(step("first", TaskPlanStatus.COMPLETED, listOf("receipt")))))

        assertEquals(TaskPlanStatus.IN_PROGRESS, model.overall)
        assertEquals(TaskPlanStatus.IN_PROGRESS, model.steps.single().status)
        assertEquals(0, model.completedCount)
        assertFalse(model.hasEvidence)
    }

    @Test
    fun successfulMessageWithoutStepEvidenceReferenceDoesNotUpgradeCompletion() {
        val model = project(
            snapshot(steps = listOf(step("first", TaskPlanStatus.COMPLETED))),
            listOf(tool("receipt")),
        )

        assertEquals(TaskPlanStatus.IN_PROGRESS, model.steps.single().status)
        assertTrue(model.steps.single().evidence.isEmpty())
        assertEquals("", model.steps.single().note)
    }

    @Test
    fun persistedCurrentRunReceiptRetainsVerifiedProgressOutsideTailWindowWithoutInventingAMessageId() {
        val claimed = snapshot(steps = listOf(step("first", TaskPlanStatus.COMPLETED, listOf("receipt"))))
            .copy(evidence = listOf(TaskPlanEvidence("receipt", "read_file", 1L)))

        val model = project(claimed)

        assertEquals(TaskPlanStatus.COMPLETED, model.steps.single().status)
        assertEquals(100, model.progressPercent)
        assertEquals(listOf("read_file"), model.steps.single().evidence)
        assertNull(model.steps.single().evidenceRefs.single().messageId)
    }

    @Test
    fun matchingSuccessCompletesOnlyReferencedStepAndComputesProgress() {
        val model = project(
            snapshot(steps = listOf(
                step("first", TaskPlanStatus.COMPLETED, listOf("receipt")),
                step("second"),
            )),
            listOf(tool("receipt", name = "read_file")),
        )

        assertEquals(TaskPlanStatus.COMPLETED, model.steps.first().status)
        assertEquals("Verified result", model.steps.first().note)
        assertEquals(listOf("read_file"), model.steps.first().evidence)
        assertEquals(1, model.completedCount)
        assertEquals(50, model.progressPercent)
        assertTrue(model.hasEvidence)
    }

    @Test
    fun receiptOrderDoesNotReorderStepsOrDuplicateEvidenceIds() {
        val model = project(
            snapshot(steps = listOf(
                step("second", TaskPlanStatus.COMPLETED, listOf("b", "b")),
                step("first", TaskPlanStatus.COMPLETED, listOf("a")),
            )),
            listOf(tool("a", name = "alpha"), tool("b", name = "beta"), tool("b", name = "duplicate")),
        )

        assertEquals(listOf("second", "first"), model.steps.map { it.id })
        assertEquals(listOf("beta"), model.steps.first().evidence)
        assertEquals(listOf("alpha"), model.steps.last().evidence)
        assertEquals(100, model.progressPercent)
        assertEquals(TaskPlanStatus.COMPLETED, model.overall)
    }

    @Test
    fun duplicateOrWhitespaceEquivalentStepIdsDegradeToNoCard() {
        for (ids in listOf(listOf("same", "same"), listOf("same", " same "))) {
            assertNull(TaskPlanProjection.project(snapshot(steps = ids.map { step(it) }), RunId, emptyList()))
        }
    }

    @Test
    fun damagedSnapshotsDegradeToNoCardWithoutThrowing() {
        val malformed = listOf(
            snapshot(title = "  "),
            snapshot(title = "x".repeat(121)),
            snapshot(steps = emptyList()),
            snapshot(steps = List(21) { step("step-$it") }),
            snapshot(steps = listOf(step(" "))),
            snapshot(steps = listOf(step("first").copy(title = " "))),
            snapshot(steps = listOf(step("first", TaskPlanStatus.IN_PROGRESS), step("second", TaskPlanStatus.IN_PROGRESS))),
        )

        malformed.forEach { assertNull(TaskPlanProjection.project(it, RunId, emptyList())) }
    }

    @Test
    fun evidenceTextComesOnlyFromMatchingRunSuccessfulToolNames() {
        val messages = listOf(
            tool("receipt", runId = "other-run", name = "foreign tool"),
            tool("receipt", status = ToolActivityStatusUi.Failed, name = "failed tool"),
            tool("receipt", status = ToolActivityStatusUi.Unknown, name = "received tool"),
            tool("receipt", name = " current tool ").copy(
                argumentsSummary = "private arguments",
                command = "private command",
                resultSummary = "private result",
            ),
            tool("receipt", name = "duplicate current tool"),
        )
        val model = project(snapshot(steps = listOf(step("first", TaskPlanStatus.COMPLETED, listOf("receipt")))), messages)

        assertEquals(listOf("current tool"), model.steps.single().evidence)
        val text = model.steps.single().evidence.joinToString()
        for (excluded in listOf("foreign", "failed", "received", "private", "duplicate")) {
            assertFalse(text.contains(excluded))
        }
    }

    @Test
    fun similarRunPrefixesAndEmptyToolCallIdsDoNotSupplyEvidence() {
        val model = project(
            snapshot(steps = listOf(step("first", TaskPlanStatus.COMPLETED, listOf("receipt")))),
            listOf(
                tool("receipt", runId = "$RunId-extra"),
                tool("receipt").copy(id = "$RunId-tool-"),
                tool("receipt").copy(id = "$RunId-tool-   "),
            ),
        )

        assertEquals(TaskPlanStatus.IN_PROGRESS, model.steps.single().status)
        assertFalse(model.hasEvidence)
    }

    @Test
    fun hyphenatedRunAndToolCallIdsMatchAsWholeIdentifiers() {
        val model = project(
            snapshot(steps = listOf(step("first", TaskPlanStatus.COMPLETED, listOf("call-with-hyphens")))),
            listOf(tool("call-with-hyphens", name = "read_file")),
        )

        assertEquals(TaskPlanStatus.COMPLETED, model.steps.single().status)
        assertEquals(listOf("read_file"), model.steps.single().evidence)
    }

    @Test
    fun blockedAndFailedStepsKeepTheirStatusWithoutInventedCompletion() {
        for (status in listOf(TaskPlanStatus.BLOCKED, TaskPlanStatus.FAILED)) {
            val model = project(snapshot(steps = listOf(step("first", status))))
            assertEquals(status, model.steps.single().status)
            assertEquals(TaskPlanStatus.BLOCKED, model.overall)
            assertEquals(0, model.completedCount)
            assertEquals("Verified result", model.steps.single().note)
        }
    }

    @Test
    fun cancelledStepKeepsItsStatusWithoutCompletionOrEvidence() {
        val model = project(snapshot(steps = listOf(step("first", TaskPlanStatus.CANCELLED))))

        assertEquals(TaskPlanStatus.CANCELLED, model.steps.single().status)
        assertEquals(TaskPlanStatus.CANCELLED, model.overall)
        assertEquals(0, model.completedCount)
        assertEquals(0, model.progressPercent)
        assertEquals("Verified result", model.steps.single().note)
        assertTrue(model.steps.single().evidence.isEmpty())
    }

    @Test
    fun projectedDisplayTextIsBoundedForExpandedPlanCard() {
        val completed = step("first", TaskPlanStatus.COMPLETED, listOf("receipt"))
            .copy(title = "s".repeat(161), completionNote = "n".repeat(241))
        val model = project(snapshot(steps = listOf(completed)), listOf(tool("receipt", name = "t".repeat(201))))

        assertEquals("s".repeat(160) + "…", model.steps.single().title)
        assertEquals("n".repeat(240) + "…", model.steps.single().note)
        assertEquals(listOf("t".repeat(200) + "…"), model.steps.single().evidence)
    }

    @Test
    fun historicalReceiptsNeverVerifyTheCurrentRun() {
        val current = snapshot(steps = listOf(step("first", TaskPlanStatus.COMPLETED, listOf("receipt"))))
        val history = io.github.mangi.eta.agent.planning.TaskPlanHistory(
            originalRunId = "previous-run", continuationRevision = 2L, capturedAt = 1L, reason = "continuation",
            plan = current.plan?.copy(runId = "previous-run"),
            receiptRefs = listOf(TaskPlanEvidence("receipt", "old_tool", 1L)),
        )
        val result = project(current.copy(previousPlan = history))
        assertEquals(0, result.completedCount)
        assertEquals("previous-run", result.previousPlan?.originalRunId)
        assertTrue(result.steps.single().evidenceRefs.isEmpty())
    }

    @Test
    fun visibleNonSuccessDoesNotBecomeVerifiedFromAConflictingPersistedReceipt() {
        val current = snapshot(steps = listOf(step("first", TaskPlanStatus.COMPLETED, listOf("receipt"))))
            .copy(evidence = listOf(TaskPlanEvidence("receipt", "read_file", 1L)))
        val result = project(current, listOf(tool("receipt", status = ToolActivityStatusUi.Failed)))
        assertEquals(0, result.completedCount)
        assertTrue(result.steps.single().evidenceRefs.isEmpty())
    }

    @Test
    fun evidenceNavigationUsesOnlyAnExistingMatchedMessageIdentity() {
        val current = snapshot(steps = listOf(step("first", TaskPlanStatus.COMPLETED, listOf("receipt"))))
        val success = tool("receipt")
        assertEquals(success.id, project(current, listOf(success)).steps.single().evidenceRefs.single().messageId)
    }

    private fun project(
        snapshot: TaskPlanSnapshot,
        messages: List<AgentChatMessageUi> = emptyList(),
    ): TaskPlanProjection.Model {
        val result = TaskPlanProjection.project(snapshot, RunId, messages)
        assertNotNull(result)
        return requireNotNull(result)
    }

    private fun snapshot(
        title: String = "Test plan",
        steps: List<TaskPlanStep> = listOf(step("first")),
    ) = TaskPlanSnapshot(
        plan = AgentTaskPlan(RunId, title, revision = 3L, steps = steps, updatedAt = 1L),
        evidence = emptyList(),
    )

    private fun step(
        id: String,
        status: TaskPlanStatus = TaskPlanStatus.PENDING,
        evidence: List<String> = emptyList(),
    ) = TaskPlanStep(id, "Step $id", status, completionNote = "Verified result", evidenceToolCallIds = evidence)

    private fun tool(
        callId: String,
        runId: String = RunId,
        name: String = "read_file",
        status: ToolActivityStatusUi = ToolActivityStatusUi.Success,
    ) = ToolActivityMessageUi("$runId-tool-$callId", name, status, argumentsSummary = "not evidence")

    private companion object {
        const val RunId = "run-with-hyphens"
    }
}
