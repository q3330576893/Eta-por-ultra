package io.github.mangi.eta.agent.mcp

import io.github.mangi.eta.agent.mcp.auth.OAuthRefresher
import io.github.mangi.eta.data.model.McpAuthorizationType
import io.github.mangi.eta.data.model.McpServerSetting
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具调用路径上的一次性认证自愈：只有「OAUTH 服务器 + 认证失败」才续期重试一次，
 * 其余情况一律保留最初那次失败，且不会出现第三次调用。
 */
class McpToolAuthRetryTest {

    @Test
    fun nonOauthServerNeverRefreshes() {
        val refresher = FakeRefresher()
        val retry = McpToolAuthRetry(refresher)
        val failure = authFailure()
        var calls = 0

        val thrown = runCatching {
            retry.run(server = server(McpAuthorizationType.BEARER), bearerToken = "stale", reload = { "fresh" }) {
                calls++
                throw failure
            }
        }.exceptionOrNull()

        assertSame(failure, thrown)
        assertEquals(1, calls)
        assertFalse(refresher.called)
    }

    @Test
    fun oauthServerRetriesOnceWithRefreshedToken() {
        val refresher = FakeRefresher()
        val retry = McpToolAuthRetry(refresher)
        val tokens = mutableListOf<String?>()

        val content = retry.run(
            server = server(McpAuthorizationType.OAUTH),
            bearerToken = "stale",
            reload = { "fresh" },
        ) { token ->
            tokens += token
            if (token == "stale") throw authFailure()
            "ok"
        }

        assertEquals("ok", content)
        assertEquals(listOf("stale", "fresh"), tokens)
        assertTrue(refresher.called)
    }

    @Test
    fun failedRefreshKeepsOriginalFailureAndCallsOnce() {
        val refresher = FakeRefresher(refreshed = false)
        val retry = McpToolAuthRetry(refresher)
        val failure = authFailure()
        var calls = 0

        val thrown = runCatching {
            retry.run(server = server(McpAuthorizationType.OAUTH), bearerToken = "stale", reload = { "fresh" }) {
                calls++
                throw failure
            }
        }.exceptionOrNull()

        assertSame(failure, thrown)
        assertEquals(1, calls)
        assertTrue(refresher.called)
    }

    @Test
    fun blankReloadedTokenKeepsOriginalFailure() {
        val retry = McpToolAuthRetry(FakeRefresher())
        val failure = authFailure()
        var calls = 0

        val thrown = runCatching {
            retry.run(server = server(McpAuthorizationType.OAUTH), bearerToken = "stale", reload = { "  " }) {
                calls++
                throw failure
            }
        }.exceptionOrNull()

        assertSame(failure, thrown)
        assertEquals(1, calls)
    }

    @Test
    fun nonAuthenticationFailureNeverRefreshes() {
        val refresher = FakeRefresher()
        val retry = McpToolAuthRetry(refresher)
        val failure = IOException("boom")
        var calls = 0

        val thrown = runCatching {
            retry.run(server = server(McpAuthorizationType.OAUTH), bearerToken = "stale", reload = { "fresh" }) {
                calls++
                throw failure
            }
        }.exceptionOrNull()

        assertSame(failure, thrown)
        assertEquals(1, calls)
        assertFalse(refresher.called)
    }

    @Test
    fun retryThatFailsAgainIsNotRetriedFurther() {
        val refresher = FakeRefresher()
        val retry = McpToolAuthRetry(refresher)
        val tokens = mutableListOf<String?>()

        val thrown = runCatching {
            retry.run(server = server(McpAuthorizationType.OAUTH), bearerToken = "stale", reload = { "fresh" }) { token ->
                tokens += token
                throw authFailure("仍然拒绝")
            }
        }.exceptionOrNull()

        assertEquals(listOf("stale", "fresh"), tokens)
        assertTrue(thrown is McpHttpStatusException)
        assertEquals(1, refresher.attempts)
    }

    private fun server(authorizationType: String): McpServerSetting =
        McpServerSetting(
            id = "srv",
            name = "测试服务器",
            url = "https://mcp.example.com/mcp",
            authorizationType = authorizationType,
        )

    private fun authFailure(message: String = "拒绝认证"): McpHttpStatusException =
        McpHttpStatusException(code = 401, safeMessage = message)

    private class FakeRefresher(private val refreshed: Boolean = true) : OAuthRefresher {
        var called = false
        var attempts = 0

        override suspend fun refreshNow(server: McpServerSetting): Boolean {
            called = true
            attempts++
            return refreshed
        }
    }
}
