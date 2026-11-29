package io.github.mangi.eta.agent.diagnostics

import android.app.Application
import io.github.mangi.eta.agent.model.AgentHttpClient
import io.github.mangi.eta.agent.model.ProviderRequestPurpose
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Authored loopback-only transport tests. They exercise the service, not a precomputed diagnostic DTO. */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class NetworkTransportProbeTest {
    private val environment = NetworkEnvironmentSnapshot(1234, "PRESENT", setOf("WIFI"), "NOT_REPORTED", fingerprint = "network-a")

    @Test
    fun directCloneUsesInheritedDnsAndRealListenerPhasesWithoutAuthOrBusinessPath() = runBlocking {
        LoopbackServer().use { server ->
            val dnsCalls = AtomicInteger()
            val authInterceptorCalls = AtomicInteger()
            val base = client(dnsCalls).newBuilder().addInterceptor {
                authInterceptorCalls.incrementAndGet()
                it.proceed(it.request().newBuilder().header("Authorization", "Bearer fixture-secret").build())
            }.build()
            val result = NetworkTransportProbe({ base }).newSession(
                "http://user:password@probe.invalid:${server.port}/v1/responses?api_key=query-secret#fragment-secret",
                ProviderRequestPurpose.CHAT, environment,
            ).run()
            assertEquals(NetworkProbeFailure.NONE, result.failure)
            assertEquals(204, result.httpCode)
            assertTrue(dnsCalls.get() >= 1)
            assertEquals(0, authInterceptorCalls.get())
            assertEquals(NetworkProxyKind.DIRECT, result.route.proxy)
            assertEquals(NetworkRouteEvidence.ACQUIRED, result.route.evidence)
            for (stage in listOf(NetworkProbeStage.DNS, NetworkProbeStage.CONNECT, NetworkProbeStage.HTTP)) {
                assertEquals(NetworkProbeStatus.COMPLETE, result.phase(stage).status)
            }
            assertEquals(NetworkProbeStatus.NOT_OBSERVED, result.phase(NetworkProbeStage.TLS).status)
            assertEquals(NetworkProbeStatus.NOT_OBSERVED, result.phase(NetworkProbeStage.STREAM).status)
            val request = server.requests.single()
            assertEquals("HEAD / HTTP/1.1", request.first())
            assertFalse(request.any { it.startsWith("Authorization:", true) || it.startsWith("Cookie:", true) || it.startsWith("Proxy-Authorization:", true) })
            assertFalse(request.joinToString().contains("query-secret"))
            assertFalse(result.exportText().contains("probe.invalid"))
            for (secret in listOf("password", "query-secret", "fixture-secret", "fragment-secret", "/v1/responses")) {
                assertFalse(result.exportText().contains(secret))
            }
        }
    }

    @Test
    fun selectorHttpProxyIsActuallyUsedWithoutResolvingOrContactingOrigin() = runBlocking {
        LoopbackServer().use { proxy ->
            val selections = AtomicInteger()
            val originDnsCalls = AtomicInteger()
            val selector = object : ProxySelector() {
                override fun select(uri: URI): List<Proxy> {
                    selections.incrementAndGet()
                    assertEquals("origin.invalid", uri.host)
                    assertEquals("/", uri.path)
                    assertEquals(null, uri.rawQuery)
                    return listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxy.port)))
                }
                override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) = Unit
            }
            val base = OkHttpClient.Builder().proxySelector(selector).dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    if (hostname == "origin.invalid") {
                        originDnsCalls.incrementAndGet()
                        throw UnknownHostException("origin DNS must not be called")
                    }
                    assertEquals("127.0.0.1", hostname)
                    return listOf(InetAddress.getByName("127.0.0.1"))
                }
            }).retryOnConnectionFailure(false).build()
            val session = NetworkTransportProbe({ base }).newSession("http://origin.invalid/private?q=secret", ProviderRequestPurpose.CHAT, environment)
            assertSame(selector, session.clientForProbe().proxySelector)
            val result = session.run()
            assertTrue(selections.get() >= 1)
            assertEquals(0, originDnsCalls.get())
            assertEquals(NetworkProbeFailure.NONE, result.failure)
            assertEquals(NetworkProxyKind.SELECTOR, result.configuredProxy)
            assertEquals(NetworkProxyKind.HTTP, result.route.proxy)
            assertEquals(proxy.port, result.route.proxyPort)
            assertEquals(NetworkRouteEvidence.ACQUIRED, result.route.evidence)
            assertTrue(result.proxyCandidates.contains(NetworkProxyKind.HTTP))
            assertEquals("HEAD http://origin.invalid/ HTTP/1.1", proxy.requests.single().first())
        }
    }

    @Test
    fun explicitHttpProxyOverridesSelectorAndIsInheritedForCompaction() = runBlocking {
        LoopbackServer().use { proxy ->
            val base = client().newBuilder().proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxy.port))).build()
            val result = NetworkTransportProbe({ purpose ->
                assertEquals(ProviderRequestPurpose.COMPACTION, purpose)
                base
            }).newSession("http://origin.invalid/v1", ProviderRequestPurpose.COMPACTION, environment).run()
            assertEquals(NetworkProxyKind.HTTP, result.configuredProxy)
            assertEquals(NetworkProxyKind.HTTP, result.route.proxy)
            assertEquals(204, result.httpCode)
            assertEquals(1, proxy.requests.size)
        }
    }

    @Test
    fun actualChatAndCompactionClientsRetainTlsDnsProxyAndNeverIncreaseTimeouts() {
        for (purpose in listOf(ProviderRequestPurpose.CHAT, ProviderRequestPurpose.COMPACTION)) {
            val base = AgentHttpClient.modelClient(purpose)
            val session = NetworkTransportProbe().newSession("https://example.invalid/v1", purpose, environment)
            val derived = session.clientForProbe()
            assertNotEquals(base, derived)
            assertSame(base.dns, derived.dns)
            assertSame(base.proxySelector, derived.proxySelector)
            assertEquals(base.proxy, derived.proxy)
            assertSame(base.sslSocketFactory, derived.sslSocketFactory)
            assertSame(base.hostnameVerifier, derived.hostnameVerifier)
            assertSame(base.certificatePinner, derived.certificatePinner)
            assertSame(base.connectionPool, derived.connectionPool)
            assertTrue(derived.callTimeoutMillis in 1..10_000)
            assertTrue(derived.connectTimeoutMillis <= base.connectTimeoutMillis)
            assertTrue(derived.readTimeoutMillis <= base.readTimeoutMillis)
            assertTrue(derived.writeTimeoutMillis <= base.writeTimeoutMillis)
            if (base.callTimeoutMillis > 0) assertTrue(derived.callTimeoutMillis <= base.callTimeoutMillis)
            assertEquals(if (purpose == ProviderRequestPurpose.COMPACTION) 300_000 else 0, base.callTimeoutMillis)
        }
        val short = client().newBuilder().connectTimeout(50, TimeUnit.MILLISECONDS).readTimeout(40, TimeUnit.MILLISECONDS)
            .writeTimeout(60, TimeUnit.MILLISECONDS).callTimeout(70, TimeUnit.MILLISECONDS).build()
        val derived = NetworkTransportProbe({ short }).newSession("http://probe.invalid", ProviderRequestPurpose.CHAT, environment).clientForProbe()
        assertEquals(50, derived.connectTimeoutMillis)
        assertEquals(40, derived.readTimeoutMillis)
        assertEquals(60, derived.writeTimeoutMillis)
        assertEquals(70, derived.callTimeoutMillis)
    }

    @Test
    fun dnsFailureRetainsUnknownActualRouteAndNeverExportsExceptionText() = runBlocking {
        val base = client().newBuilder().dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = throw UnknownHostException("token=secret; https://private.invalid/?key=hidden")
        }).build()
        val result = NetworkTransportProbe({ base }).newSession("http://private.invalid", ProviderRequestPurpose.CHAT, environment).run()
        assertEquals(NetworkProbeFailure.DNS, result.failure)
        assertEquals(NetworkProbeStatus.FAILED, result.phase(NetworkProbeStage.DNS).status)
        assertEquals(NetworkProbeStatus.NOT_OBSERVED, result.phase(NetworkProbeStage.CONNECT).status)
        assertEquals(NetworkRouteEvidence.UNKNOWN, result.route.evidence)
        for (secret in listOf("secret", "hidden", "private.invalid", "token", "https://")) assertFalse(result.exportText().contains(secret))
    }

    @Test
    fun refusedLoopbackConnectionIsConnectFailureRatherThanDnsOrTls() = runBlocking {
        val unusedPort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val result = NetworkTransportProbe({ client() }).newSession("http://probe.invalid:$unusedPort", ProviderRequestPurpose.CHAT, environment).run()
        assertEquals(NetworkProbeFailure.CONNECT, result.failure)
        assertEquals(NetworkProbeStatus.COMPLETE, result.phase(NetworkProbeStage.DNS).status)
        assertEquals(NetworkProbeStatus.FAILED, result.phase(NetworkProbeStage.CONNECT).status)
        assertEquals(NetworkRouteEvidence.ATTEMPTED, result.route.evidence)
    }

    @Test
    fun realTlsHandshakeFailureIsRecordedWithoutReplacingTrustOrHostnameVerification() = runBlocking {
        // No key material and no permissive trust manager: the local TLS server cannot complete its handshake.
        val context = SSLContext.getInstance("TLS").apply { init(null, null, null) }
        val server = context.serverSocketFactory.createServerSocket(0, 1, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
        val executor = Executors.newSingleThreadExecutor()
        val worker = executor.submit { runCatching { (server.accept() as SSLSocket).use { it.startHandshake() } } }
        try {
            val base = client()
            val session = NetworkTransportProbe({ base }).newSession("https://probe.invalid:${server.localPort}", ProviderRequestPurpose.CHAT, environment)
            assertSame(base.sslSocketFactory, session.clientForProbe().sslSocketFactory)
            assertSame(base.hostnameVerifier, session.clientForProbe().hostnameVerifier)
            val result = withTimeout(8_000) { session.run() }
            assertEquals(NetworkProbeFailure.TLS_HANDSHAKE, result.failure)
            assertEquals(NetworkProbeStatus.FAILED, result.phase(NetworkProbeStage.TLS).status)
            assertEquals(NetworkRouteEvidence.ATTEMPTED, result.route.evidence)
        } finally {
            server.close()
            worker.cancel(true)
            executor.shutdownNow()
        }
        val certificateError = SSLHandshakeException("private certificate body").apply { initCause(CertificateException("secret certificate")) }
        assertEquals(NetworkProbeFailure.TLS_CERTIFICATE, networkFailureCategory(certificateError, NetworkProbeStage.TLS))
    }

    @Test
    fun unsupportedHeadFallsBackOnlyToOneOriginGetByteAndMarksStreamLimited() = runBlocking {
        LoopbackServer { request, socket ->
            if (request.first().startsWith("HEAD")) respond(socket, 405) else respond(socket, 200, "body-secret")
        }.use { server ->
            val result = NetworkTransportProbe({ client() }).newSession("http://probe.invalid:${server.port}/responses?secret=1", ProviderRequestPurpose.CHAT, environment).run()
            assertEquals(NetworkProbeFailure.NONE, result.failure)
            assertEquals(listOf("HEAD / HTTP/1.1", "GET / HTTP/1.1"), server.requests.map { it.first() })
            assertTrue(server.requests.last().any { it.equals("Range: bytes=0-0", true) })
            assertEquals(NetworkProbeStatus.LIMITED, result.phase(NetworkProbeStage.STREAM).status)
            assertFalse(result.exportText().contains("body-secret"))
        }
    }

    @Test
    fun firstByteEofIsStreamFailureAndHttpStatusIsPreserved() = runBlocking {
        LoopbackServer { request, socket ->
            if (request.first().startsWith("HEAD")) respond(socket, 405) else {
                socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 8\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
            }
        }.use { server ->
            val result = NetworkTransportProbe({ client() }).newSession("http://probe.invalid:${server.port}", ProviderRequestPurpose.CHAT, environment).run()
            assertEquals(200, result.httpCode)
            assertEquals(NetworkProbeFailure.STREAM_INTERRUPTED, result.failure)
            assertEquals(NetworkProbeStatus.FAILED, result.phase(NetworkProbeStage.STREAM).status)
        }
    }

    @Test
    fun cancellationCancelsActualInflightCallAndDoesNotSendFallbackRequest() = runBlocking {
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        LoopbackServer { _, _ -> arrived.countDown(); release.await(5, TimeUnit.SECONDS) }.use { server ->
            val session = NetworkTransportProbe({ client() }).newSession("http://probe.invalid:${server.port}", ProviderRequestPurpose.CHAT, environment)
            val task = async(Dispatchers.Default) { session.run() }
            try {
                assertTrue(arrived.await(3, TimeUnit.SECONDS))
                session.cancel()
                val result = withTimeout(3_000) { task.await() }
                assertEquals(NetworkProbeFailure.CANCELLED, result.failure)
                assertEquals(NetworkProbeStatus.CANCELLED, result.phase(NetworkProbeStage.HTTP).status)
                assertEquals(1, server.requests.size)
            } finally { release.countDown() }
        }
    }

    @Test
    fun cancelDoesNotWaitForAnUninterruptibleDnsFixtureOrPublishItsLateCallbacks() = runBlocking {
        val enteredDns = CountDownLatch(1)
        val releaseDns = CountDownLatch(1)
        val leftDns = CountDownLatch(1)
        val base = client().newBuilder().dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                enteredDns.countDown()
                try {
                    releaseDns.await(5, TimeUnit.SECONDS)
                    return listOf(InetAddress.getByName("127.0.0.1"))
                } finally { leftDns.countDown() }
            }
        }).build()
        val session = NetworkTransportProbe({ base }).newSession("http://probe.invalid:1", ProviderRequestPurpose.CHAT, environment)
        val task = async(Dispatchers.Default) { session.run() }
        try {
            assertTrue(enteredDns.await(3, TimeUnit.SECONDS))
            session.cancel()
            val result = withTimeout(1_000) { task.await() }
            assertEquals(NetworkProbeFailure.CANCELLED, result.failure)
            assertEquals(NetworkProbeStatus.CANCELLED, result.phase(NetworkProbeStage.DNS).status)
            assertEquals(NetworkRouteEvidence.UNKNOWN, result.route.evidence)
            val frozen = result.exportText()
            releaseDns.countDown()
            assertTrue(leftDns.await(3, TimeUnit.SECONDS))
            assertEquals(frozen, result.exportText())
        } finally { releaseDns.countDown() }
    }

    @Test
    fun actualCallTimeoutIsBoundedAndDoesNotBecomeAnUnboundedModelRead() = runBlocking {
        val release = CountDownLatch(1)
        LoopbackServer { _, _ -> release.await(5, TimeUnit.SECONDS) }.use { server ->
            val base = client().newBuilder().callTimeout(500, TimeUnit.MILLISECONDS).readTimeout(1, TimeUnit.SECONDS).build()
            try {
                val result = withTimeout(3_000) {
                    NetworkTransportProbe({ base }).newSession("http://probe.invalid:${server.port}", ProviderRequestPurpose.COMPACTION, environment).run()
                }
                assertEquals(NetworkProbeFailure.TIMEOUT, result.failure)
                assertTrue(result.durationMs < 3_000)
                assertEquals(1, server.requests.size)
            } finally { release.countDown() }
        }
    }

    @Test
    fun httpAuthenticationFailureIsARecordedResponseWithoutAuthenticationRetry() = runBlocking {
        LoopbackServer { _, socket -> respond(socket, 401) }.use { server ->
            val result = NetworkTransportProbe({ client() }).newSession("http://probe.invalid:${server.port}", ProviderRequestPurpose.CHAT, environment).run()
            assertEquals(401, result.httpCode)
            assertEquals(NetworkProbeFailure.HTTP_STATUS, result.failure)
            assertEquals(NetworkProbeStatus.COMPLETE, result.phase(NetworkProbeStage.HTTP).status)
            assertEquals(1, server.requests.size)
        }
    }

    private fun NetworkProbeResult.phase(stage: NetworkProbeStage): NetworkProbePhase = phases.single { it.stage == stage }

    private fun client(calls: AtomicInteger = AtomicInteger()): OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                calls.incrementAndGet()
                return listOf(InetAddress.getByName("127.0.0.1"))
            }
        }).retryOnConnectionFailure(false).build()

    private class LoopbackServer(
        private val handler: (List<String>, Socket) -> Unit = { _, socket -> respond(socket, 204) },
    ) : AutoCloseable {
        private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val executor = Executors.newSingleThreadExecutor()
        val port: Int = server.localPort
        val requests: MutableList<List<String>> = Collections.synchronizedList(mutableListOf())
        private val worker = executor.submit {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: IOException) { break }
                socket.use {
                    it.soTimeout = 3_000
                    val reader = it.getInputStream().bufferedReader(Charsets.US_ASCII)
                    val lines = mutableListOf<String>()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        lines += line
                    }
                    requests += lines
                    handler(lines, it)
                }
            }
        }
        override fun close() {
            server.close()
            worker.cancel(true)
            executor.shutdownNow()
        }
    }

    private companion object {
        fun respond(socket: Socket, code: Int, body: String = "") {
            val bytes = body.toByteArray(Charsets.UTF_8)
            socket.getOutputStream().apply {
                write("HTTP/1.1 $code Probe\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                if (body.isNotEmpty()) write(bytes)
                flush()
            }
        }
    }
}
