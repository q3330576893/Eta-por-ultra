package io.github.mangi.eta.ui.screens.diagnostics

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import io.github.mangi.eta.agent.diagnostics.NetworkEnvironmentSnapshot
import io.github.mangi.eta.agent.diagnostics.NetworkProbeController
import io.github.mangi.eta.agent.diagnostics.NetworkProbeFailure
import io.github.mangi.eta.agent.diagnostics.NetworkTransportProbe
import io.github.mangi.eta.agent.diagnostics.RecentNetworkProbeResult
import io.github.mangi.eta.agent.model.ProviderRequestPurpose
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real Compose actions -> real controller -> real OkHttp -> loopback -> state/render/export. Not run by the source worker. */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NetworkTransportDiagnosticsSectionTest {
    private val base = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).retryOnConnectionFailure(false).build()
    private val network = NetworkEnvironmentSnapshot(1234, "PRESENT", setOf("WIFI"), "NOT_REPORTED", fingerprint = "network-a")

    @Test
    fun explicitButtonsRunChatAndCompactionThenRenderAndCopyOnlyRedactedEvidence() {
        ProbeServer().use { server ->
            var environment = network
            val endpointReads = AtomicInteger()
            val purposes = mutableListOf<ProviderRequestPurpose>()
            var copied = ""
            val controller = NetworkProbeController(
                NetworkTransportProbe({ purpose -> purposes += purpose; base }),
                endpoint = { endpointReads.incrementAndGet(); "http://user:password@127.0.0.1:${server.port}/responses?key=query-secret" },
                capture = { environment }, initialResult = null, publish = {},
            )
            SettingsComposeTestHost(fontScale = 2f, content = {
                Column { NetworkTransportDiagnosticsSection(suppliedController = controller, onCopy = { copied = it }) }
            }).use { host ->
                assertEquals(0, endpointReads.get())
                assertEquals(0, server.requestCount.get())
                host.clickTag("network-probe-CHAT")
                host.awaitUi { controller.state.value.result?.purpose == ProviderRequestPurpose.CHAT && controller.state.value.running == null }
                assertEquals(listOf(ProviderRequestPurpose.CHAT), purposes)
                assertEquals(1, server.requestCount.get())
                assertTrue(host.texts().any { it.contains("HTTP 204") })
                assertTrue(host.texts().any { it.contains("不是实时状态") })
                assertTrue(host.texts().any { it == "STREAM" })
                host.clickTag("network-probe-copy")
                assertTrue(copied.contains("\"http_status\": 204"))
                for (secret in listOf("password", "query-secret", "127.0.0.1", "/responses", "Authorization", "body-secret")) assertFalse(copied.contains(secret))
                environment = network.copy(fingerprint = "network-b", transports = setOf("CELLULAR"))
                controller.environmentChanged(environment, observedChange = true)
                host.advance()
                assertTrue(controller.state.value.result!!.stale)
                assertTrue(host.texts().any { it.contains("已过期") })
                host.clickTag("network-probe-COMPACTION")
                host.awaitUi { controller.state.value.result?.purpose == ProviderRequestPurpose.COMPACTION && controller.state.value.running == null }
                assertEquals(listOf(ProviderRequestPurpose.CHAT, ProviderRequestPurpose.COMPACTION), purposes)
                assertEquals(2, server.requestCount.get())
                assertFalse(controller.state.value.result!!.stale)
                assertEquals(2, endpointReads.get())
            }
        }
    }

    @Test
    fun visibleCancelStopsInflightSocketAndStillRendersCancelledStaleResult() {
        val release = CountDownLatch(1)
        ProbeServer(release).use { server ->
            val controller = NetworkProbeController(
                NetworkTransportProbe({ base }), { "http://127.0.0.1:${server.port}" }, { network },
                initialResult = null, publish = {},
            )
            try {
                SettingsComposeTestHost(content = {
                    Column { NetworkTransportDiagnosticsSection(suppliedController = controller) }
                }).use { host ->
                    host.clickTag("network-probe-CHAT")
                    assertTrue(server.arrived.await(3, TimeUnit.SECONDS))
                    assertNotNull(controller.state.value.running)
                    controller.environmentChanged(network, observedChange = true)
                    host.advance()
                    host.clickTag("network-probe-cancel")
                    host.awaitUi { controller.state.value.result?.failure == NetworkProbeFailure.CANCELLED && controller.state.value.running == null }
                    assertEquals(1, server.requestCount.get())
                    assertTrue(controller.state.value.result!!.stale)
                    assertTrue(host.texts().any { it.contains("CANCELLED") })
                    assertTrue(host.texts().any { it.contains("已过期") })
                }
            } finally { release.countDown() }
        }
    }

    @Test
    fun cancelWhileReadonlyTargetLoadsPreventsLateTransportAndKeepsUnknownFieldsHonest() {
        ProbeServer().use { server ->
            val endpoint = CompletableDeferred<String?>()
            val unknown = NetworkEnvironmentSnapshot(1234)
            val controller = NetworkProbeController(
                NetworkTransportProbe({ base }), { endpoint.await() }, { unknown }, initialResult = null, publish = {},
            )
            SettingsComposeTestHost(content = {
                Column { NetworkTransportDiagnosticsSection(suppliedController = controller) }
            }).use { host ->
                host.clickTag("network-probe-CHAT")
                host.clickTag("network-probe-cancel")
                host.awaitUi { controller.state.value.result?.failure == NetworkProbeFailure.CANCELLED && controller.state.value.running == null }
                endpoint.complete("http://127.0.0.1:${server.port}")
                host.advance()
                assertEquals(0, server.requestCount.get())
                assertEquals("UNKNOWN", controller.state.value.result!!.environment.vpn)
                assertTrue(host.texts().any { it.contains("UNKNOWN") })
            }
        }
    }

    @Test
    fun newerControllerResultSurvivesDisposedMetadataCallbackAndPageReentry() {
        val previous = RecentNetworkProbeResult.value
        val controllers = mutableListOf<NetworkProbeController>()
        try {
            ProbeServer().use { server ->
                val endpointReads = AtomicInteger()
                val endpoint: suspend () -> String? = {
                    endpointReads.incrementAndGet()
                    "http://127.0.0.1:${server.port}"
                }
                val first = NetworkProbeController(NetworkTransportProbe({ base }), endpoint, { network }, initialResult = null)
                controllers += first
                val visible = mutableStateOf<NetworkProbeController?>(first)
                val callbacks = mutableListOf<(NetworkEnvironmentSnapshot) -> Unit>()
                val closedObservers = AtomicInteger()
                val observe: ((NetworkEnvironmentSnapshot) -> Unit) -> AutoCloseable = { callback ->
                    callbacks += callback
                    AutoCloseable { closedObservers.incrementAndGet() }
                }
                SettingsComposeTestHost(content = {
                    Column {
                        visible.value?.let { controller ->
                            key(controller) {
                                NetworkTransportDiagnosticsSection(suppliedController = controller, observeEnvironment = observe)
                            }
                        }
                    }
                }).use { host ->
                    host.clickTag("network-probe-CHAT")
                    host.awaitUi { first.state.value.result != null && first.state.value.running == null }
                    val older = first.state.value.result!!
                    assertEquals(NetworkProbeFailure.NONE, older.failure)
                    assertSame(older, RecentNetworkProbeResult.value)
                    val lateCallback = callbacks.single()

                    // Keep an already-dequeued metadata callback across the actual effect's disposal.
                    visible.value = null
                    host.advance()
                    assertEquals(1, closedObservers.get())
                    val disposedState = first.state.value
                    val second = NetworkProbeController(NetworkTransportProbe({ base }), endpoint, { network })
                    controllers += second
                    visible.value = second
                    host.advance()
                    host.clickTag("network-probe-COMPACTION")
                    host.awaitUi { second.state.value.result?.purpose == ProviderRequestPurpose.COMPACTION && second.state.value.running == null }
                    val newer = second.state.value.result!!
                    assertEquals(NetworkProbeFailure.NONE, newer.failure)
                    assertSame(newer, RecentNetworkProbeResult.value)
                    assertEquals(2, server.requestCount.get())

                    lateCallback(network.copy(fingerprint = "late-network", transports = setOf("CELLULAR")))
                    host.advance()
                    assertEquals(disposedState, first.state.value)
                    assertSame(newer, RecentNetworkProbeResult.value)
                    assertSame(newer, second.state.value.result)
                    assertTrue(host.texts().any { it.contains("COMPACTION") })

                    visible.value = null
                    host.advance()
                    assertEquals(2, closedObservers.get())
                    val third = NetworkProbeController(NetworkTransportProbe({ base }), endpoint, { network })
                    controllers += third
                    visible.value = third
                    host.advance()
                    assertEquals(newer, third.state.value.result)
                    assertEquals(newer, RecentNetworkProbeResult.value)
                    assertTrue(host.texts().any { it.contains("COMPACTION") })
                    lateCallback(network.copy(fingerprint = "even-later-network"))
                    runBlocking { first.run(ProviderRequestPurpose.CHAT) }
                    host.advance()
                    assertEquals(newer, RecentNetworkProbeResult.value)
                    assertEquals(newer, third.state.value.result)
                    assertEquals(2, endpointReads.get())
                    assertEquals(2, server.requestCount.get())
                }
                assertEquals(3, closedObservers.get())
            }
        } finally {
            controllers.forEach { it.dispose() }
            RecentNetworkProbeResult.value = previous
        }
    }

    @Test
    fun disposedInflightControllerDropsQueuedCompletionAfterNewerPublication() {
        val previous = RecentNetworkProbeResult.value
        val dispatcher = QueuedDispatcher()
        val work = CoroutineScope(SupervisorJob() + dispatcher)
        val controllers = mutableListOf<NetworkProbeController>()
        val release = CountDownLatch(1)
        try {
            RecentNetworkProbeResult.value = null
            ProbeServer(release).use { firstServer ->
                ProbeServer().use { secondServer ->
                    val first = NetworkProbeController(
                        NetworkTransportProbe({ base }), { "http://127.0.0.1:${firstServer.port}" }, { network }, initialResult = null,
                    )
                    controllers += first
                    val visible = mutableStateOf<NetworkProbeController?>(first)
                    SettingsComposeTestHost(content = {
                        Column {
                            visible.value?.let { controller ->
                                key(controller) { NetworkTransportDiagnosticsSection(suppliedController = controller) }
                            }
                        }
                    }).use { host ->
                        // Retain this delivery dispatcher after the UI's own coroutine scope exits.
                        val oldRun = work.launch { first.run(ProviderRequestPurpose.CHAT) }
                        dispatcher.runUntil { firstServer.arrived.count == 0L }
                        assertEquals(ProviderRequestPurpose.CHAT, first.state.value.running)
                        visible.value = null
                        host.advance()
                        assertFalse(oldRun.isCompleted)
                        assertNull(RecentNetworkProbeResult.value)

                        val second = NetworkProbeController(
                            NetworkTransportProbe({ base }), { "http://127.0.0.1:${secondServer.port}" }, { network },
                        )
                        controllers += second
                        visible.value = second
                        host.advance()
                        host.clickTag("network-probe-COMPACTION")
                        host.awaitUi { second.state.value.result?.purpose == ProviderRequestPurpose.COMPACTION && second.state.value.running == null }
                        val newer = second.state.value.result!!
                        assertEquals(NetworkProbeFailure.NONE, newer.failure)
                        assertSame(newer, RecentNetworkProbeResult.value)

                        dispatcher.runUntil { oldRun.isCompleted }
                        assertFalse(oldRun.isCancelled)
                        assertNull(first.state.value.result)
                        assertNull(first.state.value.running)
                        assertSame(newer, RecentNetworkProbeResult.value)
                        assertSame(newer, second.state.value.result)
                        assertTrue(host.texts().any { it.contains("COMPACTION") })
                        assertEquals(1, firstServer.requestCount.get())
                        assertEquals(1, secondServer.requestCount.get())
                    }
                }
            }
        } finally {
            controllers.forEach { it.dispose() }
            release.countDown()
            work.cancel()
            RecentNetworkProbeResult.value = previous
        }
    }

    private fun SettingsComposeTestHost.clickTag(tag: String) {
        val node = nodes().single { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
        assertNotNull(node.config.getOrNull(SemanticsActions.OnClick))
        performSemanticsClick(node)
    }

    private fun SettingsComposeTestHost.texts(): List<String> = nodes().flatMap { node: SemanticsNode ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    }

    private fun SettingsComposeTestHost.awaitUi(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        var nextFrame = System.nanoTime()
        while (!condition() && System.nanoTime() < deadline) {
            // Socket I/O uses real time. Drain ready Main work without racing its
            // withTimeout Handler forward by seconds while the socket is in flight.
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle()
            val now = System.nanoTime()
            if (now >= nextFrame) {
                advance(1)
                nextFrame = now + TimeUnit.MILLISECONDS.toNanos(16)
            }
            Thread.sleep(1)
        }
        advance()
        assertTrue("Expected the actual transport/controller/UI chain to finish", condition())
    }

    private class QueuedDispatcher : CoroutineDispatcher() {
        private val tasks = LinkedBlockingQueue<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            tasks.add(block)
        }

        fun runUntil(condition: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!condition() && System.nanoTime() < deadline) tasks.poll(10, TimeUnit.MILLISECONDS)?.run()
            assertTrue("Expected the retained controller delivery to finish", condition())
        }
    }

    private class ProbeServer(private val release: CountDownLatch? = null) : AutoCloseable {
        private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val executor = Executors.newSingleThreadExecutor()
        val port = server.localPort
        val requestCount = AtomicInteger()
        val arrived = CountDownLatch(1)
        private val worker = executor.submit {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: IOException) { break }
                socket.use {
                    it.soTimeout = 3_000
                    val reader = it.getInputStream().bufferedReader(Charsets.US_ASCII)
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    requestCount.incrementAndGet()
                    arrived.countDown()
                    if (release != null) release.await(5, TimeUnit.SECONDS) else {
                        it.getOutputStream().write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    }
                }
            }
        }
        override fun close() {
            server.close()
            worker.cancel(true)
            executor.shutdownNow()
        }
    }
}
