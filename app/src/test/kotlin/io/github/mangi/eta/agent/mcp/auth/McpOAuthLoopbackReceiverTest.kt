package io.github.mangi.eta.agent.mcp.auth

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 纯 JVM 测试（无 Robolectric）：真实绑定 127.0.0.1 的临时端口，用 HttpURLConnection
 * 模拟浏览器那条重定向请求。所有超时都很短，整类控制在数秒内。
 */
class McpOAuthLoopbackReceiverTest {

    private val loopback: InetAddress = InetAddress.getByName("127.0.0.1")

    @Test
    fun redirectUriUsesBoundLoopbackPortAndDefaultPath() {
        val receiver = McpOAuthLoopbackReceiver(bindAddress = loopback)
        try {
            assertEquals("绑定前端口没有意义", 0, receiver.port)

            receiver.start()
            val redirectUri = receiver.redirectUri
            assertTrue(
                "redirectUri 应为 http://127.0.0.1:<port>/callback，实际 $redirectUri",
                Regex("^http://127\\.0\\.0\\.1:\\d+/callback$").matches(redirectUri),
            )
            assertEquals("http://127.0.0.1:${receiver.port}/callback", redirectUri)

            receiver.start()
            assertEquals("start() 应当幂等", redirectUri, receiver.redirectUri)
        } finally {
            receiver.close()
        }
    }

    @Test
    fun successCallbackDecodesCodeStateAndIssuer() {
        val receiver = McpOAuthLoopbackReceiver(bindAddress = loopback)
        receiver.start()
        val waiter = CallbackWaiter(receiver, timeoutMillis = 5_000L)
        try {
            val response = get(
                receiver,
                "/callback?code=code%20123&state=state%2Fvalue&iss=https%3A%2F%2Fauth.example.com",
            )
            assertEquals(200, response.status)
            assertTrue("回调页应是最小 HTML，实际 ${response.body}", response.body.contains("<!doctype html>"))
            assertTrue("回调页应提示可以返回 Eta", response.body.contains("授权已完成，可以返回 Eta"))
            assertFalse("不得把授权码回显进页面", response.body.contains("code 123"))

            val result = waiter.await()
            assertTrue("应解析成 Success，实际 $result", result is OAuthCallbackResult.Success)
            val success = result as OAuthCallbackResult.Success
            assertEquals("code 123", success.code)
            assertEquals("state/value", success.state)
            assertEquals("https://auth.example.com", success.issuer)
        } finally {
            receiver.close()
        }
    }

    @Test
    fun errorCallbackIsReportedAsFailure() {
        val receiver = McpOAuthLoopbackReceiver(bindAddress = loopback)
        receiver.start()
        val waiter = CallbackWaiter(receiver, timeoutMillis = 5_000L)
        try {
            val response = get(
                receiver,
                "/callback?error=access_denied&error_description=user%20denied&state=st",
            )
            assertEquals(200, response.status)
            assertTrue(response.body.contains("<!doctype html>"))

            val result = waiter.await()
            assertTrue("应解析成 Failure，实际 $result", result is OAuthCallbackResult.Failure)
            val failure = result as OAuthCallbackResult.Failure
            assertEquals("access_denied", failure.error)
            assertEquals("user denied", failure.errorDescription)
        } finally {
            receiver.close()
        }
    }

    @Test
    fun wrongPathReturns404AndTheReceiverKeepsWaiting() {
        val receiver = McpOAuthLoopbackReceiver(bindAddress = loopback)
        receiver.start()
        val waiter = CallbackWaiter(receiver, timeoutMillis = 5_000L)
        try {
            val wrongPath = get(receiver, "/other?code=wrong&state=st")
            assertEquals(404, wrongPath.status)
            assertFalse("404 页面不应宣告授权完成", wrongPath.body.contains("授权已完成"))

            assertEquals(200, get(receiver, "/callback?code=right&state=st").status)

            val success = waiter.await() as OAuthCallbackResult.Success
            assertEquals("right", success.code)
        } finally {
            receiver.close()
        }
    }

    @Test
    fun callbackWithoutCodeOrErrorReturns400AndKeepsWaiting() {
        val receiver = McpOAuthLoopbackReceiver(bindAddress = loopback)
        receiver.start()
        val waiter = CallbackWaiter(receiver, timeoutMillis = 5_000L)
        try {
            assertEquals(400, get(receiver, "/callback?state=only-state").status)

            assertEquals(200, get(receiver, "/callback?code=later-code&state=only-state").status)

            val success = waiter.await() as OAuthCallbackResult.Success
            assertEquals("later-code", success.code)
            assertEquals("only-state", success.state)
        } finally {
            receiver.close()
        }
    }

    @Test
    fun faviconRequestIsIgnoredAndDoesNotConsumeTheCallback() {
        val receiver = McpOAuthLoopbackReceiver(bindAddress = loopback)
        receiver.start()
        val waiter = CallbackWaiter(receiver, timeoutMillis = 5_000L)
        try {
            val favicon = get(receiver, "/favicon.ico")
            assertEquals(404, favicon.status)
            assertFalse(favicon.body.contains("授权已完成"))

            assertEquals(200, get(receiver, "/callback?code=abc&state=xyz").status)

            val success = waiter.await() as OAuthCallbackResult.Success
            assertEquals("abc", success.code)
            assertEquals("xyz", success.state)
        } finally {
            receiver.close()
        }
    }

    @Test
    fun awaitCallbackReturnsTimedOutWhenNoCallbackArrives() {
        val receiver = McpOAuthLoopbackReceiver(bindAddress = loopback)
        receiver.start()
        try {
            val startedAt = System.currentTimeMillis()
            val result = receiver.awaitCallback(timeoutMillis = 200L)
            val elapsed = System.currentTimeMillis() - startedAt

            assertSame(OAuthCallbackResult.TimedOut, result)
            assertTrue("200ms 的超时不应拖长，实际 ${elapsed}ms", elapsed in 150L..2_000L)
        } finally {
            receiver.close()
        }
    }

    @Test
    fun closeInterruptsAPendingWaitWithTimedOut() {
        val receiver = McpOAuthLoopbackReceiver(bindAddress = loopback)
        receiver.start()
        val waiter = CallbackWaiter(receiver, timeoutMillis = 10_000L)
        try {
            // 给等待线程一点时间真正阻塞在 accept() 上。
            Thread.sleep(150L)

            val startedAt = System.currentTimeMillis()
            receiver.close()
            val result = waiter.await(millis = 3_000L)
            val elapsed = System.currentTimeMillis() - startedAt

            assertSame(OAuthCallbackResult.TimedOut, result)
            assertTrue("close() 后应在一个轮询分片内返回，实际 ${elapsed}ms", elapsed < 2_000L)
        } finally {
            receiver.close()
        }
    }

    @Test
    fun customPathIsUsedForMatchingAndRedirectUri() {
        val receiver = McpOAuthLoopbackReceiver(path = "/oauth/cb", bindAddress = loopback)
        receiver.start()
        val waiter = CallbackWaiter(receiver, timeoutMillis = 5_000L)
        try {
            assertEquals("http://127.0.0.1:${receiver.port}/oauth/cb", receiver.redirectUri)
            assertEquals(404, get(receiver, "/callback?code=nope").status)
            assertEquals(200, get(receiver, "/oauth/cb?code=hit&state=s").status)

            val success = waiter.await() as OAuthCallbackResult.Success
            assertEquals("hit", success.code)
        } finally {
            receiver.close()
        }
    }

    @Test
    fun ipv6LoopbackRedirectUriUsesBracketedHost() {
        val ipv6 = runCatching { InetAddress.getByName("::1") }.getOrNull()
        assumeTrue("当前环境没有 ::1", ipv6 != null)

        val receiver = McpOAuthLoopbackReceiver(bindAddress = ipv6!!)
        try {
            val bound = runCatching { receiver.start() }
            assumeTrue("当前环境无法绑定 ::1：${bound.exceptionOrNull()?.message}", bound.isSuccess)

            val redirectUri = receiver.redirectUri
            assertTrue("IPv6 回环应写成 [::1]，实际 $redirectUri", redirectUri.startsWith("http://[::1]:"))
            assertTrue(redirectUri.endsWith("/callback"))
        } finally {
            receiver.close()
        }
    }

    // ------------------------------------------------------------------
    // 测试辅助
    // ------------------------------------------------------------------

    private data class HttpResponse(val status: Int, val body: String)

    /**
     * 在独立线程上跑 [McpOAuthLoopbackReceiver.awaitCallback]，把结果或异常带回来。
     * 线程是 daemon：即使断言失败提前退出，也不会拖住测试 JVM。
     */
    private class CallbackWaiter(
        private val receiver: McpOAuthLoopbackReceiver,
        timeoutMillis: Long,
    ) {
        private val value = AtomicReference<OAuthCallbackResult>()
        private val failure = AtomicReference<Throwable>()
        private val worker = Thread({
            try {
                value.set(receiver.awaitCallback(timeoutMillis))
            } catch (error: Throwable) {
                failure.set(error)
            }
        }, "oauth-loopback-receiver-test").apply {
            isDaemon = true
            start()
        }

        fun await(millis: Long = 5_000L): OAuthCallbackResult {
            worker.join(millis)
            assertFalse("awaitCallback 未在 ${millis}ms 内返回", worker.isAlive)
            failure.get()?.let { throw AssertionError("awaitCallback 抛出异常：${it.message}", it) }
            return value.get() ?: throw AssertionError("awaitCallback 没有返回任何结果")
        }
    }

    private fun get(receiver: McpOAuthLoopbackReceiver, pathAndQuery: String): HttpResponse {
        val connection = URL("http://127.0.0.1:${receiver.port}$pathAndQuery")
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 2_000
        connection.readTimeout = 2_000
        connection.instanceFollowRedirects = false
        connection.requestMethod = "GET"
        connection.setRequestProperty("Connection", "close")
        return try {
            val status = connection.responseCode
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            HttpResponse(status, body)
        } finally {
            connection.disconnect()
        }
    }
}
