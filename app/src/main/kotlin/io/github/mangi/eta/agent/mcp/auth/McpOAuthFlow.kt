package io.github.mangi.eta.agent.mcp.auth

import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import org.json.JSONObject

/**
 * One HTTP stack, seen through the two calls the OAuth 2.1 code flow needs.
 *
 * The flow never touches a socket itself: the Android client plugs in its OkHttp
 * (or any other) implementation and a plain JVM test plugs in a fake. Both
 * methods return the raw response so status handling stays in one place.
 */
internal interface OAuthHttpTransport {
    fun get(url: String, headers: Map<String, String> = emptyMap()): OAuthHttpResponse

    fun post(request: OAuthRequestDescription): OAuthHttpResponse
}

/**
 * A transport-neutral HTTP response.
 *
 * [body] is kept as text because OAuth answers are JSON but error pages are
 * frequently HTML; parsing decides what is usable.
 */
internal data class OAuthHttpResponse(
    val statusCode: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap(),
) {
    val isSuccess: Boolean
        get() = statusCode in 200..299
}

/**
 * Persists a freshly issued [TokenSet] together with everything needed to renew
 * it later (server endpoints and the RFC 7591 registration).
 */
internal fun interface OAuthCredentialSink {
    fun save(
        serverId: String,
        tokenSet: TokenSet,
        metadata: OAuthServerMetadata,
        registration: OAuthClientRegistration,
        nowEpochSeconds: Long,
    )
}

/** Reads the credential currently on file for a server, or null when absent. */
internal fun interface OAuthCredentialSource {
    fun load(serverId: String): TokenSet?
}

/**
 * An authorization that has been started but not yet completed.
 *
 * The PKCE verifier and the `state` nonce live only here, in memory: they are
 * single-flow values and must not be written to disk. [redirectUri] is captured
 * at [McpOAuthFlow.begin] because RFC 6749 requires the token request to repeat
 * exactly the URI used by the authorization request.
 */
internal data class PendingAuthorization(
    val serverId: String,
    val metadata: OAuthServerMetadata,
    val registration: OAuthClientRegistration,
    val pkce: PkcePair,
    val state: String,
    val redirectUri: String,
)

/**
 * Drives the remote MCP OAuth 2.1 authorization-code flow with PKCE.
 *
 * Responsibilities:
 *  - discovery (RFC 9728 protected-resource metadata, then RFC 8414
 *    authorization-server metadata) using the URL lists from
 *    [McpOAuthRequestFactory];
 *  - RFC 7591 dynamic client registration, or a public client when the server
 *    publishes no registration endpoint but does allow `token_endpoint_auth_method=none`;
 *  - the authorization URL, the code exchange, and refresh;
 *  - a read-through bearer-token cache used by the MCP transport.
 *
 * Boundaries kept on purpose:
 *  - nothing here reads the clock directly; [nowEpochSeconds] is injected so
 *    expiry is deterministic under test;
 *  - credential persistence is delegated to [OAuthCredentialSink], so the flow
 *    never decides where secrets live;
 *  - exception messages contain status codes and sanitised OAuth error codes
 *    only. Access/refresh tokens, authorization codes and raw response bodies
 *    never reach a message, a log line, or a `toString()` of a failure.
 *
 * Pending authorizations are held in a [ConcurrentHashMap] capped at
 * [MAX_PENDING_AUTHORIZATIONS] entries, evicted in insertion order, so a caller
 * that starts flows and never finishes them cannot grow the heap without bound.
 */
internal class McpOAuthFlow(
    private val transport: OAuthHttpTransport,
    private val credentials: OAuthCredentialSink,
    private val existing: OAuthCredentialSource,
    private val nowEpochSeconds: () -> Long = { System.currentTimeMillis() / 1_000L },
    private val redirectUriProvider: () -> String,
) {
    private val pendingByState = ConcurrentHashMap<String, PendingAuthorization>()
    private val pendingOrder = ConcurrentLinkedQueue<String>()
    private val tokenCache = ConcurrentHashMap<String, TokenSet>()

    // ---------------------------------------------------------------------
    // Authorization start
    // ---------------------------------------------------------------------

    /**
     * Discovers the authorization server, registers a client, and creates the
     * PKCE/state material for one authorization.
     *
     * [challengeHeader] is the `WWW-Authenticate` value of the `401` that
     * triggered the flow. When it is a Bearer challenge, its
     * `resource_metadata` hint is tried before the well-known URLs and its
     * `scope` is used as the fallback scope. Failures are reported as
     * [McpOAuthException] with [McpOAuthErrorCodes.DISCOVERY_FAILED],
     * [McpOAuthErrorCodes.CALLBACK_UNAVAILABLE],
     * [McpOAuthErrorCodes.REGISTRATION_UNSUPPORTED] or
     * [McpOAuthErrorCodes.REGISTRATION_FAILED].
     */
    fun begin(
        serverId: String,
        resourceUrl: String,
        challengeHeader: String? = null,
    ): PendingAuthorization {
        require(serverId.isNotBlank()) { "MCP OAuth serverId must not be blank." }
        val resource = McpOAuthRequestFactory.canonicalResourceUrl(resourceUrl)
        if (resource.isEmpty()) {
            throw McpOAuthException(
                McpOAuthErrorCodes.DISCOVERY_FAILED,
                "OAuth discovery requires a non-empty MCP resource URL.",
            )
        }
        val redirectUri = redirectUriProvider().trim()
        if (redirectUri.isEmpty()) {
            throw McpOAuthException(
                McpOAuthErrorCodes.CALLBACK_UNAVAILABLE,
                "No OAuth redirect URI is available for the MCP callback.",
            )
        }

        val issuer = discoverIssuer(resource, challengeParameter(challengeHeader, RESOURCE_METADATA))
        val metadata = discoverMetadata(
            issuer = issuer,
            resource = resource,
            scopeHint = challengeParameter(challengeHeader, SCOPE).orEmpty(),
        )
        val registration = register(metadata = metadata, redirectUri = redirectUri)
        val pending = PendingAuthorization(
            serverId = serverId,
            metadata = metadata,
            registration = registration,
            pkce = McpOAuthPkce.generate(),
            state = McpOAuthPkce.generateState(),
            redirectUri = redirectUri,
        )
        rememberPending(pending)
        return pending
    }

    /** The URL the user agent must be sent to for [pending]. */
    fun authorizeUrl(pending: PendingAuthorization): String =
        McpOAuthRequestFactory.buildAuthorizationUrl(
            metadata = pending.metadata,
            clientId = pending.registration.clientId,
            redirectUri = pending.redirectUri,
            state = pending.state,
            codeChallenge = pending.pkce.codeChallenge,
            scope = pending.metadata.defaultScope,
        )

    // ---------------------------------------------------------------------
    // Code exchange
    // ---------------------------------------------------------------------

    /**
     * Verifies the callback `state`, exchanges [code] for tokens, and stores the
     * result through [OAuthCredentialSink].
     *
     * A mismatched [state] aborts before any network call with
     * [McpOAuthErrorCodes.INVALID_TOKEN] and `requiresReauthorization = true`,
     * because the callback cannot be attributed to the flow that started it.
     * A terminal token-endpoint error (`invalid_grant` and friends) is reported
     * as [McpOAuthErrorCodes.TOKEN_EXCHANGE_FAILED] with
     * `requiresReauthorization = true`; a transient 5xx stays retryable.
     *
     * The pending entry stays registered on failure so the caller can retry the
     * same code, and is dropped once the tokens are stored.
     */
    fun complete(pending: PendingAuthorization, code: String, state: String): TokenSet {
        if (!constantTimeEquals(state, pending.state)) {
            throw McpOAuthException(
                code = McpOAuthErrorCodes.INVALID_TOKEN,
                message = "The OAuth callback state does not match the authorization that started the flow.",
                requiresReauthorization = true,
            )
        }
        val authorizationCode = code.trim()
        if (authorizationCode.isEmpty()) {
            throw McpOAuthException(
                code = McpOAuthErrorCodes.INVALID_TOKEN,
                message = "The OAuth callback carried no authorization code.",
                requiresReauthorization = true,
            )
        }

        val request = McpOAuthRequestFactory.buildTokenExchangeRequest(
            tokenEndpoint = pending.metadata.tokenEndpoint,
            code = authorizationCode,
            redirectUri = pending.redirectUri,
            codeVerifier = pending.pkce.codeVerifier,
            resource = pending.metadata.resource,
            clientId = pending.registration.clientId,
            clientSecret = pending.registration.clientSecret,
            tokenEndpointAuthMethod = pending.registration.tokenEndpointAuthMethod,
        )
        val now = nowEpochSeconds()
        val tokenSet = tokensFrom(
            response = postOrFail(request, McpOAuthErrorCodes.TOKEN_EXCHANGE_FAILED),
            exchangeFailureCode = McpOAuthErrorCodes.TOKEN_EXCHANGE_FAILED,
            terminalFailureCode = McpOAuthErrorCodes.TOKEN_EXCHANGE_FAILED,
            previous = null,
            fallbackScope = pending.metadata.defaultScope,
            nowSeconds = now,
        )
        credentials.save(pending.serverId, tokenSet, pending.metadata, pending.registration, now)
        tokenCache[pending.serverId] = tokenSet
        pendingByState.remove(pending.state)
        return tokenSet
    }

    // ---------------------------------------------------------------------
    // Refresh
    // ---------------------------------------------------------------------

    /**
     * Renews the access token for [serverId] with the stored refresh token.
     *
     * A missing refresh token, or a terminal error such as
     * `invalid_grant`, is reported as [McpOAuthErrorCodes.REAUTH_REQUIRED] with
     * `requiresReauthorization = true`: only a fresh authorization-code flow can
     * recover. Other failures use [McpOAuthErrorCodes.REFRESH_FAILED] and stay
     * retryable.
     */
    fun refresh(
        serverId: String,
        metadata: OAuthServerMetadata,
        registration: OAuthClientRegistration,
    ): TokenSet {
        val stored = existing.load(serverId)
        val refreshToken = stored?.refreshToken?.trim().orEmpty()
        if (refreshToken.isEmpty()) {
            throw McpOAuthException(
                code = McpOAuthErrorCodes.REAUTH_REQUIRED,
                message = "No refresh token is stored for this MCP server; a new authorization is required.",
                requiresReauthorization = true,
            )
        }
        val tokenEndpoint = McpOAuthRequestFactory.validateOAuthUrl(metadata.tokenEndpoint)
            ?: throw McpOAuthException(
                code = McpOAuthErrorCodes.REFRESH_FAILED,
                message = "The authorization server metadata has no usable token endpoint.",
            )

        val request = McpOAuthRequestFactory.buildRefreshTokenRequest(
            tokenEndpoint = tokenEndpoint,
            refreshToken = refreshToken,
            resource = metadata.resource,
            clientId = registration.clientId,
            clientSecret = registration.clientSecret,
            tokenEndpointAuthMethod = registration.tokenEndpointAuthMethod,
        )
        val now = nowEpochSeconds()
        val tokenSet = tokensFrom(
            response = postOrFail(request, McpOAuthErrorCodes.REFRESH_FAILED),
            exchangeFailureCode = McpOAuthErrorCodes.REFRESH_FAILED,
            terminalFailureCode = McpOAuthErrorCodes.REAUTH_REQUIRED,
            previous = stored,
            fallbackScope = metadata.defaultScope,
            nowSeconds = now,
        )
        credentials.save(serverId, tokenSet, metadata, registration, now)
        tokenCache[serverId] = tokenSet
        return tokenSet
    }

    // ---------------------------------------------------------------------
    // Bearer token access
    // ---------------------------------------------------------------------

    /**
     * The current bearer token for [serverId], or null when there is none or it
     * is expired (or inside the [McpOAuthConstants.DEFAULT_EXPIRY_SKEW_SECONDS]
     * safety window).
     *
     * Deliberately read-only: it never refreshes and never performs I/O of its
     * own. A caller that wants renewal calls [refresh] explicitly, so a request
     * path can never block on a token endpoint.
     */
    fun bearerToken(serverId: String): String? {
        val now = nowEpochSeconds()
        val cached = tokenCache[serverId]
        if (cached != null) {
            if (!isExpired(cached, now)) return cached.accessToken.takeIf { it.isNotBlank() }
            tokenCache.remove(serverId, cached)
        }
        val loaded = existing.load(serverId) ?: return null
        if (loaded.accessToken.isBlank() || isExpired(loaded, now)) return null
        tokenCache[serverId] = loaded
        return loaded.accessToken
    }

    // ---------------------------------------------------------------------
    // Pending bookkeeping
    // ---------------------------------------------------------------------

    /** Drops the pending authorization for [state]; a no-op when it is unknown. */
    fun forgetPending(state: String) {
        pendingByState.remove(state)
    }

    /**
     * Drops every in-memory artifact for [serverId]: the pending authorizations
     * and the bearer-token cache.
     *
     * Persisted credentials are the caller's business, so this neither deletes
     * nor rewrites them; use the credential store for that.
     */
    fun clear(serverId: String) {
        tokenCache.remove(serverId)
        for (state in pendingByState.keys.toList()) {
            val pending = pendingByState[state] ?: continue
            if (pending.serverId == serverId) pendingByState.remove(state, pending)
        }
    }

    // ---------------------------------------------------------------------
    // Discovery
    // ---------------------------------------------------------------------

    /**
     * Returns the authorization-server issuer advertised by the protected
     * resource metadata, falling back to the resource URL itself for
     * single-origin deployments that publish RFC 8414 metadata next to the MCP
     * endpoint.
     */
    private fun discoverIssuer(resource: String, resourceMetadataHint: String?): String {
        val candidates = McpOAuthRequestFactory.protectedResourceMetadataUrls(resource, resourceMetadataHint)
        for (candidate in candidates) {
            val document = fetchJson(candidate) ?: continue
            val issuer = document.stringList("authorization_servers")
                .asSequence()
                .mapNotNull { McpOAuthRequestFactory.validateOAuthUrl(it) }
                .firstOrNull()
            if (issuer != null) return issuer
        }
        return McpOAuthRequestFactory.validateOAuthUrl(resource)
            ?: throw McpOAuthException(
                code = McpOAuthErrorCodes.DISCOVERY_FAILED,
                message = "The MCP resource URL is neither a usable OAuth resource identifier nor an authorization server.",
            )
    }

    /**
     * Fetches the first RFC 8414 document for [issuer] that carries both an
     * authorization and a token endpoint over a transport-secure URL.
     *
     * [scopeHint] (from the `WWW-Authenticate` challenge) is used when the
     * document publishes no `scopes_supported`.
     */
    private fun discoverMetadata(
        issuer: String,
        resource: String,
        scopeHint: String,
    ): OAuthServerMetadata {
        for (candidate in McpOAuthRequestFactory.authorizationServerMetadataUrls(issuer)) {
            val document = fetchJson(candidate) ?: continue
            val documentIssuer = document.text("issuer")
                ?.let { McpOAuthRequestFactory.validateOAuthUrl(it) }
                ?: issuer
            if (!sameIssuer(documentIssuer, issuer)) continue
            val authorizationEndpoint = document.text("authorization_endpoint")
                ?.let { McpOAuthRequestFactory.validateOAuthUrl(it) }
                ?: continue
            val tokenEndpoint = document.text("token_endpoint")
                ?.let { McpOAuthRequestFactory.validateOAuthUrl(it) }
                ?: continue
            return OAuthServerMetadata(
                resource = resource,
                issuer = documentIssuer,
                authorizationEndpoint = authorizationEndpoint,
                tokenEndpoint = tokenEndpoint,
                registrationEndpoint = document.text("registration_endpoint")
                    ?.let { McpOAuthRequestFactory.validateOAuthUrl(it) },
                revocationEndpoint = document.text("revocation_endpoint")
                    ?.let { McpOAuthRequestFactory.validateOAuthUrl(it) },
                tokenEndpointAuthMethods = document.stringList("token_endpoint_auth_methods_supported"),
                issParameterSupported = document.flag("authorization_response_iss_parameter_supported") ?: false,
                defaultScope = document.stringList("scopes_supported").joinToString(" ").ifBlank { scopeHint },
            )
        }
        throw McpOAuthException(
            code = McpOAuthErrorCodes.DISCOVERY_FAILED,
            message = "No usable authorization server metadata was found for the MCP resource.",
        )
    }

    /**
     * RFC 7591 registration, or a public client when the server publishes no
     * registration endpoint but does advertise `token_endpoint_auth_method=none`.
     */
    private fun register(metadata: OAuthServerMetadata, redirectUri: String): OAuthClientRegistration {
        val endpoint = metadata.registrationEndpoint
        if (endpoint.isNullOrBlank()) {
            if (!supportsPublicClient(metadata.tokenEndpointAuthMethods)) {
                throw McpOAuthException(
                    code = McpOAuthErrorCodes.REGISTRATION_UNSUPPORTED,
                    message = "The authorization server publishes no registration endpoint " +
                        "and does not advertise the 'none' token endpoint auth method.",
                )
            }
            return OAuthClientRegistration(
                clientId = "",
                tokenEndpointAuthMethod = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE,
            )
        }

        val request = McpOAuthRequestFactory.buildClientRegistrationRequest(
            registrationEndpoint = endpoint,
            redirectUri = redirectUri,
            supportedTokenEndpointAuthMethods = metadata.tokenEndpointAuthMethods,
        )
        val response = try {
            transport.post(request)
        } catch (error: IOException) {
            throw McpOAuthException(
                code = McpOAuthErrorCodes.REGISTRATION_FAILED,
                message = "Dynamic client registration failed before a response was received.",
            ).also { it.initCause(error) }
        }
        if (!response.isSuccess) {
            throw McpOAuthException(
                code = McpOAuthErrorCodes.REGISTRATION_FAILED,
                message = "Dynamic client registration returned HTTP ${response.statusCode}.",
            )
        }
        val document = parseDocument(response.body)
            ?: throw McpOAuthException(
                code = McpOAuthErrorCodes.REGISTRATION_FAILED,
                message = "Dynamic client registration returned an unparsable response.",
            )
        val clientId = document.text("client_id")
            ?: throw McpOAuthException(
                code = McpOAuthErrorCodes.REGISTRATION_FAILED,
                message = "Dynamic client registration returned no client_id.",
            )
        if (clientId.length > McpOAuthConstants.MAX_CLIENT_ID_LENGTH) {
            throw McpOAuthException(
                code = McpOAuthErrorCodes.REGISTRATION_FAILED,
                message = "Dynamic client registration returned an over-long client_id.",
            )
        }
        val clientSecret = document.text("client_secret").orEmpty()
        return OAuthClientRegistration(
            clientId = clientId,
            clientSecret = clientSecret,
            tokenEndpointAuthMethod = McpOAuthRequestFactory.chooseTokenEndpointAuthMethod(
                hasClientSecret = clientSecret.isNotEmpty(),
                supportedTokenEndpointAuthMethods = metadata.tokenEndpointAuthMethods,
            ),
        )
    }

    // ---------------------------------------------------------------------
    // Token responses
    // ---------------------------------------------------------------------

    /**
     * Posts [request], turning a transport failure into a coded
     * [McpOAuthException] so callers only ever handle one exception type.
     */
    private fun postOrFail(request: OAuthRequestDescription, failureCode: String): OAuthHttpResponse =
        try {
            transport.post(request)
        } catch (error: IOException) {
            throw McpOAuthException(
                code = failureCode,
                message = "The token endpoint could not be reached.",
            ).also { it.initCause(error) }
        }

    /**
     * Turns a token-endpoint response into a [TokenSet].
     *
     * Non-2xx responses are parsed as OAuth error documents, so an
     * `invalid_grant` delivered with `400` still counts as terminal. Terminal
     * errors use [terminalFailureCode] with `requiresReauthorization = true`;
     * everything else uses [exchangeFailureCode] and stays retryable. Only the
     * (sanitised) OAuth error code and the HTTP status ever appear in the
     * message — never the body, the code, or a token.
     */
    private fun tokensFrom(
        response: OAuthHttpResponse,
        exchangeFailureCode: String,
        terminalFailureCode: String,
        previous: TokenSet?,
        fallbackScope: String,
        nowSeconds: Long,
    ): TokenSet {
        val parsed = McpOAuthRequestFactory.parseTokenResponse(
            body = response.body,
            nowSeconds = nowSeconds,
            previous = previous,
            fallbackScope = fallbackScope,
        )
        if (!response.isSuccess) {
            val failure = parsed as? OAuthTokenResponse.Failure
            val error = failure?.error.orEmpty()
            val terminal = (failure?.requiresReauthorization == true) || isTerminalOAuthError(error)
            throw McpOAuthException(
                code = if (terminal) terminalFailureCode else exchangeFailureCode,
                message = describeTokenFailure(response.statusCode, error),
                requiresReauthorization = terminal,
            )
        }
        return when (parsed) {
            is OAuthTokenResponse.Success -> parsed.tokenSet
            is OAuthTokenResponse.Failure -> throw McpOAuthException(
                code = if (parsed.requiresReauthorization) terminalFailureCode else exchangeFailureCode,
                message = describeTokenFailure(response.statusCode, parsed.error),
                requiresReauthorization = parsed.requiresReauthorization,
            )
        }
    }

    /**
     * `"The OAuth token endpoint returned HTTP 500 (error=invalid_grant)."` —
     * the error code is restricted to characters an OAuth error may contain and
     * capped, so no response content beyond the code can leak through.
     */
    private fun describeTokenFailure(statusCode: Int, error: String): String {
        val sanitised = error
            .filter { it.isLetterOrDigit() || it == '_' || it == '.' || it == '-' }
            .take(MAX_ERROR_CODE_LENGTH)
        return if (sanitised.isEmpty()) {
            "The OAuth token endpoint returned HTTP $statusCode."
        } else {
            "The OAuth token endpoint returned HTTP $statusCode (error=$sanitised)."
        }
    }

    // ---------------------------------------------------------------------
    // HTTP + JSON helpers
    // ---------------------------------------------------------------------

    private fun fetchJson(url: String): JSONObject? {
        val response = try {
            transport.get(url, mapOf("Accept" to McpOAuthConstants.CONTENT_TYPE_JSON))
        } catch (_: IOException) {
            return null
        }
        if (!response.isSuccess) return null
        return parseDocument(response.body)
    }

    private fun parseDocument(body: String): JSONObject? {
        if (body.isEmpty() || body.length > McpOAuthConstants.MAX_TOKEN_LENGTH) return null
        return runCatching { JSONObject(body) }.getOrNull()
    }

    /** Only real JSON strings count; JSON null, numbers, objects and arrays are absent. */
    private fun JSONObject.text(key: String): String? =
        (opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

    private fun JSONObject.stringList(key: String): List<String> {
        val array = optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            (array.opt(index) as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    private fun JSONObject.flag(key: String): Boolean? = opt(key) as? Boolean

    // ---------------------------------------------------------------------
    // Challenge / bookkeeping helpers
    // ---------------------------------------------------------------------

    /**
     * Reads one `WWW-Authenticate` Bearer parameter. A non-Bearer challenge
     * contributes nothing, and a value longer than a token is ignored before any
     * pattern matching so a hostile header cannot force large allocations.
     */
    private fun challengeParameter(headerValue: String?, pattern: Regex): String? {
        val header = headerValue?.trim().orEmpty()
        if (header.isEmpty() || header.length > McpOAuthConstants.MAX_TOKEN_LENGTH) return null
        val scheme = header.takeWhile { !it.isWhitespace() && it != ',' }
        if (!scheme.equals(McpOAuthConstants.TOKEN_TYPE_BEARER, ignoreCase = true)) return null
        val match = pattern.find(header) ?: return null
        return match.groupValues[1].ifEmpty { match.groupValues[2] }.trim().takeIf { it.isNotEmpty() }
    }

    private fun sameIssuer(candidate: String, expected: String): Boolean =
        candidate.trimEnd('/').equals(expected.trimEnd('/'), ignoreCase = true)

    private fun supportsPublicClient(methods: List<String>): Boolean =
        methods.any {
            it.trim().equals(McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE, ignoreCase = true)
        }

    private fun rememberPending(pending: PendingAuthorization) {
        pendingByState[pending.state] = pending
        pendingOrder.add(pending.state)
        while (pendingByState.size > MAX_PENDING_AUTHORIZATIONS) {
            val oldest = pendingOrder.poll() ?: break
            pendingByState.remove(oldest)
        }
        // Finished flows leave stale order entries behind; compact them once the
        // queue is clearly larger than the live set so it cannot grow forever.
        if (pendingOrder.size > MAX_PENDING_AUTHORIZATIONS * COMPACTION_FACTOR) {
            val live = pendingByState.keys.toHashSet()
            val survivors = ArrayDeque<String>(live.size)
            pendingOrder.forEach { state -> if (state in live) survivors.addLast(state) }
            pendingOrder.clear()
            pendingOrder.addAll(survivors)
        }
    }

    private fun constantTimeEquals(candidate: String, expected: String): Boolean =
        MessageDigest.isEqual(
            candidate.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8),
        )

    private companion object {
        /** Insertion-ordered cap on concurrent unfinished authorizations. */
        const val MAX_PENDING_AUTHORIZATIONS = 8

        /** Compact the order queue once it is this many times the live cap. */
        const val COMPACTION_FACTOR = 4

        const val MAX_ERROR_CODE_LENGTH = 64

        private const val QUOTED_OR_BARE = "(?:\"([^\"]*)\"|([^\\s,]+))"

        val RESOURCE_METADATA = Regex(
            "(?i)resource_metadata\\s*=\\s*$QUOTED_OR_BARE",
        )
        val SCOPE = Regex(
            "(?i)(?:^|[\\s,])scope\\s*=\\s*$QUOTED_OR_BARE",
        )
    }
}
