package io.github.mangi.eta.agent.mcp.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlin.random.Random

/**
 * Pure RFC 7636 PKCE helpers.
 *
 * Production callers use the no-argument overloads, which draw bytes from
 * [SecureRandom]. The seed/[Random] overloads exist so tests can reproduce a
 * verifier without weakening the production entropy source.
 */
internal object McpOAuthPkce {
    const val CODE_VERIFIER_BYTE_LENGTH = 32
    const val STATE_BYTE_LENGTH = 32
    const val MIN_CODE_VERIFIER_LENGTH = 43
    const val MAX_CODE_VERIFIER_LENGTH = 128

    private val secureRandom = SecureRandom()
    private val base64UrlEncoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()

    fun generate(): PkcePair {
        val verifier = randomBase64Url(CODE_VERIFIER_BYTE_LENGTH) { bytes ->
            secureRandom.nextBytes(bytes)
        }
        return PkcePair(
            codeVerifier = verifier,
            codeChallenge = codeChallengeS256(verifier),
        )
    }

    fun generate(seed: Long): PkcePair = generate(Random(seed))

    fun generate(random: Random): PkcePair {
        val verifier = randomBase64Url(CODE_VERIFIER_BYTE_LENGTH, random)
        return PkcePair(
            codeVerifier = verifier,
            codeChallenge = codeChallengeS256(verifier),
        )
    }

    fun generateState(): String =
        randomBase64Url(STATE_BYTE_LENGTH) { bytes -> secureRandom.nextBytes(bytes) }

    fun generateState(seed: Long): String = generateState(Random(seed))

    fun generateState(random: Random): String =
        randomBase64Url(STATE_BYTE_LENGTH, random)

    /**
     * RFC 7636 S256: BASE64URL(SHA256(ASCII(code_verifier))), no padding.
     */
    fun codeChallengeS256(codeVerifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(Charsets.UTF_8))
        return base64UrlNoPadding(digest)
    }

    fun base64UrlNoPadding(bytes: ByteArray): String =
        base64UrlEncoder.encodeToString(bytes)

    fun isValidCodeVerifier(codeVerifier: String): Boolean =
        codeVerifier.length in MIN_CODE_VERIFIER_LENGTH..MAX_CODE_VERIFIER_LENGTH &&
            codeVerifier.all { it.isUnreservedCodeVerifierCharacter() }

    fun isValidCodeChallenge(codeChallenge: String): Boolean =
        codeChallenge.isNotEmpty() &&
            codeChallenge.none { it == '=' } &&
            codeChallenge.all { it.isBase64UrlCharacter() }

    private fun randomBase64Url(byteCount: Int, random: Random): String {
        val bytes = ByteArray(byteCount)
        random.nextBytes(bytes)
        return base64UrlNoPadding(bytes)
    }

    private inline fun randomBase64Url(
        byteCount: Int,
        fill: (ByteArray) -> Unit,
    ): String {
        val bytes = ByteArray(byteCount)
        fill(bytes)
        return base64UrlNoPadding(bytes)
    }

    private fun Char.isUnreservedCodeVerifierCharacter(): Boolean =
        this in 'A'..'Z' ||
            this in 'a'..'z' ||
            this in '0'..'9' ||
            this == '-' ||
            this == '.' ||
            this == '_' ||
            this == '~'

    private fun Char.isBase64UrlCharacter(): Boolean =
        this in 'A'..'Z' ||
            this in 'a'..'z' ||
            this in '0'..'9' ||
            this == '-' ||
            this == '_'
}
