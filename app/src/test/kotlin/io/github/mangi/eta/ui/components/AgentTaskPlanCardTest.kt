package io.github.mangi.eta.ui.components

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import io.github.mangi.eta.agent.planning.AgentTaskPlan
import io.github.mangi.eta.agent.planning.TaskPlanEvidence
import io.github.mangi.eta.agent.planning.TaskPlanHistory
import io.github.mangi.eta.agent.planning.TaskPlanSnapshot
import io.github.mangi.eta.agent.planning.TaskPlanStatus
import io.github.mangi.eta.agent.planning.TaskPlanStep
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.app.TaskPlanProjection
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgentTaskPlanCardTest {
    private fun plan() = AgentTaskPlan("run", "Verified plan", 4L,
        listOf(TaskPlanStep("step", "Read document", TaskPlanStatus.COMPLETED,
            "Read receipt", listOf("call"))), 1L)

    @Test
    fun existingCardOpensOnlyTheRealReceiptAndKeepsHistoryReadOnly() {
        val snapshot = TaskPlanSnapshot(plan(), emptyList(), TaskPlanHistory("old-run", 2L, 1L,
            "resume", plan().copy(runId = "old-run"), listOf(TaskPlanEvidence("old-call", "old_tool", 1L))))
        val receipt = ToolActivityMessageUi("run-tool-call", "read_file", ToolActivityStatusUi.Success, "private argument")
        val model = requireNotNull(TaskPlanProjection.project(snapshot, "run", listOf(receipt)))
        val opened = mutableListOf<String?>()
        SettingsComposeTestHost(fontScale = 2f) {
            AgentChatTaskPlanCard(model, onOpenEvidence = { opened += it.messageId })
        }.use { host ->
            fun click(tag: String) = host.performSemanticsClick(host.nodes(merged = true).first {
                it.config.getOrNull(SemanticsProperties.TestTag) == tag
            })
            click("eta_chat_task_plan_toggle")
            click("eta_plan_evidence_call")
            assertEquals(listOf(receipt.id), opened)
            click("eta_plan_history_toggle")
            val text = host.nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString { it.text }
            assertTrue(text.contains("old-run"))
            assertTrue(!text.contains("private argument"))
            assertEquals(1, model.completedCount)
            assertEquals(1, opened.size)
        }
    }

    @Test
    fun persistedReceiptOutsideWindowOffersLoadingWithoutInventingNavigation() {
        val snapshot = TaskPlanSnapshot(plan(), listOf(TaskPlanEvidence("call", "read_file", 1L)))
        val model = requireNotNull(TaskPlanProjection.project(snapshot, "run", emptyList()))
        var loads = 0
        var opens = 0
        SettingsComposeTestHost(fontScale = 2f) {
            AgentChatTaskPlanCard(model, onOpenEvidence = { opens++ }, onLoadEarlierEvidence = { loads++ })
        }.use { host ->
            host.performSemanticsClick(host.nodes(merged = true).first {
                it.config.getOrNull(SemanticsProperties.TestTag) == "eta_chat_task_plan_toggle"
            })
            host.performSemanticsClick(host.nodes(merged = true).first {
                it.config.getOrNull(SemanticsProperties.TestTag) == "eta_plan_load_call"
            })
            assertEquals(1, loads)
            assertEquals(0, opens)
            assertEquals(100, model.progressPercent)
        }
    }
}
