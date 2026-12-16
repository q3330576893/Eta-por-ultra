package io.github.mangi.eta.agent.mcp.auth

import java.io.IOException

/**
 * Value types for the remote MCP OAuth 2.1 flow.
 *
 * The shapes mirror Eta v4.0.2 `agent/mcp/McpOAuthClient.kt` and the
 * `McpOAuthCredential` model from `data/model/McpServer.kt`. This module keeps
 * expiry in epoch seconds, stays independent from Android, and performs no I/O
 * so the request-building and response-parsing rules can be unit-tested on a
 * plain JVM.
 */

internal data class TokenSet(
    val accessToken: String,
    val refreshToken: String = "",
    val expiresAtEpochSeconds: Long? = null,
    val tokenType: String = McpOAuthConstants.TOKEN_TYPE_BEARER,
    val scope: String = "",
) {
    val isAuthorized: Boolean
        get() = accessToken.isNotBlank()

    fun withoutTokens(): TokenSet =
        copy(
            accessToken = "",
            refreshToken = "",
            expiresAtEpochSeconds = null,
        )
}

/**
 * Authorization-server metadata needed to start and renew the flow.
 *
 * [resource] is the RFC 8707 resource indicator (the canonical MCP server URL)
 * and [issuer] is the RFC 8414 issuer used for RFC 9207 `iss` verification.
 */
internal data class OAuthServerMetadata(
    val resource: String,
    val issuer: String,
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
    val registrationEndpoint: String? = null,
    val revocationEndpoint: String? = null,
    val tokenEndpointAuthMethods: List<String> = emptyList(),
    val issParameterSupported: Boolean = false,
    val defaultScope: String = "",
)

internal data class PkcePair(
    val codeVerifier: String,
    val codeChallenge: String,
    val codeChallengeMethod: String = McpOAuthConstants.CODE_CHALLENGE_METHOD_S256,
)

/**
 * Credentials obtained from RFC 7591 dynamic client registration.
 */
internal data class OAuthClientRegistration(
    val clientId: String,
    val clientSecret: String = "",
    val tokenEndpointAuthMethod: String = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE,
)

/**
 * A transport-neutral description of an OAuth HTTP request.
 *
 * Exactly one of [formParameters] (non-empty) and [jsonBody] is expected to
 * carry the payload. The actual client supplies the HTTP stack.
 */
internal data class OAuthRequestDescription(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val formParameters: Map<String, String> = emptyMap(),
    val jsonBody: String? = null,
)

internal sealed interface OAuthTokenResponse {
    data class Success(val tokenSet: TokenSet) : OAuthTokenResponse

    data class Failure(
        val error: String,
        val errorDescription: String = "",
        val requiresReauthorization: Boolean = false,
    ) : OAuthTokenResponse
}

internal class McpOAuthException(
    val code: String,
    message: String,
    val requiresReauthorization: Boolean = false,
) : IOException(message)

internal object McpOAuthErrorCodes {
    const val DISCOVERY_FAILED = "mcp_oauth_discovery_failed"
    const val CALLBACK_UNAVAILABLE = "mcp_oauth_callback_unavailable"
    const val INVALID_METADATA = "mcp_oauth_invalid_metadata"
    const val REAUTH_REQUIRED = "mcp_oauth_reauth_required"
    const val REGISTRATION_UNSUPPORTED = "mcp_oauth_registration_unsupported"
    const val REGISTRATION_FAILED = "mcp_oauth_registration_failed"
    const val TOKEN_EXCHANGE_FAILED = "mcp_oauth_token_exchange_failed"
    const val REFRESH_FAILED = "mcp_oauth_refresh_failed"
    const val INVALID_TOKEN = "mcp_oauth_invalid_token"
    const val PKCE_UNSUPPORTED = "mcp_oauth_pkce_unsupported"
}

internal object McpOAuthConstants {
    const val RESPONSE_TYPE_CODE = "code"
    const val GRANT_TYPE_AUTHORIZATION_CODE = "authorization_code"
    const val GRANT_TYPE_REFRESH_TOKEN = "refresh_token"

    const val TOKEN_ENDPOINT_AUTH_METHOD_NONE = "none"
    const val TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC = "client_secret_basic"
    const val TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_POST = "client_secret_post"

    const val CODE_CHALLENGE_METHOD_S256 = "S256"
    const val TOKEN_TYPE_BEARER = "Bearer"
    const val CLIENT_NAME = "Eta"

    const val CONTENT_TYPE_FORM = "application/x-www-form-urlencoded"
    const val CONTENT_TYPE_JSON = "application/json"

    const val MAX_TOKEN_LENGTH = 65_536
    const val MAX_CLIENT_ID_LENGTH = 2_048
    const val MAX_EXPIRES_IN_SECONDS = 31_536_000L
    const val DEFAULT_EXPIRY_SKEW_SECONDS = 60L

    /**
     * OAuth errors that cannot be fixed by retrying and require a fresh
     * authorization-code flow. Mirrors v4.0.2 `TERMINAL_OAUTH_ERRORS`.
     */
    val TERMINAL_OAUTH_ERRORS: Set<String> = setOf(
        "invalid_grant",
        "invalid_client",
        "unauthorized_client",
        "invalid_refresh_token",
        "token_expired",
        "refresh_token_expired",
    )
}

internal fun isTerminalOAuthError(error: String): Boolean =
    error.trim().lowercase() in McpOAuthConstants.TERMINAL_OAUTH_ERRORS
