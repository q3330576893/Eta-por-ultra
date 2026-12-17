package io.github.mangi.eta.agent.mcp.auth

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * 本地 MCP OAuth 凭据存储：原子写入、serverId 文件名安全化、64 KB 上限与容错解析。
 * 纯 JVM 测试，目录来自 [Files.createTempDirectory]，不依赖 Android/Robolectric。
 */
class McpOAuthStoreTest {

    private lateinit var directory: File
    private lateinit var store: McpOAuthStore

    @Before
    fun setUp() {
        directory = Files.createTempDirectory("eta-mcp-oauth-store").toFile()
        store = McpOAuthStore(directory)
    }

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    // -----------------------------------------------------------------
    // Round trip
    // -----------------------------------------------------------------

    @Test
    fun saveThenLoadRestoresEveryField() {
        val credential = McpOAuthCredential(
            accessToken = "access-token-1",
            refreshToken = "refresh-token-1",
            expiresAtEpochSeconds = 1_900_000_000L,
            tokenType = McpOAuthConstants.TOKEN_TYPE_BEARER,
            scope = "tools:read tools:write",
            clientId = "client-abc",
            clientSecret = "secret-xyz",
            tokenEndpointAuthMethod = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC,
            issuer = "https://auth.example.com",
            authorizationEndpoint = "https://auth.example.com/authorize",
            tokenEndpoint = "https://auth.example.com/token",
            registrationEndpoint = "https://auth.example.com/register",
            resource = "https://mcp.example.com/mcp",
            lastAuthorizedAtEpochSeconds = 1_899_999_000L,
        )

        store.save("server-1", credential)

        // A fresh instance must read the same bytes back: nothing is cached in memory.
        val reloaded = McpOAuthStore(directory).load("server-1")
        assertEquals(credential, reloaded)
        assertEquals("refresh-token-1", reloaded?.refreshToken)
        assertTrue(reloaded?.isAuthorized == true)
    }

    @Test
    fun savingAgainReplacesThePreviousCredential() {
        store.save(
            "server-1",
            credential(accessToken = "first", refreshToken = "refresh-1", expiresAt = 1_000L),
        )

        store.save("server-1", credential(accessToken = "second"))

        val loaded = store.load("server-1")
        assertEquals("second", loaded?.accessToken)
        assertEquals("", loaded?.refreshToken)
        assertNull(loaded?.expiresAtEpochSeconds)
        assertEquals(1, credentialFiles().size)
    }

    @Test
    fun loadReturnsNullWhenNothingWasSaved() {
        assertNull(store.load("never-saved"))
    }

    @Test
    fun emptyDirectoryHasNoServerIds() {
        assertTrue(McpOAuthStore(File(directory, "missing")).listServerIds().isEmpty())
        assertTrue(store.listServerIds().isEmpty())
    }

    // -----------------------------------------------------------------
    // Listing and clearing
    // -----------------------------------------------------------------

    @Test
    fun listServerIdsReturnsEverySavedServerSorted() {
        store.save("beta", credential(accessToken = "b"))
        store.save("alpha", credential(accessToken = "a"))
        store.save("gamma/server", credential(accessToken = "g"))

        assertEquals(listOf("alpha", "beta", "gamma/server"), store.listServerIds())
    }

    @Test
    fun listServerIdsSkipsDamagedDocuments() {
        store.save("broken", credential(accessToken = "ok"))
        credentialFiles().single().writeText("{ not json", Charsets.UTF_8)
        store.save("healthy", credential(accessToken = "ok"))

        assertEquals(2, credentialFiles().size)
        assertEquals(listOf("healthy"), store.listServerIds())
        assertNull(store.load("broken"))
    }

    @Test
    fun clearDeletesTheStoredCredential() {
        store.save("server-1", credential(accessToken = "token"))
        assertNotNull(store.load("server-1"))

        store.clear("server-1")

        assertNull(store.load("server-1"))
        assertTrue(store.listServerIds().isEmpty())
        assertTrue(credentialFiles().isEmpty())
    }

    @Test
    fun clearOnUnknownServerIsHarmless() {
        store.clear("never-saved")
        assertTrue(credentialFiles().isEmpty())
    }

    // -----------------------------------------------------------------
    // Damaged input
    // -----------------------------------------------------------------

    @Test
    fun corruptJsonIsTreatedAsMissing() {
        store.save("server-1", credential(accessToken = "token"))
        val file = credentialFiles().single()

        file.writeText("{\"access_token\":", Charsets.UTF_8)
        assertNull(store.load("server-1"))

        file.writeText("", Charsets.UTF_8)
        assertNull(store.load("server-1"))

        file.writeText("[]", Charsets.UTF_8)
        assertNull(store.load("server-1"))

        file.writeText("{\"refresh_token\":\"r\"}", Charsets.UTF_8)
        assertNull(store.load("server-1"))
    }

    @Test
    fun filesLargerThanTheLimitAreTreatedAsCorrupt() {
        store.save("server-1", credential(accessToken = "token"))
        credentialFiles().single().writeText("x".repeat(McpOAuthStore.MAX_FILE_BYTES + 1), Charsets.UTF_8)

        assertNull(store.load("server-1"))
        assertTrue(store.listServerIds().isEmpty())
    }

    @Test
    fun oversizedCredentialIsRejectedAndLeavesNoFile() {
        val huge = credential(accessToken = "a".repeat(McpOAuthStore.MAX_FILE_BYTES))

        assertIllegalArgument { store.save("huge", huge) }

        assertTrue(credentialFiles().isEmpty())
        assertTrue(directory.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
        assertTrue(store.listServerIds().isEmpty())
    }

    @Test
    fun blankServerIdIsRejected() {
        listOf("", " ", "\t").forEach { blank ->
            assertIllegalArgument { store.load(blank) }
            assertIllegalArgument { store.save(blank, credential(accessToken = "token")) }
            assertIllegalArgument { store.clear(blank) }
        }
        assertTrue(directory.listFiles().orEmpty().isEmpty())
    }

    // -----------------------------------------------------------------
    // File naming
    // -----------------------------------------------------------------

    @Test
    fun unsafeServerIdsBecomeSafeDeterministicFileNames() {
        val id = "remote/服务器 one"
        store.save(id, credential(accessToken = "token"))

        val expectedHash = MessageDigest.getInstance("SHA-256")
            .digest(id.toByteArray(Charsets.UTF_8))
            .joinToString(separator = "") { "%02x".format(it) }
            .take(8)
        val expectedName = expectedHash + "_" + sanitise(id) + ".json"

        val file = credentialFiles().single()
        assertEquals(expectedName, file.name)
        assertTrue(file.name, SAFE_FILE_NAME.matches(file.name))
        assertEquals("token", store.load(id)?.accessToken)
    }

    @Test
    fun idsWithUnsafeCharactersRoundTripAndStayDistinct() {
        val ids = listOf("server/one", "server two", "服务器一号")
        ids.forEachIndexed { index, id -> store.save(id, credential(accessToken = "token-$index")) }

        val files = credentialFiles()
        assertEquals(ids.size, files.size)
        files.forEach { file -> assertTrue("unsafe file name: ${file.name}", SAFE_FILE_NAME.matches(file.name)) }
        ids.forEachIndexed { index, id -> assertEquals("token-$index", store.load(id)?.accessToken) }
        assertEquals(ids.sorted(), store.listServerIds())
    }

    @Test
    fun idsThatSanitiseIdenticallyDoNotCollide() {
        // Both sanitise to "a_b"; the SHA-256 prefix must keep them apart.
        store.save("a/b", credential(accessToken = "slash"))
        store.save("a b", credential(accessToken = "space"))

        val files = credentialFiles()
        assertEquals(2, files.size)
        assertNotEquals(files[0].name, files[1].name)
        assertEquals("slash", store.load("a/b")?.accessToken)
        assertEquals("space", store.load("a b")?.accessToken)
        assertEquals(listOf("a b", "a/b"), store.listServerIds())
    }

    // -----------------------------------------------------------------
    // Expiry
    // -----------------------------------------------------------------

    @Test
    fun isExpiredHandlesMissingDeadlineUnexpiredAndSkewWindow() {
        val noDeadline = credential(accessToken = "token", expiresAt = null)
        assertFalse(noDeadline.isExpired(nowEpochSeconds = 5_000L, skewSeconds = 60L))

        val deadline = credential(accessToken = "token", expiresAt = 1_000L)
        // 未到期：now + skew 仍早于 deadline。
        assertFalse(deadline.isExpired(nowEpochSeconds = 900L))
        assertFalse(deadline.isExpired(nowEpochSeconds = 900L, skewSeconds = 60L))
        // 已到期：包含 skew 窗口边界（now + skew == deadline 即视为过期）。
        assertTrue(deadline.isExpired(nowEpochSeconds = 940L, skewSeconds = 60L))
        assertTrue(deadline.isExpired(nowEpochSeconds = 950L))
        assertTrue(deadline.isExpired(nowEpochSeconds = 1_000L, skewSeconds = 0L))
    }

    // -----------------------------------------------------------------
    // Token refresh projection
    // -----------------------------------------------------------------

    @Test
    fun withTokensRefreshesTokensAndKeepsClientMetadata() {
        val stored = credential(accessToken = "old-access", refreshToken = "old-refresh", expiresAt = 100L)
            .copy(
                clientId = "client-1",
                clientSecret = "secret-1",
                tokenEndpointAuthMethod = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_POST,
                issuer = "https://auth.example.com",
                authorizationEndpoint = "https://auth.example.com/authorize",
                tokenEndpoint = "https://auth.example.com/token",
                registrationEndpoint = "https://auth.example.com/register",
                resource = "https://mcp.example.com/mcp",
                scope = "old-scope",
            )
        val refreshed = TokenSet(
            accessToken = "new-access",
            refreshToken = "new-refresh",
            expiresAtEpochSeconds = 2_000L,
            tokenType = McpOAuthConstants.TOKEN_TYPE_BEARER,
            scope = "tools:read",
        )

        val updated = stored.withTokens(refreshed, nowEpochSeconds = 1_500L)

        assertEquals("new-access", updated.accessToken)
        assertEquals("new-refresh", updated.refreshToken)
        assertEquals(2_000L, updated.expiresAtEpochSeconds)
        assertEquals("tools:read", updated.scope)
        assertEquals(1_500L, updated.lastAuthorizedAtEpochSeconds)
        assertEquals(refreshed, updated.toTokenSet())
        // 客户端注册与端点元数据必须原样保留，刷新才能免去重新注册。
        assertEquals("client-1", updated.clientId)
        assertEquals("secret-1", updated.clientSecret)
        assertEquals(
            McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_POST,
            updated.tokenEndpointAuthMethod,
        )
        assertEquals("https://auth.example.com", updated.issuer)
        assertEquals("https://auth.example.com/authorize", updated.authorizationEndpoint)
        assertEquals("https://auth.example.com/token", updated.tokenEndpoint)
        assertEquals("https://auth.example.com/register", updated.registrationEndpoint)
        assertEquals("https://mcp.example.com/mcp", updated.resource)
    }

    // -----------------------------------------------------------------
    // Serialisation contract
    // -----------------------------------------------------------------

    @Test
    fun jsonOmitsMissingExpiryAndKeepsWireNames() {
        val withoutExpiry = JSONObject(credential(accessToken = "token", expiresAt = null).toJson())
        assertFalse(withoutExpiry.has("expires_at"))
        assertEquals("token", withoutExpiry.getString("access_token"))

        val withExpiry = JSONObject(credential(accessToken = "token", expiresAt = 42L).toJson())
        assertEquals(42L, withExpiry.getLong("expires_at"))
    }

    @Test
    fun parseRejectsPayloadWithoutUsableAccessToken() {
        assertNull(McpOAuthStore.parse(""))
        assertNull(McpOAuthStore.parse("not-json"))
        assertNull(McpOAuthStore.parse("{}"))
        assertNull(McpOAuthStore.parse("{\"access_token\":null}"))
        assertNull(McpOAuthStore.parse("{\"access_token\":\"\"}"))
        assertNull(McpOAuthStore.parse("{\"refresh_token\":\"r\"}"))
        assertNull(McpOAuthStore.parse("{\"access_token\":\"" + "a".repeat(McpOAuthConstants.MAX_TOKEN_LENGTH + 1) + "\"}"))
    }

    @Test
    fun parseAppliesDefaultsForMinimalPayload() {
        val minimal = requireNotNull(McpOAuthStore.parse("{\"access_token\":\"token\"}")) {
            "minimal payload must parse"
        }
        assertEquals("token", minimal.accessToken)
        assertEquals("", minimal.refreshToken)
        assertNull(minimal.expiresAtEpochSeconds)
        assertEquals(McpOAuthConstants.TOKEN_TYPE_BEARER, minimal.tokenType)
        assertEquals("", minimal.scope)
        assertEquals("", minimal.clientId)
        assertEquals(McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE, minimal.tokenEndpointAuthMethod)
        assertEquals("", minimal.issuer)
        assertEquals("", minimal.authorizationEndpoint)
        assertEquals("", minimal.tokenEndpoint)
        assertEquals("", minimal.registrationEndpoint)
        assertEquals("", minimal.resource)
        assertEquals(0L, minimal.lastAuthorizedAtEpochSeconds)
        assertTrue(minimal.isAuthorized)
    }

    // -----------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------

    private fun credential(
        accessToken: String = "access-token",
        refreshToken: String = "",
        expiresAt: Long? = null,
    ): McpOAuthCredential = McpOAuthCredential(
        accessToken = accessToken,
        refreshToken = refreshToken,
        expiresAtEpochSeconds = expiresAt,
    )

    private fun credentialFiles(): List<File> =
        directory.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".json") }
            .sortedBy { it.name }

    private fun sanitise(id: String): String = id.map { character ->
        if (
            character in 'A'..'Z' ||
            character in 'a'..'z' ||
            character in '0'..'9' ||
            character == '.' ||
            character == '-' ||
            character == '_'
        ) {
            character
        } else {
            '_'
        }
    }.joinToString(separator = "")

    private fun assertIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    private companion object {
        val SAFE_FILE_NAME = Regex("^[0-9a-f]{8}_[A-Za-z0-9._-]+\\.json$")
    }
}
