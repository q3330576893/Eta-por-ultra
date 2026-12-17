package io.github.mangi.eta.agent.mcp.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * OAuth 端点校验：HTTPS 为默认要求，只有真正的回环地址才允许明文 HTTP。
 */
class McpOAuthRequestFactoryTest {

    @Test
    fun acceptsHttpsEndpoints() {
        assertEquals(
            "https://auth.example.com/token",
            McpOAuthRequestFactory.validateOAuthUrl(" https://auth.example.com/token "),
        )
    }

    @Test
    fun acceptsLoopbackHttpEndpoints() {
        assertEquals(
            "http://127.0.0.1:8123/callback",
            McpOAuthRequestFactory.validateOAuthUrl("http://127.0.0.1:8123/callback"),
        )
        assertEquals(
            "http://localhost:8123/callback",
            McpOAuthRequestFactory.validateOAuthUrl("http://localhost:8123/callback"),
        )
        assertEquals(
            "http://[::1]:8123/callback",
            McpOAuthRequestFactory.validateOAuthUrl("http://[::1]:8123/callback"),
        )
    }

    @Test
    fun rejectsHostLookalikesThatOnlyStartWithTheLoopbackPrefix() {
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("http://127.0.0.1.evil.example/token"))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("http://127.example.com/token"))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("http://127.0.0.1@evil.example/token"))
    }

    @Test
    fun rejectsPrivateAndPublicPlainHttpEndpoints() {
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("http://10.0.0.7/token"))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("http://169.254.169.254/latest/meta-data/"))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("http://example.com/token"))
    }

    @Test
    fun rejectsMalformedOrCredentialBearingUrls() {
        assertNull(McpOAuthRequestFactory.validateOAuthUrl(""))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("   "))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("ftp://auth.example.com/token"))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("https://user:secret@auth.example.com/token"))
        assertNull(McpOAuthRequestFactory.validateOAuthUrl("https://auth.example.com/token#frag"))
    }
}
