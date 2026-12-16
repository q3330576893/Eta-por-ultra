package io.github.mangi.eta.agent.mcp.auth

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.random.Random
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for the MCP OAuth 2.1 core (no Android classes, no Robolectric).
 */
class McpOAuthPkceTest {

    // ------------------------------------------------------------------
    // PKCE / state
    // ------------------------------------------------------------------

    @Test
    fun rfc7636KnownVectorMatchesSha256Challenge() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            McpOAuthPkce.codeChallengeS256(verifier),
        )
        assertTrue(McpOAuthPkce.isValidCodeVerifier(verifier))
    }

    @Test
    fun generatedPkcePairIsWellFormedAndRecomputable() {
        val pair = McpOAuthPkce.generate(2026L)

        assertTrue(pair.codeVerifier.length in 43..128)
        assertTrue(McpOAuthPkce.isValidCodeVerifier(pair.codeVerifier))
        assertEquals("S256", pair.codeChallengeMethod)
        assertEquals(McpOAuthPkce.codeChallengeS256(pair.codeVerifier), pair.codeChallenge)
        assertTrue(McpOAuthPkce.isValidCodeChallenge(pair.codeChallenge))
        assertFalse(pair.codeChallenge.contains('='))
        assertFalse(pair.codeVerifier.contains('='))
    }

    @Test
    fun codeVerifierUsesOnlyRfc7636UnreservedCharacters() {
        val allowed = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        val pair = McpOAuthPkce.generate(7L)

        assertTrue(pair.codeVerifier.all { it in allowed })
        assertFalse(McpOAuthPkce.isValidCodeVerifier("a".repeat(42)))
        assertFalse(McpOAuthPkce.isValidCodeVerifier("a".repeat(129)))
        assertFalse(McpOAuthPkce.isValidCodeVerifier("a".repeat(43) + "+"))
        assertFalse(McpOAuthPkce.isValidCodeVerifier("a".repeat(43) + " "))
        assertTrue(McpOAuthPkce.isValidCodeVerifier("a".repeat(43)))
        assertTrue(McpOAuthPkce.isValidCodeVerifier("a".repeat(128)))
    }

    @Test
    fun seedAndRandomOverloadsAreDeterministicWhileFreshCallsDiffer() {
        assertEquals(McpOAuthPkce.generate(11L), McpOAuthPkce.generate(11L))
        assertNotEquals(McpOAuthPkce.generate(11L), McpOAuthPkce.generate(12L))
        assertEquals(
            McpOAuthPkce.generate(Random(99)),
            McpOAuthPkce.generate(Random(99)),
        )

        val state = McpOAuthPkce.generateState(11L)
        assertEquals(state, McpOAuthPkce.generateState(11L))
        assertEquals(43, state.length)
        assertFalse(state.contains('='))
        assertNotEquals(state, McpOAuthPkce.generateState(12L))

        val freshPair = McpOAuthPkce.generate()
        assertTrue(McpOAuthPkce.isValidCodeVerifier(freshPair.codeVerifier))
        assertTrue(McpOAuthPkce.isValidCodeChallenge(freshPair.codeChallenge))
        assertEquals(43, McpOAuthPkce.generateState().length)
    }

    // ------------------------------------------------------------------
    // Authorization URL
    // ------------------------------------------------------------------

    @Test
    fun authorizeUrlContainsAllRequiredParameters() {
        val url = McpOAuthRequestFactory.buildAuthorizationUrl(
            authorizationEndpoint = "https://auth.example.com/oauth/authorize",
            clientId = "eta-client",
            redirectUri = "http://127.0.0.1:53682/callback",
            state = "state-value",
            codeChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            resource = "https://mcp.example.com/mcp",
            scope = "notes:read notes:write",
        )
        val uri = URI(url)
        val query = parseQuery(url)

        assertEquals("https", uri.scheme)
        assertEquals("auth.example.com", uri.host)
        assertEquals("/oauth/authorize", uri.path)
        assertEquals("code", query["response_type"])
        assertEquals("eta-client", query["client_id"])
        assertEquals("http://127.0.0.1:53682/callback", query["redirect_uri"])
        assertEquals("state-value", query["state"])
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", query["code_challenge"])
        assertEquals("S256", query["code_challenge_method"])
        assertEquals("https://mcp.example.com/mcp", query["resource"])
        assertEquals("notes:read notes:write", query["scope"])
        assertEquals(8, query.size)

        val rawQuery = uri.rawQuery.orEmpty()
        assertTrue(rawQuery.contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A53682%2Fcallback"))
        assertTrue(rawQuery.contains("resource=https%3A%2F%2Fmcp.example.com%2Fmcp"))
        assertTrue(rawQuery.contains("scope=notes%3Aread%20notes%3Awrite"))
        assertFalse(rawQuery.contains(" "))
    }

    @Test
    fun authorizeUrlOmitsBlankScopeAndAppendsToExistingQuery() {
        val url = McpOAuthRequestFactory.buildAuthorizationUrl(
            authorizationEndpoint = "https://auth.example.com/oauth/authorize?tenant=acme",
            clientId = "eta-client",
            redirectUri = "http://127.0.0.1:53682/callback",
            state = "state-value",
            codeChallenge = "challenge",
            resource = "https://mcp.example.com/mcp",
            scope = "   ",
        )
        val query = parseQuery(url)

        assertEquals("acme", query["tenant"])
        assertFalse(query.containsKey("scope"))
        assertTrue(url.contains("?tenant=acme&response_type=code"))
        assertEquals("S256", query["code_challenge_method"])
    }

    @Test
    fun authorizeUrlPercentEncodesReservedCharactersInEveryValue() {
        val redirectUri = "http://127.0.0.1:8765/cb?x=1&y=2"
        val state = "s t+a/=&é"
        val url = McpOAuthRequestFactory.buildAuthorizationUrl(
            authorizationEndpoint = "https://auth.example.com/oauth/authorize",
            clientId = "client id&+=",
            redirectUri = redirectUri,
            state = state,
            codeChallenge = "abc-DEF_123",
            resource = "https://mcp.example.com/a b?x=é",
            scope = "read write",
        )
        val query = parseQuery(url)
        val rawQuery = URI(url).rawQuery.orEmpty()

        assertEquals(state, query["state"])
        assertEquals(redirectUri, query["redirect_uri"])
        assertEquals("client id&+=", query["client_id"])
        assertEquals("https://mcp.example.com/a b?x=é", query["resource"])
        assertTrue(rawQuery.contains("state=s%20t%2Ba%2F%3D%26%C3%A9"))
        assertTrue(rawQuery.contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A8765%2Fcb%3Fx%3D1%26y%3D2"))
        assertFalse(rawQuery.contains(" "))
        assertFalse(rawQuery.contains("+"))
    }

    @Test
    fun authorizationUrlOverloadUsesMetadataDefaults() {
        val metadata = OAuthServerMetadata(
            resource = "https://mcp.example.com/mcp",
            issuer = "https://auth.example.com",
            authorizationEndpoint = "https://auth.example.com/oauth/authorize",
            tokenEndpoint = "https://auth.example.com/oauth/token",
            defaultScope = "files:read",
        )
        val url = McpOAuthRequestFactory.buildAuthorizationUrl(
            metadata = metadata,
            clientId = "cid",
            redirectUri = "http://127.0.0.1:1/cb",
            state = "st",
            codeChallenge = "cc",
        )
        val query = parseQuery(url)

        assertEquals("https://mcp.example.com/mcp", query["resource"])
        assertEquals("files:read", query["scope"])
        assertEquals("S256", query["code_challenge_method"])
    }

    // ------------------------------------------------------------------
    // Token / refresh forms and client authentication
    // ------------------------------------------------------------------

    @Test
    fun tokenExchangeFormMatchesAuthorizationCodeGrant() {
        val form = McpOAuthRequestFactory.buildTokenExchangeForm(
            code = "auth-code",
            redirectUri = "http://127.0.0.1:53682/callback",
            codeVerifier = "verifier-value",
            resource = "https://mcp.example.com/mcp",
            clientId = "client-1",
        )

        assertEquals("authorization_code", form["grant_type"])
        assertEquals("auth-code", form["code"])
        assertEquals("http://127.0.0.1:53682/callback", form["redirect_uri"])
        assertEquals("verifier-value", form["code_verifier"])
        assertEquals("https://mcp.example.com/mcp", form["resource"])
        assertEquals("client-1", form["client_id"])
        assertNull(form["client_secret"])
        assertEquals(6, form.size)

        val anonymousForm = McpOAuthRequestFactory.buildTokenExchangeForm(
            code = "c",
            redirectUri = "r",
            codeVerifier = "v",
            resource = "x",
        )
        assertEquals(5, anonymousForm.size)
        assertFalse(anonymousForm.containsKey("client_id"))
    }

    @Test
    fun tokenExchangeFormAddsClientSecretOnlyForClientSecretPost() {
        val postForm = McpOAuthRequestFactory.buildTokenExchangeForm(
            code = "c",
            redirectUri = "r",
            codeVerifier = "v",
            resource = "x",
            clientId = "client-1",
            clientSecret = "super-secret",
            tokenEndpointAuthMethod = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_POST,
        )
        assertEquals("client-1", postForm["client_id"])
        assertEquals("super-secret", postForm["client_secret"])

        val basicForm = McpOAuthRequestFactory.buildTokenExchangeForm(
            code = "c",
            redirectUri = "r",
            codeVerifier = "v",
            resource = "x",
            clientId = "client-1",
            clientSecret = "super-secret",
            tokenEndpointAuthMethod = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC,
        )
        assertFalse(basicForm.containsKey("client_id"))
        assertFalse(basicForm.containsKey("client_secret"))
    }

    @Test
    fun basicClientAuthenticationUsesHeaderAndLeavesSecretOutOfForm() {
        val expected = "Basic " + Base64.getEncoder().encodeToString(
            "client-1:s3cr3t".toByteArray(StandardCharsets.UTF_8),
        )
        val request = McpOAuthRequestFactory.buildTokenExchangeRequest(
            tokenEndpoint = "https://auth.example.com/oauth/token",
            code = "auth-code",
            redirectUri = "http://127.0.0.1:53682/callback",
            codeVerifier = "verifier-value",
            resource = "https://mcp.example.com/mcp",
            clientId = "client-1",
            clientSecret = "s3cr3t",
            tokenEndpointAuthMethod = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC,
        )

        assertEquals("POST", request.method)
        assertEquals("https://auth.example.com/oauth/token", request.url)
        assertEquals(expected, request.headers["Authorization"])
        assertEquals("application/x-www-form-urlencoded", request.headers["Content-Type"])
        assertFalse(request.formParameters.containsKey("client_secret"))
        assertFalse(request.formParameters.containsKey("client_id"))
        assertNull(request.jsonBody)
    }

    @Test
    fun refreshTokenFormContainsGrantAndConditionalResource() {
        val minimal = McpOAuthRequestFactory.buildRefreshTokenForm(refreshToken = "r-1")
        assertEquals("refresh_token", minimal["grant_type"])
        assertEquals("r-1", minimal["refresh_token"])
        assertFalse(minimal.containsKey("resource"))
        assertEquals(2, minimal.size)

        val full = McpOAuthRequestFactory.buildRefreshTokenForm(
            refreshToken = "r-1",
            resource = "https://mcp.example.com/mcp",
            clientId = "client-1",
        )
        assertEquals("https://mcp.example.com/mcp", full["resource"])
        assertEquals("client-1", full["client_id"])

        val request = McpOAuthRequestFactory.buildRefreshTokenRequest(
            tokenEndpoint = "https://auth.example.com/oauth/token",
            refreshToken = "r-1",
            resource = "https://mcp.example.com/mcp",
        )
        assertEquals("POST", request.method)
        assertEquals("refresh_token", request.formParameters["grant_type"])
    }

    @Test
    fun tokenEndpointAuthMethodSelectionMatchesUpstreamRules() {
        assertEquals("none", McpOAuthRequestFactory.chooseTokenEndpointAuthMethod(false, listOf("client_secret_basic")))
        assertEquals("client_secret_basic", McpOAuthRequestFactory.chooseTokenEndpointAuthMethod(true, emptyList()))
        assertEquals(
            "client_secret_basic",
            McpOAuthRequestFactory.chooseTokenEndpointAuthMethod(
                true,
                listOf("client_secret_post", "client_secret_basic"),
            ),
        )
        assertEquals(
            "client_secret_post",
            McpOAuthRequestFactory.chooseTokenEndpointAuthMethod(true, listOf("client_secret_post")),
        )
        assertEquals("private_key_jwt", McpOAuthRequestFactory.chooseTokenEndpointAuthMethod(true, listOf("private_key_jwt")))
    }

    // ------------------------------------------------------------------
    // Dynamic client registration (RFC 7591)
    // ------------------------------------------------------------------

    @Test
    fun dynamicRegistrationBodyContainsRequiredRfc7591Fields() {
        val redirectUri = "http://127.0.0.1:53682/callback"
        val body = McpOAuthRequestFactory.buildClientRegistrationBody(
            redirectUri = redirectUri,
            supportedTokenEndpointAuthMethods = listOf("client_secret_basic", "client_secret_post"),
        )
        val json = Json.parseToJsonElement(body).jsonObject

        assertEquals(
            setOf("client_name", "redirect_uris", "grant_types", "response_types", "token_endpoint_auth_method"),
            json.keys,
        )
        assertEquals("Eta", json["client_name"]!!.jsonPrimitive.content)
        assertEquals(listOf(redirectUri), json["redirect_uris"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(
            listOf("authorization_code", "refresh_token"),
            json["grant_types"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(listOf("code"), json["response_types"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("client_secret_basic", json["token_endpoint_auth_method"]!!.jsonPrimitive.content)
    }

    @Test
    fun dynamicRegistrationPrefersNoneOrFirstSupportedMethod() {
        assertEquals("none", McpOAuthRequestFactory.preferredRegistrationTokenEndpointAuthMethod(emptyList()))
        assertEquals(
            "none",
            McpOAuthRequestFactory.preferredRegistrationTokenEndpointAuthMethod(
                listOf("client_secret_basic", "none"),
            ),
        )
        assertEquals(
            "client_secret_post",
            McpOAuthRequestFactory.preferredRegistrationTokenEndpointAuthMethod(
                listOf("client_secret_post", "client_secret_basic"),
            ),
        )
        val noneBody = Json.parseToJsonElement(
            McpOAuthRequestFactory.buildClientRegistrationBody("http://127.0.0.1:1/cb"),
        ).jsonObject
        assertEquals("none", noneBody["token_endpoint_auth_method"]!!.jsonPrimitive.content)
    }

    @Test
    fun clientRegistrationRequestCarriesJsonBodyAndContentType() {
        val request = McpOAuthRequestFactory.buildClientRegistrationRequest(
            registrationEndpoint = "https://auth.example.com/oauth/register",
            redirectUri = "http://127.0.0.1:53682/callback",
            supportedTokenEndpointAuthMethods = listOf("client_secret_post"),
        )

        assertEquals("POST", request.method)
        assertEquals("https://auth.example.com/oauth/register", request.url)
        assertEquals("application/json", request.headers["Content-Type"])
        assertNotNull(request.jsonBody)
        assertTrue(request.formParameters.isEmpty())
        assertEquals(
            McpOAuthRequestFactory.buildClientRegistrationBody(
                "http://127.0.0.1:53682/callback",
                listOf("client_secret_post"),
            ),
            request.jsonBody,
        )
    }

    // ------------------------------------------------------------------
    // Token response parsing and expiry
    // ------------------------------------------------------------------

    @Test
    fun tokenResponseParsesSuccessAndComputesExpiry() {
        val result = McpOAuthRequestFactory.parseTokenResponse(
            body = """{"access_token":"access-1","token_type":"Bearer","expires_in":3600,"refresh_token":"refresh-1","scope":"notes:read"}""",
            nowSeconds = 1_000L,
        )

        assertTrue(result is OAuthTokenResponse.Success)
        val token = (result as OAuthTokenResponse.Success).tokenSet
        assertEquals("access-1", token.accessToken)
        assertEquals("refresh-1", token.refreshToken)
        assertEquals(4_600L, token.expiresAtEpochSeconds)
        assertEquals("Bearer", token.tokenType)
        assertEquals("notes:read", token.scope)
        assertTrue(token.isAuthorized)
    }

    @Test
    fun tokenResponseAcceptsMissingOptionalFieldsAndInheritsPrevious() {
        val previous = TokenSet(
            accessToken = "old",
            refreshToken = "old-refresh",
            expiresAtEpochSeconds = 1L,
            scope = "old-scope",
        )
        val result = McpOAuthRequestFactory.parseTokenResponse(
            body = """{"access_token":"new","expires_in":"1800","token_type":"bearer"}""",
            nowSeconds = 10L,
            previous = previous,
            fallbackScope = "fallback-scope",
        )

        val token = (result as OAuthTokenResponse.Success).tokenSet
        assertEquals("new", token.accessToken)
        assertEquals("old-refresh", token.refreshToken)
        assertEquals(1_810L, token.expiresAtEpochSeconds)
        assertEquals("Bearer", token.tokenType)
        assertEquals("old-scope", token.scope)

        val withoutPrevious = McpOAuthRequestFactory.parseTokenResponse(
            body = """{"access_token":"only"}""",
            nowSeconds = 5L,
            fallbackScope = "fallback-scope",
        ) as OAuthTokenResponse.Success
        assertEquals("", withoutPrevious.tokenSet.refreshToken)
        assertNull(withoutPrevious.tokenSet.expiresAtEpochSeconds)
        assertEquals("fallback-scope", withoutPrevious.tokenSet.scope)
    }

    @Test
    fun tokenResponseTreatsNullStringsAsAbsentAndFallsBack() {
        val previous = TokenSet(accessToken = "old", refreshToken = "keep-refresh", scope = "keep-scope")
        val result = McpOAuthRequestFactory.parseTokenResponse(
            body = """{"access_token":"new","refresh_token":"null","scope":"null"}""",
            nowSeconds = 0L,
            previous = previous,
        ) as OAuthTokenResponse.Success

        assertEquals("keep-refresh", result.tokenSet.refreshToken)
        assertEquals("keep-scope", result.tokenSet.scope)
    }

    @Test
    fun tokenResponseBoundsAndInvalidExpiresInAreIgnored() {
        for (value in listOf("0", "-5", "31536001", "soon")) {
            val result = McpOAuthRequestFactory.parseTokenResponse(
                body = """{"access_token":"a","expires_in":$value}""",
                nowSeconds = 100L,
            ) as OAuthTokenResponse.Success
            assertNull("expires_in=$value should mean unknown expiry", result.tokenSet.expiresAtEpochSeconds)
        }
        val max = McpOAuthRequestFactory.parseTokenResponse(
            body = """{"access_token":"a","expires_in":31536000}""",
            nowSeconds = 100L,
        ) as OAuthTokenResponse.Success
        assertEquals(31_536_100L, max.tokenSet.expiresAtEpochSeconds)
    }

    @Test
    fun tokenResponseRejectsMissingTokenWrongTokenTypeAndMalformedJson() {
        val missing = McpOAuthRequestFactory.parseTokenResponse("""{"token_type":"Bearer"}""", 0L)
        assertTrue(missing is OAuthTokenResponse.Failure)
        assertEquals(McpOAuthErrorCodes.INVALID_TOKEN, (missing as OAuthTokenResponse.Failure).error)

        val blank = McpOAuthRequestFactory.parseTokenResponse("""{"access_token":"   "}""", 0L)
        assertTrue(blank is OAuthTokenResponse.Failure)

        val wrongType = McpOAuthRequestFactory.parseTokenResponse(
            """{"access_token":"a","token_type":"Mac"}""",
            0L,
        )
        assertEquals(McpOAuthErrorCodes.INVALID_TOKEN, (wrongType as OAuthTokenResponse.Failure).error)

        val malformed = McpOAuthRequestFactory.parseTokenResponse("not json", 0L)
        assertTrue(malformed is OAuthTokenResponse.Failure)

        val oversized = McpOAuthRequestFactory.parseTokenResponse(
            """{"access_token":"${"a".repeat(65_537)}"}""",
            0L,
        )
        assertTrue(oversized is OAuthTokenResponse.Failure)
    }

    @Test
    fun oauthErrorBodyIsReportedAndTerminalErrorsRequireReauthorization() {
        val terminal = McpOAuthRequestFactory.parseTokenResponse(
            """{"error":"invalid_grant","error_description":" refresh expired "}""",
            nowSeconds = 0L,
        ) as OAuthTokenResponse.Failure
        assertEquals("invalid_grant", terminal.error)
        assertEquals("refresh expired", terminal.errorDescription)
        assertTrue(terminal.requiresReauthorization)

        val retryable = McpOAuthRequestFactory.parseTokenResponse(
            """{"error":"invalid_request"}""",
            nowSeconds = 0L,
        ) as OAuthTokenResponse.Failure
        assertFalse(retryable.requiresReauthorization)

        assertTrue(isTerminalOAuthError("invalid_grant"))
        assertTrue(isTerminalOAuthError("INVALID_CLIENT"))
        assertTrue(isTerminalOAuthError(" refresh_token_expired "))
        assertFalse(isTerminalOAuthError("invalid_request"))
    }

    @Test
    fun isExpiredUsesInclusiveSkewBoundaryAndTreatsMissingExpiryAsFresh() {
        val token = TokenSet(accessToken = "a", expiresAtEpochSeconds = 1_000L)

        assertFalse(isExpired(token, nowSeconds = 939L, skewSeconds = 60L))
        assertTrue(isExpired(token, nowSeconds = 940L, skewSeconds = 60L))
        assertTrue(isExpired(token, nowSeconds = 941L, skewSeconds = 60L))
        assertFalse(isExpired(token, nowSeconds = 999L, skewSeconds = 0L))
        assertTrue(isExpired(token, nowSeconds = 1_000L, skewSeconds = 0L))
        assertTrue(isExpired(token, nowSeconds = 1_001L, skewSeconds = 0L))
        assertFalse(isExpired(TokenSet(accessToken = "a"), nowSeconds = 999_999L))

        assertFalse(isExpired(token, nowSeconds = 939L))
        assertTrue(isExpired(token, nowSeconds = 940L))
    }

    // ------------------------------------------------------------------
    // Discovery URL + form encoding helpers
    // ------------------------------------------------------------------

    @Test
    fun discoveryUrlsUseUpstreamWellKnownInsertionOrder() {
        assertEquals(
            listOf(
                "https://mcp.example.com/.well-known/oauth-protected-resource/team/mcp",
                "https://mcp.example.com/.well-known/oauth-protected-resource",
            ),
            McpOAuthRequestFactory.protectedResourceMetadataUrls("https://mcp.example.com/team/mcp/"),
        )
        assertEquals(
            listOf(
                "https://mcp.example.com/custom-resource-metadata",
                "https://mcp.example.com/.well-known/oauth-protected-resource/team/mcp",
                "https://mcp.example.com/.well-known/oauth-protected-resource",
            ),
            McpOAuthRequestFactory.protectedResourceMetadataUrls(
                "https://mcp.example.com/team/mcp",
                "https://mcp.example.com/custom-resource-metadata",
            ),
        )
        assertEquals(
            listOf(
                "https://auth.example.com/.well-known/oauth-authorization-server/tenant",
                "https://auth.example.com/.well-known/openid-configuration/tenant",
                "https://auth.example.com/tenant/.well-known/openid-configuration",
            ),
            McpOAuthRequestFactory.authorizationServerMetadataUrls("https://auth.example.com/tenant"),
        )
        assertEquals(
            listOf(
                "https://auth.example.com/.well-known/oauth-authorization-server",
                "https://auth.example.com/.well-known/openid-configuration",
            ),
            McpOAuthRequestFactory.authorizationServerMetadataUrls("https://auth.example.com"),
        )
    }

    @Test
    fun oauthUrlValidationRequiresHttpsExceptLoopback() {
        assertEquals(
            "https://auth.example.com/oauth/authorize",
            McpOAuthRequestFactory.validateOAuthUrl(" https://auth.example.com/oauth/authorize "),
        )
        assertNotNull(McpOAuthRequestFactory.validateOAuthUrl("http://127.0.0.1:8765/callback"))
        assertNotNull(McpOAuthRequestFactory.validateOAuthUrl("http://localhost:8765/callback"))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("http://auth.example.com/oauth"))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("https://user:pass@auth.example.com/oauth"))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("https://auth.example.com/oauth#fragment"))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("ftp://auth.example.com/oauth"))
        assertEquals("https://auth.example.com:8443", McpOAuthRequestFactory.endpointOrigin("https://auth.example.com:8443/x"))
    }

    @Test
    fun encodeFormBodyUsesUtf8PercentEncoding() {
        val encoded = McpOAuthRequestFactory.encodeFormBody(
            linkedMapOf("a b" to "x+y&z=1", "u" to "é"),
        )
        assertEquals("a%20b=x%2By%26z%3D1&u=%C3%A9", encoded)
    }

    private fun parseQuery(url: String): Map<String, String> {
        val rawQuery = URI(url).rawQuery ?: return emptyMap()
        return rawQuery.split('&').filter { it.isNotEmpty() }.associate { part ->
            val separator = part.indexOf('=')
            if (separator < 0) {
                decode(part) to ""
            } else {
                decode(part.substring(0, separator)) to decode(part.substring(separator + 1))
            }
        }
    }

    private fun decode(value: String): String =
        URLDecoder.decode(value, StandardCharsets.UTF_8)
}
