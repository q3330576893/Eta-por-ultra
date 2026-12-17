package io.github.mangi.eta.agent.mcp.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * [McpOAuthFlow] 的纯 JVM 测试：fake transport、固定时钟、无网络、无 Robolectric。
 *
 * 覆盖 discovery → registration → code exchange → 持久化 的成功链路，以及
 * state 校验、注册不可用、`invalid_grant` 的重新授权语义、refresh 缺 token、
 * refresh 成功、bearerToken 的过期判定与 HTTP 5xx 的可重试语义。
 */
class McpOAuthFlowTest {

    // ------------------------------------------------------------------
    // 成功链路
    // ------------------------------------------------------------------

    @Test
    fun beginRegistersAClientAndCompleteStoresTheTokenSet() {
        val saved = mutableListOf<SavedCredential>()
        val transport = FakeOAuthTransport(discoveryDocuments()).apply {
            tokenResponse = OAuthHttpResponse(
                200,
                """{"access_token":"at-fresh","refresh_token":"rt-fresh",""" +
                    """"token_type":"Bearer","expires_in":3600,"scope":"mcp"}""",
            )
        }
        val flow = newFlow(transport, saved)

        val pending = flow.begin("srv", Fixtures.RESOURCE_URL)

        // 先读 RFC 9728 受保护资源元数据，再读 RFC 8414 授权服务器元数据。
        assertEquals(
            listOf(Fixtures.RESOURCE_METADATA_URL, Fixtures.AS_METADATA_URL),
            transport.requestedUrls,
        )
        assertEquals(Fixtures.ISSUER, pending.metadata.issuer)
        assertEquals(Fixtures.AUTHORIZATION_ENDPOINT, pending.metadata.authorizationEndpoint)
        assertEquals(Fixtures.TOKEN_ENDPOINT, pending.metadata.tokenEndpoint)
        assertEquals("mcp", pending.metadata.defaultScope)
        assertEquals("client-abc", pending.registration.clientId)
        assertEquals("client-secret", pending.registration.clientSecret)
        assertEquals(
            McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC,
            pending.registration.tokenEndpointAuthMethod,
        )
        assertEquals(Fixtures.REDIRECT_URI, pending.redirectUri)
        assertTrue(McpOAuthPkce.isValidCodeVerifier(pending.pkce.codeVerifier))
        assertTrue(pending.pkce.codeChallenge.isNotEmpty())
        assertTrue(pending.state.isNotEmpty())
        assertEquals(Fixtures.REGISTRATION_ENDPOINT, transport.postedRequests.single().url)

        val authorizeUrl = flow.authorizeUrl(pending)
        assertTrue(authorizeUrl.startsWith("${Fixtures.AUTHORIZATION_ENDPOINT}?"))
        assertTrue(authorizeUrl.contains("response_type=code"))
        assertTrue(authorizeUrl.contains("client_id=client-abc"))
        assertTrue(authorizeUrl.contains("state=${pending.state}"))
        assertTrue(authorizeUrl.contains("code_challenge=${pending.pkce.codeChallenge}"))
        assertTrue(authorizeUrl.contains("code_challenge_method=S256"))
        assertTrue(
            authorizeUrl.contains("redirect_uri=https%3A%2F%2Fapp.example.com%2Foauth%2Fcallback"),
        )
        assertTrue(authorizeUrl.contains("resource=https%3A%2F%2Fmcp.example.com%2Fmcp"))
        assertTrue(authorizeUrl.contains("scope=mcp"))

        val tokenSet = flow.complete(pending, "auth-code", pending.state)

        assertEquals("at-fresh", tokenSet.accessToken)
        assertEquals("rt-fresh", tokenSet.refreshToken)
        assertEquals("mcp", tokenSet.scope)
        assertEquals(Fixtures.NOW + 3600L, tokenSet.expiresAtEpochSeconds)

        assertEquals(1, saved.size)
        val stored = saved.single()
        assertEquals("srv", stored.serverId)
        assertEquals(tokenSet, stored.tokenSet)
        assertEquals(Fixtures.ISSUER, stored.metadata.issuer)
        assertEquals("client-abc", stored.registration.clientId)
        assertEquals(Fixtures.NOW, stored.nowEpochSeconds)

        val exchange = transport.postedRequests.last()
        assertEquals(Fixtures.TOKEN_ENDPOINT, exchange.url)
        assertEquals("authorization_code", exchange.formParameters["grant_type"])
        assertEquals("auth-code", exchange.formParameters["code"])
        assertEquals(pending.pkce.codeVerifier, exchange.formParameters["code_verifier"])
        assertEquals(Fixtures.REDIRECT_URI, exchange.formParameters["redirect_uri"])
        assertEquals(Fixtures.RESOURCE_URL, exchange.formParameters["resource"])
        // client_secret_basic 只走 Authorization 头，凭据不进表单。
        assertFalse(exchange.formParameters.containsKey("client_id"))
        assertFalse(exchange.formParameters.containsKey("client_secret"))
        assertEquals(
            McpOAuthRequestFactory.buildBasicAuthorizationHeader("client-abc", "client-secret"),
            exchange.headers["Authorization"],
        )

        assertEquals("at-fresh", flow.bearerToken("srv"))
    }

    // ------------------------------------------------------------------
    // state 校验
    // ------------------------------------------------------------------

    @Test
    fun completeRejectsAMismatchedStateBeforeAnyExchange() {
        val saved = mutableListOf<SavedCredential>()
        val transport = FakeOAuthTransport(discoveryDocuments())
        val flow = newFlow(transport, saved)
        val pending = flow.begin("srv", Fixtures.RESOURCE_URL)
        val postsAfterBegin = transport.postedRequests.size

        val failure = oauthFailure { flow.complete(pending, "auth-code", "forged-${pending.state}") }

        assertEquals(McpOAuthErrorCodes.INVALID_TOKEN, failure.code)
        assertTrue(failure.requiresReauthorization)
        assertEquals(postsAfterBegin, transport.postedRequests.size)
        assertTrue(saved.isEmpty())
    }

    // ------------------------------------------------------------------
    // 注册
    // ------------------------------------------------------------------

    @Test
    fun beginReportsRegistrationUnsupportedWhenNoneIsNotAllowed() {
        val transport = FakeOAuthTransport(
            discoveryDocuments(
                registrationEndpoint = null,
                authMethods = "\"client_secret_basic\"",
            ),
        )
        val flow = newFlow(transport)

        val failure = oauthFailure { flow.begin("srv", Fixtures.RESOURCE_URL) }

        assertEquals(McpOAuthErrorCodes.REGISTRATION_UNSUPPORTED, failure.code)
        assertFalse(failure.requiresReauthorization)
        assertTrue(transport.postedRequests.isEmpty())
    }

    @Test
    fun beginFallsBackToAPublicClientWhenNoneIsAllowed() {
        val transport = FakeOAuthTransport(
            discoveryDocuments(registrationEndpoint = null, authMethods = "\"none\""),
        )
        val flow = newFlow(transport)

        val pending = flow.begin("srv", Fixtures.RESOURCE_URL)

        assertTrue(pending.registration.clientId.isEmpty())
        assertTrue(pending.registration.clientSecret.isEmpty())
        assertEquals(
            McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE,
            pending.registration.tokenEndpointAuthMethod,
        )
        assertTrue(transport.postedRequests.isEmpty())
        assertTrue(flow.authorizeUrl(pending).contains("client_id="))
    }

    @Test
    fun beginHonoursTheResourceMetadataHintOfTheChallenge() {
        val hint = "https://mcp.example.com/custom/oauth-protected-resource"
        val transport = FakeOAuthTransport(
            discoveryDocuments() + (hint to protectedResourceDocument()),
        )
        val flow = newFlow(transport)

        val pending = flow.begin(
            serverId = "srv",
            resourceUrl = Fixtures.RESOURCE_URL,
            challengeHeader = "Bearer resource_metadata=\"$hint\", scope=\"mcp notes\"",
        )

        // 挑战里的 resource_metadata 先于 .well-known 候选被探测。
        assertEquals(listOf(hint, Fixtures.AS_METADATA_URL), transport.requestedUrls)
        assertEquals(Fixtures.ISSUER, pending.metadata.issuer)
        assertEquals("mcp", pending.metadata.defaultScope)
    }

    // ------------------------------------------------------------------
    // 交换失败
    // ------------------------------------------------------------------

    @Test
    fun completeMarksATerminalGrantErrorAsReauthorizationRequired() {
        val saved = mutableListOf<SavedCredential>()
        val transport = FakeOAuthTransport(discoveryDocuments()).apply {
            tokenResponse = OAuthHttpResponse(
                400,
                """{"error":"invalid_grant",""" +
                    """"error_description":"code at-secret-xyz was already used"}""",
            )
        }
        val flow = newFlow(transport, saved)
        val pending = flow.begin("srv", Fixtures.RESOURCE_URL)

        val failure = oauthFailure { flow.complete(pending, "auth-code", pending.state) }

        assertEquals(McpOAuthErrorCodes.TOKEN_EXCHANGE_FAILED, failure.code)
        assertTrue(failure.requiresReauthorization)
        // 异常信息只允许出现状态码与错误码，不能带出 token / code 明文。
        assertFalse(failure.message.orEmpty().contains("at-secret-xyz"))
        assertFalse(failure.message.orEmpty().contains("auth-code"))
        assertTrue(saved.isEmpty())
    }

    @Test
    fun completeTreatsHttp500AsRetryable() {
        val saved = mutableListOf<SavedCredential>()
        val transport = FakeOAuthTransport(discoveryDocuments()).apply {
            tokenResponse = OAuthHttpResponse(500, "upstream is down")
        }
        val flow = newFlow(transport, saved)
        val pending = flow.begin("srv", Fixtures.RESOURCE_URL)

        val failure = oauthFailure { flow.complete(pending, "auth-code", pending.state) }

        assertEquals(McpOAuthErrorCodes.TOKEN_EXCHANGE_FAILED, failure.code)
        assertFalse(failure.requiresReauthorization)
        assertTrue(failure.message.orEmpty().contains("500"))
        assertTrue(saved.isEmpty())
    }

    // ------------------------------------------------------------------
    // refresh
    // ------------------------------------------------------------------

    @Test
    fun refreshWithoutAStoredRefreshTokenRequiresReauthorization() {
        val transport = FakeOAuthTransport(discoveryDocuments())
        val flow = newFlow(
            transport,
            existing = OAuthCredentialSource {
                TokenSet(accessToken = "at-stale", expiresAtEpochSeconds = Fixtures.NOW - 10L)
            },
        )

        val failure = oauthFailure { flow.refresh("srv", metadata(), registration()) }

        assertEquals(McpOAuthErrorCodes.REAUTH_REQUIRED, failure.code)
        assertTrue(failure.requiresReauthorization)
        assertTrue(transport.postedRequests.isEmpty())
    }

    @Test
    fun refreshRenewsTheAccessTokenAndKeepsTheStoredRefreshToken() {
        val saved = mutableListOf<SavedCredential>()
        val transport = FakeOAuthTransport(discoveryDocuments()).apply {
            tokenResponse = OAuthHttpResponse(200, """{"access_token":"at-renewed","expires_in":1800}""")
        }
        val flow = newFlow(
            transport,
            saved,
            existing = OAuthCredentialSource {
                TokenSet(
                    accessToken = "at-old",
                    refreshToken = "rt-1",
                    expiresAtEpochSeconds = Fixtures.NOW - 10L,
                )
            },
        )

        val tokenSet = flow.refresh("srv", metadata(), registration())

        assertEquals("at-renewed", tokenSet.accessToken)
        assertEquals("rt-1", tokenSet.refreshToken)
        assertEquals(Fixtures.NOW + 1800L, tokenSet.expiresAtEpochSeconds)

        val request = transport.postedRequests.single()
        assertEquals(Fixtures.TOKEN_ENDPOINT, request.url)
        assertEquals("refresh_token", request.formParameters["grant_type"])
        assertEquals("rt-1", request.formParameters["refresh_token"])
        assertEquals(Fixtures.RESOURCE_URL, request.formParameters["resource"])

        assertEquals(1, saved.size)
        assertEquals("at-renewed", saved.single().tokenSet.accessToken)
        assertEquals("at-renewed", flow.bearerToken("srv"))
    }

    // ------------------------------------------------------------------
    // bearerToken
    // ------------------------------------------------------------------

    @Test
    fun bearerTokenReturnsNullOrTheCachedTokenAndNeverRefreshes() {
        val transport = FakeOAuthTransport(discoveryDocuments())
        var stored: TokenSet? = TokenSet(
            accessToken = "at-valid",
            expiresAtEpochSeconds = Fixtures.NOW + 3_600L,
        )
        val flow = newFlow(transport, existing = OAuthCredentialSource { stored })

        assertEquals("at-valid", flow.bearerToken("srv"))

        flow.clear("srv")
        stored = TokenSet(accessToken = "at-expired", expiresAtEpochSeconds = Fixtures.NOW - 1L)
        assertNull(flow.bearerToken("srv"))

        flow.clear("srv")
        stored = TokenSet(accessToken = "at-skew", expiresAtEpochSeconds = Fixtures.NOW + 30L)
        assertNull(flow.bearerToken("srv"))

        flow.clear("srv")
        stored = null
        assertNull(flow.bearerToken("srv"))

        // 纯读路径：从不调用 token endpoint。
        assertTrue(transport.postedRequests.isEmpty())
    }

    @Test
    fun clearDropsTheCachedBearerTokenBeforeTheNextRead() {
        val transport = FakeOAuthTransport(discoveryDocuments())
        val flow = newFlow(
            transport,
            existing = OAuthCredentialSource {
                TokenSet(accessToken = "at-valid", expiresAtEpochSeconds = Fixtures.NOW + 3_600L)
            },
        )

        assertEquals("at-valid", flow.bearerToken("srv"))
        flow.clear("srv")
        // 缓存被丢弃后重新读一次来源，行为保持只读。
        assertEquals("at-valid", flow.bearerToken("srv"))
        assertTrue(transport.postedRequests.isEmpty())
    }

    // ------------------------------------------------------------------
    // 测试夹具
    // ------------------------------------------------------------------

    private fun oauthFailure(block: () -> Unit): McpOAuthException {
        try {
            block()
        } catch (error: McpOAuthException) {
            return error
        }
        fail("expected McpOAuthException")
        throw AssertionError("unreachable")
    }

    private fun newFlow(
        transport: OAuthHttpTransport,
        saved: MutableList<SavedCredential> = mutableListOf(),
        existing: OAuthCredentialSource = OAuthCredentialSource { null },
        now: Long = Fixtures.NOW,
    ): McpOAuthFlow = McpOAuthFlow(
        transport = transport,
        credentials = OAuthCredentialSink { serverId, tokenSet, metadata, registration, nowEpochSeconds ->
            saved += SavedCredential(serverId, tokenSet, metadata, registration, nowEpochSeconds)
        },
        existing = existing,
        nowEpochSeconds = { now },
        redirectUriProvider = { Fixtures.REDIRECT_URI },
    )

    private fun metadata(): OAuthServerMetadata = OAuthServerMetadata(
        resource = Fixtures.RESOURCE_URL,
        issuer = Fixtures.ISSUER,
        authorizationEndpoint = Fixtures.AUTHORIZATION_ENDPOINT,
        tokenEndpoint = Fixtures.TOKEN_ENDPOINT,
        registrationEndpoint = Fixtures.REGISTRATION_ENDPOINT,
        tokenEndpointAuthMethods = listOf("client_secret_basic"),
        defaultScope = "mcp",
    )

    private fun registration(): OAuthClientRegistration = OAuthClientRegistration(
        clientId = "client-abc",
        clientSecret = "client-secret",
        tokenEndpointAuthMethod = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC,
    )
}

// ----------------------------------------------------------------------
// 夹具：fake transport 与元数据文档
// ----------------------------------------------------------------------

private data class SavedCredential(
    val serverId: String,
    val tokenSet: TokenSet,
    val metadata: OAuthServerMetadata,
    val registration: OAuthClientRegistration,
    val nowEpochSeconds: Long,
)

private object Fixtures {
    const val NOW = 1_700_000_000L
    const val RESOURCE_URL = "https://mcp.example.com/mcp"
    const val RESOURCE_METADATA_URL =
        "https://mcp.example.com/.well-known/oauth-protected-resource/mcp"
    const val ISSUER = "https://auth.example.com"
    const val AS_METADATA_URL =
        "https://auth.example.com/.well-known/oauth-authorization-server"
    const val AUTHORIZATION_ENDPOINT = "https://auth.example.com/authorize"
    const val TOKEN_ENDPOINT = "https://auth.example.com/token"
    const val REGISTRATION_ENDPOINT = "https://auth.example.com/register"
    const val REDIRECT_URI = "https://app.example.com/oauth/callback"
}

private class FakeOAuthTransport(
    private val documents: Map<String, String> = emptyMap(),
) : OAuthHttpTransport {
    val requestedUrls = mutableListOf<String>()
    val postedRequests = mutableListOf<OAuthRequestDescription>()

    var registrationResponse: OAuthHttpResponse = OAuthHttpResponse(
        201,
        """{"client_id":"client-abc","client_secret":"client-secret"}""",
    )
    var tokenResponse: OAuthHttpResponse = OAuthHttpResponse(
        200,
        """{"access_token":"at-fresh","token_type":"Bearer","expires_in":3600}""",
    )

    override fun get(url: String, headers: Map<String, String>): OAuthHttpResponse {
        requestedUrls += url
        val body = documents[url] ?: return OAuthHttpResponse(404, """{"error":"not_found"}""")
        return OAuthHttpResponse(
            200,
            body,
            mapOf("Content-Type" to McpOAuthConstants.CONTENT_TYPE_JSON),
        )
    }

    override fun post(request: OAuthRequestDescription): OAuthHttpResponse {
        postedRequests += request
        return when (request.url) {
            Fixtures.REGISTRATION_ENDPOINT -> registrationResponse
            Fixtures.TOKEN_ENDPOINT -> tokenResponse
            else -> OAuthHttpResponse(404, """{"error":"not_found"}""")
        }
    }
}

private fun discoveryDocuments(
    registrationEndpoint: String? = Fixtures.REGISTRATION_ENDPOINT,
    authMethods: String = "\"client_secret_basic\",\"none\"",
): Map<String, String> = mapOf(
    Fixtures.RESOURCE_METADATA_URL to protectedResourceDocument(),
    Fixtures.AS_METADATA_URL to authorizationServerDocument(registrationEndpoint, authMethods),
)

private fun protectedResourceDocument(): String =
    """{"resource":"${Fixtures.RESOURCE_URL}",""" +
        """"authorization_servers":["${Fixtures.ISSUER}"],"scopes_supported":["mcp"]}"""

private fun authorizationServerDocument(
    registrationEndpoint: String?,
    authMethods: String,
): String = buildString {
    append("{")
    append("\"issuer\":\"${Fixtures.ISSUER}\",")
    append("\"authorization_endpoint\":\"${Fixtures.AUTHORIZATION_ENDPOINT}\",")
    append("\"token_endpoint\":\"${Fixtures.TOKEN_ENDPOINT}\",")
    if (registrationEndpoint != null) {
        append("\"registration_endpoint\":\"$registrationEndpoint\",")
    }
    append("\"token_endpoint_auth_methods_supported\":[$authMethods],")
    append("\"scopes_supported\":[\"mcp\"]")
    append("}")
}
