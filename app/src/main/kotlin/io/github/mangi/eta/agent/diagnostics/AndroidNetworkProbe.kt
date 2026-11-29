package io.github.mangi.eta.agent.diagnostics

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import io.github.mangi.eta.agent.model.ProviderRequestPurpose
import io.github.mangi.eta.data.provider.ProviderConnectionProfile
import io.github.mangi.eta.data.repository.ProviderRepository
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Android reads can be absent/blocked on a ROM. No permission request or settings write is made. */
internal class AndroidNetworkProbeEnvironment(context: Context) {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    fun capture(): NetworkEnvironmentSnapshot {
        val now = System.currentTimeMillis()
        val manager = connectivity ?: return NetworkEnvironmentSnapshot(now)
        return try {
            val network = manager.activeNetwork
            val capabilities = network?.let(manager::getNetworkCapabilities)
            val transports = if (capabilities == null) setOf("UNKNOWN") else buildSet {
                if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add("WIFI")
                if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add("CELLULAR")
                if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add("ETHERNET")
                if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) add("BLUETOOTH")
                if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) add("VPN")
                if (isEmpty()) add("OTHER")
            }
            val proxy = manager.defaultProxy
            val pac = proxy?.pacFileUrl?.toString()?.takeUnless { it.isBlank() }
            val pacHost = pac?.toHttpUrlOrNull()?.host?.let(::networkHostToken) ?: "UNKNOWN"
            val proxyKind = when {
                proxy == null -> NetworkProxyKind.DIRECT
                pac != null -> NetworkProxyKind.PAC
                !proxy.host.isNullOrBlank() -> NetworkProxyKind.HTTP
                else -> NetworkProxyKind.UNKNOWN
            }
            val proxyHost = proxy?.host?.takeIf { it.isNotBlank() }?.let(::networkHostToken) ?: "UNKNOWN"
            val proxyPort = proxy?.port?.takeIf { it in 1..65535 }
            val active = if (network == null) "NONE" else "PRESENT"
            val vpn = capabilities?.let {
                if (it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) "PRESENT" else "NOT_REPORTED"
            } ?: "UNKNOWN"
            NetworkEnvironmentSnapshot(
                now, active, transports, vpn, proxyKind, proxyHost, proxyPort, pacHost,
                // Handle is used only for equality. Export excludes this fingerprint and the raw handle.
                networkHostToken(listOf(network?.toString(), transports.sorted(), vpn, proxyKind, proxyHost, proxyPort, pac).joinToString("|")),
            )
        } catch (_: RuntimeException) {
            NetworkEnvironmentSnapshot(now)
        }
    }

    /** Observes metadata only. A callback invalidates prior probe evidence, including UNKNOWN ROM reads. */
    fun observe(onChanged: (NetworkEnvironmentSnapshot) -> Unit): AutoCloseable {
        val manager = connectivity ?: return AutoCloseable { }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = onChanged(capture())
            override fun onLost(network: Network) = onChanged(capture())
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = onChanged(capture())
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = onChanged(capture())
        }
        val registered = try {
            manager.registerDefaultNetworkCallback(callback)
            true
        } catch (_: RuntimeException) {
            false
        }
        return AutoCloseable {
            if (registered) runCatching { manager.unregisterNetworkCallback(callback) }
        }
    }
}

internal data class NetworkProbeUiState(
    val environment: NetworkEnvironmentSnapshot,
    val running: ProviderRequestPurpose? = null,
    val result: NetworkProbeResult? = null,
)

/** Shared only in process: no endpoint, model config, credential or payload is stored here. */
internal object RecentNetworkProbeResult {
    @Volatile var value: NetworkProbeResult? = null
}

internal class NetworkProbeController(
    private val probe: NetworkTransportProbe,
    private val endpoint: suspend () -> String?,
    private val capture: () -> NetworkEnvironmentSnapshot,
    initialResult: NetworkProbeResult? = RecentNetworkProbeResult.value,
    private val publish: (NetworkProbeResult) -> Unit = { RecentNetworkProbeResult.value = it },
) {
    private val busy = AtomicBoolean(false)
    private var session: NetworkTransportProbe.Session? = null
    private var targetLoad: Deferred<String?>? = null
    private var cancelRequested = false
    private var disposed = false
    private var networkRevision = 0L
    private val mutableState = MutableStateFlow(NetworkProbeUiState(capture(), result = initialResult))
    val state: StateFlow<NetworkProbeUiState> = mutableState.asStateFlow()

    init {
        environmentChanged(mutableState.value.environment)
    }

    @Synchronized
    fun environmentChanged(environment: NetworkEnvironmentSnapshot, observedChange: Boolean = false) {
        if (disposed) return
        val previous = mutableState.value
        val changed = observedChange || previous.environment.fingerprint != environment.fingerprint
        if (changed) networkRevision++
        val result = previous.result?.let {
            it.copy(stale = it.stale || changed || it.environment.fingerprint != environment.fingerprint || environment.fingerprint == "UNKNOWN")
        }
        mutableState.value = previous.copy(environment = environment, result = result)
        if (result != null) publish(result)
    }

    suspend fun run(purpose: ProviderRequestPurpose) {
        val revision: Long
        synchronized(this) {
            if (disposed || !busy.compareAndSet(false, true)) return
            cancelRequested = false
            environmentChanged(capture())
            revision = networkRevision
            mutableState.value = mutableState.value.copy(running = purpose)
        }
        try {
            val target = coroutineScope {
                val load = async {
                    try {
                        endpoint()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
                synchronized(this@NetworkProbeController) {
                    targetLoad = load
                    if (disposed || cancelRequested) load.cancel()
                }
                try {
                    load.await()
                } catch (cancelled: CancellationException) {
                    if (currentCoroutineContext().isActive && synchronized(this@NetworkProbeController) { cancelRequested }) null else throw cancelled
                } finally {
                    synchronized(this@NetworkProbeController) { targetLoad = null }
                }
            }
            val operation = synchronized(this) {
                if (disposed) return
                probe.newSession(target, purpose, mutableState.value.environment).also {
                    session = it
                    if (cancelRequested) it.cancel()
                }
            }
            val result = operation.run()
            synchronized(this) {
                if (disposed) return
                environmentChanged(capture())
                val final = result.copy(stale = revision != networkRevision || result.environment.fingerprint != mutableState.value.environment.fingerprint)
                mutableState.value = mutableState.value.copy(result = final)
                publish(final)
            }
        } finally {
            synchronized(this) {
                session?.cancel()
                session = null
                mutableState.value = mutableState.value.copy(running = null)
                busy.set(false)
            }
        }
    }

    @Synchronized
    fun cancel() {
        cancelRequested = true
        targetLoad?.cancel()
        session?.cancel()
    }

    /** Ends this page's ownership. Unlike visible Cancel, late work must publish no result. */
    @Synchronized
    fun dispose() {
        if (disposed) return
        disposed = true
        cancel()
    }

    companion object {
        fun forEnvironment(environment: AndroidNetworkProbeEnvironment): NetworkProbeController =
            NetworkProbeController(NetworkTransportProbe(), ::selectedEndpointReadOnly, environment::capture)

        /** No repairSelection/ensureDefaults/buildRuntimeConfig: probing must never rewrite a selection. */
        private suspend fun selectedEndpointReadOnly(): String? {
            val settings = ProviderRepository.settings()
            val selected = settings.selectedProviderId?.let { ProviderRepository.providerById(it) }
                ?.takeIf { it.isEnabled } ?: return null
            return ProviderConnectionProfile.forAuthMode(selected.authMode)?.baseUrl ?: selected.baseUrl
        }
    }
}
