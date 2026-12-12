package io.github.mangi.eta.agent.mcp.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 接连接/解析与工具执行分池：多条慢调用（模拟等待确认）挂起时，新的 ping/initialize
 * 仍能被及时处理，而不是被占满的工作线程顶成 503。
 */
class McpHttpServerConcurrencyTest {

    private fun connect(server: McpHttpServer, target: String): HttpURLConnection =
        (URL("http://127.0.0.1:${server.port}$target").openConnection() as HttpURLConnection).apply {
            connectTimeout = 3_000
            readTimeout = 5_000
            requestMethod = "POST"
            doOutput = true
        }

    @Test
    fun fastRequestStaysResponsiveWhileSlowCallsArePending() {
        val slowCompleted = AtomicInteger(0)
        val server = McpHttpServer(
            listOf(InetAddress.getByName("127.0.0.1")),
            0,
            handler = { request ->
                if (request.path == "/slow") {
                    Thread.sleep(1_500)
                    slowCompleted.incrementAndGet()
                    McpHttpResponse(200, "slow")
                } else {
                    McpHttpResponse(200, "pong")
                }
            },
        ).start()
        try {
            val slowCount = 2
            val ready = CountDownLatch(slowCount)
            val slowThreads = (0 until slowCount).map {
                Thread {
                    ready.countDown()
                    runCatching { connect(server, "/slow").apply { responseCode }.disconnect() }
                }.apply { start() }
            }
            ready.await(5, TimeUnit.SECONDS)

            val started = System.currentTimeMillis()
            val fast = connect(server, "/initialize")
            val fastCode = fast.responseCode
            fast.disconnect()
            val fastElapsed = System.currentTimeMillis() - started

            assertEquals(200, fastCode)
            assertTrue("快速请求不应被慢调用阻塞（${fastElapsed}ms）", fastElapsed < 1_000)

            slowThreads.forEach { it.join(5_000) }
            assertEquals(slowCount, slowCompleted.get())
        } finally {
            server.close()
        }
    }
}
