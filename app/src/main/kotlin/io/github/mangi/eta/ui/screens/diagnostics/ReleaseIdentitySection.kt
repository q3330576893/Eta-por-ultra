package io.github.mangi.eta.ui.screens.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.EtaPreference
import io.github.mangi.eta.ui.components.EtaPreferenceDefaults
import io.github.mangi.eta.ui.components.EtaPreferenceDivider
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaPreferenceGroupTitle
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.InlineAlert
import io.github.mangi.eta.ui.components.InlineAlertLevel
import top.yukonga.miuix.kmp.basic.TextField

/** 公开 Release 页入口，复用 SettingsScreen 关于页的同一 URL，不引入新网络库。 */
internal const val PUBLIC_RELEASE_PAGE_URL = "https://github.com/q3330576893/Eta-por-ultra/releases/latest"

/** 诊断页调用的身份读取 seam：生产环境传 [io.github.mangi.eta.agent.diagnostics.ReleaseIdentityReader::read]。 */
internal fun interface ReleaseIdentityLoader {
    fun load(context: Context): ReleaseIdentityProjection
}

/**
 * 「安装包身份 / 发布核验」分组。
 *
 * 纯展示 + 回调：所有状态通过 [projection] 与 [publicShaInput] 传入，Compose 测试宿主可以直接渲染
 * 固定投影而不触碰 PackageManager。网络、Root、签名私钥均不涉及。
 */
@Composable
internal fun ReleaseIdentitySection(
    projection: ReleaseIdentityProjection,
    publicShaInput: String,
    onPublicShaChange: (String) -> Unit,
    onCompare: () -> Unit,
    onClear: () -> Unit,
    onCopySha: () -> Unit,
    onCopyIdentity: () -> Unit,
    onOpenReleasePage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buildLabel = stringResource(
        if (projection.isDebug) R.string.eta_diag_identity_build_debug else R.string.eta_diag_identity_build_release,
    )
    val shaAvailable = projection.localSha256 != ReleaseIdentityProjection.UNKNOWN

    val shaRowLabel = stringResource(R.string.eta_diag_identity_sha)
    val shaRowDescription = stringResource(
        R.string.eta_diag_identity_semantics_sha_row,
        shaRowLabel,
        projection.localSha256,
    )

    EtaPreferenceGroupTitle(stringResource(R.string.eta_diag_identity_title), modifier)
    EtaPreferenceGroup {
        EtaPreference(title = stringResource(R.string.eta_diag_identity_summary))
    }
    EtaPreferenceGroup {
        EtaPreference(
            title = stringResource(R.string.eta_diag_identity_version),
            summary = projection.versionName,
            endActions = {
                EtaTextButton(
                    text = stringResource(R.string.eta_diag_identity_copy_identity),
                    onClick = onCopyIdentity,
                )
            },
        )
        EtaPreferenceDivider(hasLeading = false)
        EtaPreference(
            title = stringResource(R.string.eta_diag_identity_version_code),
            summary = projection.versionCode.toString(),
        )
        EtaPreferenceDivider(hasLeading = false)
        EtaPreference(
            title = stringResource(R.string.eta_diag_identity_app_id),
            summary = "${projection.applicationId} · $buildLabel",
        )
        EtaPreferenceDivider(hasLeading = false)
        EtaPreference(
            title = shaRowLabel,
            summary = if (shaAvailable) {
                ReleaseIdentityProjection.displaySha(projection.localSha256)
            } else {
                stringResource(R.string.eta_diag_identity_sha_unavailable)
            },
            endActions = if (shaAvailable) {
                {
                    EtaTextButton(
                        text = stringResource(R.string.eta_diag_identity_copy_sha),
                        onClick = onCopySha,
                    )
                }
            } else null,
            modifier = Modifier.semantics { contentDescription = shaRowDescription },
        )
    }

    EtaPreferenceGroupTitle(stringResource(R.string.eta_diag_verify_title))
    EtaPreferenceGroup {
        EtaPreference(title = stringResource(R.string.eta_diag_verify_summary))
        TextField(
            value = publicShaInput,
            onValueChange = onPublicShaChange,
            label = stringResource(R.string.eta_diag_verify_input_label) + " · " + stringResource(R.string.eta_diag_verify_input_hint),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaPreferenceDefaults.SidePadding),
        )
        ReleaseIdentityVerdictAlert(projection.verdict, localShaAvailable = shaAvailable)
        EtaPreference(
            endActions = {
                EtaTextButton(
                    text = stringResource(R.string.eta_diag_verify_clear),
                    onClick = onClear,
                    enabled = publicShaInput.isNotEmpty(),
                )
                EtaTextButton(
                    text = stringResource(R.string.eta_diag_verify_compare),
                    onClick = onCompare,
                    enabled = shaAvailable && publicShaInput.isNotBlank(),
                )
            },
        )
    }

    EtaPreferenceGroup {
        EtaPreference(
            title = stringResource(R.string.eta_diag_verify_open_release),
            summary = stringResource(R.string.eta_diag_verify_open_release_summary),
            onClick = onOpenReleasePage,
        )
    }
}

@Composable
private fun ReleaseIdentityVerdictAlert(verdict: ReleaseIdentityVerdict, localShaAvailable: Boolean) {
    val text = when (verdict) {
        ReleaseIdentityVerdict.MATCH -> stringResource(R.string.eta_diag_verify_state_match)
        ReleaseIdentityVerdict.MISMATCH -> stringResource(R.string.eta_diag_verify_state_mismatch)
        ReleaseIdentityVerdict.UNVERIFIED -> if (localShaAvailable) {
            stringResource(R.string.eta_diag_verify_state_unverified)
        } else {
            stringResource(R.string.eta_diag_verify_state_local_unavailable)
        }
    }
    val level = when (verdict) {
        ReleaseIdentityVerdict.MATCH -> InlineAlertLevel.Info
        ReleaseIdentityVerdict.MISMATCH -> InlineAlertLevel.Error
        ReleaseIdentityVerdict.UNVERIFIED -> if (localShaAvailable) InlineAlertLevel.Info else InlineAlertLevel.Warning
    }
    InlineAlert(
        text = text,
        level = level,
        modifier = Modifier.padding(horizontal = EtaPreferenceDefaults.SidePadding),
    )
}

/** 把 DiagnosticsCenterScreen 的「读取 + 剪贴板 + 跳浏览器」副作用集中在一处，便于页面与测试各自替换。 */
internal class ReleaseIdentityActions(private val context: Context) {
    fun copy(label: String, text: String) {
        val manager = context.getSystemService(ClipboardManager::class.java) ?: return
        runCatching { manager.setPrimaryClip(ClipData.newPlainText(label, text)) }
    }

    fun toast(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    /** 与 SettingsScreen 关于页同款 ACTION_VIEW；无浏览器时由调用方 Toast 提示，不抛出。 */
    fun openReleasePage(onFailure: (String) -> Unit) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, PUBLIC_RELEASE_PAGE_URL.toUri()))
        }.onFailure { error -> onFailure(error.message ?: error.javaClass.simpleName) }
    }
}

/**
 * 页面级状态壳：输入框文本随打随变，但三态只在用户点「比对」后按当时的输入重新投影，
 * 之后继续编辑输入框不会把已经给出的结论偷偷改掉。本机身份变化（首次读取完成）时自动刷新比对。
 */
@Composable
internal fun ReleaseIdentityPanel(
    localIdentity: ReleaseIdentityProjection,
    actions: ReleaseIdentityActions,
    openReleaseFailed: String,
    modifier: Modifier = Modifier,
) {
    var publicShaInput by rememberSaveable { mutableStateOf(localIdentity.publicShaInput) }
    var comparedInput by remember { mutableStateOf(localIdentity.publicShaInput) }
    // 本机身份首次就位（或变化）时，用已比对过的输入重新投影，保持「比对过」的状态而不是退回未核验。
    var projection by remember(localIdentity) {
        mutableStateOf(localIdentity.withPublicInput(comparedInput))
    }
    val copyShaLabel = stringResource(R.string.eta_diag_identity_copy_sha)
    val copyIdentityLabel = stringResource(R.string.eta_diag_identity_copy_identity)
    val copiedSha = stringResource(R.string.eta_diag_identity_copied)
    val copiedIdentity = stringResource(R.string.eta_diag_identity_copied_identity)

    fun compare() {
        comparedInput = publicShaInput
        projection = localIdentity.withPublicInput(publicShaInput)
    }

    ReleaseIdentitySection(
        projection = projection,
        publicShaInput = publicShaInput,
        onPublicShaChange = { publicShaInput = it },
        onCompare = ::compare,
        onClear = {
            publicShaInput = ""
            comparedInput = ""
            projection = localIdentity.withPublicInput("")
        },
        onCopySha = {
            actions.copy(copyShaLabel, projection.localSha256)
            actions.toast(copiedSha)
        },
        onCopyIdentity = {
            actions.copy(copyIdentityLabel, projection.exportText())
            actions.toast(copiedIdentity)
        },
        onOpenReleasePage = { actions.openReleasePage { reason -> actions.toast(openReleaseFailed.format(reason)) } },
        modifier = modifier,
    )
}

/** 「最近网络诊断」seam：ETA10 DTO 落盘前只渲染占位说明，不凭空造 DTO。见 receipt release-eta11-diagnostics.md。 */
@Composable
internal fun RecentNetworkDiagnosticsSeam(modifier: Modifier = Modifier) {
    EtaPreferenceGroupTitle(stringResource(R.string.eta_diag_network_title), modifier)
    EtaPreferenceGroup {
        EtaPreference(title = stringResource(R.string.eta_diag_network_pending))
    }
}
