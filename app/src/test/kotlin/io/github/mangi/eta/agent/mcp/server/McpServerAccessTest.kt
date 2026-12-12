package io.github.mangi.eta.agent.mcp.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** 访问策略：来源网段、Host、Origin、令牌校验与失败限速。 */
class McpServerAccessTest {

    private val expectedToken = "eta_test_token"
    private val loopback = InetAddress.getLoopbackAddress()
    private val publicAddress = InetAddress.getByName("8.8.8.8")
    private val lanAddress = InetAddress.getByName("192.168.1.10")

    private fun access(lanEnabled: Boolean = true, token: String? = expectedToken) =
        McpServerAccess(token = { token }, lanEnabled = { lanEnabled })

    private fun request(
        remote: InetAddress,
        headers: Map<String, String> = emptyMap(),
        host: String? = "127.0.0.1",
    ) = McpHttpRequest(
        method = "POST",
        target = "/mcp",
        headers = buildMap {
            host?.let { put("host", it) }
            headers.forEach { (k, v) -> put(k, v) }
        },
        body = ByteArray(0),
        remoteAddress = remote,
    )

    private fun bearer(token: String) = mapOf("authorization" to "Bearer $token")

    @Test
    fun loopbackRequestWithCorrectTokenIsAllowed() {
        val decision = access().check(request(loopback, bearer(expectedToken)))
        assertTrue(decision is McpServerAccess.Decision.Allowed)
    }

    @Test
    fun missingTokenIsRejectedWithUnauthorized() {
        val decision = access().check(request(loopback))
        assertTrue(decision is McpServerAccess.Decision.Denied)
        assertEquals(401, (decision as McpServerAccess.Decision.Denied).status)
    }

    @Test
    fun wrongTokenIsRejectedWithUnauthorized() {
        val decision = access().check(request(loopback, bearer("eta_wrong")))
        assertTrue(decision is McpServerAccess.Decision.Denied)
        assertEquals(401, (decision as McpServerAccess.Decision.Denied).status)
    }

    @Test
    fun blankTokenSupplierReturnsServiceUnavailable() {
        val decision = access(token = null).check(request(loopback, bearer(expectedToken)))
        assertTrue(decision is McpServerAccess.Decision.Denied)
        assertEquals(503, (decision as McpServerAccess.Decision.Denied).status)
    }

    @Test
    fun publicNonLoopbackAddressIsForbiddenEvenWhenLanEnabled() {
        val decision = access(lanEnabled = true).check(request(publicAddress, bearer(expectedToken)))
        assertTrue(decision is McpServerAccess.Decision.Denied)
        assertEquals(403, (decision as McpServerAccess.Decision.Denied).status)
    }

    @Test
    fun lanAddressIsAllowedWhenLanEnabled() {
        val decision = access(lanEnabled = true).check(request(lanAddress, bearer(expectedToken)))
        assertTrue(decision is McpServerAccess.Decision.Allowed)
    }

    @Test
    fun lanAddressIsForbiddenWhenLanDisabled() {
        val decision = access(lanEnabled = false).check(request(lanAddress, bearer(expectedToken)))
        assertTrue(decision is McpServerAccess.Decision.Denied)
        assertEquals(403, (decision as McpServerAccess.Decision.Denied).status)
    }

    @Test
    fun originHeaderIsRejectedToBlockDnsRebinding() {
        val decision = access().check(
            request(loopback, bearer(expectedToken) + mapOf("origin" to "https://evil.example")),
        )
        assertTrue(decision is McpServerAccess.Decision.Denied)
        assertEquals(403, (decision as McpServerAccess.Decision.Denied).status)
    }

    @Test
    fun nonLoopbackHostIsForbiddenWhenLanDisabled() {
        val decision = access(lanEnabled = false).check(
            request(loopback, bearer(expectedToken), host = "192.168.1.1"),
        )
        assertTrue(decision is McpServerAccess.Decision.Denied)
        assertEquals(403, (decision as McpServerAccess.Decision.Denied).status)
    }

    @Test
    fun loopbackHostVariantsAreAccepted() {
        val access = access(lanEnabled = false)
        listOf("localhost", "127.0.0.1", "[::1]").forEach { host ->
            val decision = access.check(request(loopback, bearer(expectedToken), host = host))
            assertTrue("host $host should be allowed", decision is McpServerAccess.Decision.Allowed)
        }
    }

    @Test
    fun repeatedFailuresAreRateLimitedWithRetryAfter() {
        val access = access()
        repeat(10) {
            val decision = access.check(request(loopback, bearer("eta_wrong")))
            assertEquals(401, (decision as McpServerAccess.Decision.Denied).status)
        }
        val blocked = access.check(request(loopback, bearer("eta_wrong")))
        assertTrue(blocked is McpServerAccess.Decision.Denied)
        assertEquals(429, (blocked as McpServerAccess.Decision.Denied).status)
        assertNotNull(blocked.headers["Retry-After"])
    }

    @Test
    fun successfulTokenResetsFailureWindow() {
        val access = access()
        repeat(5) { access.check(request(loopback, bearer("eta_wrong"))) }
        val reset = access.check(request(loopback, bearer(expectedToken)))
        assertTrue(reset is McpServerAccess.Decision.Allowed)
        val next = access.check(request(loopback, bearer("eta_wrong")))
        assertEquals(401, (next as McpServerAccess.Decision.Denied).status)
    }

    @Test
    fun privateNetworkHelpersRecognizeCommonRanges() {
        assertTrue(McpServerAccess.isPrivateNetwork(InetAddress.getByName("10.0.0.1")))
        assertTrue(McpServerAccess.isPrivateNetwork(InetAddress.getByName("172.16.4.5")))
        assertTrue(McpServerAccess.isPrivateNetwork(InetAddress.getByName("192.168.0.7")))
        assertFalse(McpServerAccess.isPrivateNetwork(InetAddress.getByName("8.8.8.8")))
    }

    @Test
    fun admitRemoteFollowsLanSwitchAndRangeRules() {
        assertTrue(McpServerAccess.admitRemote(loopback, lanEnabled = false))
        assertTrue(McpServerAccess.admitRemote(lanAddress, lanEnabled = true))
        assertFalse(McpServerAccess.admitRemote(lanAddress, lanEnabled = false))
        assertFalse(McpServerAccess.admitRemote(publicAddress, lanEnabled = true))
    }

    @Test
    fun excludedInterfacesAreCellularAndVpnLinks() {
        val cellular = setOf("rmnet0")
        val vpn = setOf("tun0")
        assertTrue(McpServerAccess.isExcludedInterface("rmnet0", cellular, vpn))
        assertTrue(McpServerAccess.isExcludedInterface("tun0", cellular, vpn))
        assertFalse(McpServerAccess.isExcludedInterface("wlan0", cellular, vpn))
        assertFalse(McpServerAccess.isExcludedInterface(null, cellular, vpn))
    }

    @Test
    fun lanPrivateHostAcceptsLocalAddressAndRejectsPublicName() {
        assertTrue(McpServerAccess.isLanPrivateHost("192.168.1.10:8790"))
        assertTrue(McpServerAccess.isLanPrivateHost("[::1]"))
        assertFalse(McpServerAccess.isLanPrivateHost("evil.example"))
        assertFalse(McpServerAccess.isLanPrivateHost("8.8.8.8"))
    }

    @Test
    fun lanEnabledAlsoRejectsNonLocalHostHeader() {
        val decision = access(lanEnabled = true).check(
            request(loopback, bearer(expectedToken), host = "evil.example"),
        )
        assertTrue(decision is McpServerAccess.Decision.Denied)
        assertEquals(403, (decision as McpServerAccess.Decision.Denied).status)
    }
}
