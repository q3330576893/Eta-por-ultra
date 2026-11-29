package io.github.mangi.eta.agent.diagnostics

import io.github.mangi.eta.agent.model.AgentHttpClient
import io.github.mangi.eta.agent.model.ProviderRequestPurpose
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Connection
import okhttp3.CookieJar
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

internal enum class NetworkProbeStage { DNS, CONNECT, TLS, HTTP, STREAM }
internal enum class NetworkProbeStatus { NOT_OBSERVED, STARTED, COMPLETE, LIMITED, FAILED, CANCELLED }
internal enum class NetworkProbeFailure {
    NONE, NO_TARGET, DNS, CONNECT, TLS_CERTIFICATE, TLS_HANDSHAKE, HTTP_STATUS,
    HTTP_PROTOCOL, STREAM_INTERRUPTED, TIMEOUT, CANCELLED, IO, UNKNOWN,
}
internal enum class NetworkProxyKind { UNKNOWN, DIRECT, HTTP, SOCKS, PAC, SELECTOR }
internal enum class NetworkRouteEvidence { UNKNOWN, ATTEMPTED, ACQUIRED }

/** No URI, headers, body, exception text, raw host/IP, SSID or network handle enters this DTO. */
internal data class NetworkEnvironmentSnapshot(
    val capturedAtMillis: Long,
    val activeNetwork: String = "UNKNOWN",
    val transports: Set<String> = setOf("UNKNOWN"),
    val vpn: String = "UNKNOWN",
    val systemProxy: NetworkProxyKind = NetworkProxyKind.UNKNOWN,
    val systemProxyHost: String = "UNKNOWN",
    val systemProxyPort: Int? = null,
    val pacHost: String = "UNKNOWN",
    val fingerprint: String = "UNKNOWN",
)

internal data class NetworkProbePhase(
    val stage: NetworkProbeStage,
    val status: NetworkProbeStatus = NetworkProbeStatus.NOT_OBSERVED,
    val elapsedMs: Long = 0,
    val durationMs: Long? = null,
    val failure: NetworkProbeFailure = NetworkProbeFailure.NONE,
)

internal data class NetworkProbeRoute(
    val proxy: NetworkProxyKind = NetworkProxyKind.UNKNOWN,
    val proxyHost: String = "UNKNOWN",
    val proxyPort: Int? = null,
    val evidence: NetworkRouteEvidence = NetworkRouteEvidence.UNKNOWN,
)

internal data class NetworkProbeResult(
    val purpose: ProviderRequestPurpose,
    val host: String,
    val startedAtMillis: Long,
    val finishedAtMillis: Long,
    val durationMs: Long,
    val environment: NetworkEnvironmentSnapshot,
    val configuredProxy: NetworkProxyKind,
    val route: NetworkProbeRoute,
    val proxyCandidates: List<NetworkProxyKind>,
    val phases: List<NetworkProbePhase>,
    val httpCode: Int?,
    val failure: NetworkProbeFailure,
    val stale: Boolean = false,
) {
    /** Deliberately allowlisted export. Never serialize Request/Response, network handles or Throwables. */
    fun exportText(): String = JSONObject().apply {
        put("version", 1)
        put("purpose", purpose.name)
        put("host", host)
        put("started_at_ms", startedAtMillis)
        put("finished_at_ms", finishedAtMillis)
        put("duration_ms", durationMs)
        put("stale", stale)
        put("active_network", environment.activeNetwork)
        put("transports", JSONArray(environment.transports.sorted()))
        put("vpn", environment.vpn)
        put("system_proxy", environment.systemProxy.name)
        put("system_proxy_host", environment.systemProxyHost)
        put("system_proxy_port", environment.systemProxyPort ?: JSONObject.NULL)
        put("pac_host", environment.pacHost)
        put("configured_proxy", configuredProxy.name)
        put("actual_proxy", route.proxy.name)
        put("actual_proxy_host", route.proxyHost)
        put("actual_proxy_port", route.proxyPort ?: JSONObject.NULL)
        put("route_evidence", route.evidence.name)
        put("proxy_candidates", JSONArray(proxyCandidates.map { it.name }))
        put("http_status", httpCode ?: JSONObject.NULL)
        put("failure", failure.name)
        put("stages", JSONArray(phases.map { phase ->
            JSONObject().apply {
                put("stage", phase.stage.name)
                put("status", phase.status.name)
                put("elapsed_ms", phase.elapsedMs)
                put("duration_ms", phase.durationMs ?: JSONObject.NULL)
                put("failure", phase.failure.name)
            }
        }))
    }.toString(2)
}

internal fun networkHostToken(host: String): String = "host-" + MessageDigest.getInstance("SHA-256")
    .digest(host.lowercase(java.util.Locale.ROOT).toByteArray(Charsets.UTF_8))
    .take(6).joinToString("") { "%02x".format(it.toInt() and 0xff) }

internal fun networkFailureCategory(
    error: Throwable,
    stage: NetworkProbeStage,
    cancelled: Boolean = false,
): NetworkProbeFailure {
    if (cancelled) return NetworkProbeFailure.CANCELLED
    val causes = generateSequence(error) { it.cause?.takeIf { cause -> cause !== it } }.take(8).toList()
    return when {
        causes.any { it is SSLPeerUnverifiedException || it is CertificateException } -> NetworkProbeFailure.TLS_CERTIFICATE
        causes.any { it is SSLHandshakeException || it is SSLException } -> NetworkProbeFailure.TLS_HANDSHAKE
        causes.any { it is UnknownHostException } -> NetworkProbeFailure.DNS
        causes.any { it is SocketTimeoutException || it is InterruptedIOException } -> NetworkProbeFailure.TIMEOUT
        causes.any { it is ConnectException } -> NetworkProbeFailure.CONNECT
        causes.any { it is ProtocolException || it is EOFException } ->
            if (stage == NetworkProbeStage.STREAM) NetworkProbeFailure.STREAM_INTERRUPTED else NetworkProbeFailure.HTTP_PROTOCOL
        stage == NetworkProbeStage.STREAM && error is IOException -> NetworkProbeFailure.STREAM_INTERRUPTED
        error is IOException -> NetworkProbeFailure.IO
        else -> NetworkProbeFailure.UNKNOWN
    }
}

/** Clones the actual model transport; DNS, proxies, selector and TLS verification stay inherited. */
internal class NetworkTransportProbe(
    private val clientFor: (ProviderRequestPurpose) -> OkHttpClient = { AgentHttpClient.modelClient(it) },
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val nanoClock: () -> Long = System::nanoTime,
) {
    fun newSession(
        endpoint: String?,
        purpose: ProviderRequestPurpose,
        environment: NetworkEnvironmentSnapshot,
    ): Session {
        val origin = endpoint?.takeIf { it.length <= 8192 }?.toHttpUrlOrNull()?.newBuilder()
            ?.username("")?.password("")?.encodedPath("/")?.query(null)?.fragment(null)?.build()
        return Session(origin, purpose, environment, clientFor(purpose), wallClock, nanoClock)
    }

    internal class Session(
        private val origin: HttpUrl?,
        private val purpose: ProviderRequestPurpose,
        private val environment: NetworkEnvironmentSnapshot,
        private val base: OkHttpClient,
        private val wallClock: () -> Long,
        private val nanoClock: () -> Long,
    ) {
        private val cancelled = AtomicBoolean(false)
        private val activeCall = AtomicReference<Call?>(null)
        private val cancelWaiter = AtomicReference<(() -> Unit)?>(null)
        private val startedAt = wallClock()
        private val startedNanos = nanoClock()
        private val budgetMs = bounded(base.callTimeoutMillis, 10_000)
        private val trace = Trace(nanoClock, startedNanos)

        fun cancel() {
            cancelled.set(true)
            activeCall.get()?.cancel()
            cancelWaiter.getAndSet(null)?.invoke()
        }

        suspend fun run(): NetworkProbeResult {
            if (cancelled.get()) return finish(null, NetworkProbeFailure.CANCELLED)
            if (origin == null) return finish(null, NetworkProbeFailure.NO_TARGET)
            var attempt = request("HEAD")
            // Unsupported HEAD only: one bounded GET of the origin, never a model API/path/body.
            if (attempt.failure == NetworkProbeFailure.NONE && attempt.code in listOf(405, 501) && !cancelled.get()) {
                attempt = request("GET")
            }
            val failure = when {
                cancelled.get() -> NetworkProbeFailure.CANCELLED
                attempt.failure != NetworkProbeFailure.NONE -> attempt.failure
                attempt.code != null && attempt.code !in 200..399 -> NetworkProbeFailure.HTTP_STATUS
                else -> NetworkProbeFailure.NONE
            }
            return finish(attempt.code, failure)
        }

        private data class Attempt(val code: Int?, val failure: NetworkProbeFailure)

        /** Also inspected by transport regression tests; this exact derived client makes the request. */
        internal fun clientForProbe(remainingMs: Long = budgetMs): OkHttpClient {
            val remaining = minOf(budgetMs, remainingMs).coerceAtLeast(1)
            val builder = base.newBuilder()
                .connectTimeout(bounded(base.connectTimeoutMillis, minOf(remaining, 5_000)), TimeUnit.MILLISECONDS)
                .readTimeout(bounded(base.readTimeoutMillis, minOf(remaining, 5_000)), TimeUnit.MILLISECONDS)
                .writeTimeout(bounded(base.writeTimeoutMillis, minOf(remaining, 5_000)), TimeUnit.MILLISECONDS)
                .callTimeout(minOf(budgetMs, remaining), TimeUnit.MILLISECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .authenticator(Authenticator.NONE)
                .proxyAuthenticator(Authenticator.NONE)
                .cookieJar(CookieJar.NO_COOKIES)
                .cache(null)
                .eventListener(trace.listener())
            // Model/auth/logging interceptors are not a connectivity probe. Transport settings remain cloned.
            builder.interceptors().clear()
            builder.networkInterceptors().clear()
            return builder.build()
        }

        private suspend fun request(method: String): Attempt {
            val remaining = budgetMs - elapsedMs()
            if (remaining <= 0) return Attempt(null, NetworkProbeFailure.TIMEOUT)
            val client = clientForProbe(remaining)
            val request = Request.Builder().url(requireNotNull(origin)).method(method, null).apply {
                if (method == "GET") header("Range", "bytes=0-0")
            }.build()
            return withTimeoutOrNull(remaining) {
                suspendCancellableCoroutine<Attempt> { continuation ->
                    val call = client.newCall(request)
                    val delivered = AtomicBoolean(false)
                    fun deliver(attempt: Attempt) {
                        if (delivered.compareAndSet(false, true)) {
                            activeCall.compareAndSet(call, null)
                            if (continuation.isActive) continuation.resume(attempt)
                        }
                    }
                    val cancelAction = { call.cancel(); deliver(Attempt(null, NetworkProbeFailure.CANCELLED)) }
                    activeCall.set(call)
                    cancelWaiter.set(cancelAction)
                    continuation.invokeOnCancellation {
                        delivered.set(true)
                        cancelWaiter.compareAndSet(cancelAction, null)
                        activeCall.compareAndSet(call, null)
                        call.cancel()
                    }
                    if (cancelled.get()) {
                        cancelWaiter.compareAndSet(cancelAction, null)
                        cancelAction()
                        return@suspendCancellableCoroutine
                    }
                    call.enqueue(object : Callback {
                        override fun onFailure(call: Call, e: IOException) {
                            cancelWaiter.compareAndSet(cancelAction, null)
                            val category = networkFailureCategory(e, trace.currentStage(), cancelled.get())
                            trace.fail(category)
                            deliver(Attempt(null, category))
                        }

                        override fun onResponse(call: Call, response: Response) {
                            val attempt = try {
                                response.use {
                                    if (method == "GET") {
                                        trace.start(NetworkProbeStage.STREAM)
                                        try {
                                            val firstByte = response.body?.byteStream()?.read() ?: -1
                                            if (firstByte == -1 && (response.body?.contentLength() ?: 0) > 0) throw EOFException()
                                            trace.end(NetworkProbeStage.STREAM, NetworkProbeStatus.LIMITED)
                                        } finally {
                                            // Stop before close(): do not drain a large ignored body for connection reuse.
                                            call.cancel()
                                        }
                                    }
                                    Attempt(response.code, NetworkProbeFailure.NONE)
                                }
                            } catch (error: IOException) {
                                val category = networkFailureCategory(error, trace.currentStage(), cancelled.get())
                                trace.fail(category)
                                Attempt(response.code, category)
                            }
                            cancelWaiter.compareAndSet(cancelAction, null)
                            deliver(attempt)
                        }
                    })
                }
            } ?: Attempt(null, NetworkProbeFailure.TIMEOUT).also { trace.fail(it.failure) }
        }

        private fun elapsedMs(): Long = ((nanoClock() - startedNanos) / 1_000_000).coerceAtLeast(0)

        private fun finish(code: Int?, failure: NetworkProbeFailure): NetworkProbeResult {
            trace.freeze(failure)
            return NetworkProbeResult(
                purpose, origin?.host?.let(::networkHostToken) ?: "UNKNOWN", startedAt, wallClock(), elapsedMs(),
                environment, base.proxy?.let(::proxyKind) ?: NetworkProxyKind.SELECTOR,
                trace.route(), trace.candidates(), trace.phases(), code, failure,
            )
        }
    }

    private class Trace(private val clock: () -> Long, private val startNanos: Long) {
        private val phases = NetworkProbeStage.entries.associateWith { NetworkProbePhase(it) }.toMutableMap()
        private val starts = mutableMapOf<NetworkProbeStage, Long>()
        private var current = NetworkProbeStage.CONNECT
        private var actualRoute = NetworkProbeRoute()
        private var selectedCandidates = emptyList<NetworkProxyKind>()
        private var frozen = false

        @Synchronized fun freeze(failure: NetworkProbeFailure) {
            if (failure !in listOf(NetworkProbeFailure.NONE, NetworkProbeFailure.NO_TARGET, NetworkProbeFailure.HTTP_STATUS)) fail(failure)
            frozen = true
        }
        @Synchronized fun currentStage(): NetworkProbeStage = current
        @Synchronized fun start(stage: NetworkProbeStage) {
            if (frozen) return
            current = stage
            starts[stage] = clock()
            phases[stage] = NetworkProbePhase(stage, NetworkProbeStatus.STARTED, elapsed())
        }
        @Synchronized fun end(stage: NetworkProbeStage, status: NetworkProbeStatus = NetworkProbeStatus.COMPLETE) {
            if (frozen) return
            phases[stage] = NetworkProbePhase(stage, status, elapsed(), starts[stage]?.let { (clock() - it) / 1_000_000 })
        }
        @Synchronized fun fail(failure: NetworkProbeFailure) {
            if (frozen || current !in starts) return
            phases[current] = NetworkProbePhase(
                current, if (failure == NetworkProbeFailure.CANCELLED) NetworkProbeStatus.CANCELLED else NetworkProbeStatus.FAILED,
                elapsed(), starts[current]?.let { (clock() - it) / 1_000_000 }, failure,
            )
        }
        @Synchronized fun route(): NetworkProbeRoute = actualRoute
        @Synchronized fun candidates(): List<NetworkProxyKind> = selectedCandidates.toList()
        @Synchronized fun phases(): List<NetworkProbePhase> = NetworkProbeStage.entries.map { phases.getValue(it) }
        private fun elapsed(): Long = ((clock() - startNanos) / 1_000_000).coerceAtLeast(0)
        @Synchronized private fun recordRoute(proxy: Proxy, evidence: NetworkRouteEvidence) {
            if (frozen) return
            val address = proxy.address() as? InetSocketAddress
            actualRoute = NetworkProbeRoute(
                proxyKind(proxy), address?.hostString?.let(::networkHostToken) ?: "UNKNOWN", address?.port, evidence,
            )
        }
        fun listener(): EventListener = object : EventListener() {
            override fun proxySelectEnd(call: Call, url: HttpUrl, proxies: List<Proxy>) {
                synchronized(this@Trace) { if (!frozen) selectedCandidates = proxies.map(::proxyKind) }
            }
            override fun dnsStart(call: Call, domainName: String) = start(NetworkProbeStage.DNS)
            override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) = end(NetworkProbeStage.DNS)
            override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
                recordRoute(proxy, NetworkRouteEvidence.ATTEMPTED)
                start(NetworkProbeStage.CONNECT)
            }
            override fun secureConnectStart(call: Call) = start(NetworkProbeStage.TLS)
            override fun secureConnectEnd(call: Call, handshake: Handshake?) = end(NetworkProbeStage.TLS)
            override fun connectEnd(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?) =
                end(NetworkProbeStage.CONNECT)
            override fun connectionAcquired(call: Call, connection: Connection) =
                recordRoute(connection.route().proxy, NetworkRouteEvidence.ACQUIRED)
            override fun requestHeadersStart(call: Call) = start(NetworkProbeStage.HTTP)
            override fun responseHeadersEnd(call: Call, response: Response) = end(NetworkProbeStage.HTTP)
        }
    }

    private companion object {
        fun bounded(existingMs: Int, capMs: Long): Long = if (existingMs > 0) minOf(existingMs.toLong(), capMs) else capMs
        fun proxyKind(proxy: Proxy): NetworkProxyKind = when (proxy.type()) {
            Proxy.Type.DIRECT -> NetworkProxyKind.DIRECT
            Proxy.Type.HTTP -> NetworkProxyKind.HTTP
            Proxy.Type.SOCKS -> NetworkProxyKind.SOCKS
            else -> NetworkProxyKind.UNKNOWN
        }
    }
}
