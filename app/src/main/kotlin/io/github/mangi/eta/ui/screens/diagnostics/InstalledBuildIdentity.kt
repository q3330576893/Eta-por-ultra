package io.github.mangi.eta.ui.screens.diagnostics

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import io.github.mangi.eta.BuildConfig
import java.security.MessageDigest

/** Own installed package only. Certificate hashes are public identity, never keystore access. */
internal data class InstalledBuildIdentity(
    val applicationId: String,
    val versionName: String,
    val versionCode: Long,
    val buildType: String,
    val debuggable: Boolean,
    val sourceCommit: String,
    val sourceTreeState: String,
    val signerSha256: List<String>,
) {
    fun exportText(): String = buildString {
        appendLine("applicationId=$applicationId")
        appendLine("versionName=$versionName")
        appendLine("versionCode=$versionCode")
        appendLine("buildType=$buildType")
        appendLine("debuggable=$debuggable")
        appendLine("sourceCommit=$sourceCommit")
        appendLine("sourceTreeState=$sourceTreeState")
        appendLine("signerSha256=${signerSha256.joinToString(",").ifEmpty { "unknown" }}")
        appendLine("publicApkBytes=not-verified; publicSignature=not-verified")
    }

    companion object {
        fun read(context: Context): InstalledBuildIdentity {
            val own = context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
            val signers = own.signingInfo?.apkContentsSigners.orEmpty().map { signature ->
                MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                    .joinToString("") { "%02x".format(it) }
            }.distinct().sorted()
            return InstalledBuildIdentity(
                applicationId = own.packageName,
                versionName = own.versionName ?: "unknown",
                versionCode = own.longVersionCode,
                buildType = BuildConfig.BUILD_TYPE,
                debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
                sourceCommit = BuildConfig.SOURCE_COMMIT,
                sourceTreeState = BuildConfig.SOURCE_TREE_STATE,
                signerSha256 = signers,
            )
        }
    }
}
