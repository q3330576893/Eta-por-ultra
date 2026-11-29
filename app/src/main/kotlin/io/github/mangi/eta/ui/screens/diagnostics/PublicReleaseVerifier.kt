package io.github.mangi.eta.ui.screens.diagnostics

import io.github.mangi.eta.agent.runtime.AgentRunController
import java.io.IOException
import java.math.BigInteger
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal data class PublicReleaseIdentity(
    val version: String,
    val versionCode: Long,
    val commit: String,
    val sha256: String,
    val size: Long,
) {
    val tag: String get() = "v$version"
    val assetUrl: String get() = "${PublicReleaseVerifier.BASE}/download/$tag/Eta-Ultra.apk"

    fun comparison(local: InstalledBuildIdentity): String = when {
        local.applicationId != "io.github.mangi.eta" -> "APPLICATION_ID_DIFFERENT"
        local.debuggable || local.buildType != "release" -> "BUILD_TYPE_DIFFERENT"
        local.sourceTreeState != "clean" -> "SOURCE_TREE_${local.sourceTreeState.uppercase()}"
        local.sourceCommit != commit -> "SOURCE_COMMIT_DIFFERENT"
        local.versionCode != versionCode || local.versionName != version -> "VERSION_DIFFERENT"
        else -> "SOURCE_FIELDS_MATCH_ONLY"
    }
}

/** Explicit public-release requests only. No config repository, model auth, install or proxy mutation. */
internal object PublicReleaseVerifier {
    const val BASE = "https://github.com/q3330576893/Eta-por-ultra/releases"
    private const val MAX_APK = 64L * 1024 * 1024
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()
    }

    fun fetch(controller: AgentRunController): PublicReleaseIdentity {
        val metadata = text("$BASE/latest/download/release-info.json", controller)
        val info = parse(metadata)
        // Pin checksum to metadata's exact version; latest redirects are not identity evidence.
        val checksums = text("$BASE/download/${info.tag}/SHA256SUMS.txt", controller)
        require(checksums.lineSequence().count { line ->
            line.trim().split(Regex("\\s+")).let { parts ->
                parts.size == 2 && parts[0].equals(info.sha256, ignoreCase = true) && parts[1].removePrefix("*") == "Eta-Ultra.apk"
            }
        } == 1) { "CHECKSUM_METADATA_MISMATCH" }
        return info
    }

    fun verifyBytes(info: PublicReleaseIdentity, controller: AgentRunController): Boolean {
        val call = client.newCall(Request.Builder().url(info.assetUrl).get().build())
        val binding = controller.register { call.cancel() }
        return try {
            controller.throwIfCancelled()
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP_${response.code}")
                val digest = MessageDigest.getInstance("SHA-256")
                var size = 0L
                response.body.byteStream().use { stream ->
                    val block = ByteArray(32 * 1024)
                    while (true) {
                        controller.throwIfCancelled()
                        val count = stream.read(block)
                        if (count < 0) break
                        size += count
                        require(size <= MAX_APK && size <= info.size) { "APK_SIZE_LIMIT" }
                        digest.update(block, 0, count)
                    }
                }
                size == info.size && digest.digest().joinToString("") { "%02x".format(it) } == info.sha256
            }
        } finally {
            binding.close()
        }
    }

    private fun text(url: String, controller: AgentRunController): String {
        val call = client.newCall(Request.Builder().url(url).header("Accept", "application/octet-stream").get().build())
        val binding = controller.register { call.cancel() }
        return try {
            controller.throwIfCancelled()
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP_${response.code}")
                response.body.byteStream().use { input ->
                    val bytes = input.readNBytes(65_537)
                    require(bytes.size <= 65_536) { "METADATA_SIZE_LIMIT" }
                    bytes.toString(Charsets.UTF_8)
                }
            }
        } finally {
            binding.close()
        }
    }

    internal fun parse(text: String): PublicReleaseIdentity {
        val json = JSONObject(text)
        val version = json.getString("version")
        require(version.matches(Regex("\\d+(?:\\.\\d+){2,3}"))) { "INVALID_VERSION" }
        val tag = "v$version"
        require(json.getString("tag") == tag) { "TAG_MISMATCH" }
        require(json.getString("applicationId") == "io.github.mangi.eta" &&
            json.getString("buildType") == "release" && !json.getBoolean("debuggable")) { "PACKAGE_IDENTITY_MISMATCH" }
        require(json.getString("releaseUrl") == "$BASE/tag/$tag" &&
            json.getString("downloadUrl") == "$BASE/download/$tag/Eta-Ultra.apk" &&
            json.getString("latestDownloadUrl") == "$BASE/latest/download/Eta-Ultra.apk") { "ASSET_URL_MISMATCH" }
        val commit = json.getString("commit")
        val sha = json.getString("sha256")
        val size = json.getLong("size")
        val code = json.getLong("versionCode")
        require(commit.matches(Regex("[0-9a-f]{40}")) && sha.matches(Regex("[0-9a-f]{64}"))) { "INVALID_DIGEST" }
        require(size in 1..MAX_APK && code in 1..2_100_000_000L) { "INVALID_SIZE_OR_CODE" }
        return PublicReleaseIdentity(version, code, commit, sha, size)
    }

    internal fun compareNumericVersions(left: String, right: String): Int? {
        fun segments(value: String): List<BigInteger>? = value.removePrefix("v")
            .takeIf { it.matches(Regex("\\d+(?:\\.\\d+){2,3}")) }?.split('.')?.map { it.toBigInteger() }
        val a = segments(left) ?: return null
        val b = segments(right) ?: return null
        for (index in 0 until maxOf(a.size, b.size)) {
            val compared = (a.getOrNull(index) ?: BigInteger.ZERO).compareTo(b.getOrNull(index) ?: BigInteger.ZERO)
            if (compared != 0) return compared
        }
        return 0
    }
}
