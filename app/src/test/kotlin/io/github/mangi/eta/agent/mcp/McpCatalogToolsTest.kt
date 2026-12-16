package io.github.mangi.eta.agent.mcp

import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.model.McpToolDefinition
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpCatalogToolsTest {
    private val alpha = server("alpha", "工具甲" to "读写文件", "工具乙" to "检索目录")
    private val beta = server("beta", "工具甲" to "另一种实现")

    @Test
    fun directModeKeepsEveryToolUntilLimit() {
        val snapshot = McpRunSnapshot(listOf(tool("alpha", alpha[0]), tool("alpha", alpha[1])))

        assertFalse(snapshot.usesCatalogMode)
        val tools = JSONArray()
        snapshot.appendModelTools(tools)
        assertEquals(2, tools.length())
    }

    @Test
    fun catalogModeCollapsesToSearchAndCallTools() {
        val server = server("bulk", *Array(65) { index -> "tool_$index" to "第 $index 个工具" })
        val snapshot = McpRunSnapshot(server.map { tool("bulk", it) })

        assertTrue(snapshot.usesCatalogMode)
        val tools = JSONArray()
        snapshot.appendModelTools(tools)
        assertEquals(2, tools.length())
        assertEquals(McpCatalogTools.SEARCH_TOOL, tools.getJSONObject(0).toolName())
        assertEquals(McpCatalogTools.CALL_TOOL, tools.getJSONObject(1).toolName())
        assertTrue(McpCatalogTools.isMetaTool(McpCatalogTools.SEARCH_TOOL))
        assertFalse(McpCatalogTools.isMetaTool("mcp__bulk__tool_0"))
    }

    @Test
    fun searchFiltersByTokensServerAndPagination() {
        val snapshot = McpRunSnapshot(
            listOf(tool("alpha", alpha[0]), tool("alpha", alpha[1]), tool("beta", beta[0])),
        )

        val filtered = McpCatalogTools.search(snapshot, JSONObject().put("query", "检索"))
        assertEquals(1, filtered.getInt("matched"))
        assertEquals("工具乙", filtered.getJSONArray("tools").getJSONObject(0).getString("name"))

        val byServer = McpCatalogTools.search(snapshot, JSONObject().put("server", "beta"))
        assertEquals(1, byServer.getInt("matched"))
        assertEquals("beta", byServer.getJSONArray("tools").getJSONObject(0).getString("server"))

        val firstPage = McpCatalogTools.search(
            snapshot,
            JSONObject().put("limit", 1).put("include_schema", false),
        )
        assertEquals(1, firstPage.getInt("returned"))
        assertEquals(1, firstPage.getInt("next_offset"))
        assertTrue(firstPage.getBoolean("has_more"))
        val entry = firstPage.getJSONArray("tools").getJSONObject(0)
        assertFalse(entry.has("input_schema"))
        assertEquals("工具甲", entry.getString("name"))
    }

    @Test
    fun resolveTargetPrefersQualifiedNamesAndReportsAmbiguity() {
        val snapshot = McpRunSnapshot(
            listOf(tool("alpha", alpha[0]), tool("alpha", alpha[1]), tool("beta", beta[0])),
        )

        val qualified = McpCatalogTools.resolveTarget(snapshot, "alpha/工具甲")
        assertTrue(qualified is McpCatalogTools.Resolution.Matched)
        assertEquals("alpha", (qualified as McpCatalogTools.Resolution.Matched).tool.server.name)

        val ambiguous = McpCatalogTools.resolveTarget(snapshot, "工具甲")
        assertTrue(ambiguous is McpCatalogTools.Resolution.Ambiguous)
        assertEquals(2, (ambiguous as McpCatalogTools.Resolution.Ambiguous).candidates.size)

        val filtered = McpCatalogTools.resolveTarget(snapshot, "工具甲", serverFilter = "beta")
        assertTrue(filtered is McpCatalogTools.Resolution.Matched)
        assertEquals("beta", (filtered as McpCatalogTools.Resolution.Matched).tool.server.name)

        assertEquals(McpCatalogTools.Resolution.NotFound, McpCatalogTools.resolveTarget(snapshot, "工具缺失"))
        assertEquals(McpCatalogTools.Resolution.NotFound, McpCatalogTools.resolveTarget(snapshot, "  "))
    }

    @Test
    fun serverSummariesCountToolsPerServer() {
        val snapshot = McpRunSnapshot(
            listOf(tool("alpha", alpha[0]), tool("alpha", alpha[1]), tool("beta", beta[0])),
        )

        assertEquals(listOf("alpha" to 2, "beta" to 1), snapshot.serverSummaries())
    }

    private fun JSONObject.toolName(): String =
        optJSONObject("function")?.optString("name") ?: optString("name")

    private fun server(id: String, vararg tools: Pair<String, String>): List<McpToolDefinition> =
        tools.map { (name, description) ->
            McpToolDefinition(
                name = name,
                description = description,
                inputSchemaJson = """{"type":"object","properties":{"path":{"type":"string"}}}""",
            )
        }

    private fun tool(serverId: String, definition: McpToolDefinition): McpRunTool =
        McpRunTool(
            modelName = "mcp__${serverId}__${definition.name}",
            server = McpServerSetting(
                id = serverId,
                name = serverId,
                url = "https://example.invalid/$serverId",
            ),
            definition = definition,
            bearerToken = null,
        )
}
