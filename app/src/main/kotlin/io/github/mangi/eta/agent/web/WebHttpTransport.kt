package io.github.mangi.eta.agent.web

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.ProtocolException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import java.util.Locale

/**
 * @param attempts 多来源尝试的明细（仅在聚合失败时使用）：每条包含 provider / code / http_status。
 */
internal class WebRequestException(
    val code: String,
    message: String,
    val status: Int? = null,
    val attempts: JSONArray? = null,
) : IOException(message)

internal data class WebHttpResponse(
    val requestedUrl: String,
    val finalUrl: String,
    val status: Int,
    val contentType: String?,
    val bytes: ByteArray,
    val truncated: Boolean,
)

/** 独立匿名 GET 请求，不继承 WebView 登录状态；关闭只取消本次运行拥有的请求。 */
internal class WebHttpTransport(
    baseClient: OkHttpClient,
    /**
     * 是否允许访问本机/局域网地址。默认关闭：模型只要能构造网址，就能让手机去请求
     * 127.0.0.1:8080 这类内部服务（SSRF）。只有用户明确授予“本地网络”权限后才放行，
     * 且每一跳重定向都会重新判断。
     */
    private val privateNetworkAllowed: () -> Boolean = { false },
) : Closeable {
    private val client = baseClient.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .cache(null)
        .authenticator(okhttp3.Authenticator.NONE)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        // 连接前解析一次并当场校验：即使域名先解析到公网、重绑定后再解析到内网，
        // 也走不到 connect，堵住 DNS rebinding。
        .dns { host ->
            val addresses = Dns.SYSTEM.lookup(host)
            if (!privateNetworkAllowed() && addresses.any { isPrivateAddress(it) }) {
                throw UnknownHostException("blocked private network address for $host")
            }
            addresses
        }
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val closed = AtomicBoolean(false)
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()

    fun ensureActive() {
        if (closed.get() || Thread.currentThread().isInterrupted) throw WebRequestException("WEB_CANCELLED", "网页请求已取消")
    }

    /** 让上层在“先校验 URL、再发请求”时沿用同一套本地网络授权，避免校验阶段就误拒。 */
    fun isPrivateNetworkAllowed(): Boolean = privateNetworkAllowed()

    fun get(rawUrl: String, maxBytes: Int = MAX_RESPONSE_BYTES): WebHttpResponse =
        request(rawUrl = rawUrl, method = "GET", maxBytes = maxBytes)

    fun request(
        rawUrl: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        contentType: String? = null,
        maxBytes: Int = MAX_RESPONSE_BYTES,
    ): WebHttpResponse {
        require(maxBytes in 1..MAX_RESPONSE_BYTES)
        val normalizedMethod = method.trim().uppercase(Locale.ROOT)
        if (normalizedMethod != "GET" && normalizedMethod != "POST") {
            throw WebRequestException("INVALID_ARGUMENT", "仅支持 GET 或 POST 请求方式")
        }
        val initial = validateUrl(rawUrl, privateNetworkAllowed())
        var url = initial
        var currentMethod = normalizedMethod
        var currentBody = if (normalizedMethod == "POST") body ?: byteArrayOf() else null
        val visited = hashSetOf<String>()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DEFAULT_TIMEOUT_SECONDS)
        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            ensureActive()
            if (!visited.add("$currentMethod:${url}")) throw WebRequestException("WEB_REDIRECT_LOOP", "网页重定向形成循环")
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) throw WebRequestException("WEB_TIMEOUT", "网页请求超时")
            val sameOrigin = url.scheme == initial.scheme && url.host == initial.host && url.port == initial.port
            val requestBuilder = Request.Builder().url(url)
                .header("User-Agent", DEFAULT_USER_AGENT)
                .header("Accept", DEFAULT_ACCEPT)
            headers.forEach { (rawName, rawValue) ->
                val name = rawName.trim()
                val value = rawValue.trim()
                if (name.isEmpty()) return@forEach
                validateHeader(name, value)
                if (!sameOrigin && isSensitiveHeader(name)) return@forEach
                requestBuilder.header(name, value)
            }
            if (currentMethod == "POST") {
                val mediaType = (contentType ?: "application/json; charset=utf-8").toMediaTypeOrNull()
                requestBuilder.post((currentBody ?: byteArrayOf()).toRequestBody(mediaType))
            } else {
                requestBuilder.get()
            }
            val request = requestBuilder.build()
            val call = client.newCall(request)
            call.timeout().timeout(remaining, TimeUnit.NANOSECONDS)
            activeCalls += call
            if (closed.get()) call.cancel()
            try {
                call.execute().use { response ->
                    ensureActive()
                    if (response.code in REDIRECT_STATUS) {
                        if (redirectCount == MAX_REDIRECTS) throw WebRequestException("WEB_REDIRECT_LIMIT", "网页重定向次数超过限制")
                        val location = response.header("Location")
                            ?: throw WebRequestException("WEB_REDIRECT_INVALID", "网页重定向缺少目标地址")
                        val resolved = url.resolve(location)
                            ?: throw WebRequestException("WEB_REDIRECT_INVALID", "网页重定向地址无效")
                        url = validateUrl(resolved.toString(), privateNetworkAllowed())
                        if (response.code in setOf(301, 302, 303) && currentMethod == "POST") {
                            currentMethod = "GET"
                            currentBody = null
                        }
                    } else {
                        val status = response.code
                        // 错误响应不读取正文，避免认证信息和服务器回显进入日志或错误说明。
                        if (!response.isSuccessful) return WebHttpResponse(initial.toString(), url.toString(), status, response.header("Content-Type"), byteArrayOf(), false)
                        val responseBody = response.body
                        val output = ByteArrayOutputStream(minOf(maxBytes, 16_384))
                        var truncated = false
                        responseBody.byteStream().use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                ensureActive()
                                val capacity = maxBytes - output.size()
                                val count = input.read(buffer, 0, minOf(buffer.size, capacity + 1))
                                if (count < 0) break
                                if (count > capacity) {
                                    output.write(buffer, 0, capacity)
                                    truncated = true
                                    break
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                        ensureActive()
                        return WebHttpResponse(initial.toString(), url.toString(), status, response.header("Content-Type"), output.toByteArray(), truncated)
                    }
                }
            } catch (failure: WebRequestException) {
                throw failure
            } catch (_: InterruptedIOException) {
                ensureActive()
                throw WebRequestException("WEB_TIMEOUT", "网页连接或读取超时")
            } catch (_: ProtocolException) {
                ensureActive()
                throw WebRequestException("WEB_PROTOCOL_ERROR", "服务器返回了无法处理的 HTTP 响应")
            } catch (_: IOException) {
                ensureActive()
                throw WebRequestException("WEB_NETWORK_ERROR", "无法完成网页请求，请检查网络、证书及相关网络授权")
            } finally {
                activeCalls -= call
            }
        }
        throw WebRequestException("WEB_REDIRECT_LIMIT", "网页重定向次数超过限制")
    }

    override fun close() {
        closed.set(true)
        activeCalls.forEach(Call::cancel)
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
        private const val DEFAULT_TIMEOUT_SECONDS = 30L
        private const val MAX_REDIRECTS = 5
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 (KHTML, like Gecko) Eta/1.0 Mobile Safari/537.36"
        private const val DEFAULT_ACCEPT =
            "text/html,application/xhtml+xml,text/plain,text/markdown,application/json;q=0.9,*/*;q=0.1"
        private val REDIRECT_STATUS = setOf(301, 302, 303, 307, 308)

        fun validateUrl(raw: String, allowPrivateNetwork: Boolean = false): HttpUrl {
            if (raw.isBlank() || raw.length > 8192 || raw.any { it.isISOControl() }) {
                throw WebRequestException("INVALID_URL", "网址为空、过长或包含无效字符")
            }
            val url = raw.toHttpUrlOrNull() ?: throw WebRequestException("INVALID_URL", "只支持完整的 HTTP(S) 网址")
            if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
                throw WebRequestException("URL_CREDENTIALS_UNSUPPORTED", "此工具不接受包含用户名或密码的网址")
            }
            if (!allowPrivateNetwork) {
                // 字面量 IP 直接判定（不触发 DNS）；域名交给 OkHttp 的 Dns 钩子在连接时判定。
                val literal = url.host.removePrefix("[").removeSuffix("]")
                if (literal.firstOrNull()?.isDigit() == true || literal.startsWith(":")) {
                    val address = runCatching { InetAddress.getByName(literal) }.getOrNull()
                    if (address != null && isPrivateAddress(address)) {
                        throw WebRequestException(
                            "WEB_PRIVATE_NETWORK_BLOCKED",
                            "为防止访问手机内部服务，默认不请求本机或局域网地址；需要时请先授予“本地网络”权限",
                        )
                    }
                }
            }
            return url.newBuilder().fragment(null).build().also {
                if (it.toString().length > 8192) throw WebRequestException("INVALID_URL", "编码后的网址超过长度限制")
            }
        }

        /** 回环、内网、链路本地、组播、运营商 NAT 段都算“不该由网页抓取触达”。 */
        internal fun isPrivateAddress(address: InetAddress): Boolean {
            if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
                address.isSiteLocalAddress || address.isMulticastAddress
            ) {
                return true
            }
            val raw = address.address
            val carrierGradeNat = raw.size == 4 &&
                (raw[0].toInt() and 0xFF) == 100 && (raw[1].toInt() and 0xFF) in 64..127
            return carrierGradeNat
        }

        private fun validateHeader(name: String, value: String) {
            if (name.length > 128 || value.length > 4096 ||
                name.any { it.isISOControl() || it == ':' || it.isWhitespace() } ||
                value.any { it == '\r' || it == '\n' || it == '\u0000' }
            ) {
                throw WebRequestException("INVALID_ARGUMENT", "请求头名称或值包含无效字符")
            }
        }

        private fun isSensitiveHeader(name: String): Boolean {
            val lower = name.lowercase(Locale.ROOT)
            return lower == "authorization" || lower == "proxy-authorization" ||
                lower == "cookie" || lower == "x-api-key" || lower == "api-key" ||
                lower.contains("token") || lower.contains("secret") || lower.contains("key")
        }
    }
}
