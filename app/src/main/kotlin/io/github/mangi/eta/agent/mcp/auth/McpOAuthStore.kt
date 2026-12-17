package io.github.mangi.eta.agent.mcp.auth

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import org.json.JSONObject

/**
 * Everything needed to present *and* renew one remote MCP OAuth 2.1 session.
 *
 * The token fields mirror [TokenSet]; the client and endpoint fields keep the
 * RFC 7591 dynamic client registration plus the RFC 8414 discovered endpoints,
 * so a refresh never has to repeat discovery or registration. Expiry stays in
 * epoch seconds and no clock is read here, which keeps the type testable on a
 * plain JVM.
 */
internal data class McpOAuthCredential(
    val accessToken: String,
    val refreshToken: String = "",
    val expiresAtEpochSeconds: Long? = null,
    val tokenType: String = McpOAuthConstants.TOKEN_TYPE_BEARER,
    val scope: String = "",
    val clientId: String = "",
    val clientSecret: String = "",
    val tokenEndpointAuthMethod: String = McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE,
    val issuer: String = "",
    val authorizationEndpoint: String = "",
    val tokenEndpoint: String = "",
    val registrationEndpoint: String = "",
    val resource: String = "",
    val lastAuthorizedAtEpochSeconds: Long = 0L,
) {
    /**
     * True when an access token is on file. Expiry is deliberately not folded in
     * here: it needs a clock, so callers use [isExpired] with their own time
     * source. A credential with an expired access token but a live refresh token
     * is still authorized.
     */
    val isAuthorized: Boolean
        get() = accessToken.isNotBlank()

    fun toTokenSet(): TokenSet = TokenSet(
        accessToken = accessToken,
        refreshToken = refreshToken,
        expiresAtEpochSeconds = expiresAtEpochSeconds,
        tokenType = tokenType,
        scope = scope,
    )

    /**
     * Applies a freshly issued [tokenSet] and records the authorization instant.
     * Client registration and endpoint metadata are preserved verbatim.
     */
    fun withTokens(tokenSet: TokenSet, nowEpochSeconds: Long): McpOAuthCredential = copy(
        accessToken = tokenSet.accessToken,
        refreshToken = tokenSet.refreshToken,
        expiresAtEpochSeconds = tokenSet.expiresAtEpochSeconds,
        tokenType = tokenSet.tokenType,
        scope = tokenSet.scope,
        lastAuthorizedAtEpochSeconds = nowEpochSeconds,
    )

    /**
     * A credential without an expiry never expires, matching [TokenSet]
     * handling. The comparison is inclusive: a deadline equal to
     * `nowEpochSeconds + skewSeconds` is already considered stale.
     */
    fun isExpired(
        nowEpochSeconds: Long,
        skewSeconds: Long = McpOAuthConstants.DEFAULT_EXPIRY_SKEW_SECONDS,
    ): Boolean {
        val expiresAt = expiresAtEpochSeconds ?: return false
        return nowEpochSeconds + skewSeconds >= expiresAt
    }

    fun toJson(): String = toJsonObject().toString()

    private fun toJsonObject(): JSONObject = JSONObject()
        .put(McpOAuthJson.ACCESS_TOKEN, accessToken)
        .put(McpOAuthJson.REFRESH_TOKEN, refreshToken)
        .put(McpOAuthJson.TOKEN_TYPE, tokenType)
        .put(McpOAuthJson.SCOPE, scope)
        .put(McpOAuthJson.CLIENT_ID, clientId)
        .put(McpOAuthJson.CLIENT_SECRET, clientSecret)
        .put(McpOAuthJson.TOKEN_ENDPOINT_AUTH_METHOD, tokenEndpointAuthMethod)
        .put(McpOAuthJson.ISSUER, issuer)
        .put(McpOAuthJson.AUTHORIZATION_ENDPOINT, authorizationEndpoint)
        .put(McpOAuthJson.TOKEN_ENDPOINT, tokenEndpoint)
        .put(McpOAuthJson.REGISTRATION_ENDPOINT, registrationEndpoint)
        .put(McpOAuthJson.RESOURCE, resource)
        .put(McpOAuthJson.LAST_AUTHORIZED_AT, lastAuthorizedAtEpochSeconds)
        // A missing expiry is stored by absence, never as a JSON null literal.
        .apply { expiresAtEpochSeconds?.let { put(McpOAuthJson.EXPIRES_AT, it) } }
}

/**
 * App-private persistence for remote MCP OAuth credentials, one JSON document
 * per server.
 *
 * A server id is untrusted text, so it never reaches the filesystem directly:
 * the file name is `"<8 hex of SHA-256>_<sanitised id>.json"`. Hashing in front
 * keeps two ids that sanitise to the same characters from colliding, and the
 * original id is stored inside the document so [listServerIds] stays faithful.
 *
 * Every write goes through a sibling `.tmp` file that is renamed over the
 * target, so an interrupted save keeps the previous credential intact. The
 * store is lenient on read (a missing, oversized, or damaged file simply means
 * "not authorized") and strict on write (the caller learns about real failures).
 */
internal class McpOAuthStore(private val directory: File) {

    /**
     * Returns the stored credential, or null when the file is absent, larger
     * than [MAX_FILE_BYTES], or not a usable credential document. Never throws
     * for damaged state; the OAuth flow then starts from the authorization step.
     */
    @Synchronized
    fun load(serverId: String): McpOAuthCredential? {
        val file = fileFor(serverId)
        return try {
            if (!file.isFile || file.length() > MAX_FILE_BYTES) {
                null
            } else {
                val bytes = file.inputStream().use { it.readNBytes(MAX_FILE_BYTES + 1) }
                if (bytes.size > MAX_FILE_BYTES) null else parse(String(bytes, Charsets.UTF_8))
            }
        } catch (_: Exception) {
            // 缺文件、无权限、编码异常都按“未授权”处理，重新登录即可恢复。
            null
        }
    }

    /**
     * Persists [credential] for [serverId] atomically: write `.tmp`, fsync,
     * tighten permissions, then rename over the target.
     */
    @Synchronized
    fun save(serverId: String, credential: McpOAuthCredential) {
        val target = fileFor(serverId)
        val json = JSONObject(credential.toJson())
            .put(McpOAuthJson.SERVER_ID, serverId)
            .toString()
        val bytes = json.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_FILE_BYTES) {
            "MCP OAuth credential for server '$serverId' exceeds the $MAX_FILE_BYTES byte limit."
        }
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Unable to create the MCP OAuth credential directory: $directory")
        }
        val temporary = File(directory, target.name + TEMP_SUFFIX)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            restrictPermissions(temporary)
            if (!temporary.renameTo(target)) {
                // Windows cannot rename onto an existing file; NIO can, atomically.
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            }
            restrictPermissions(target)
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    /** Removes the credential (and any interrupted write) for [serverId]. */
    @Synchronized
    fun clear(serverId: String) {
        val file = fileFor(serverId)
        file.delete()
        File(directory, file.name + TEMP_SUFFIX).delete()
    }

    /**
     * Original server ids that currently have a parsable credential document,
     * sorted. Damaged or oversized files are skipped rather than reported, so
     * the list never advertises a credential that [load] would reject.
     */
    @Synchronized
    fun listServerIds(): List<String> {
        val files = runCatching { directory.listFiles() }.getOrNull() ?: return emptyList()
        return files.asSequence()
            .filter { it.isFile && it.name.endsWith(FILE_SUFFIX) }
            .mapNotNull { readServerId(it) }
            .distinct()
            .sorted()
            .toList()
    }

    private fun readServerId(file: File): String? = try {
        if (file.length() > MAX_FILE_BYTES) {
            null
        } else {
            val bytes = file.inputStream().use { it.readNBytes(MAX_FILE_BYTES + 1) }
            if (bytes.size > MAX_FILE_BYTES) {
                null
            } else {
                val text = String(bytes, Charsets.UTF_8)
                val document = runCatching { JSONObject(text) }.getOrNull()
                val storedId = document?.stringField(McpOAuthJson.SERVER_ID).orEmpty()
                // 只报告 load() 也能接受的文档：损坏的 JSON 不会伪装成一个已授权服务器。
                if (storedId.isEmpty() || parse(text) == null) null else storedId
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun fileFor(serverId: String): File {
        require(serverId.isNotBlank()) { "MCP OAuth serverId must not be blank." }
        return File(directory, fileNameFor(serverId))
    }

    /** `"<8 hex SHA-256>_<sanitised id>.json"`, with the sanitised part capped. */
    private fun fileNameFor(serverId: String): String {
        // HASH_HEX_LENGTH 是「十六进制字符数」，不是字节数：先转成 hex 再截断，
        // 否则 8 字节会变成 16 个字符，文件名与文档里的 "<8 hex>" 约定不符。
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(serverId.toByteArray(Charsets.UTF_8))
            .joinToString(separator = "") { "%02x".format(it) }
            .take(HASH_HEX_LENGTH)
        val sanitised = buildString(serverId.length) {
            serverId.forEach { character ->
                append(if (character.isSafeFileNameCharacter()) character else '_')
            }
        }.take(MAX_SANITISED_LENGTH).ifEmpty { HASH_SEPARATOR.toString() }
        return hash + HASH_SEPARATOR + sanitised + FILE_SUFFIX
    }

    /** Owner-only access where the platform honours POSIX modes; failures are ignored. */
    private fun restrictPermissions(file: File) {
        runCatching {
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setExecutable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        }
    }

    private fun Char.isSafeFileNameCharacter(): Boolean =
        this in 'A'..'Z' ||
            this in 'a'..'z' ||
            this in '0'..'9' ||
            this == '.' ||
            this == '-' ||
            this == '_'

    companion object {
        const val DIRECTORY_NAME = "mcp-oauth"

        /** Ceiling for one credential document; anything larger is corrupt by definition. */
        const val MAX_FILE_BYTES = 64 * 1024

        private const val FILE_SUFFIX = ".json"
        private const val TEMP_SUFFIX = ".tmp"
        private const val HASH_HEX_LENGTH = 8
        private const val HASH_SEPARATOR = '_'
        private const val MAX_SANITISED_LENGTH = 96

        fun forContext(context: Context): McpOAuthStore =
            McpOAuthStore(File(context.applicationContext.filesDir, DIRECTORY_NAME))

        /**
         * Parses one stored document. Damaged JSON, a missing/blank
         * `access_token`, or an over-long token degrades to null so the caller
         * treats the server as unauthorized instead of crashing.
         */
        fun parse(json: String): McpOAuthCredential? {
            val source = runCatching { JSONObject(json) }.getOrNull() ?: return null
            val accessToken = source.stringField(McpOAuthJson.ACCESS_TOKEN).asOptionalText()
            if (accessToken.isEmpty() || accessToken.length > McpOAuthConstants.MAX_TOKEN_LENGTH) return null
            val refreshToken = source.stringField(McpOAuthJson.REFRESH_TOKEN).asOptionalText()
            if (refreshToken.length > McpOAuthConstants.MAX_TOKEN_LENGTH) return null
            return McpOAuthCredential(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAtEpochSeconds = source.longField(McpOAuthJson.EXPIRES_AT)?.takeIf { it > 0L },
                tokenType = source.stringField(McpOAuthJson.TOKEN_TYPE).asOptionalText()
                    .ifBlank { McpOAuthConstants.TOKEN_TYPE_BEARER },
                scope = source.stringField(McpOAuthJson.SCOPE).asOptionalText(),
                clientId = source.stringField(McpOAuthJson.CLIENT_ID).asOptionalText(),
                clientSecret = source.stringField(McpOAuthJson.CLIENT_SECRET).asOptionalText(),
                tokenEndpointAuthMethod = source.stringField(McpOAuthJson.TOKEN_ENDPOINT_AUTH_METHOD)
                    .asOptionalText()
                    .ifBlank { McpOAuthConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE },
                issuer = source.stringField(McpOAuthJson.ISSUER).asOptionalText(),
                authorizationEndpoint = source.stringField(McpOAuthJson.AUTHORIZATION_ENDPOINT).asOptionalText(),
                tokenEndpoint = source.stringField(McpOAuthJson.TOKEN_ENDPOINT).asOptionalText(),
                registrationEndpoint = source.stringField(McpOAuthJson.REGISTRATION_ENDPOINT).asOptionalText(),
                resource = source.stringField(McpOAuthJson.RESOURCE).asOptionalText(),
                lastAuthorizedAtEpochSeconds = source.longField(McpOAuthJson.LAST_AUTHORIZED_AT)
                    ?.takeIf { it > 0L } ?: 0L,
            )
        }
    }
}

/** 只接受真正的字符串；JSON null、对象、数组、数字一律视为缺省。 */
private fun JSONObject.stringField(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return (opt(key) as? String)?.trim()
}

/** 接受 JSON 数字或数字字符串，其余一律视为缺省。 */
private fun JSONObject.longField(key: String): Long? {
    if (!has(key) || isNull(key)) return null
    return when (val value = opt(key)) {
        is Number -> value.toLong()
        is String -> value.trim().toLongOrNull()
        else -> null
    }
}

private fun String?.asOptionalText(): String =
    this?.trim()?.takeIf { it.isNotEmpty() && it != "null" }.orEmpty()

/** Wire names of the stored credential document; `server_id` is added by [McpOAuthStore]. */
private object McpOAuthJson {
    const val ACCESS_TOKEN = "access_token"
    const val REFRESH_TOKEN = "refresh_token"
    const val EXPIRES_AT = "expires_at"
    const val TOKEN_TYPE = "token_type"
    const val SCOPE = "scope"
    const val CLIENT_ID = "client_id"
    const val CLIENT_SECRET = "client_secret"
    const val TOKEN_ENDPOINT_AUTH_METHOD = "token_endpoint_auth_method"
    const val ISSUER = "issuer"
    const val AUTHORIZATION_ENDPOINT = "authorization_endpoint"
    const val TOKEN_ENDPOINT = "token_endpoint"
    const val REGISTRATION_ENDPOINT = "registration_endpoint"
    const val RESOURCE = "resource"
    const val LAST_AUTHORIZED_AT = "last_authorized_at"
    const val SERVER_ID = "server_id"
}
