package io.github.mangi.eta.ui.settings

import io.github.mangi.eta.agent.mcp.McpSnapshotPolicy
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.model.McpToolDefinition
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.RepairTarget
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import io.github.mangi.eta.ui.navigation.AppRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContextualTaskRepairProjectionTest {
    private val server = McpServerSetting(
        id = "saved-server", name = "Saved connection", url = "https://example.invalid/mcp",
        tools = listOf(McpToolDefinition(name = "lookup", inputSchemaJson = "{}")),
    )
    private val modelTool = McpSnapshotPolicy.modelToolName(server.id, "lookup")

    private fun failure(tool: String = modelTool) = ToolActivityMessageUi(
        id = "run-tool-call", toolName = tool, status = ToolActivityStatusUi.Failed,
        argumentsSummary = "", resultSummary = "MCP authentication failed: server-fabricated",
    )

    private fun chat(vararg messages: ToolActivityMessageUi) = AgentChatHomeUiState(
        messages = messages.toList(), input = "Keep this draft", isStreaming = false, thinkingEnabled = false,
    )

    @Test
    fun matchingRuntimeToolNameResolvesOnlyTheSavedConnection() {
        val original = chat(failure())
        val repair = requireNotNull(contextualTaskRepair(original, listOf(server)))
        assertEquals(listOf(RepairTarget.McpConnection(server.id)), repair.targets)
        assertEquals(AppRoute.McpServerDetail(server.id), taskRepairDestination(repair.targets.single()).route)
        assertEquals("Keep this draft", original.input)
    }

    @Test
    fun errorProseDoesNotSupplyAnUnknownConnectionOrAmbiguousCatalogIdentity() {
        assertNull(contextualTaskRepair(chat(failure()), emptyList()))
        assertNull(contextualTaskRepair(chat(failure("mcp_server_fabricated")), listOf(server)))
        assertNull(contextualTaskRepair(chat(failure()), listOf(server, server.copy(name = "Duplicate"))))
    }

    @Test
    fun successOrAnActiveTaskSuppressesTheOlderFailureSuggestion() {
        val failed = failure()
        assertNull(contextualTaskRepair(chat(failed).copy(isStreaming = true), listOf(server)))
        assertNull(contextualTaskRepair(chat(failed).copy(isCompacting = true), listOf(server)))
        assertNull(contextualTaskRepair(chat(failed, failed.copy(id = "next", status = ToolActivityStatusUi.Success)), listOf(server)))
    }

    @Test
    fun permissionRepairUsesTheExistingSettingsEntryAndUnknownFailureIsSilent() {
        val permission = failure("screen").copy(resultSummary = "overlay permission missing")
        val repair = requireNotNull(contextualTaskRepair(chat(permission), emptyList()))
        assertEquals(SettingsDestination(AppRoute.Settings, settingId = "permissions.overlay"), taskRepairDestination(repair.targets.single()))
        assertNull(contextualTaskRepair(chat(failure("custom").copy(resultSummary = "unknown execution failure")), emptyList()))
    }
}
