package io.github.mangi.eta.agent.mcp.server

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal class McpHttpRequest(
    val method: String,
    val target: String,
    /** 头名统一为小写；重复头只保留第一个值。 */
    val headers: Map<String, String>,
    val body: ByteArray,
    val remoteAddress: InetAddress,
) {
    val path: String get() = target.substringBefore('?')

    fun header(name: String): String? = headers[name.lowercase(Locale.ROOT)]
}

internal class McpHttpResponse(
    val status: Int,
    val body: String = "",
    val contentType: String? = if (body.isEmpty()) null else "application/json",
    val headers: Map<String, String> = emptyMap(),
)

/**
 * 只服务单一 MCP 端点所需的最小 HTTP/1.1：支持 keep-alive、Content-Length 与 chunked 请求体，
 * 响应总是一次性写出（不使用 SSE）。不依赖 Android，便于 JVM 单测。
 *
 * 逐个绑定传入的本机网卡地址：不在移动数据/VPN 链路上监听，避免走蜂窝的数据到达本机端口。
 */
internal class McpHttpServer(
    bindAddresses: List<InetAddress>,
    port: Int,
    private val handler: (McpHttpRequest) -> McpHttpResponse,
    private val maxConnections: Int = 16,
    private val idleTimeoutMs: Int = 60_000,
) : AutoCloseable {
    private val sockets: List<ServerSocket> = bindSockets(bindAddresses, port)
    private val closed = AtomicBoolean(false)
    private val threadIds = AtomicInteger()
    private val openSockets = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
    /** 接连接 + 解析请求：只做不阻塞 IO 之外的活，不等待确认、不执行命令。
     *  读取线程多数时间在 IO 上等待，用缓存池按需开线程、空闲 30 秒回收，避免普通连接被 reader 上限顶成 503。 */
    private val readers = ThreadPoolExecutor(
        0, Int.MAX_VALUE, 30L, TimeUnit.SECONDS, SynchronousQueue<Runnable>(),
    ) { runnable -> Thread(runnable, "eta-mcp-reader-${threadIds.incrementAndGet()}").apply { isDaemon = true } }
    /** 鉴权后的重活：分发工具调用、等确认通知、写响应。独立于接连接池，确认挂起不会顶掉新连接的解析。 */
    private val workers = ThreadPoolExecutor(
        0, maxConnections, 60L, TimeUnit.SECONDS, SynchronousQueue<Runnable>(),
    ) { runnable -> Thread(runnable, "eta-mcp-http-${threadIds.incrementAndGet()}").apply { isDaemon = true } }
    private val acceptThreads = sockets.map { socket ->
        Thread({ acceptLoop(socket) }, "eta-mcp-accept-${threadIds.incrementAndGet()}").apply { isDaemon = true }
    }

    val port: Int get() = sockets.firstOrNull()?.localPort ?: 0

    fun start(): McpHttpServer {
        acceptThreads.forEach { it.start() }
        return this
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { sockets.forEach { it.close() } }
        openSockets.forEach { runCatching { it.close() } }
        readers.shutdownNow()
        workers.shutdownNow()
    }

    private fun bindSockets(addresses: List<InetAddress>, port: Int): List<ServerSocket> {
        val opened = mutableListOf<ServerSocket>()
        try {
            addresses.forEach { address ->
                opened += ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(address, port), BACKLOG)
                }
            }
            return opened
        } catch (failure: Throwable) {
            opened.forEach { runCatching { it.close() } }
            throw failure
        }
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!closed.get()) {
            val accepted = try {
                socket.accept()
            } catch (_: IOException) {
                if (closed.get()) return else continue
            }
            try {
                readers.execute { serve(accepted) }
            } catch (_: RejectedExecutionException) {
                runCatching {
                    accepted.soTimeout = 2_000
                    writeResponse(accepted.getOutputStream(), McpHttpResponse(503), keepAlive = false)
                }
                runCatching { accepted.close() }
            }
        }
    }

    private fun serve(socket: Socket) {
        openSockets += socket
        try {
            socket.soTimeout = idleTimeoutMs
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            while (!closed.get()) {
                val parsed = try {
                    readRequest(input, socket.inetAddress) ?: return
                } catch (failure: HttpParseException) {
                    writeResponse(output, McpHttpResponse(failure.status), keepAlive = false)
                    return
                }
                // 解析与鉴权留在 reader 线程；工具调用/等确认/写响应交给 worker 池，
                // 单个确认挂起最长 30 秒不会占住新连接的接连接线程。
                try {
                    workers.execute {
                        val response = runCatching { handler(parsed.request) }
                            .getOrElse { McpHttpResponse(500) }
                        runCatching { writeResponse(output, response, parsed.keepAlive) }
                    }
                } catch (_: RejectedExecutionException) {
                    writeResponse(output, McpHttpResponse(503), keepAlive = false)
                    return
                }
                if (!parsed.keepAlive) return
            }
        } catch (_: IOException) {
            // 超时或对端断开：关闭连接即可
        } finally {
            openSockets -= socket
            runCatching { socket.close() }
        }
    }

    private class ParsedRequest(val request: McpHttpRequest, val keepAlive: Boolean)

    private class HttpParseException(val status: Int) : IOException()

    private fun readRequest(input: InputStream, remote: InetAddress): ParsedRequest? {
        val requestLine = readLine(input, allowEof = true) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) throw HttpParseException(400)
        val headers = linkedMapOf<String, String>()
        var headerBytes = requestLine.length
        while (true) {
            val line = readLine(input, allowEof = false) ?: throw HttpParseException(400)
            if (line.isEmpty()) break
            headerBytes += line.length
            if (headerBytes > MAX_HEADER_BYTES) throw HttpParseException(431)
            val separator = line.indexOf(':')
            if (separator <= 0) throw HttpParseException(400)
            val name = line.substring(0, separator).trim().lowercase(Locale.ROOT)
            headers.putIfAbsent(name, line.substring(separator + 1).trim())
        }
        val body = when {
            headers["transfer-encoding"]?.lowercase(Locale.ROOT)?.contains("chunked") == true -> readChunked(input)
            headers["content-length"] != null -> {
                val length = headers.getValue("content-length").toLongOrNull()
                    ?: throw HttpParseException(400)
                if (length < 0) throw HttpParseException(400)
                if (length > MAX_BODY_BYTES) throw HttpParseException(413)
                readExactly(input, length.toInt())
            }
            else -> ByteArray(0)
        }
        val version = parts[2]
        val connection = headers["connection"]?.lowercase(Locale.ROOT).orEmpty()
        val keepAlive = if (version == "HTTP/1.0") connection.contains("keep-alive") else !connection.contains("close")
        return ParsedRequest(McpHttpRequest(parts[0], parts[1], headers, body, remote), keepAlive)
    }

    private fun readChunked(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readLine(input, allowEof = false) ?: throw HttpParseException(400)
            val size = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: throw HttpParseException(400)
            if (size < 0) throw HttpParseException(400)
            if (size == 0) {
                while (true) {
                    val trailer = readLine(input, allowEof = false) ?: throw HttpParseException(400)
                    if (trailer.isEmpty()) return output.toByteArray()
                }
            }
            if (output.size() + size > MAX_BODY_BYTES) throw HttpParseException(413)
            output.write(readExactly(input, size))
            if (readLine(input, allowEof = false) != "") throw HttpParseException(400)
        }
    }

    private fun readExactly(input: InputStream, length: Int): ByteArray {
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buffer, offset, length - offset)
            if (read < 0) throw HttpParseException(400)
            offset += read
        }
        return buffer
    }

    /** 按 CRLF（容忍裸 LF）读取一行 ISO-8859-1 文本。 */
    private fun readLine(input: InputStream, allowEof: Boolean): String? {
        val line = StringBuilder()
        while (true) {
            val value = input.read()
            if (value < 0) {
                if (line.isEmpty() && allowEof) return null
                throw HttpParseException(400)
            }
            if (value == '\n'.code) {
                if (line.isNotEmpty() && line.last() == '\r') line.setLength(line.length - 1)
                return line.toString()
            }
            line.append(value.toChar())
            if (line.length > MAX_HEADER_BYTES) throw HttpParseException(431)
        }
    }

    private fun writeResponse(output: OutputStream, response: McpHttpResponse, keepAlive: Boolean) {
        val body = response.body.toByteArray(Charsets.UTF_8)
        val head = StringBuilder()
            .append("HTTP/1.1 ").append(response.status).append(' ').append(reason(response.status)).append("\r\n")
            .append("Content-Length: ").append(body.size).append("\r\n")
            .append("Connection: ").append(if (keepAlive) "keep-alive" else "close").append("\r\n")
            .append("Cache-Control: no-store\r\n")
        response.contentType?.let { head.append("Content-Type: ").append(it).append("\r\n") }
        response.headers.forEach { (name, value) -> head.append(name).append(": ").append(value).append("\r\n") }
        head.append("\r\n")
        output.write(head.toString().toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        202 -> "Accepted"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        413 -> "Payload Too Large"
        429 -> "Too Many Requests"
        431 -> "Request Header Fields Too Large"
        503 -> "Service Unavailable"
        else -> "Internal Server Error"
    }

    private companion object {
        const val BACKLOG = 32
        const val MAX_HEADER_BYTES = 16 * 1024
        const val MAX_BODY_BYTES = 1024 * 1024
    }
}
