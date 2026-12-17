package io.github.mangi.eta.ui.pages.mcp

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.EtaTextButton
import java.text.DateFormat
import java.util.Date
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * MCP 服务器详情页里 OAuth 授权区块的状态。
 *
 * 只描述「这台服务器现在处于哪种授权形态」，不承载网络或存储逻辑：令牌本身由
 * `agent/mcp/auth` 的流程与凭据仓库管理，这里只决定用户看到什么、能点什么。
 */
internal sealed interface McpOAuthStatus {
    /** 服务器没有启用 OAuth（例如只用 Bearer 令牌），区块只做说明。 */
    object NotConfigured : McpOAuthStatus

    /** 支持 OAuth，但还没走完授权码流程。 */
    object NotAuthorized : McpOAuthStatus

    /**
     * 已拿到令牌。[expiresAtEpochSeconds] 为空表示服务器没有下发 `expires_in`，
     * [scope] 只用于展示，不参与任何判定。
     */
    data class Authorized(
        val expiresAtEpochSeconds: Long?,
        val scope: String = "",
    ) : McpOAuthStatus

    /** 令牌已过期，需要重新走授权码流程（刷新令牌失败时也会落到这里）。 */
    object Expired : McpOAuthStatus

    /** 服务器没有公布 OAuth 元数据，无法发起授权；[reason] 只用于诊断展示。 */
    data class Unavailable(val reason: String = "") : McpOAuthStatus
}

/** 区块主按钮的语义动作；[NONE] 表示当前不该出现按钮。 */
internal enum class McpOAuthAction { AUTHORIZE, REAUTHORIZE, CANCEL, REVOKE, NONE }

/**
 * 状态 + 是否有进行中的授权 + 是否忙碌 → 该显示哪个主操作。
 *
 * 纯函数：不读时钟、不碰资源、不比较 `expiresAtEpochSeconds`（那属于上层状态机），
 * 所以能直接在 JVM 上测完所有分支。
 *
 * 判定顺序是有意为之：
 * 1. 服务器不支持 / 未启用 OAuth 时永远没有按钮，点了也不可能拿到回调；
 * 2. 授权流程已经在跑时，唯一有意义的动作是取消 —— 用户可能把浏览器关掉了，
 *    必须给他一条退出的路，所以「进行中」压过「忙碌」；
 * 3. 忙碌时收起主操作，避免在别的请求中途改凭据；
 * 4. 其余按状态给动作：已授权 → 撤销，已过期 → 重新授权，未授权 → 授权登录。
 */
internal fun resolveMcpOAuthAction(
    status: McpOAuthStatus,
    authorizationInProgress: Boolean,
    busy: Boolean,
): McpOAuthAction {
    if (status is McpOAuthStatus.Unavailable || status is McpOAuthStatus.NotConfigured) {
        return McpOAuthAction.NONE
    }
    if (authorizationInProgress) return McpOAuthAction.CANCEL
    if (busy) return McpOAuthAction.NONE
    return when (status) {
        is McpOAuthStatus.Authorized -> McpOAuthAction.REVOKE
        is McpOAuthStatus.Expired -> McpOAuthAction.REAUTHORIZE
        is McpOAuthStatus.NotAuthorized -> McpOAuthAction.AUTHORIZE
        is McpOAuthStatus.Unavailable, is McpOAuthStatus.NotConfigured -> McpOAuthAction.NONE
    }
}

/** 状态文案槽位：Compose 侧用 `stringResource` 映射成三语文案，测试侧只比较枚举。 */
internal enum class McpOAuthStatusLabel { NOT_CONFIGURED, NOT_AUTHORIZED, AUTHORIZED, EXPIRED, UNAVAILABLE }

/** 状态 → 文案槽位。纯函数，和 [resolveMcpOAuthAction] 一样不依赖 Compose 运行时。 */
internal fun mcpOAuthStatusLabel(status: McpOAuthStatus): McpOAuthStatusLabel = when (status) {
    is McpOAuthStatus.NotConfigured -> McpOAuthStatusLabel.NOT_CONFIGURED
    is McpOAuthStatus.NotAuthorized -> McpOAuthStatusLabel.NOT_AUTHORIZED
    is McpOAuthStatus.Authorized -> McpOAuthStatusLabel.AUTHORIZED
    is McpOAuthStatus.Expired -> McpOAuthStatusLabel.EXPIRED
    is McpOAuthStatus.Unavailable -> McpOAuthStatusLabel.UNAVAILABLE
}

@StringRes
private fun mcpOAuthStatusLabelRes(label: McpOAuthStatusLabel): Int = when (label) {
    McpOAuthStatusLabel.NOT_CONFIGURED -> R.string.mcp_oauth_status_not_configured
    McpOAuthStatusLabel.NOT_AUTHORIZED -> R.string.mcp_oauth_status_not_authorized
    McpOAuthStatusLabel.AUTHORIZED -> R.string.mcp_oauth_status_authorized
    McpOAuthStatusLabel.EXPIRED -> R.string.mcp_oauth_status_expired
    McpOAuthStatusLabel.UNAVAILABLE -> R.string.mcp_oauth_status_unavailable
}

/** 动作 → 按钮文案；[McpOAuthAction.NONE] 返回 null，按钮因此整块不存在。 */
@StringRes
private fun mcpOAuthActionLabelRes(action: McpOAuthAction): Int? = when (action) {
    McpOAuthAction.AUTHORIZE -> R.string.mcp_oauth_action_authorize
    McpOAuthAction.REAUTHORIZE -> R.string.mcp_oauth_action_reauthorize
    McpOAuthAction.CANCEL -> R.string.mcp_oauth_action_cancel
    McpOAuthAction.REVOKE -> R.string.mcp_oauth_action_revoke
    McpOAuthAction.NONE -> null
}

/**
 * MCP 服务器详情页的 OAuth 授权区块：标题 + 一行状态 + 主操作 + 可选错误行。
 *
 * 纯展示 + 回调，自己不发起任何请求；[busy] 时按钮置灰并换成「等待浏览器…」，
 * 服务器公布不了 OAuth 元数据时只剩一句去手工填 Bearer 令牌的提示。
 */
@Composable
internal fun McpOAuthSection(
    status: McpOAuthStatus,
    busy: Boolean,
    authorizationInProgress: Boolean,
    errorMessage: String?,
    onAuthorize: () -> Unit,
    onCancel: () -> Unit,
    onRevoke: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val action = resolveMcpOAuthAction(status, authorizationInProgress, busy)
    val actionLabelRes = mcpOAuthActionLabelRes(action)
    val statusLabel = mcpOAuthStatusLabel(status)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.mcp_oauth_title),
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = mcpOAuthStatusText(status, statusLabel),
            style = MiuixTheme.textStyles.body2,
            color = when (statusLabel) {
                McpOAuthStatusLabel.AUTHORIZED -> MiuixTheme.colorScheme.primary
                McpOAuthStatusLabel.EXPIRED -> MiuixTheme.colorScheme.error
                else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
            },
        )
        // 服务器不公布 OAuth 元数据时按钮一律不出现，只留一条手工填令牌的出路。
        if (status is McpOAuthStatus.Unavailable) {
            Text(
                text = stringResource(R.string.mcp_oauth_unsupported_hint),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        if (errorMessage != null) {
            Text(
                text = errorMessage,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.error,
            )
        }
        if (actionLabelRes != null) {
            // 同一时刻只有一个主操作，占满一行；窄屏 320dp / fontScale 2 也不会把「等待浏览器…」挤成两行。
            // 用 FlowRow 而不是 Row，是为了和 McpConnectionHealthPanel 一样，将来加第二个按钮时自动换行。
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EtaTextButton(
                    text = if (busy) {
                        stringResource(R.string.mcp_oauth_action_waiting)
                    } else {
                        stringResource(actionLabelRes)
                    },
                    onClick = {
                        when (action) {
                            McpOAuthAction.AUTHORIZE, McpOAuthAction.REAUTHORIZE -> onAuthorize()
                            McpOAuthAction.CANCEL -> onCancel()
                            McpOAuthAction.REVOKE -> onRevoke()
                            McpOAuthAction.NONE -> Unit
                        }
                    },
                    enabled = !busy,
                    colors = if (action == McpOAuthAction.AUTHORIZE || action == McpOAuthAction.REAUTHORIZE) {
                        ButtonDefaults.textButtonColorsPrimary()
                    } else {
                        ButtonDefaults.textButtonColors()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun mcpOAuthStatusText(status: McpOAuthStatus, label: McpOAuthStatusLabel): String =
    when (label) {
        McpOAuthStatusLabel.AUTHORIZED -> {
            val expiresAt = (status as? McpOAuthStatus.Authorized)?.expiresAtEpochSeconds
            if (expiresAt != null) {
                stringResource(R.string.mcp_oauth_status_authorized, oauthExpiryText(expiresAt))
            } else {
                // Android 的单条字符串没法同时接受「带日期」和「零参数」两种调用，
                // 不带到期时间的形态单独一条资源，免得界面上冒出字面量 %1$s。
                stringResource(R.string.mcp_oauth_status_authorized_no_expiry)
            }
        }
        McpOAuthStatusLabel.UNAVAILABLE, McpOAuthStatusLabel.NOT_CONFIGURED,
        McpOAuthStatusLabel.NOT_AUTHORIZED, McpOAuthStatusLabel.EXPIRED ->
            stringResource(mcpOAuthStatusLabelRes(label))
    }

/** 到期时间按本机时区的短日期 + 时间展示；纯展示，不参与任何判定。 */
private fun oauthExpiryText(epochSeconds: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
        .format(Date(epochSeconds.coerceIn(0L, MAX_OAUTH_EPOCH_SECONDS) * 1_000L))

/** 9999-12-31T23:59:59Z。超过它的秒数一定是坏数据，先夹住再乘 1000，避免乘法溢出到 1970。 */
private const val MAX_OAUTH_EPOCH_SECONDS = 253_402_300_799L
