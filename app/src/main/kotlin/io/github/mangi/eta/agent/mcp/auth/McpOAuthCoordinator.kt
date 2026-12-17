package io.github.mangi.eta.agent.mcp.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.mangi.eta.agent.model.AgentHttpClient
import io.github.mangi.eta.data.model.McpAuthorizationType
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.repository.McpServerRepository
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 授权形态的数据层快照：只回答「有没有凭据、什么时候过期、还能不能自动续」，
 * 具体显示成「已授权 / 已过期 / 未启用」由 UI 层的 [io.github.mangi.eta.ui.pages.mcp.McpOAuthStatus] 决定，
 * 避免 agent 层反向依赖 Compose 页面包。
 */
internal data class McpOAuthCredentialState(
    val configured: Boolean,
    val authorized: Boolean,
    val expiresAtEpochSeconds: Long? = null,
    val scope: String = "",
    val canRefresh: Boolean = false,
) {
    companion object {
        val Unconfigured = McpOAuthCredentialState(configured = false, authorized = false)
        val Unauthorized = McpOAuthCredentialState(configured = true, authorized = false)
    }
}

/**
 * 令牌续期的可注入形态：把「用哪个 Context、读哪一份凭据」固定在运行时，
 * 让连接健康检查只依赖一个 `suspend (McpServerSetting) -> Boolean`，
 * 纯 JVM 单测因此不需要启动 Android 环境。
 */
internal interface OAuthRefresher {

    /**
     * 不看 `expires_at`，直接用 refresh_token 换一次 access_token。
     *
     * 返回 true 表示运行时已经拿到新令牌；非 OAUTH 服务器、没有 refresh_token、
     * 令牌端点失败一律 false，且不抛异常。
     */
    suspend fun refreshNow(server: McpServerSetting): Boolean
}

/**
 * 令牌续期的唯一实现：按需刷新（[force] = false，只续已过期的）与 401 之后的强制刷新
 * （[force] = true）走同一段代码，避免两份刷新逻辑各自漂移。
 *
 * 依赖全部从构造函数注入，因此本类不碰 Android、不发 HTTP，可以直接在 JVM 上替换。
 * 失败只返回 false：调用方要么保留最初那次 401 的提示，要么等真正的 401 报给用户。
 */
internal class McpOAuthTokenRefresh(
    private val loadCredential: (String) -> McpOAuthCredential?,
    private val saveCredential: (String, McpOAuthCredential) -> Unit,
    private val exchange: suspend (String, OAuthServerMetadata, OAuthClientRegistration) -> TokenSet,
    private val publishRuntime: suspend (McpServerSetting, TokenSet) -> Unit,
    private val nowEpochSeconds: () -> Long,
) {

    suspend fun refresh(server: McpServerSetting, force: Boolean): Boolean {
        if (server.authorizationType != McpAuthorizationType.OAUTH) return false
        val serverId = server.id
        if (serverId.isBlank()) return false
        val credential = loadCredential(serverId) ?: return false
        // 强制刷新完全不看过期时间：服务端提前吊销时 expires_at 还没到，401 是唯一信号。
        if (!force && !credential.isExpired(nowEpochSeconds())) return false
        if (credential.refreshToken.isBlank()) return false
        val tokenSet = runCatching {
            exchange(serverId, credential.metadata(), credential.registration())
        }.getOrNull() ?: return false
        if (!tokenSet.isAuthorized) return false
        val now = nowEpochSeconds()
        runCatching { saveCredential(serverId, credential.withTokens(tokenSet, now)) }
        runCatching { publishRuntime(server, tokenSet) }
        return true
    }
}

/** 凭据里存的发现结果原样喂给令牌端点，刷新时不必重新 discover。 */
private fun McpOAuthCredential.metadata(): OAuthServerMetadata = OAuthServerMetadata(
    resource = resource,
    issuer = issuer,
    authorizationEndpoint = authorizationEndpoint,
    tokenEndpoint = tokenEndpoint,
    registrationEndpoint = registrationEndpoint.takeIf { it.isNotBlank() },
    defaultScope = scope,
)

/** 刷新请求必须带上注册时的 client 身份，否则令牌端点会以 invalid_client 拒绝。 */
private fun McpOAuthCredential.registration(): OAuthClientRegistration = OAuthClientRegistration(
    clientId = clientId,
    clientSecret = clientSecret,
    tokenEndpointAuthMethod = tokenEndpointAuthMethod,
)

/**
 * MCP OAuth 2.1 的运行时编排：把发现 / 注册 / PKCE / 回环回调 / 凭据仓库串成一次可调用的登录。
 *
 * 分工固定为：
 * - [McpOAuthFlow] 只谈协议（发现元数据、注册客户端、换令牌、刷新令牌）；
 * - [McpOAuthStore] 只谈持久化（`filesDir/mcp-oauth/<server>.json`）；
 * - [McpOAuthLoopbackReceiver] 只谈回环回调；
 * - 本对象负责生命周期（一次授权一个接收器）与「令牌落到 MCP 运行时真正读取的位置」——
 *   即 `McpServerRepository.update(server, bearerToken)` 写入的 SecureStore 槽位，
 *   因此 [io.github.mangi.eta.agent.mcp.McpHttpClient] 不需要为 OAuth 改动任何鉴权代码。
 */
internal object McpOAuthCoordinator {

    /** 令牌端点与发现请求的硬预算：授权流程里任何一步都不允许把界面卡死。 */
    private const val HTTP_CALL_TIMEOUT_MS = 20_000L

    /** 等用户在弹出的浏览器里完成登录的预算，与接收器默认值保持一致。 */
    private const val CALLBACK_TIMEOUT_MS = 180_000L

    private data class Session(
        val store: McpOAuthStore,
        val flow: McpOAuthFlow,
        val receiver: McpOAuthLoopbackReceiver,
        var pending: PendingAuthorization?,
    )

    private val sessions = ConcurrentHashMap<String, Session>()

    private val httpClient by lazy {
        AgentHttpClient.client.newBuilder()
            .callTimeout(HTTP_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun store(context: Context): McpOAuthStore = McpOAuthStore.forContext(context)

    private fun now(): Long = System.currentTimeMillis() / 1_000L

    private fun credentialOf(
        tokenSet: TokenSet,
        metadata: OAuthServerMetadata,
        registration: OAuthClientRegistration,
        nowEpochSeconds: Long,
    ): McpOAuthCredential = McpOAuthCredential(
        accessToken = tokenSet.accessToken,
        refreshToken = tokenSet.refreshToken,
        expiresAtEpochSeconds = tokenSet.expiresAtEpochSeconds,
        tokenType = tokenSet.tokenType,
        scope = tokenSet.scope.ifBlank { metadata.defaultScope },
        clientId = registration.clientId,
        clientSecret = registration.clientSecret,
        tokenEndpointAuthMethod = registration.tokenEndpointAuthMethod,
        issuer = metadata.issuer,
        authorizationEndpoint = metadata.authorizationEndpoint,
        tokenEndpoint = metadata.tokenEndpoint,
        registrationEndpoint = metadata.registrationEndpoint.orEmpty(),
        resource = metadata.resource,
        lastAuthorizedAtEpochSeconds = nowEpochSeconds,
    )

    /**
     * 一次授权的完整生命周期：起回环接收器 → 发现并注册 → 打开浏览器 → 等回调 → 换令牌 → 落库。
     *
     * 失败一律以 [McpOAuthException] 抛出，界面只需要把 `message` 展示出来；成功返回的令牌已经
     * 同时写进 [McpOAuthStore] 与 SecureStore（供 MCP 运行时直接读取）。
     */
    suspend fun authorize(context: Context, server: McpServerSetting): TokenSet =
        withContext(Dispatchers.IO) {
            require(server.id.isNotBlank()) { "MCP 服务器尚未保存，无法发起 OAuth 授权。" }
            closeSession(server.id)
            val receiver = McpOAuthLoopbackReceiver()
            receiver.start()
            val redirectUri = receiver.redirectUri
            val store = store(context)
            val flow = McpOAuthFlow(
                transport = OkHttpOAuthTransport(httpClient),
                credentials = OAuthCredentialSink { serverId, tokenSet, metadata, registration, now ->
                    store.save(serverId, credentialOf(tokenSet, metadata, registration, now))
                },
                existing = OAuthCredentialSource { serverId ->
                    store.load(serverId)?.takeIf(McpOAuthCredential::isAuthorized)?.toTokenSet()
                },
                nowEpochSeconds = ::now,
                redirectUriProvider = { redirectUri },
            )
            val session = Session(store, flow, receiver, null)
            sessions[server.id] = session
            try {
                val pending = flow.begin(server.id, server.url)
                session.pending = pending
                launchBrowser(context, flow.authorizeUrl(pending))
                val callback = receiver.awaitCallback(CALLBACK_TIMEOUT_MS)
                val tokenSet = when (callback) {
                    is OAuthCallbackResult.Success ->
                        flow.complete(pending, callback.code, callback.state)
                    is OAuthCallbackResult.Failure -> throw McpOAuthException(
                        McpOAuthErrorCodes.INVALID_TOKEN,
                        "授权被拒绝：${callback.error}" + callback.errorDescription
                            .takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty(),
                    )
                    OAuthCallbackResult.TimedOut -> throw McpOAuthException(
                        McpOAuthErrorCodes.CALLBACK_UNAVAILABLE,
                        "等待授权回调超时（${CALLBACK_TIMEOUT_MS / 1000} 秒），请重试。",
                    )
                }
                mirrorToRuntime(server, tokenSet)
                tokenSet
            } finally {
                closeSession(server.id)
            }
        }

    /** 只读状态：给详情页决定「授权 / 重新授权 / 撤销 / 不支持」。 */
    fun credentialState(context: Context, server: McpServerSetting): McpOAuthCredentialState {
        if (server.authorizationType != McpAuthorizationType.OAUTH) {
            return McpOAuthCredentialState.Unconfigured
        }
        val credential = runCatching { store(context).load(server.id) }.getOrNull()
            ?: return McpOAuthCredentialState.Unauthorized
        if (!credential.isAuthorized) return McpOAuthCredentialState.Unauthorized
        // 过期但带 refresh_token 仍算「已授权」：下次发现会先续期，不该逼用户重新登录。
        val refreshable = !credential.isExpired(now()) || credential.refreshToken.isNotBlank()
        return McpOAuthCredentialState(
            configured = true,
            authorized = refreshable,
            expiresAtEpochSeconds = credential.expiresAtEpochSeconds,
            scope = credential.scope,
            canRefresh = credential.refreshToken.isNotBlank(),
        )
    }

    /** 撤销：同时清掉磁盘凭据与运行时令牌，下一次调用会得到 401 而重新走上授权流程。 */
    suspend fun revoke(context: Context, server: McpServerSetting) = withContext(Dispatchers.IO) {
        closeSession(server.id)
        runCatching { store(context).clear(server.id) }
        mirrorToRuntime(server, tokenSet = null)
    }

    /**
     * 取消进行中的授权：关掉回环接收器，正在等回调的 [authorize] 会立刻以超时结束。
     * 用户把浏览器关掉时唯一的退出路径，因此不需要等待 180 秒自然超时。
     */
    fun cancel(serverId: String) {
        closeSession(serverId)
    }

    /**
     * 过期即刷新。调用点在发现 / 运行开始之前，因此失败必须静默：真正的 401 会由
     * [io.github.mangi.eta.agent.mcp.McpHttpClient] 报给用户，这里只负责「能续就续上」。
     */
    suspend fun refreshIfExpired(context: Context, serverId: String) {
        withContext(Dispatchers.IO) {
            val server = runCatching { McpServerRepository.serverById(serverId) }.getOrNull() ?: return@withContext
            runCatching { tokenRefresh(context).refresh(server, force = false) }
        }
    }

    /**
     * 强制刷新：不看 `expires_at`，直接拿 refresh_token 换新令牌并镜像回 [McpServerRepository]
     * （MCP 运行时只从那里读 Bearer Token）。
     *
     * 返回 true 表示运行时已经拿到新令牌、可以用它重试一次；非 OAUTH 服务器、没有
     * refresh_token、令牌端点失败一律返回 false 且不抛异常——调用方只需要决定「要不要重试」，
     * 真正的失败原因仍由最初那次 401 报给用户。
     */
    suspend fun refreshNow(context: Context, server: McpServerSetting): Boolean =
        withContext(Dispatchers.IO) {
            if (server.id.isBlank()) return@withContext false
            // 服务器可能刚被编辑过：以仓库里的最新设置为准，读不到才回落到调用方的快照。
            val current = runCatching { McpServerRepository.serverById(server.id) }.getOrNull() ?: server
            runCatching { tokenRefresh(context).refresh(current, force = true) }.getOrDefault(false)
        }

    /** 绑定到给定 Context 的刷新器：调用方只依赖接口，测试可以直接换替身。 */
    fun refresher(context: Context): OAuthRefresher = object : OAuthRefresher {
        override suspend fun refreshNow(server: McpServerSetting): Boolean =
            McpOAuthCoordinator.refreshNow(context, server)
    }

    /** 真实依赖的组装：磁盘凭据 + OkHttp 换令牌 + 镜像回运行时。 */
    private fun tokenRefresh(context: Context): McpOAuthTokenRefresh {
        // 凭据目录不可用时按「没有凭据」处理：续期失败不能反过来打断调用方。
        val store = runCatching { store(context) }.getOrNull()
        return McpOAuthTokenRefresh(
            loadCredential = { serverId -> store?.let { runCatching { it.load(serverId) }.getOrNull() } },
            saveCredential = { serverId, credential -> store?.save(serverId, credential) },
            exchange = { serverId, metadata, registration ->
                store?.let { current -> flowFor(current).refresh(serverId, metadata, registration) }
                    ?: throw McpOAuthException(
                        McpOAuthErrorCodes.REFRESH_FAILED,
                        "MCP OAuth 凭据目录不可用，无法刷新令牌。",
                    )
            },
            publishRuntime = { server, tokenSet -> mirrorToRuntime(server, tokenSet) },
            nowEpochSeconds = ::now,
        )
    }

    private fun flowFor(store: McpOAuthStore): McpOAuthFlow = McpOAuthFlow(
        transport = OkHttpOAuthTransport(httpClient),
        credentials = OAuthCredentialSink { id, tokenSet, metadata, registration, now ->
            store.save(id, credentialOf(tokenSet, metadata, registration, now))
        },
        existing = { null },
        nowEpochSeconds = ::now,
        redirectUriProvider = { "" },
    )

    private suspend fun mirrorToRuntime(server: McpServerSetting, tokenSet: TokenSet?) {
        runCatching {
            McpServerRepository.update(server, bearerToken = tokenSet?.accessToken.orEmpty())
        }
    }

    private fun closeSession(serverId: String) {
        sessions.remove(serverId)?.let { session ->
            runCatching { session.receiver.close() }
            runCatching { session.flow.clear(serverId) }
        }
    }

    private fun launchBrowser(context: Context, url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.onFailure { failure ->
            throw McpOAuthException(
                McpOAuthErrorCodes.CALLBACK_UNAVAILABLE,
                "无法打开浏览器完成授权：${failure.message ?: "未知原因"}",
            )
        }
    }

    /** 复用模块共享连接池的 OkHttp 传输实现；只做 GET/POST，不含任何重试。 */
    private class OkHttpOAuthTransport(private val client: okhttp3.OkHttpClient) : OAuthHttpTransport {

        override fun get(url: String, headers: Map<String, String>): OAuthHttpResponse =
            execute(
                Request.Builder().url(url).get().apply {
                    headers.forEach { (name, value) -> header(name, value) }
                }.build(),
            )

        override fun post(request: OAuthRequestDescription): OAuthHttpResponse {
            val builder = Request.Builder().url(request.url)
            request.headers.forEach { (name, value) -> builder.header(name, value) }
            val body = request.formParameters
                .takeIf { it.isNotEmpty() }
                ?.let { parameters ->
                    FormBody.Builder().apply {
                        parameters.forEach { (name, value) -> add(name, value) }
                    }.build()
                }
                ?: request.jsonBody.orEmpty().toRequestBody("application/json".toMediaType())
            return execute(builder.method(request.method, body).build())
        }

        private fun execute(request: Request): OAuthHttpResponse = try {
            client.newCall(request).execute().use { response ->
                OAuthHttpResponse(
                    statusCode = response.code,
                    body = response.body.string(),
                    headers = response.headers.names().associateWith { name ->
                        response.headers.values(name).joinToString(", ")
                    },
                )
            }
        } catch (failure: IOException) {
            throw McpOAuthException(
                McpOAuthErrorCodes.DISCOVERY_FAILED,
                "OAuth 请求失败：${failure.message ?: "网络不可用"}",
            )
        }
    }
}
