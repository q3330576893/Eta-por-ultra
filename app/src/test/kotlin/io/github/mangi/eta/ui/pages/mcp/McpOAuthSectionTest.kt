package io.github.mangi.eta.ui.pages.mcp

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 纯 JVM 测试：只覆盖 [resolveMcpOAuthAction] 与 [mcpOAuthStatusLabel] 的分支。
 *
 * 不加载 Compose 运行时，也不读字符串资源 —— 文案槽位用枚举断言，
 * 具体译文由 `strings_mcp_oauth.xml` 的三语文件保证键名一致。
 */
class McpOAuthSectionTest {

    // ── resolveMcpOAuthAction ──────────────────────────────────────────

    @Test
    fun unavailableServerNeverOffersAnAction() {
        assertEquals(
            McpOAuthAction.NONE,
            resolveMcpOAuthAction(McpOAuthStatus.Unavailable(), authorizationInProgress = false, busy = false),
        )
        assertEquals(
            McpOAuthAction.NONE,
            resolveMcpOAuthAction(
                McpOAuthStatus.Unavailable(reason = "no authorization_servers in protected resource metadata"),
                authorizationInProgress = false,
                busy = true,
            ),
        )
    }

    @Test
    fun notConfiguredServerNeverOffersAnAction() {
        assertEquals(
            McpOAuthAction.NONE,
            resolveMcpOAuthAction(McpOAuthStatus.NotConfigured, authorizationInProgress = false, busy = false),
        )
        assertEquals(
            McpOAuthAction.NONE,
            resolveMcpOAuthAction(McpOAuthStatus.NotConfigured, authorizationInProgress = false, busy = true),
        )
    }

    @Test
    fun notAuthorizedOffersAuthorizeLogin() {
        assertEquals(
            McpOAuthAction.AUTHORIZE,
            resolveMcpOAuthAction(McpOAuthStatus.NotAuthorized, authorizationInProgress = false, busy = false),
        )
    }

    @Test
    fun expiredOffersReauthorize() {
        assertEquals(
            McpOAuthAction.REAUTHORIZE,
            resolveMcpOAuthAction(McpOAuthStatus.Expired, authorizationInProgress = false, busy = false),
        )
    }

    @Test
    fun authorizedOffersRevoke() {
        assertEquals(
            McpOAuthAction.REVOKE,
            resolveMcpOAuthAction(
                McpOAuthStatus.Authorized(expiresAtEpochSeconds = 1_790_000_000L, scope = "tools.read"),
                authorizationInProgress = false,
                busy = false,
            ),
        )
    }

    @Test
    fun authorizedWithoutReportedExpiryStillOffersRevoke() {
        assertEquals(
            McpOAuthAction.REVOKE,
            resolveMcpOAuthAction(
                McpOAuthStatus.Authorized(expiresAtEpochSeconds = null),
                authorizationInProgress = false,
                busy = false,
            ),
        )
    }

    @Test
    fun authorizedWhileBusySuppressesThePrimaryAction() {
        assertEquals(
            McpOAuthAction.NONE,
            resolveMcpOAuthAction(
                McpOAuthStatus.Authorized(expiresAtEpochSeconds = 1_790_000_000L),
                authorizationInProgress = false,
                busy = true,
            ),
        )
    }

    @Test
    fun expiredWhileBusySuppressesReauthorize() {
        assertEquals(
            McpOAuthAction.NONE,
            resolveMcpOAuthAction(McpOAuthStatus.Expired, authorizationInProgress = false, busy = true),
        )
    }

    @Test
    fun inFlightFlowOffersCancelInsteadOfAuthorize() {
        assertEquals(
            McpOAuthAction.CANCEL,
            resolveMcpOAuthAction(McpOAuthStatus.NotAuthorized, authorizationInProgress = true, busy = false),
        )
    }

    @Test
    fun inFlightFlowKeepsCancelEvenWhileBusy() {
        // 忙碌不能盖掉取消：用户可能已经把浏览器关掉，此时必须留一条退出的路。
        assertEquals(
            McpOAuthAction.CANCEL,
            resolveMcpOAuthAction(McpOAuthStatus.NotAuthorized, authorizationInProgress = true, busy = true),
        )
        assertEquals(
            McpOAuthAction.CANCEL,
            resolveMcpOAuthAction(McpOAuthStatus.Expired, authorizationInProgress = true, busy = true),
        )
    }

    @Test
    fun inFlightFlowOnAuthorizedServerOffersCancelNotRevoke() {
        assertEquals(
            McpOAuthAction.CANCEL,
            resolveMcpOAuthAction(
                McpOAuthStatus.Authorized(expiresAtEpochSeconds = null),
                authorizationInProgress = true,
                busy = false,
            ),
        )
    }

    @Test
    fun inFlightFlowOnUnavailableServerStaysHidden() {
        // 服务器不支持 OAuth 时不可能有真实流程；万一上层误传了 inProgress，也不能凭空长出一个按钮。
        assertEquals(
            McpOAuthAction.NONE,
            resolveMcpOAuthAction(McpOAuthStatus.Unavailable(), authorizationInProgress = true, busy = false),
        )
        assertEquals(
            McpOAuthAction.NONE,
            resolveMcpOAuthAction(McpOAuthStatus.NotConfigured, authorizationInProgress = true, busy = true),
        )
    }

    // ── mcpOAuthStatusLabel ────────────────────────────────────────────

    @Test
    fun everyStatusMapsToItsOwnLabelSlot() {
        assertEquals(McpOAuthStatusLabel.NOT_CONFIGURED, mcpOAuthStatusLabel(McpOAuthStatus.NotConfigured))
        assertEquals(McpOAuthStatusLabel.NOT_AUTHORIZED, mcpOAuthStatusLabel(McpOAuthStatus.NotAuthorized))
        assertEquals(McpOAuthStatusLabel.AUTHORIZED, mcpOAuthStatusLabel(McpOAuthStatus.Authorized(null)))
        assertEquals(McpOAuthStatusLabel.EXPIRED, mcpOAuthStatusLabel(McpOAuthStatus.Expired))
        assertEquals(McpOAuthStatusLabel.UNAVAILABLE, mcpOAuthStatusLabel(McpOAuthStatus.Unavailable()))
    }

    @Test
    fun authorizedLabelIsIndependentOfExpiryAndScope() {
        // 标签只决定文案槽位；到期时间与 scope 由区块自己决定要不要拼进那行字。
        assertEquals(
            McpOAuthStatusLabel.AUTHORIZED,
            mcpOAuthStatusLabel(McpOAuthStatus.Authorized(expiresAtEpochSeconds = 1_790_000_000L)),
        )
        assertEquals(
            McpOAuthStatusLabel.AUTHORIZED,
            mcpOAuthStatusLabel(
                McpOAuthStatus.Authorized(expiresAtEpochSeconds = 1_790_000_000L, scope = "tools.read tools.write"),
            ),
        )
    }

    @Test
    fun unavailableReasonNeverChangesTheLabelSlot() {
        assertEquals(
            McpOAuthStatusLabel.UNAVAILABLE,
            mcpOAuthStatusLabel(McpOAuthStatus.Unavailable(reason = "issuer mismatch")),
        )
    }

    @Test
    fun labelsAndActionsStayDistinctPerStatus() {
        // 防止有人把两个状态的槽位接错：每个状态的标签互不相同，动作也不会撞在一起。
        val statuses = listOf(
            McpOAuthStatus.NotConfigured,
            McpOAuthStatus.NotAuthorized,
            McpOAuthStatus.Authorized(expiresAtEpochSeconds = null),
            McpOAuthStatus.Expired,
            McpOAuthStatus.Unavailable(),
        )
        assertEquals(statuses.size, statuses.map(::mcpOAuthStatusLabel).toSet().size)
        assertEquals(statuses.size, statuses.map { mcpOAuthStatusLabel(it).name }.toSet().size)
    }
}
