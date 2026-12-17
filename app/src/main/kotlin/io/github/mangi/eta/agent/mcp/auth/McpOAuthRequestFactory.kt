package io.github.mangi.eta.agent.mcp.auth

import java.net.URI
import java.net.URISyntaxException
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Pure builders for the OAuth 2.1 requests used by remote MCP servers.
 *
 * Endpoint discovery is intentionally left to the caller: [OAuthServerMetadata]
 * already carries the resolved authorization/token/registration endpoints and
 * the canonical RFC 8707 resource. The helpers at the bottom only describe the
 * upstream discovery URLs and validation rules.
 */
internal object McpOAuthRequestFactory {
    private const val HTTP_METHOD_POST = "POST"
    private const val HEX_DIGITS = "0123456789ABCDEF"

    // ---------------------------------------------------------------------
    // Authorization request (RFC 6749 + RFC 7636 + RFC 8707)
    // ---------------------------------------------------------------------

    fun buildAuthorizationUrl(
        authorizationEndpoint: String,
        clientId: String,
        redirectUri: String,
        state: String,
        codeChallenge: String,
        resource: String,
        scope: String = "",
        codeChallengeMethod: String = McpOAuthConstants.CODE_CHALLENGE_METHOD_S256,
    ): String {
        val parameters = linkedMapOf(
            "response_type" to McpOAuthConstants.RESPONSE_TYPE_CODE,
            "client_id" to clientId,
            "redirect_uri" to redirectUri,
            "state" to state,
            "code_challenge" to codeChallenge,
            "code_challenge_method" to codeChallengeMethod,
            "resource" to resource,
        )
        if (scope.isNotBlank()) {
            parameters["scope"] = scope
        }
        return appendQueryParameters(authorizationEndpoint, parameters)
    }

    fun buildAuthorizationUrl(
        metadata: OAuthServerMetadata,
        clientId: String,
        redirectUri: String,
        state: String,
        codeChallenge: String,
        scope: String = metadata.defaultScope,
    ): String = buildAuthorizationUrl(
        authorizationEndpoint = metadata.authorizationEndpoint,
        clientId = clientId,
        redirectUri = redirectUri,
        state = state,
        codeChallenge = codeChallenge,
        resource = metadata.resource,
        scope = scope,
    )

    // ---------------------------------------------------------------------
    // Token exchange / refresh (RFC 6749 section 4.1.3 and 6)
    // ---------------------------------------------------------------------

    fun buildTokenExchangeForm(
        code: String,
        redirectUri: String,
        codeVerifier: String,
        resource: String,
        clientId: String = "",
        clientSecret: String = "",
        tokenEndpointAuthMethod: String = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE,
    ): LinkedHashMap<String, String> {
        val form = linkedMapOf(
            "grant_type" to McpOAuthConstants.GRANT_TYPE_AUTHORIZATION_CODE,
            "code" to code,
            "redirect_uri" to redirectUri,
            "code_verifier" to codeVerifier,
            "resource" to resource,
        )
        appendClientAuthentication(
            form = form,
            clientId = clientId,
            clientSecret = clientSecret,
            tokenEndpointAuthMethod = tokenEndpointAuthMethod,
        )
        return form
    }

    fun buildRefreshTokenForm(
        refreshToken: String,
        resource: String = "",
        clientId: String = "",
        clientSecret: String = "",
        tokenEndpointAuthMethod: String = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE,
    ): LinkedHashMap<String, String> {
        val form = linkedMapOf(
            "grant_type" to McpOAuthConstants.GRANT_TYPE_REFRESH_TOKEN,
            "refresh_token" to refreshToken,
        )
        if (resource.isNotBlank()) {
            form["resource"] = resource
        }
        appendClientAuthentication(
            form = form,
            clientId = clientId,
            clientSecret = clientSecret,
            tokenEndpointAuthMethod = tokenEndpointAuthMethod,
        )
        return form
    }

    fun buildTokenExchangeRequest(
        tokenEndpoint: String,
        code: String,
        redirectUri: String,
        codeVerifier: String,
        resource: String,
        clientId: String = "",
        clientSecret: String = "",
        tokenEndpointAuthMethod: String = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE,
    ): OAuthRequestDescription {
        val headers = linkedMapOf(
            "Content-Type" to McpOAuthConstants.CONTENT_TYPE_FORM,
            "Accept" to McpOAuthConstants.CONTENT_TYPE_JSON,
        )
        headers.putAll(
            buildClientAuthenticationHeaders(
                clientId = clientId,
                clientSecret = clientSecret,
                tokenEndpointAuthMethod = tokenEndpointAuthMethod,
            ),
        )
        return OAuthRequestDescription(
            method = HTTP_METHOD_POST,
            url = tokenEndpoint,
            headers = headers,
            formParameters = buildTokenExchangeForm(
                code = code,
                redirectUri = redirectUri,
                codeVerifier = codeVerifier,
                resource = resource,
                clientId = clientId,
                clientSecret = clientSecret,
                tokenEndpointAuthMethod = tokenEndpointAuthMethod,
            ),
        )
    }

    fun buildRefreshTokenRequest(
        tokenEndpoint: String,
        refreshToken: String,
        resource: String = "",
        clientId: String = "",
        clientSecret: String = "",
        tokenEndpointAuthMethod: String = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE,
    ): OAuthRequestDescription {
        val headers = linkedMapOf(
            "Content-Type" to McpOAuthConstants.CONTENT_TYPE_FORM,
            "Accept" to McpOAuthConstants.CONTENT_TYPE_JSON,
        )
        headers.putAll(
            buildClientAuthenticationHeaders(
                clientId = clientId,
                clientSecret = clientSecret,
                tokenEndpointAuthMethod = tokenEndpointAuthMethod,
            ),
        )
        return OAuthRequestDescription(
            method = HTTP_METHOD_POST,
            url = tokenEndpoint,
            headers = headers,
            formParameters = buildRefreshTokenForm(
                refreshToken = refreshToken,
                resource = resource,
                clientId = clientId,
                clientSecret = clientSecret,
                tokenEndpointAuthMethod = tokenEndpointAuthMethod,
            ),
        )
    }

    fun buildClientAuthenticationHeaders(
        clientId: String,
        clientSecret: String,
        tokenEndpointAuthMethod: String,
    ): Map<String, String> {
        if (
            tokenEndpointAuthMethod !=
            McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC ||
            clientSecret.isEmpty()
        ) {
            return emptyMap()
        }
        return mapOf(
            "Authorization" to buildBasicAuthorizationHeader(clientId, clientSecret),
        )
    }

    fun buildBasicAuthorizationHeader(clientId: String, clientSecret: String): String {
        val encoded = Base64.getEncoder().encodeToString(
            "$clientId:$clientSecret".toByteArray(StandardCharsets.UTF_8),
        )
        return "Basic $encoded"
    }

    // ---------------------------------------------------------------------
    // Dynamic client registration (RFC 7591)
    // ---------------------------------------------------------------------

    fun buildClientRegistrationBody(
        redirectUri: String,
        supportedTokenEndpointAuthMethods: List<String> = emptyList(),
    ): String {
        val tokenEndpointAuthMethod = preferredRegistrationTokenEndpointAuthMethod(
            supportedTokenEndpointAuthMethods,
        )
        return buildJsonObject {
            put("client_name", McpOAuthConstants.CLIENT_NAME)
            putJsonArray("redirect_uris") {
                add(redirectUri)
            }
            putJsonArray("grant_types") {
                add(McpOAuthConstants.GRANT_TYPE_AUTHORIZATION_CODE)
                add(McpOAuthConstants.GRANT_TYPE_REFRESH_TOKEN)
            }
            putJsonArray("response_types") {
                add(McpOAuthConstants.RESPONSE_TYPE_CODE)
            }
            put("token_endpoint_auth_method", tokenEndpointAuthMethod)
        }.toString()
    }

    fun buildClientRegistrationRequest(
        registrationEndpoint: String,
        redirectUri: String,
        supportedTokenEndpointAuthMethods: List<String> = emptyList(),
    ): OAuthRequestDescription = OAuthRequestDescription(
        method = HTTP_METHOD_POST,
        url = registrationEndpoint,
        headers = mapOf(
            "Content-Type" to McpOAuthConstants.CONTENT_TYPE_JSON,
            "Accept" to McpOAuthConstants.CONTENT_TYPE_JSON,
        ),
        jsonBody = buildClientRegistrationBody(
            redirectUri = redirectUri,
            supportedTokenEndpointAuthMethods = supportedTokenEndpointAuthMethods,
        ),
    )

    fun preferredRegistrationTokenEndpointAuthMethod(
        supportedTokenEndpointAuthMethods: List<String>,
    ): String {
        val supported = normalizeAuthMethods(supportedTokenEndpointAuthMethods)
        return if (
            supported.isEmpty() ||
            McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE in supported
        ) {
            McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE
        } else {
            supported.first()
        }
    }

    fun chooseTokenEndpointAuthMethod(
        hasClientSecret: Boolean,
        supportedTokenEndpointAuthMethods: List<String>,
    ): String {
        if (!hasClientSecret) {
            return McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE
        }
        val supported = normalizeAuthMethods(supportedTokenEndpointAuthMethods)
        return when {
            supported.isEmpty() -> McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC
            McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC in supported ->
                McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC
            McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_POST in supported ->
                McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_POST
            else -> supported.first()
        }
    }

    private fun normalizeAuthMethods(methods: List<String>): List<String> =
        methods.map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .distinct()

    // ---------------------------------------------------------------------
    // Token response parsing
    // ---------------------------------------------------------------------

    fun parseTokenResponse(
        body: String,
        nowSeconds: Long,
        previous: TokenSet? = null,
        fallbackScope: String = "",
    ): OAuthTokenResponse {
        val json = parseJsonObject(body)
            ?: return OAuthTokenResponse.Failure(
                error = McpOAuthErrorCodes.INVALID_TOKEN,
                errorDescription = "Token endpoint returned invalid JSON.",
            )

        val oauthError = json.stringValue("error")?.trim().orEmpty()
        if (oauthError.isNotEmpty()) {
            return OAuthTokenResponse.Failure(
                error = oauthError,
                errorDescription = json.stringValue("error_description")?.trim().orEmpty(),
                requiresReauthorization = isTerminalOAuthError(oauthError),
            )
        }

        val accessToken = json.stringValue("access_token")
            ?.trim()
            ?.takeIf {
                it.isNotEmpty() &&
                    it != "null" &&
                    it.length <= McpOAuthConstants.MAX_TOKEN_LENGTH
            }
            ?: return OAuthTokenResponse.Failure(
                error = McpOAuthErrorCodes.INVALID_TOKEN,
                errorDescription = "Token endpoint response did not contain a usable access_token.",
            )

        val tokenType = json.stringValue("token_type")?.trim()
        if (
            !tokenType.isNullOrEmpty() &&
            !tokenType.equals(McpOAuthConstants.TOKEN_TYPE_BEARER, ignoreCase = true)
        ) {
            return OAuthTokenResponse.Failure(
                error = McpOAuthErrorCodes.INVALID_TOKEN,
                errorDescription = "Token endpoint returned an unsupported token_type.",
            )
        }

        val expiresIn = json.longValue("expires_in")
        val expiresAtEpochSeconds = expiresIn
            ?.takeIf { it in 1L..McpOAuthConstants.MAX_EXPIRES_IN_SECONDS }
            ?.let { nowSeconds + it }

        val refreshToken = json.stringValue("refresh_token")
            ?.trim()
            ?.takeIf {
                it.isNotEmpty() &&
                    it != "null" &&
                    it.length <= McpOAuthConstants.MAX_TOKEN_LENGTH
            }
            ?: previous?.refreshToken.orEmpty()

        val responseScope = json.stringValue("scope")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != "null" }
        val scope = responseScope
            ?: previous?.scope?.takeIf { it.isNotBlank() }
            ?: fallbackScope

        return OAuthTokenResponse.Success(
            TokenSet(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAtEpochSeconds = expiresAtEpochSeconds,
                tokenType = McpOAuthConstants.TOKEN_TYPE_BEARER,
                scope = scope,
            ),
        )
    }

    private fun parseJsonObject(body: String): JsonObject? =
        try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        }

    private fun JsonObject.stringValue(key: String): String? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        if (primitive is JsonNull) return null
        return primitive.content
    }

    private fun JsonObject.longValue(key: String): Long? {
        val raw = stringValue(key)?.trim() ?: return null
        raw.toLongOrNull()?.let { return it }
        val number = raw.toDoubleOrNull() ?: return null
        if (!number.isFinite() || number < Long.MIN_VALUE || number > Long.MAX_VALUE) {
            return null
        }
        return number.toLong()
    }

    // ---------------------------------------------------------------------
    // Form / query encoding
    // ---------------------------------------------------------------------

    /**
     * Encodes a form body using UTF-8 percent-encoding. Non-ASCII values and
     * every RFC 3986 reserved character are escaped, so callers that cannot use
     * a URL/form builder can still send an unambiguous payload.
     */
    fun encodeFormBody(parameters: Map<String, String>): String =
        parameters.entries.joinToString("&") { (name, value) ->
            "${percentEncode(name)}=${percentEncode(value)}"
        }

    private fun appendQueryParameters(
        endpoint: String,
        parameters: Map<String, String>,
    ): String {
        val fragmentIndex = endpoint.indexOf('#')
        val base = if (fragmentIndex >= 0) endpoint.substring(0, fragmentIndex) else endpoint
        val fragment = if (fragmentIndex >= 0) endpoint.substring(fragmentIndex) else ""
        val separator = when {
            '?' !in base -> "?"
            base.endsWith("?") || base.endsWith("&") -> ""
            else -> "&"
        }
        val query = encodeFormBody(parameters)
        return base + separator + query + fragment
    }

    private fun percentEncode(value: String): String {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        return buildString(bytes.size) {
            for (byte in bytes) {
                val code = byte.toInt() and 0xFF
                val character = code.toChar()
                if (character.isUnreserved()) {
                    append(character)
                } else {
                    append('%')
                    append(HEX_DIGITS[code ushr 4])
                    append(HEX_DIGITS[code and 0x0F])
                }
            }
        }
    }

    private fun Char.isUnreserved(): Boolean =
        this in 'A'..'Z' ||
            this in 'a'..'z' ||
            this in '0'..'9' ||
            this == '-' ||
            this == '.' ||
            this == '_' ||
            this == '~'

    private fun appendClientAuthentication(
        form: MutableMap<String, String>,
        clientId: String,
        clientSecret: String,
        tokenEndpointAuthMethod: String,
    ) {
        if (clientId.isEmpty() && clientSecret.isEmpty()) {
            return
        }
        val usesBasic = tokenEndpointAuthMethod ==
            McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC &&
            clientSecret.isNotEmpty()
        if (usesBasic) {
            return
        }
        form["client_id"] = clientId
        if (clientSecret.isNotEmpty()) {
            form["client_secret"] = clientSecret
        }
    }

    // ---------------------------------------------------------------------
    // Discovery URL helpers (RFC 9728 / RFC 8414)
    // ---------------------------------------------------------------------

    fun canonicalResourceUrl(serverUrl: String): String =
        serverUrl.trim().substringBefore('#')

    fun protectedResourceMetadataUrls(
        serverUrl: String,
        resourceMetadataUrl: String? = null,
    ): List<String> {
        val urls = linkedSetOf<String>()
        resourceMetadataUrl?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(urls::add)
        val uri = parseSecureHttpUri(serverUrl) ?: return urls.toList()
        val origin = originFromUri(uri)
        val path = normalizedPath(uri)
        if (path.isNotEmpty()) {
            urls.add("$origin/.well-known/oauth-protected-resource$path")
        }
        urls.add("$origin/.well-known/oauth-protected-resource")
        return urls.toList()
    }

    fun authorizationServerMetadataUrls(issuer: String): List<String> {
        val urls = linkedSetOf<String>()
        val uri = parseSecureHttpUri(issuer) ?: return emptyList()
        val origin = originFromUri(uri)
        val path = normalizedPath(uri)
        if (path.isNotEmpty()) {
            urls.add("$origin/.well-known/oauth-authorization-server$path")
            urls.add("$origin/.well-known/openid-configuration$path")
            urls.add("$origin$path/.well-known/openid-configuration")
        } else {
            urls.add("$origin/.well-known/oauth-authorization-server")
            urls.add("$origin/.well-known/openid-configuration")
        }
        return urls.toList()
    }

    /**
     * Returns the trimmed URL when it is a usable OAuth endpoint, otherwise
     * null. HTTPS is required except for loopback HTTP. Credentials and
     * fragments are rejected. The original spelling is preserved so an issuer
     * comparison is not disturbed by URL normalisation.
     */
    fun validateOAuthUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        return if (parseSecureHttpUri(trimmed) == null) null else trimmed
    }

    fun endpointOrigin(rawUrl: String): String? =
        parseSecureHttpUri(rawUrl)?.let(::originFromUri)

    private fun parseSecureHttpUri(rawUrl: String): URI? {
        val uri = try {
            URI(rawUrl.trim())
        } catch (_: URISyntaxException) {
            return null
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host ?: return null
        if (uri.userInfo != null || uri.rawFragment != null) return null
        if (scheme == "http" && !isLoopbackHost(host)) return null
        return uri
    }

    private fun originFromUri(uri: URI): String {
        val scheme = uri.scheme.lowercase(Locale.ROOT)
        val rawHost = uri.host
        val host = if (rawHost.contains(':') && !rawHost.startsWith("[")) {
            "[$rawHost]"
        } else {
            rawHost
        }
        val port = uri.port
        val usesDefaultPort =
            port == -1 || (scheme == "https" && port == 443) || (scheme == "http" && port == 80)
        return if (usesDefaultPort) "$scheme://$host" else "$scheme://$host:$port"
    }

    private fun normalizedPath(uri: URI): String {
        val path = uri.rawPath.orEmpty()
        return if (path.isEmpty() || path == "/") "" else path.trimEnd('/')
    }

    private fun isLoopbackHost(host: String): Boolean {
        val normalized = host.removePrefix("[").removeSuffix("]").lowercase(Locale.ROOT)
        return normalized == "localhost" ||
            normalized == "::1" ||
            normalized == "0:0:0:0:0:0:0:1" ||
            isLoopbackIpv4(normalized)
    }

    /**
     * 只认完整的 127.0.0.0/8 四段地址，`127.0.0.1.evil.com` 这类前缀攻击不再算 loopback。
     */
    private fun isLoopbackIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { part ->
            if (part.isEmpty() || part.length > 3 || part.any { !it.isDigit() }) return false
            part.toInt()
        }
        if (octets.any { it !in 0..255 }) return false
        return octets[0] == 127
    }
}

/**
 * Returns true when [token] is expired, or will expire within [skewSeconds].
 *
 * A token without an expiry is treated as non-expiring, matching v4.0.2's
 * optional `expires_in` handling. The comparison is inclusive: a token whose
 * deadline equals `nowSeconds + skewSeconds` is already considered stale.
 */
internal fun isExpired(
    token: TokenSet,
    nowSeconds: Long,
    skewSeconds: Long = McpOAuthConstants.DEFAULT_EXPIRY_SKEW_SECONDS,
): Boolean {
    val expiresAt = token.expiresAtEpochSeconds ?: return false
    return expiresAt <= nowSeconds + skewSeconds
}
