package io.github.mangi.eta.ui.screens.mcp

import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.model.McpToolDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class McpServersSearchTest {
    @Test
    fun emptyAndWhitespaceQueriesReturnEveryServerInOriginalOrderAndIdentity() {
        val servers = listOf(
            server("last-sort", "Zulu", "https://z.example.test/mcp", sortOrder = 99),
            server("first-sort", "Alpha", "https://a.example.test/mcp", sortOrder = -1),
            server("disabled", "Disabled", "https://off.example.test/mcp").copy(enabled = false),
        )
        for (query in listOf("", " ", "\t\n  \r")) {
            assertSameServers(servers, filterConfiguredMcpServers(servers, query))
        }
        assertTrue(filterConfiguredMcpServers(emptyList(), "anything").isEmpty())
    }

    @Test
    fun namesMatchTrimmedCaseInsensitiveSubstringsAndChineseText() {
        val alpha = server("alpha", "My ALPHA Service", "https://one.example.test/mcp")
        val beta = server("beta", "Beta", "https://two.example.test/mcp")
        val chinese = server("chinese", "家庭地图服务器", "https://three.example.test/mcp")
        val servers = listOf(beta, alpha, chinese)
        assertSameServers(listOf(alpha), filterConfiguredMcpServers(servers, "  aLpHa  "))
        assertSameServers(listOf(alpha), filterConfiguredMcpServers(servers, "service"))
        assertSameServers(listOf(chinese), filterConfiguredMcpServers(servers, "地图"))
        assertTrue(filterConfiguredMcpServers(servers, "no-match-zzzz").isEmpty())
    }

    @Test
    fun urlsMatchHostPathAndPortWithoutRequiringTheDisplayName() {
        val target = server("url-match", "完全不同名称", "https://API.Example.TEST:8443/Team/MCP")
        val other = server("other", "Other", "https://unrelated.example.test/mcp")
        val servers = listOf(other, target)
        for (query in listOf(" api.example.test ", "8443", "/team/mcp", "HTTPS://API.EXAMPLE.TEST")) {
            assertSameServers(listOf(target), filterConfiguredMcpServers(servers, query))
        }
    }

    @Test
    fun matchingDoesNotInspectIdentityAuthenticationProtocolOrToolMetadata() {
        val server = server("id-only-marker", "Visible name", "https://visible.example.test/mcp").copy(
            protocolMode = "protocol-only-marker",
            authorizationType = "authorization-only-marker",
            tools = listOf(McpToolDefinition(
                name = "tool-name-only-marker",
                title = "tool-title-only-marker",
                description = "synthetic-token-only-marker X-Synthetic-Header-Only-Marker",
                inputSchemaJson = "{\"description\":\"schema-only-marker\"}",
            )),
            enabledToolNames = setOf("enabled-tool-only-marker"),
            lastProtocolVersion = "version-only-marker",
        )
        for (query in listOf(
            "id-only-marker", "authorization-only-marker", "protocol-only-marker",
            "tool-name-only-marker", "tool-title-only-marker", "synthetic-token-only-marker",
            "X-Synthetic-Header-Only-Marker", "schema-only-marker", "enabled-tool-only-marker",
            "version-only-marker",
        )) {
            assertTrue("Only the display name and URL may match: $query",
                filterConfiguredMcpServers(listOf(server), query).isEmpty())
        }
    }

    @Test
    fun matchingPreservesStableSequenceDisabledServersDuplicatesAndOriginalObjects() {
        val first = server("z", "Shared service", "https://first.example.test/mcp", sortOrder = 30)
        val excluded = server("excluded", "Different", "https://second.example.test/mcp")
        val disabled = server("a", "Shared service", "https://third.example.test/mcp", sortOrder = -20)
            .copy(enabled = false)
        val servers = listOf(first, excluded, disabled, first)
        assertSameServers(listOf(first, disabled, first), filterConfiguredMcpServers(servers, " shared "))
    }

    @Test
    fun displayHostExcludesCredentialsPathQueryAndFragment() {
        assertEquals(
            "api.example.test",
            mcpServerDisplayHost(
                "https://alice:secret@api.example.test:8443/private/mcp?token=query-secret#fragment",
            ),
        )
    }

    @Test
    fun displayHostParsesIpv6LiteralWithPortAndOmitsThePort() {
        assertEquals("[2001:db8::1]", mcpServerDisplayHost("https://[2001:db8::1]:9443/private/mcp"))
        assertEquals("api.example.test", mcpServerDisplayHost("https://api.example.test:9443/private/mcp"))
    }

    @Test
    fun displayHostReturnsNullForMalformedOrHostlessUrls() {
        assertNull(mcpServerDisplayHost("https://bad host/private/mcp"))
        assertNull(mcpServerDisplayHost("/relative/private/mcp"))
        assertNull(mcpServerDisplayHost("https:///missing-host/private/mcp"))
    }

    private fun server(
        id: String,
        name: String,
        url: String,
        sortOrder: Int = 0,
    ) = McpServerSetting(id = id, name = name, url = url, createdAt = 0L, sortOrder = sortOrder)

    private fun assertSameServers(expected: List<McpServerSetting>, actual: List<McpServerSetting>) {
        assertEquals("Filtering must preserve the number and order of matching entries", expected.map { it.id }, actual.map { it.id })
        expected.indices.forEach { index ->
            assertSame("Filtering must retain the original object at index $index", expected[index], actual[index])
        }
    }
}
