package io.github.mangi.eta.ui.markdown

import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Only explicit hierarchical app URLs can enter the external-app confirmation flow. */
@ConsistentCopyVisibility
internal data class ExternalAppLink private constructor(
    val url: String,
    val scheme: String,
    val authority: String,
) {
    val preview: String get() = if (url.length <= 240) url else url.take(239) + "…"

    fun scope(packageName: String) = ExternalAppLinkScope(scheme, packageName, authority)

    companion object {
        fun parse(raw: String): ExternalAppLink? {
            if (raw.isEmpty() || raw.length > 4096 || raw.any(::forbiddenUrlCharacter) || '\\' in raw) return null
            val colon = raw.indexOf(':')
            if (colon !in 2..64 || !APP_SCHEME.matches(raw.substring(0, colon))) return null
            val scheme = raw.substring(0, colon).lowercase(Locale.ROOT)
            if (reservedAppScheme(scheme) || !raw.startsWith("://", colon)) return null
            val uri = runCatching { URI(raw) }.getOrNull() ?: return null
            val authority = uri.rawAuthority ?: return null
            if (uri.isOpaque || authority.length > 255 || !APP_AUTHORITY.matches(authority) || uri.rawUserInfo != null) return null
            // Reject escaped controls/bidi formatting too. Decoding is for validation only;
            // the original path/query remain encoded when constructing the outgoing Intent.
            val decoded = runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrNull() ?: return null
            if (decoded.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }) return null
            val normalized = scheme + raw.substring(colon)
            return ExternalAppLink(URI(normalized).toASCIIString(), scheme, authority.lowercase(Locale.ROOT))
        }
    }
}

private fun forbiddenUrlCharacter(char: Char): Boolean =
    char.isWhitespace() || char.isISOControl() || Character.getType(char) == Character.FORMAT.toInt()

private val APP_SCHEME = Regex("[A-Za-z][A-Za-z0-9+.-]{1,63}")
private val APP_AUTHORITY = Regex("[A-Za-z0-9][A-Za-z0-9._~-]*(?::[0-9]{1,5})?")
private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*")
private val RESERVED_SCHEMES = setOf(
    "http", "https", "mailto", "javascript", "vbscript", "data", "file", "content", "intent",
    "android-app", "android.resource", "resource", "about", "blob", "chrome", "chrome-native",
    "chrome-extension", "chrome-untrusted", "devtools", "view-source", "filesystem", "jar", "zip",
    "package", "shell", "adb", "telnet", "ftp", "sftp", "ssh", "ws", "wss", "ms-settings",
    // Project-internal and OEM hook schemes; they must never launch an external app.
    "eta", "eta-kb", "eta-virtual-screen", "eta-ui-fallback", "aichat", "mihome",
)

private fun reservedAppScheme(scheme: String): Boolean =
    scheme in RESERVED_SCHEMES || scheme.startsWith("eta-") || scheme.startsWith("chrome-")

internal enum class ExternalAppLinkChoice { ASK, ONE_DAY, ALWAYS }

@Serializable
internal data class ExternalAppLinkScope(val scheme: String, val packageName: String, val authority: String) {
    fun isValid(): Boolean = APP_SCHEME.matches(scheme) && scheme == scheme.lowercase(Locale.ROOT) &&
        !reservedAppScheme(scheme) && packageName.length in 1..255 &&
        PACKAGE_NAME.matches(packageName) &&
        authority.length <= 255 && APP_AUTHORITY.matches(authority) && authority == authority.lowercase(Locale.ROOT)
}

@Serializable
internal data class ExternalAppLinkGrant(
    val scope: ExternalAppLinkScope,
    val grantedAt: Long,
    val permanent: Boolean,
)

@Serializable
internal data class ExternalAppLinkMemory(
    val lastObservedAt: Long = 0,
    val grants: List<ExternalAppLinkGrant> = emptyList(),
) {
    /** A backwards wall clock invalidates even permanent choices instead of extending them. */
    fun at(now: Long): ExternalAppLinkMemory {
        if (now < 0 || now < lastObservedAt) return ExternalAppLinkMemory()
        return copy(
            lastObservedAt = now,
            grants = grants.filter { grant ->
                grant.scope.isValid() && grant.grantedAt in 0..now &&
                    (grant.permanent || now - grant.grantedAt < DAY_MILLIS)
            }.distinctBy { it.scope }.takeLast(MAX_GRANTS),
        )
    }

    fun remembers(scope: ExternalAppLinkScope, now: Long): Boolean = at(now).grants.any { it.scope == scope }

    fun remember(scope: ExternalAppLinkScope, choice: ExternalAppLinkChoice, now: Long): ExternalAppLinkMemory {
        val valid = at(now)
        val others = valid.grants.filterNot { it.scope == scope }
        if (choice == ExternalAppLinkChoice.ASK || !scope.isValid() || now < 0) return valid.copy(grants = others)
        return valid.copy(grants = (others + ExternalAppLinkGrant(scope, now, choice == ExternalAppLinkChoice.ALWAYS)).takeLast(MAX_GRANTS))
    }

    fun forget(scope: ExternalAppLinkScope): ExternalAppLinkMemory = copy(grants = grants.filterNot { it.scope == scope })

    companion object {
        const val DAY_MILLIS = 24 * 60 * 60 * 1000L
        const val MAX_GRANTS = 64
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun decode(raw: String?): ExternalAppLinkMemory = raw?.takeIf { it.length <= 65_536 }?.let {
            runCatching { json.decodeFromString<ExternalAppLinkMemory>(it) }.getOrNull()
        }?.takeIf { it.grants.size <= MAX_GRANTS && it.lastObservedAt >= 0 } ?: ExternalAppLinkMemory()

        fun encode(memory: ExternalAppLinkMemory): String? =
            memory.takeIf { it.grants.isNotEmpty() }?.let { json.encodeToString(it) }
    }
}
