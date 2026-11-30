package io.github.mangi.eta.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.EtaArrowPreference
import io.github.mangi.eta.ui.components.EtaPreference
import io.github.mangi.eta.ui.components.EtaPreferenceDivider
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

/** 「本版更新」一条：用户能感知的能力，附带可直达的入口。 */
internal data class VersionHighlight(
    @StringRes val title: Int,
    @StringRes val summary: Int,
    val destination: AppRoute? = null,
)

/**
 * 本版可见变化。只列已经落地并且用户点得到的能力，调研结论与实现位置见
 * `docs/research/eta-improvement-20261128/README.md`。
 */
internal val VERSION_HIGHLIGHTS: List<VersionHighlight> = listOf(
    VersionHighlight(
        R.string.eta_taste_about_mcp_title,
        R.string.eta_taste_about_mcp_summary,
        AppRoute.McpServers,
    ),
    VersionHighlight(
        R.string.eta_taste_about_models_title,
        R.string.eta_taste_about_models_summary,
        AppRoute.ModelProviders,
    ),
    VersionHighlight(
        R.string.eta_taste_about_theme_title,
        R.string.eta_taste_about_theme_summary,
        AppRoute.Settings,
    ),
    VersionHighlight(
        R.string.eta_about_highlight_input_ack_title,
        R.string.eta_about_highlight_input_ack_summary,
        AppRoute.VirtualScreen,
    ),
    VersionHighlight(
        R.string.eta_about_highlight_float_anchor_title,
        R.string.eta_about_highlight_float_anchor_summary,
        AppRoute.VirtualScreen,
    ),
    VersionHighlight(
        R.string.eta_about_highlight_mcp_health_title,
        R.string.eta_about_highlight_mcp_health_summary,
        AppRoute.McpServers,
    ),
    VersionHighlight(
        R.string.eta_about_highlight_network_route_title,
        R.string.eta_about_highlight_network_route_summary,
        AppRoute.DiagnosticsCenter,
    ),
    VersionHighlight(
        R.string.eta_about_highlight_search_jump_title,
        R.string.eta_about_highlight_search_jump_summary,
        AppRoute.Settings,
    ),
    VersionHighlight(
        R.string.eta_about_highlight_vision_route_title,
        R.string.eta_about_highlight_vision_route_summary,
        AppRoute.ModelProviders,
    ),
    VersionHighlight(
        R.string.eta_about_highlight_identity_title,
        R.string.eta_about_highlight_identity_summary,
        AppRoute.DiagnosticsCenter,
    ),
)

/**
 * 关于页「本版更新」：默认收起，展开后逐条列出本版能力，可点直达。
 * 展开状态跨重组与返回保持，避免用户每次回到设置都要重新打开。
 */
@Composable
internal fun AboutWhatsNewPreference(onNavigate: (AppRoute) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        EtaArrowPreference(
            title = stringResource(R.string.eta_about_whats_new_title),
            summary = stringResource(
                if (expanded) R.string.eta_about_whats_new_summary_expanded
                else R.string.eta_about_whats_new_summary,
            ),
            onClick = { expanded = !expanded },
        )
        if (!expanded) return@Column
        VERSION_HIGHLIGHTS.forEachIndexed { index, highlight ->
            if (index > 0) EtaPreferenceDivider()
            EtaPreference(
                title = stringResource(highlight.title),
                summary = stringResource(highlight.summary),
                summaryMaxLines = 3,
                onClick = highlight.destination?.let { route -> { onNavigate(route) } },
            )
        }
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
