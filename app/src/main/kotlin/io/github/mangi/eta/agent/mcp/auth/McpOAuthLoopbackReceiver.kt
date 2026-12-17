package io.github.mangi.eta.agent.mcp.auth

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * 浏览器授权回调的三种结局。
 *
 * 接收器只关心回环端口上看到的东西：拿到授权码、授权服务器回了 `error`、或者一直没等到人。
 */
internal sealed interface OAuthCallbackResult {
    data class Success(
        val code: String,
        val state: String,
        val issuer: String? = null,
    ) : OAuthCallbackResult

    data class Failure(
        val error: String,
        val errorDescription: String = "",
    ) : OAuthCallbackResult

    object TimedOut : OAuthCallbackResult
}

/**
 * 本机回环 OAuth 授权回调接收器。
 *
 * 授权页完成后浏览器会重定向到 `http://127.0.0.1:<port><path>?code=..&state=..`（IPv6 回环写作
 * `http://[::1]:<port><path>`）。这里接手这一次 GET，回一个不含授权码的静态中文页面，然后把解析结果交给调用方。
 *
 * 设计取舍：
 * - 只监听传入的回环地址，端口交给系统分配（绑定 0），所以 [port]/[redirectUri] 在 [start] 之后才有意义；
 * - 不额外起线程：[awaitCallback] 自己 `accept()`，用 `ServerSocket.soTimeout` 分片轮询，因此 [close]
 *   能在一个分片内打断阻塞中的等待并返回 [OAuthCallbackResult.TimedOut]；
 * - 第一个有效回调（[OAuthCallbackResult.Success] 或 [OAuthCallbackResult.Failure]）之后接收器即视为完成，
 *   不再产生第二个结果。并发的另一个等待者若已经拿到连接，对迟到的请求回 503；
 * - 不成立的请求（路径不符、缺参、方法不符、`/favicon.ico`、`OPTIONS` 预检）只回错误状态并继续等待，
 *   不会把整个流程判死；
 * - [start]/[awaitCallback]/[close] 可以来自不同线程：监听套接字用锁串行化，关闭标志是 volatile 的。
 *
 * 本类不依赖 Android，也不默认任何 HTTP 客户端，便于在纯 JVM 上跑真实回环测试。
 */
internal class McpOAuthLoopbackReceiver(
    private val path: String = DEFAULT_CALLBACK_PATH,
    private val bindAddress: InetAddress = InetAddress.getLoopbackAddress(),
) : AutoCloseable {
    private val lock = Any()
    private val callbackPath: String = normalizeCallbackPath(path)
    private val uriHost: String = uriHostFor(bindAddress)

    @Volatile
    private var server: ServerSocket? = null

    @Volatile
    private var closed = false

    /**
     * 已经交付过一个有效回调。与 [closed] 分开：完成之后仍需按调用方的节奏 [close]，
     * 但不再接受新的授权码。
     */
    @Volatile
    private var completed = false

    /** 绑定后的实际端口；尚未 [start] 时为 0。 */
    val port: Int
        get() = server?.localPort ?: 0

    /** 交给授权服务器的 `redirect_uri`；尚未 [start] 时端口是 0，只有绑定后才有意义。 */
    val redirectUri: String
        get() = "http://$uriHost:$port$callbackPath"

    /**
     * 绑定回环端口。可重复调用；绑定失败只会以
     * [McpOAuthErrorCodes.CALLBACK_UNAVAILABLE] 抛出，不会把底层异常类型漏给调用方。
     */
    fun start() {
        synchronized(lock) {
            if (server != null) return
            if (closed) {
                throw McpOAuthException(
                    McpOAuthErrorCodes.CALLBACK_UNAVAILABLE,
                    "OAuth 回调接收器已关闭，无法重新监听",
                )
            }
            val bound = try {
                ServerSocket().apply {
                    // SO_REUSEADDR 必须在 bind 之前设置才生效，所以不走 ServerSocket(port, backlog, address)。
                    reuseAddress = true
                    bind(InetSocketAddress(bindAddress, 0), BACKLOG_SIZE)
                }
            } catch (error: IOException) {
                throw McpOAuthException(
                    McpOAuthErrorCodes.CALLBACK_UNAVAILABLE,
                    "无法在本机回环地址上监听 OAuth 回调：${error.message ?: error.javaClass.simpleName}",
                )
            }
            server = bound
        }
    }

    /**
     * 等待浏览器把授权结果送回来。
     *
     * 每个 `soTimeout` 分片检查一次超时与关闭标志，所以 [timeoutMillis] 只是上限而不是一次阻塞的时长。
     * 未调用过 [start] 时会先隐式绑定；已 [close] 或 [timeoutMillis] 不为正时直接返回
     * [OAuthCallbackResult.TimedOut]。
     */
    fun awaitCallback(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS): OAuthCallbackResult {
        if (timeoutMillis <= 0L) return OAuthCallbackResult.TimedOut
        val listener = ensureListener() ?: return OAuthCallbackResult.TimedOut
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        while (true) {
            if (closed || completed) return OAuthCallbackResult.TimedOut
            val remainingNanos = deadlineNanos - System.nanoTime()
            if (remainingNanos <= 0L) return OAuthCallbackResult.TimedOut
            val pollMillis = minOf(
                POLL_INTERVAL_MILLIS,
                TimeUnit.NANOSECONDS.toMillis(remainingNanos).coerceAtLeast(1L),
            ).toInt()
            val socket = try {
                listener.soTimeout = pollMillis
                listener.accept()
            } catch (_: SocketTimeoutException) {
                continue
            } catch (error: IOException) {
                // close() 关闭监听套接字会让 accept() 抛异常，这是打断等待的正常路径。
                if (closed) return OAuthCallbackResult.TimedOut
                throw McpOAuthException(
                    McpOAuthErrorCodes.CALLBACK_UNAVAILABLE,
                    "接收 OAuth 回调失败：${error.message ?: error.javaClass.simpleName}",
                )
            }
            socket.use {
                val result = handleConnection(it)
                if (result != null) return result
            }
        }
    }

    /**
     * 停止监听并打断阻塞中的 [awaitCallback]。可重复调用；之后的 [start] 会以
     * [McpOAuthErrorCodes.CALLBACK_UNAVAILABLE] 拒绝，避免半死状态。
     */
    override fun close() {
        synchronized(lock) {
            closed = true
            runCatching { server?.close() }
        }
    }

    private fun ensureListener(): ServerSocket? {
        server?.let { return it }
        if (closed) return null
        try {
            start()
        } catch (error: McpOAuthException) {
            if (closed) return null
            throw error
        }
        return server
    }

    /**
     * 处理一条连接；返回 null 表示这次请求不算回调、应当继续等待。
     */
    private fun handleConnection(socket: Socket): OAuthCallbackResult? {
        if (completed) {
            respondQuietly(socket, STATUS_SERVICE_UNAVAILABLE, BUSY_MESSAGE)
            return null
        }
        val head = try {
            readRequestHead(socket)
        } catch (_: IOException) {
            // 读不到完整请求头（对端断开或读超时）：这条连接直接放弃，继续等真正的回调。
            return null
        } ?: run {
            respondQuietly(socket, STATUS_BAD_REQUEST, MALFORMED_MESSAGE)
            return null
        }

        val requestLine = head.lineSequence().firstOrNull()?.trim().orEmpty()
        val parts = requestLine.split(' ').filter { it.isNotEmpty() }
        if (parts.size != 3 || !parts[2].startsWith("HTTP/")) {
            respondQuietly(socket, STATUS_BAD_REQUEST, MALFORMED_MESSAGE)
            return null
        }

        val method = parts[0]
        if (method.equals(HTTP_METHOD_OPTIONS, ignoreCase = true)) {
            // 预检不是回调，回一个空 204 后继续等。
            respondQuietly(socket, STATUS_NO_CONTENT, null)
            return null
        }
        if (!method.equals(HTTP_METHOD_GET, ignoreCase = true)) {
            respondQuietly(socket, STATUS_METHOD_NOT_ALLOWED, METHOD_NOT_ALLOWED_MESSAGE)
            return null
        }

        val uri = try {
            URI(parts[1])
        } catch (_: URISyntaxException) {
            null
        }
        if (uri == null) {
            respondQuietly(socket, STATUS_BAD_REQUEST, MALFORMED_MESSAGE)
            return null
        }
        if (!matchesCallbackPath(uri.rawPath.orEmpty())) {
            // 包含 /favicon.ico 在内的非回调路径一律忽略，不能让它们消费掉这次授权。
            respondQuietly(socket, STATUS_NOT_FOUND, NOT_FOUND_MESSAGE)
            return null
        }

        val parameters = parseQuery(uri.rawQuery)
        val error = parameters[KEY_ERROR]?.takeIf { it.isNotBlank() }
        if (error != null) {
            completed = true
            respondQuietly(socket, STATUS_OK, DONE_MESSAGE)
            return OAuthCallbackResult.Failure(
                error = error,
                errorDescription = parameters[KEY_ERROR_DESCRIPTION].orEmpty(),
            )
        }

        val code = parameters[KEY_CODE]?.takeIf { it.isNotBlank() }
        if (code == null) {
            // 既没有 code 也没有 error：地址对但参数不全，回 400 后继续等。
            respondQuietly(socket, STATUS_BAD_REQUEST, INCOMPLETE_MESSAGE)
            return null
        }

        completed = true
        respondQuietly(socket, STATUS_OK, DONE_MESSAGE)
        return OAuthCallbackResult.Success(
            code = code,
            state = parameters[KEY_STATE].orEmpty(),
            issuer = parameters[KEY_ISSUER]?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * 读到请求头结束（CRLFCRLF）为止，只取第一行用；不读 body——回调只有 GET。
     * 返回 null 表示没读到完整请求头（超长、断开或超时）。
     */
    private fun readRequestHead(socket: Socket): String? {
        socket.soTimeout = REQUEST_READ_TIMEOUT_MILLIS
        val input = socket.getInputStream()
        val buffer = ByteArrayOutputStream()
        var ending = 0
        while (buffer.size() < MAX_REQUEST_HEAD_BYTES) {
            val next = input.read()
            if (next < 0) return null
            buffer.write(next)
            ending = (ending shl 8) or next
            if (ending == CRLF_CRLF) {
                return buffer.toString(StandardCharsets.ISO_8859_1.name())
            }
        }
        return null
    }

    private fun respondQuietly(socket: Socket, status: String, message: String?) {
        try {
            respond(socket, status, message)
        } catch (_: IOException) {
            // 浏览器可能在跳转后立刻关掉标签页；授权码已经解析出来，不能因为回写失败而丢掉结果。
        }
    }

    private fun respond(socket: Socket, status: String, message: String?) {
        val body = if (message == null) ByteArray(0) else htmlDocument(message)
        val head = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            if (body.isNotEmpty()) {
                append("Content-Type: text/html; charset=utf-8\r\n")
            }
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Content-Security-Policy: default-src 'none'\r\n")
            append("Connection: close\r\n\r\n")
        }
        socket.getOutputStream().apply {
            write(head.toByteArray(StandardCharsets.US_ASCII))
            if (body.isNotEmpty()) write(body)
            flush()
        }
    }

    /**
     * 最小静态页面：只报"可以回去了"，绝不把 code/state 回显进 HTML。
     */
    private fun htmlDocument(message: String): ByteArray = buildString {
        append("<!doctype html>")
        append("<html lang=\"zh-CN\"><head><meta charset=\"utf-8\">")
        append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
        append("<title>Eta 授权</title></head>")
        append("<body><p>").append(message).append("</p></body></html>")
    }.toByteArray(StandardCharsets.UTF_8)

    /**
     * 自写 query 解析：按 `&` 切分、只在第一个 `=` 处断开、UTF-8 百分号解码（`+` 还原成空格）。
     * 重复键取第一个值；单个分片解码失败时保留原文，避免一个无关参数把有效回调顶掉。
     */
    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrEmpty()) return emptyMap()
        val parameters = LinkedHashMap<String, String>()
        for (part in rawQuery.split('&')) {
            if (part.isEmpty()) continue
            val separator = part.indexOf('=')
            val rawName = if (separator < 0) part else part.substring(0, separator)
            val rawValue = if (separator < 0) "" else part.substring(separator + 1)
            val name = decodeQueryComponent(rawName)
            if (name.isEmpty()) continue
            parameters.putIfAbsent(name, decodeQueryComponent(rawValue))
        }
        return parameters
    }

    private fun decodeQueryComponent(value: String): String =
        runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8) }.getOrDefault(value)

    private fun matchesCallbackPath(rawPath: String): Boolean {
        if (rawPath.isEmpty()) return false
        val withoutTrailingSlash = rawPath.trimEnd('/')
        return withoutTrailingSlash.ifEmpty { "/" } == callbackPath
    }

    companion object {
        const val DEFAULT_CALLBACK_PATH: String = "/callback"

        /** 浏览器可能停在授权页上很久，默认给三分钟。 */
        const val DEFAULT_TIMEOUT_MILLIS: Long = 180_000L

        private const val BACKLOG_SIZE = 4
        private const val POLL_INTERVAL_MILLIS = 250L
        private const val REQUEST_READ_TIMEOUT_MILLIS = 2_000
        private const val MAX_REQUEST_HEAD_BYTES = 16_384
        private const val CRLF_CRLF = 0x0d0a0d0a

        private const val HTTP_METHOD_GET = "GET"
        private const val HTTP_METHOD_OPTIONS = "OPTIONS"

        private const val STATUS_OK = "200 OK"
        private const val STATUS_NO_CONTENT = "204 No Content"
        private const val STATUS_BAD_REQUEST = "400 Bad Request"
        private const val STATUS_NOT_FOUND = "404 Not Found"
        private const val STATUS_METHOD_NOT_ALLOWED = "405 Method Not Allowed"
        private const val STATUS_SERVICE_UNAVAILABLE = "503 Service Unavailable"

        private const val KEY_CODE = "code"
        private const val KEY_STATE = "state"
        private const val KEY_ISSUER = "iss"
        private const val KEY_ERROR = "error"
        private const val KEY_ERROR_DESCRIPTION = "error_description"

        private const val DONE_MESSAGE = "授权已完成，可以返回 Eta。"
        private const val NOT_FOUND_MESSAGE = "未找到授权回调地址，请返回 Eta 重新发起授权。"
        private const val INCOMPLETE_MESSAGE = "授权回调缺少必要参数，请返回 Eta 重试。"
        private const val MALFORMED_MESSAGE = "无法解析授权请求，请返回 Eta 重试。"
        private const val METHOD_NOT_ALLOWED_MESSAGE = "不支持的回调请求方法，请返回 Eta 重试。"
        private const val BUSY_MESSAGE = "回调接收器已停止，请返回 Eta 重新发起授权。"
    }
}

/**
 * 配置的回调路径统一成"以 / 开头、无尾部斜杠"的形式，便于和请求路径比较。
 */
private fun normalizeCallbackPath(rawPath: String): String {
    val trimmed = rawPath.trim()
    require(trimmed.startsWith("/")) { "OAuth 回调路径必须以 / 开头：$rawPath" }
    require('?' !in trimmed && '#' !in trimmed) { "OAuth 回调路径不能携带查询串或片段：$rawPath" }
    val withoutTrailingSlash = trimmed.trimEnd('/')
    return withoutTrailingSlash.ifEmpty { "/" }
}

/**
 * `redirect_uri` 里的主机字面量：IPv6 必须加方括号；IPv6 回环固定写成 `[::1]`，
 * 免得 `InetAddress.getLoopbackAddress()` 展开成 `0:0:0:0:0:0:0:1`。
 */
private fun uriHostFor(address: InetAddress): String {
    val ipv6 = address is Inet6Address
    val literal = if (ipv6 && address.isLoopbackAddress) {
        "::1"
    } else {
        address.hostAddress.orEmpty().substringBefore('%')
    }
    return if (ipv6) "[$literal]" else literal
}
