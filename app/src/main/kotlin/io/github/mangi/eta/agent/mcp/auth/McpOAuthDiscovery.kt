package io.github.mangi.eta.agent.mcp.auth

import java.util.Locale
import org.json.JSONException
import org.json.JSONObject

/**
 * Discovery parsing for remote MCP servers protected by OAuth 2.1.
 *
 * A remote MCP endpoint answers an unauthenticated request with `401` plus a
 * `WWW-Authenticate: Bearer ...` challenge (RFC 6750). That challenge may carry
 * the RFC 9728 `resource_metadata` URL of a protected resource metadata
 * document, which in turn names the authorization servers whose RFC 8414
 * metadata supplies the authorization, token and registration endpoints.
 *
 * This object only parses and merges documents that the caller already
 * fetched: it performs no I/O and stays independent from Android, so every rule
 * here can be unit-tested on a plain JVM. The fetch order lives with the
 * caller, using [McpOAuthRequestFactory.protectedResourceMetadataUrls] and
 * [McpOAuthRequestFactory.authorizationServerMetadataUrls].
 *
 * Every URL that survives into an [OAuthServerMetadata] has passed
 * [McpOAuthRequestFactory.validateOAuthUrl]: HTTPS is required except for
 * loopback HTTP (`127.0.0.1`, `localhost`, `::1`). Documents larger than
 * [McpOAuthConstants.MAX_TOKEN_LENGTH] are rejected before parsing so a hostile
 * server cannot force a large allocation.
 */

internal data class ProtectedResourceMetadata(
    val resource: String,
    val authorizationServers: List<String>,
    val scopesSupported: List<String> = emptyList(),
)

/**
 * Parsed `WWW-Authenticate: Bearer ...` challenge.
 *
 * A null return from [McpOAuthDiscovery.parseWwwAuthenticate] means "this header
 * carries no Bearer challenge"; a non-null instance with null [resourceMetadataUrl]
 * and null [scope] still means the server demanded a bearer token but published
 * no discovery hint, which is legal (RFC 6750 allows a bare `Bearer`).
 */
internal data class BearerChallenge(
    val resourceMetadataUrl: String?,
    val scope: String?,
    val error: String? = null,
    val errorDescription: String? = null,
)

internal object McpOAuthDiscovery {
    /** Terminates the auth-scheme token; ',' is tolerated for sloppy servers. */
    private val SCHEME_SEPARATORS = charArrayOf(' ', '\t', ',')

    // ---------------------------------------------------------------------
    // WWW-Authenticate (RFC 6750 section 3 + RFC 9728 section 5.1)
    // ---------------------------------------------------------------------

    /**
     * Parses the first Bearer challenge of [headerValue].
     *
     * Attribute values may be quoted (`scope="mcp read"`), escaped
     * (`error_description="bad \"token\""`) or bare tokens
     * (`resource_metadata=https://...`). Attribute names and the scheme are
     * matched case-insensitively. Returns null when the value is null, blank,
     * or belongs to another scheme, so a `Basic` challenge never starts an
     * OAuth flow.
     */
    fun parseWwwAuthenticate(headerValue: String?): BearerChallenge? {
        val header = headerValue?.trim().orEmpty()
        if (header.isEmpty()) return null
        if (header.length > McpOAuthConstants.MAX_TOKEN_LENGTH) {
            throw invalidMetadata(
                "WWW-Authenticate challenge exceeds " +
                    "${McpOAuthConstants.MAX_TOKEN_LENGTH} characters.",
            )
        }
        var schemeEnd = 0
        while (schemeEnd < header.length && header[schemeEnd] !in SCHEME_SEPARATORS) {
            schemeEnd++
        }
        val scheme = header.substring(0, schemeEnd)
        if (!scheme.equals(McpOAuthConstants.TOKEN_TYPE_BEARER, ignoreCase = true)) {
            return null
        }
        val parameters = parseAuthParameters(
            if (schemeEnd < header.length) header.substring(schemeEnd + 1) else "",
        )
        return BearerChallenge(
            resourceMetadataUrl = parameters["resource_metadata"]
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            scope = parameters["scope"]?.trim()?.takeIf { it.isNotEmpty() },
            error = parameters["error"]?.trim()?.takeIf { it.isNotEmpty() },
            errorDescription = parameters["error_description"]
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
        )
    }

    /**
     * Splits `name=value` pairs separated by commas (and tolerates whitespace
     * separators). Commas inside a quoted value stay part of that value, which
     * matters because `error_description` and multi-scope values commonly carry
     * them.
     */
    private fun parseAuthParameters(raw: String): Map<String, String> {
        val parameters = linkedMapOf<String, String>()
        var index = 0
        while (index < raw.length) {
            while (index < raw.length && (raw[index] == ',' || raw[index].isWhitespace())) {
                index++
            }
            if (index >= raw.length) break
            val nameStart = index
            while (index < raw.length && raw[index] != '=' && raw[index] != ',') {
                index++
            }
            val name = raw.substring(nameStart, index).trim()
            if (index >= raw.length || raw[index] != '=') {
                if (index < raw.length) index++
                continue
            }
            index++ // consume '='
            // RFC 7235 allows whitespace around '='; tolerate it before the value.
            while (index < raw.length && raw[index].isWhitespace()) {
                index++
            }
            val value: String
            if (index < raw.length && raw[index] == '"') {
                index++
                val builder = StringBuilder()
                while (index < raw.length) {
                    val character = raw[index]
                    when {
                        character == '\\' && index + 1 < raw.length -> {
                            builder.append(raw[index + 1])
                            index += 2
                        }
                        character == '"' -> {
                            index++
                            break
                        }
                        else -> {
                            builder.append(character)
                            index++
                        }
                    }
                }
                value = builder.toString()
            } else {
                val valueStart = index
                while (index < raw.length && raw[index] != ',' && !raw[index].isWhitespace()) {
                    index++
                }
                value = raw.substring(valueStart, index).trim()
            }
            if (name.isNotEmpty()) {
                parameters[name.lowercase(Locale.ROOT)] = value
            }
        }
        return parameters
    }

    // ---------------------------------------------------------------------
    // RFC 9728 protected resource metadata
    // ---------------------------------------------------------------------

    /**
     * Parses an RFC 9728 document.
     *
     * `resource` must be a usable absolute URL and `authorization_servers` must
     * contribute at least one usable issuer; entries that fail
     * [McpOAuthRequestFactory.validateOAuthUrl] are dropped rather than
     * poisoning the whole document. A malformed or empty body raises
     * [McpOAuthErrorCodes.DISCOVERY_FAILED]; a well-formed document with
     * unusable fields raises [McpOAuthErrorCodes.INVALID_METADATA].
     */
    fun parseProtectedResourceMetadata(json: String): ProtectedResourceMetadata {
        val document = metadataObject(json, "Protected resource metadata")
        val resource = document.stringField("resource")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(McpOAuthRequestFactory::validateOAuthUrl)
            ?: throw invalidMetadata(
                "Protected resource metadata has no valid resource identifier.",
            )
        val authorizationServers = document.stringList("authorization_servers")
            .mapNotNull(McpOAuthRequestFactory::validateOAuthUrl)
            .distinct()
        if (authorizationServers.isEmpty()) {
            throw invalidMetadata(
                "Protected resource metadata declares no usable authorization_servers entry.",
            )
        }
        return ProtectedResourceMetadata(
            resource = resource,
            authorizationServers = authorizationServers,
            scopesSupported = document.stringList("scopes_supported"),
        )
    }

    // ---------------------------------------------------------------------
    // RFC 8414 authorization server metadata
    // ---------------------------------------------------------------------

    /**
     * Parses an RFC 8414 / OpenID Provider metadata document.
     *
     * `authorization_endpoint` and `token_endpoint` are mandatory. `issuer`
     * should be present; when it is absent or not a usable URL, [fallbackIssuer]
     * (normally the issuer that was queried) is used instead. Optional
     * endpoints that fail URL validation are dropped, which degrades dynamic
     * registration to "unsupported" instead of breaking the flow.
     *
     * The returned [OAuthServerMetadata.resource] is empty because this
     * document does not carry the RFC 8707 resource; [resolve] fills it in.
     */
    fun parseAuthorizationServerMetadata(
        json: String,
        fallbackIssuer: String,
    ): OAuthServerMetadata {
        val document = metadataObject(json, "Authorization server metadata")
        val declaredIssuer = document.stringField("issuer")?.trim()?.takeIf { it.isNotEmpty() }
        val issuer = declaredIssuer?.let(McpOAuthRequestFactory::validateOAuthUrl)
            ?: fallbackIssuer.trim()
                .takeIf { it.isNotEmpty() }
                ?.let(McpOAuthRequestFactory::validateOAuthUrl)
            ?: throw invalidMetadata("Authorization server metadata has no valid issuer.")
        val authorizationEndpoint = requiredEndpoint(document, "authorization_endpoint")
        val tokenEndpoint = requiredEndpoint(document, "token_endpoint")
        val tokenEndpointAuthMethods = document
            .stringList("token_endpoint_auth_methods_supported")
            .map { it.lowercase(Locale.ROOT) }
            .distinct()
            .ifEmpty { listOf(McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE) }
        val scopesSupported = document.stringList("scopes_supported")
        return OAuthServerMetadata(
            resource = "",
            issuer = issuer,
            authorizationEndpoint = authorizationEndpoint,
            tokenEndpoint = tokenEndpoint,
            registrationEndpoint = optionalEndpoint(document, "registration_endpoint"),
            revocationEndpoint = optionalEndpoint(document, "revocation_endpoint"),
            tokenEndpointAuthMethods = tokenEndpointAuthMethods,
            issParameterSupported = document.booleanField(
                "authorization_response_iss_parameter_supported",
            ),
            defaultScope = scopesSupported.firstOrNull().orEmpty(),
        )
    }

    // ---------------------------------------------------------------------
    // Merge into the metadata consumed by McpOAuthRequestFactory
    // ---------------------------------------------------------------------

    /**
     * Builds the final [OAuthServerMetadata] from the 401 challenge and the two
     * discovery documents.
     *
     * - `resource` prefers the RFC 9728 `resource` identifier and otherwise
     *   falls back to [resourceUrl] with its fragment and padding removed.
     * - `issuer` always comes from the authorization server document (or from
     *   the first protected-resource authorization server as its fallback).
     * - `defaultScope` prefers the scope the resource asked for in the
     *   challenge, then the authorization server's first `scopes_supported`
     *   entry, then [fallbackScope]. The challenge wins because it states the
     *   scope this particular MCP request needs; `scopes_supported.first()` is
     *   only a hint.
     *
     * [authorizationServerJson] is mandatory: without it there is no endpoint
     * to send the user to, so a missing document raises
     * [McpOAuthErrorCodes.DISCOVERY_FAILED]. A non-Bearer [challengeHeader] is
     * ignored rather than treated as an error.
     */
    fun resolve(
        resourceUrl: String,
        challengeHeader: String?,
        protectedResourceJson: String?,
        authorizationServerJson: String?,
        fallbackScope: String = "",
    ): OAuthServerMetadata {
        val challenge = parseWwwAuthenticate(challengeHeader)
        val protectedResource = protectedResourceJson
            ?.takeIf { it.isNotBlank() }
            ?.let { parseProtectedResourceMetadata(it) }
        val resource = protectedResource?.resource
            ?: McpOAuthRequestFactory.canonicalResourceUrl(resourceUrl)
                .trim()
                .takeIf { it.isNotEmpty() }
            ?: throw discoveryFailed(
                "No protected resource identifier is available for OAuth discovery.",
            )
        val authorizationServerDocument = authorizationServerJson
            ?.takeIf { it.isNotBlank() }
            ?: throw discoveryFailed(
                "Authorization server metadata is required to complete discovery.",
            )
        val metadata = parseAuthorizationServerMetadata(
            json = authorizationServerDocument,
            fallbackIssuer = protectedResource?.authorizationServers?.firstOrNull().orEmpty(),
        )
        val challengeScope = challenge?.scope?.takeIf { it.isNotBlank() }
        return metadata.copy(
            resource = resource,
            defaultScope = challengeScope
                ?: metadata.defaultScope.takeIf { it.isNotBlank() }
                ?: fallbackScope.trim(),
        )
    }

    // ---------------------------------------------------------------------
    // JSON helpers
    // ---------------------------------------------------------------------

    private fun metadataObject(json: String, label: String): JSONObject {
        if (json.length > McpOAuthConstants.MAX_TOKEN_LENGTH) {
            throw invalidMetadata(
                "$label exceeds ${McpOAuthConstants.MAX_TOKEN_LENGTH} characters.",
            )
        }
        if (json.isBlank()) {
            throw discoveryFailed("$label document is empty.")
        }
        return try {
            JSONObject(json)
        } catch (_: JSONException) {
            throw discoveryFailed("$label document is not a JSON object.")
        }
    }

    private fun requiredEndpoint(document: JSONObject, key: String): String =
        document.stringField(key)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(McpOAuthRequestFactory::validateOAuthUrl)
            ?: throw invalidMetadata(
                "Authorization server metadata has no usable $key.",
            )

    private fun optionalEndpoint(document: JSONObject, key: String): String? =
        document.stringField(key)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(McpOAuthRequestFactory::validateOAuthUrl)

    private fun JSONObject.stringField(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return when (val value = opt(key)) {
            is String -> value
            is CharSequence -> value.toString()
            else -> null
        }
    }

    private fun JSONObject.booleanField(key: String): Boolean =
        has(key) && !isNull(key) && optBoolean(key, false)

    /**
     * Reads a JSON array of strings, trimming and dropping blanks and
     * duplicates while preserving order. A missing or non-array value yields an
     * empty list; org.json never coerces elements into strings here.
     */
    private fun JSONObject.stringList(key: String): List<String> {
        val array = optJSONArray(key) ?: return emptyList()
        val values = ArrayList<String>(array.length())
        for (index in 0 until array.length()) {
            val element = array.opt(index)
            if (element !is String) continue
            val trimmed = element.trim()
            if (trimmed.isNotEmpty()) values.add(trimmed)
        }
        return values.distinct()
    }

    private fun invalidMetadata(message: String): McpOAuthException =
        McpOAuthException(code = McpOAuthErrorCodes.INVALID_METADATA, message = message)

    private fun discoveryFailed(message: String): McpOAuthException =
        McpOAuthException(code = McpOAuthErrorCodes.DISCOVERY_FAILED, message = message)
}
