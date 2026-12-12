package io.github.mangi.eta.agent.mcp.server

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.data.repository.McpSecretStore
import java.security.SecureRandom
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class McpServerHostSettings(
    val enabled: Boolean = false,
    val lanEnabled: Boolean = false,
    val port: Int = DEFAULT_PORT,
    val tiers: Set<McpExposureTier> = McpExposureTier.defaults,
    val allowRoot: Boolean = false,
    val confirmSensitive: Boolean = true,
    /**
     * 令牌兼容模式：系统密钥库不可用时由用户主动打开，令牌改为只存在应用私有目录（明文，安全性较低）。
     * 默认关闭，不会自动降级。
     */
    val tokenCompatMode: Boolean = false,
) {
    companion object {
        const val DEFAULT_PORT = 8790
    }
}

/** 访问令牌的落盘抽象；生产实现走 Keystore 加密，单测可注入会卡住或失败的实现。 */
internal interface McpServerTokenStore {
    fun read(): String?

    @Throws(Exception::class)
    fun write(token: String)
}

/** 服务配置保存在 App 私有偏好；访问令牌复用 MCP 凭据的 Keystore 加密存储。 */
internal object McpServerHostSettingsRepository {
    private const val PREFS = "eta_mcp_server"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAN = "lan_enabled"
    private const val KEY_PORT = "port"
    private const val KEY_TIERS = "tiers"
    private const val KEY_ALLOW_ROOT = "allow_root"
    private const val KEY_CONFIRM = "confirm_sensitive"
    private const val KEY_TOKEN_COMPAT = "token_compat"
    private const val TOKEN_PREFS = "eta_mcp_server_token"
    private const val TOKEN_ID = "__eta_mcp_server_host__"
    private const val TOKEN_BYTES = 32
    internal const val TOKEN_TIMEOUT_MS = 3_000L

    private val state = MutableStateFlow(McpServerHostSettings())
    val settings: StateFlow<McpServerHostSettings> = state.asStateFlow()

    @Volatile private var preferences: SharedPreferences? = null
    @Volatile private var cachedToken: String? = null

    /** 只在 Keystore 读写期间由令牌线程持有；等待令牌的调用方不去抢这把锁，而是按超时等结果。 */
    private val tokenLock = Any()
    /** 只保护 pendingToken 的登记与清除，持有期间不做任何耗时操作。 */
    private val pendingLock = Any()
    private val tokenExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "eta-mcp-token").apply { isDaemon = true }
    }
    private var pendingToken: Future<String?>? = null

    /** 令牌读写的实现与超时，仅供单测替换。 */
    @Volatile internal var tokenStoreFactory: ((Context) -> McpServerTokenStore)? = null
    @Volatile internal var tokenTimeoutMs: Long = TOKEN_TIMEOUT_MS
    /** 最近一次令牌读写失败的原因（只有异常类型名或 timeout，不含任何令牌内容）。 */
    @Volatile internal var lastTokenFailure: String? = null

    fun init(context: Context) {
        if (preferences != null) return
        synchronized(this) {
            if (preferences != null) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            state.value = read(prefs)
            preferences = prefs
        }
    }

    fun update(context: Context, transform: (McpServerHostSettings) -> McpServerHostSettings): McpServerHostSettings {
        init(context)
        synchronized(this) {
            val next = transform(state.value)
            requireNotNull(preferences).edit()
                .putBoolean(KEY_ENABLED, next.enabled)
                .putBoolean(KEY_LAN, next.lanEnabled)
                .putInt(KEY_PORT, next.port)
                .putStringSet(KEY_TIERS, next.tiers.mapTo(mutableSetOf()) { it.wireValue })
                .putBoolean(KEY_ALLOW_ROOT, next.allowRoot)
                .putBoolean(KEY_CONFIRM, next.confirmSensitive)
                .putBoolean(KEY_TOKEN_COMPAT, next.tokenCompatMode)
                .apply()
            // 存储方式变了，内存里的旧令牌不再可信，下次按新的存储重新读取
            if (next.tokenCompatMode != state.value.tokenCompatMode) cachedToken = null
            state.value = next
            return next
        }
    }

    /**
     * 读取（首次时生成并保存）访问令牌。Keystore 操作在专用线程上执行，超过 [timeoutMs] 返回 null，
     * 不会无限期占住任何锁。返回 null 时 [lastTokenFailure] 给出原因。
     */
    fun tokenOrNull(context: Context, timeoutMs: Long = tokenTimeoutMs): String? {
        cachedToken?.let { return it }
        val appContext = context.applicationContext
        val future = synchronized(pendingLock) {
            cachedToken?.let { return it }
            pendingToken ?: tokenExecutor.submit<String?> {
                runCatching {
                    synchronized(tokenLock) {
                        cachedToken ?: run {
                            val store = (tokenStoreFactory ?: ::defaultTokenStore)(appContext)
                            (store.read() ?: newToken().also { store.write(it) }).also { cachedToken = it }
                        }
                    }
                }.onFailure { failure ->
                    lastTokenFailure = failure.javaClass.name
                    AndroidAgentLogger.warn("MCP host token store failed: type=${failure.safeLogType()}")
                }.getOrNull()
            }.also { pendingToken = it }
        }
        return awaitToken(future, timeoutMs)
    }

    private fun awaitToken(future: Future<String?>, timeoutMs: Long): String? = try {
        future.get(timeoutMs, TimeUnit.MILLISECONDS)
    } catch (_: TimeoutException) {
        lastTokenFailure = "timeout"
        null
    } catch (_: ExecutionException) {
        null
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        lastTokenFailure = "interrupted"
        null
    } finally {
        if (future.isDone) synchronized(pendingLock) { if (pendingToken === future) pendingToken = null }
    }

    /** 同步读取令牌；读不到时抛 [McpTokenUnavailableException]，由调用方转成可见的失败状态。 */
    fun token(context: Context): String =
        tokenOrNull(context) ?: throw McpTokenUnavailableException(lastTokenFailure)

    /** 重新生成令牌；Keystore 写不进去或超时返回 null，旧令牌保持有效。 */
    fun regenerateTokenOrNull(context: Context, timeoutMs: Long = tokenTimeoutMs): String? {
        val appContext = context.applicationContext
        val future = tokenExecutor.submit<String?> {
            runCatching {
                synchronized(tokenLock) {
                    val token = newToken()
                    (tokenStoreFactory ?: ::defaultTokenStore)(appContext).write(token)
                    cachedToken = token
                    lastTokenFailure = null
                    token
                }
            }.onFailure { failure ->
                lastTokenFailure = failure.javaClass.name
                AndroidAgentLogger.warn("MCP host token regenerate failed: type=${failure.safeLogType()}")
            }.getOrNull()
        }
        return awaitToken(future, timeoutMs)
    }

    fun cachedToken(): String? = cachedToken

    private fun defaultTokenStore(context: Context): McpServerTokenStore {
        val appContext = context.applicationContext
        // 兼容模式只在用户明确打开后才生效：令牌明文存放在应用私有目录，不经过系统密钥库
        if (state.value.tokenCompatMode) {
            return object : McpServerTokenStore {
                private val prefs = appContext.getSharedPreferences(TOKEN_PREFS, Context.MODE_PRIVATE)
                override fun read(): String? = prefs.getString("token", null)
                override fun write(token: String) {
                    check(prefs.edit().putString("token", token).commit()) { "MCP 令牌保存失败" }
                }
            }
        }
        return object : McpServerTokenStore {
            private val store = McpSecretStore(appContext)
            override fun read(): String? = store.bearerToken(TOKEN_ID)
            override fun write(token: String) = store.setBearerToken(TOKEN_ID, token)
        }
    }

    internal fun resetForTest() {
        cachedToken = null
        pendingToken = null
        lastTokenFailure = null
    }

    private fun newToken(): String {
        val bytes = ByteArray(TOKEN_BYTES).also(SecureRandom()::nextBytes)
        return "eta_" + Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun read(prefs: SharedPreferences): McpServerHostSettings {
        val defaults = McpServerHostSettings()
        val tiers = prefs.getStringSet(KEY_TIERS, null)
            ?.mapNotNullTo(linkedSetOf()) { McpExposureTier.fromWireValue(it) }
            ?: defaults.tiers
        return McpServerHostSettings(
            enabled = prefs.getBoolean(KEY_ENABLED, defaults.enabled),
            lanEnabled = prefs.getBoolean(KEY_LAN, defaults.lanEnabled),
            port = prefs.getInt(KEY_PORT, defaults.port).takeIf { it in 1..65535 } ?: defaults.port,
            tiers = tiers,
            allowRoot = prefs.getBoolean(KEY_ALLOW_ROOT, defaults.allowRoot),
            confirmSensitive = prefs.getBoolean(KEY_CONFIRM, defaults.confirmSensitive),
            tokenCompatMode = prefs.getBoolean(KEY_TOKEN_COMPAT, defaults.tokenCompatMode),
        )
    }
}

internal class McpTokenUnavailableException(val reason: String?) :
    RuntimeException("MCP host token unavailable: ${reason ?: "unknown"}")
