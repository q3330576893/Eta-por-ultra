package io.github.mangi.eta.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.EtaArrowPreference
import io.github.mangi.eta.ui.navigation.AppRoute
import io.github.mangi.eta.ui.screens.diagnostics.InstalledBuildIdentity

/**
 * 安装包身份快照：关于页只读自己的包，签名指纹是公开身份，不触碰密钥库。
 * 版本号来自包管理器，其余来自 BuildConfig，缺失时留空由界面回退为「未知」。
 */
internal data class AboutIdentitySnapshot(
    val versionName: String,
    val versionCode: Long,
    val buildType: String,
    val sourceCommit: String,
    val sourceTreeState: String,
    val signerFingerprint: String?,
)

/**
 * 关于页一行摘要：`v3.5.7.1 (2026112201) · release · 09c6f33 · a2dad3e5e5a1511b`。
 * 源码有未提交改动时在提交号后补 `*`，避免把本地改动当成发布产物。
 */
internal fun aboutIdentitySummary(snapshot: AboutIdentitySnapshot, unknown: String): String {
    val commit = snapshot.sourceCommit.trim().take(7).ifEmpty { unknown }
    val dirty = snapshot.sourceTreeState.trim().let { it.isNotEmpty() && !it.equals("clean", ignoreCase = true) }
    val signer = snapshot.signerFingerprint?.trim()?.take(16)?.ifEmpty { null } ?: unknown
    return buildString {
        append("v")
        append(snapshot.versionName)
        append(" (")
        append(snapshot.versionCode)
        append(") · ")
        append(snapshot.buildType.ifBlank { unknown })
        append(" · ")
        append(commit)
        if (dirty) append("*")
        append(" · ")
        append(signer)
    }
}

/** 关于页「本机版本身份」：版本、构建类型、提交、签名指纹一屏可核对。 */
@Composable
internal fun AboutIdentityPreference(onNavigate: (AppRoute) -> Unit) {
    val context = LocalContext.current
    val unknown = stringResource(R.string.eta_about_identity_unknown)
    val snapshot = remember(context) {
        val installed = runCatching { InstalledBuildIdentity.read(context) }.getOrNull()
        if (installed == null) {
            AboutIdentitySnapshot(
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE.toLong(),
                buildType = BuildConfig.BUILD_TYPE,
                sourceCommit = BuildConfig.SOURCE_COMMIT,
                sourceTreeState = BuildConfig.SOURCE_TREE_STATE,
                signerFingerprint = null,
            )
        } else {
            AboutIdentitySnapshot(
                versionName = installed.versionName,
                versionCode = installed.versionCode,
                buildType = installed.buildType,
                sourceCommit = installed.sourceCommit,
                sourceTreeState = installed.sourceTreeState,
                signerFingerprint = installed.signerSha256.firstOrNull(),
            )
        }
    }
    EtaArrowPreference(
        title = stringResource(R.string.eta_about_identity_title),
        summary = aboutIdentitySummary(snapshot, unknown),
        onClick = { onNavigate(AppRoute.DiagnosticsCenter) },
    )
}
