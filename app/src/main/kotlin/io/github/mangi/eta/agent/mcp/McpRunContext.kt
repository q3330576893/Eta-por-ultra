package io.github.mangi.eta.agent.mcp

import android.util.Base64
import io.github.mangi.eta.agent.mcp.auth.OAuthRefresher
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.model.AgentToolSchema
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.model.McpProtocolMode
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.model.McpToolDefinition
import io.github.mangi.eta.data.repository.McpServerRepository
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

internal class McpRunTool(
    val modelName: String,
    val server: McpServerSetting,
    val definition: McpToolDefinition,
    val bearerToken: String?,
)

/**
 * 一次 run 使用冻结的 MCP 工具目录，设置变更从下一次 run 生效。
 *
 * 启用工具数在 [DIRECT_TOOL_LIMIT] 以内时直接展开到模型工具数组；
 * 超出时自动切入 [McpCatalogTools] 目录模式，兼顾 Provider 工具上限与全量可达性。
 */
internal class McpRunSnapshot(
    val tools: List<McpRunTool>,
    val truncated: Boolean = false,
) {
    private val byModelName = tools.associateBy(McpRunTool::modelName)

    val usesCatalogMode: Boolean get() = tools.size > DIRECT_TOOL_LIMIT

    fun resolve(modelName: String): McpRunTool? = byModelName[modelName]

    fun serverSummaries(): List<Pair<String, Int>> {
        val counts = LinkedHashMap<String, Int>()
        tools.forEach { tool ->
            counts[tool.server.name] = (counts[tool.server.name] ?: 0) + 1
        }
        return counts.entries.map { it.key to it.value }
    }

    fun appendModelTools(destination: JSONArray) {
        if (usesCatalogMode) {
            McpCatalogTools.appendSchemas(this, destination)
            return
        }
        // 直接展开是兜底路径：仅在未进入目录模式时使用，上限仍由 MAX_RUN_TOOLS 守住。
        tools.take(MAX_RUN_TOOLS).forEach { tool ->
            val description = buildString {
                append("MCP 服务器「").append(tool.server.name).append("」提供的工具")
                tool.definition.description.trim().takeIf { it.isNotBlank() }?.let {
                    append("。 ").append(it)
                }
            }
            destination.put(
                AgentToolSchema.function(
                    name = tool.modelName,
                    description = description,
                    parameters = parseSchemaObject(tool.definition.inputSchemaJson),
                ),
            )
        }
    }

    companion object {
        val EMPTY = McpRunSnapshot(emptyList())

        const val DIRECT_TOOL_LIMIT = 64
        const val MAX_SNAPSHOT_TOOLS = 4_096

        /** 直接展开模式的旧上限：仅作兜底，超过 [DIRECT_TOOL_LIMIT] 时优先走目录模式。 */
        private const val MAX_RUN_TOOLS = 64

        /** 防止并发预览/run 同时 load() 时重复握手与互相覆盖刷新结果。 */
        private val loadMutex = Mutex()

        suspend fun load(
            checkCancelled: () -> Unit = {},
            registerCancellation: (() -> Unit) -> AutoCloseable = { AutoCloseable {} },
        ): McpRunSnapshot = loadMutex.withLock { loadUnlocked(checkCancelled, registerCancellation) }

        private suspend fun loadUnlocked(
            checkCancelled: () -> Unit,
            registerCancellation: (() -> Unit) -> AutoCloseable,
        ): McpRunSnapshot {
            suspend fun checkActive() {
                currentCoroutineContext().ensureActive()
                checkCancelled()
            }
            checkActive()
            val projected = mutableListOf<McpRunTool>()
            var truncated = false
            val now = System.currentTimeMillis()
            val enabled = McpServerRepository.enabledServers()
            enabled.filter { McpSnapshotPolicy.needsRefresh(it, now) }.forEach { configured ->
                var binding: AutoCloseable? = null
                try {
                    checkActive()
                    McpServerManager.refresh(configured.id, clientReady = { client ->
                        // Register before discoverTools starts its first blocking call.
                        binding = registerCancellation(client::close)
                        checkCancelled()
                    })
                    checkActive()
                } catch (failure: Throwable) {
                    // A cancelled client can surface IOException instead of CancellationException.
                    checkActive()
                    if (failure is CancellationException) throw failure
                    AndroidAgentLogger.warnThrottled("mcp_snapshot_refresh_failed") {
                        "MCP refresh failed: id=${configured.id} type=${failure.javaClass.simpleName}"
                    }
                } finally {
                    binding?.close()
                }
            }
            enabled.forEach serverLoop@ { configured ->
                checkActive()
                if (projected.size >= MAX_SNAPSHOT_TOOLS) {
                    truncated = true
                    return@serverLoop
                }
                // 即使刷新失败也重读当前配置；设置与令牌在同一边界冻结，避免旧地址配新令牌。
                val source = try {
                    McpServerRepository.discoverySource(configured.id)
                } catch (failure: Throwable) {
                    checkActive()
                    if (failure is CancellationException) throw failure
                    return@serverLoop
                }
                val server = source.server
                val bearerToken = source.bearerToken
                server.activeTools.forEach toolLoop@ { tool ->
                    // 目录模式优先：超过 DIRECT_TOOL_LIMIT 时不再截断到 64，改为最多投影 MAX_SNAPSHOT_TOOLS 个。
                    if (projected.size >= MAX_SNAPSHOT_TOOLS) {
                        truncated = true
                        return@toolLoop
                    }
                    projected += McpRunTool(
                        modelName = McpSnapshotPolicy.modelToolName(server.id, tool.name),
                        server = server,
                        definition = tool,
                        bearerToken = bearerToken,
                    )
                }
            }
            checkActive()
            val snapshot = McpRunSnapshot(projected, truncated = truncated)
            if (snapshot.usesCatalogMode) {
                AndroidAgentLogger.info(
                    "MCP run tools catalog mode: enabled=${snapshot.tools.size} " +
                        "servers=${snapshot.serverSummaries().size} direct_limit=$DIRECT_TOOL_LIMIT",
                )
            }
            if (snapshot.truncated) {
                AndroidAgentLogger.warn(
                    "MCP run tools snapshot truncated at safety limit=$MAX_SNAPSHOT_TOOLS",
                )
            }
            return snapshot
        }

        internal fun parseSchemaObject(rawSchema: String): JSONObject =
            runCatching { JSONObject(rawSchema) }.getOrElse { JSONObject().put("type", "object") }
    }
}

/** 目录投影的纯策略：协议语义仍在 McpHttpClient/McpServerManager，这里只决定刷新与降级。 */
internal object McpSnapshotPolicy {
    /** 没握手过，或现代协议缓存到期时主动刷新；legacy 沿用已保存目录，不做每次调用重握手。 */
    fun needsRefresh(server: McpServerSetting, now: Long): Boolean =
        server.lastProtocolVersion == null ||
            (server.lastProtocolVersion == McpProtocolMode.LATEST &&
                (server.toolsExpireAt == null || server.toolsExpireAt <= now))

    /** serverId + toolName 的确定性模型名：serverId 进入短前缀与摘要，避免同名工具互相覆盖。 */
    fun modelToolName(serverId: String, toolName: String): String {
        val serverPart = serverId.filter(Char::isLetterOrDigit).take(8).ifBlank { "server" }
        val normalized = toolName
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .trim('_')
            .take(30)
            .ifBlank { "tool" }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$serverId\u0000$toolName".toByteArray(Charsets.UTF_8))
            .take(4)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        return "mcp_${serverPart}_${normalized}_$digest"
    }
}

internal class McpToolExecutor(
    private val snapshot: McpRunSnapshot,
    /**
     * 工具调用遇到 401 时的一次性续期入口。默认 null 表示不做自愈（纯 JVM 测试与旧调用点不受影响）。
     * 运行时由 [io.github.mangi.eta.agent.runtime.AgentRuntimeRunExecutor] 注入，续期后必须重新读出令牌。
     */
    private val oauthRefresher: OAuthRefresher? = null,
    /** 续期后从仓库重新读运行期令牌；仓库是唯一真源，空白等同没换好。 */
    private val bearerTokenLookup: ((serverId: String) -> String?)? = null,
) : AgentModelClient.ToolExecutor, AutoCloseable {
    private val lifecycleLock = Any()
    private val clients = mutableMapOf<String, McpHttpClient>()
    private val clientLocks = mutableMapOf<String, Any>()
    private val authRetry = oauthRefresher?.let(::McpToolAuthRetry)
    private var closed = false

    override fun execute(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        if (snapshot.usesCatalogMode) {
            when (toolCall.name) {
                McpCatalogTools.SEARCH_TOOL -> return executeCatalogSearch(toolCall.argumentsJson)
                McpCatalogTools.CALL_TOOL -> return executeCatalogCall(toolCall.argumentsJson)
            }
        }
        val tool = snapshot.resolve(toolCall.name) ?: return failure(
            code = "UNKNOWN_MCP_TOOL",
            message = "MCP 工具未在本次运行中启用",
        )
        val arguments = runCatching { JSONObject(toolCall.argumentsJson.ifBlank { "{}" }) }
            .getOrElse { return failure("INVALID_ARGUMENT", "MCP 工具参数不是 JSON object") }
        return invokeTool(tool, arguments)
    }

    fun contains(toolName: String): Boolean =
        snapshot.resolve(toolName) != null ||
            (snapshot.usesCatalogMode && McpCatalogTools.isMetaTool(toolName))

    private fun executeCatalogSearch(argumentsJson: String): AgentModelClient.ToolResult {
        if (synchronized(lifecycleLock) { closed }) {
            return failure("MCP_EXECUTOR_CLOSED", "MCP 工具执行器已关闭")
        }
        val args = runCatching { JSONObject(argumentsJson.ifBlank { "{}" }) }
            .getOrElse { return failure("INVALID_ARGUMENT", "搜索参数不是 JSON object") }
        return AgentModelClient.ToolResult(content = McpCatalogTools.search(snapshot, args).toString())
    }

    private fun executeCatalogCall(argumentsJson: String): AgentModelClient.ToolResult {
        val args = runCatching { JSONObject(argumentsJson.ifBlank { "{}" }) }
            .getOrElse { return failure("INVALID_ARGUMENT", "调用参数不是 JSON object") }
        val targetName = args.optString("tool").trim()
        if (targetName.isEmpty()) {
            return failure("INVALID_ARGUMENT", "缺少必填参数 tool，请先通过 ${McpCatalogTools.SEARCH_TOOL} 查询")
        }
        val serverFilter = args.optString("server").trim().takeIf(String::isNotEmpty)
        val toolArguments = when (val raw = args.opt("arguments")) {
            null, JSONObject.NULL -> JSONObject()
            is JSONObject -> raw
            else -> return failure("INVALID_ARGUMENT", "参数 arguments 必须是 JSON object")
        }
        return when (val resolution = McpCatalogTools.resolveTarget(snapshot, targetName, serverFilter)) {
            is McpCatalogTools.Resolution.Matched -> invokeTool(resolution.tool, toolArguments)
            is McpCatalogTools.Resolution.Ambiguous -> AgentModelClient.ToolResult(
                content = McpCatalogTools.ambiguousPayload(resolution.candidates).toString(),
            )
            McpCatalogTools.Resolution.NotFound -> failure(
                code = "UNKNOWN_MCP_TOOL",
                message = "未找到已启用的 MCP 工具，请先调用 ${McpCatalogTools.SEARCH_TOOL} 确认名称",
            )
        }
    }

    private fun invokeTool(tool: McpRunTool, arguments: JSONObject): AgentModelClient.ToolResult =
        runCatching {
            // McpHttpClient 内部使用单个 activeCall + legacy session，按 server 串行化调用，
            // 避免并发工具共享同一个客户端时互相覆盖 Mcp-Session-Id 或触发 activeCall 竞态。
            val clientLock = synchronized(lifecycleLock) {
                if (closed) return failure("MCP_EXECUTOR_CLOSED", "MCP 工具执行器已关闭")
                clientLocks.getOrPut(tool.server.id) { Any() }
            }
            // 认证失败只续期一次：verify 用的令牌是本次运行的快照，过期后必须从仓库重新读，
            // 并且要连同缓存客户端一起换掉，否则下一轮工具调用还会拿旧令牌去吃 401。
            val retry = authRetry
            val lookup = bearerTokenLookup
            if (retry == null || lookup == null) {
                synchronized(clientLock) {
                    adaptResult(tool, clientFor(tool, tool.bearerToken).callTool(tool.definition, arguments))
                }
            } else {
                retry.run(
                    server = tool.server,
                    bearerToken = tool.bearerToken,
                    reload = { lookup(tool.server.id) },
                ) { token ->
                    synchronized(clientLock) {
                        adaptResult(tool, clientFor(tool, token).callTool(tool.definition, arguments))
                    }
                }
            }
        }.getOrElse { throwable ->
            // 传输/协议失败按分类给出准确错误码，未知分类保持既有 MCP_CALL_FAILED。
            val kind = classifyFailure(throwable)
            failure(kind.toolFailureCode, kind.userHint())
        }

    /**
     * 取（或按新令牌重建）该服务器缓存的客户端。调用方必须持有该服务器的 [clientLock]。
     * 令牌一变就关掉旧客户端，保证 `Authorization` 头与后续请求用的凭据一致。
     */
    private fun clientFor(tool: McpRunTool, bearerToken: String?): McpHttpClient {
        val existing = clients[tool.server.id]
        if (existing != null && bearerToken == tool.bearerToken) return existing
        val created = McpHttpClient(server = tool.server, bearerToken = bearerToken)
        clients[tool.server.id] = created
        if (existing != null) runCatching { existing.close() }
        return created
    }

    override fun close() {
        val closing = synchronized(lifecycleLock) {
            if (closed) return
            closed = true
            clients.values.toList().also {
                clients.clear()
                clientLocks.clear()
            }
        }
        closing.forEach { runCatching { it.close() } }
    }

    private fun adaptResult(tool: McpRunTool, result: JSONObject): AgentModelClient.ToolResult {
        val resultType = result.optString("resultType")
        if (resultType == "input_required") {
            return failure(
                code = "MCP_INPUT_REQUIRED_UNSUPPORTED",
                message = "当前版本暂不支持 MCP 工具在执行中请求补充输入",
            )
        }
        if (tool.server.lastProtocolVersion == McpProtocolMode.LATEST && resultType != "complete") {
            return failure(
                code = "MCP_RESULT_TYPE_UNSUPPORTED",
                message = "MCP 工具返回了不支持的结果类型",
            )
        }
        val content = result.optJSONArray("content") ?: JSONArray()
        val textItems = JSONArray()
        val images = mutableListOf<AgentModelClient.ModelImage>()
        var textBytes = 0
        var imageBytes = 0
        var truncated = false
        var omittedItems = 0
        for (index in 0 until content.length()) {
            val item = content.optJSONObject(index) ?: continue
            when (item.optString("type")) {
                "text" -> {
                    val text = item.optString("text")
                    val remaining = MAX_TEXT_BYTES - textBytes
                    if (remaining > 0) {
                        val bounded = text.takeUtf8Bytes(remaining)
                        textItems.put(bounded)
                        textBytes += bounded.toByteArray().size
                        if (bounded.length < text.length) truncated = true
                    } else if (text.isNotEmpty()) {
                        truncated = true
                    }
                }
                "image" -> {
                    val mimeType = item.optString("mimeType")
                    val data = item.optString("data")
                    if (!mimeType.startsWith("image/") || data.isBlank()) {
                        omittedItems += 1
                        continue
                    }
                    val bytes = runCatching { Base64.decode(data, Base64.DEFAULT).size }.getOrNull()
                    if (bytes == null || bytes <= 0 || imageBytes + bytes > MAX_IMAGE_BYTES) {
                        omittedItems += 1
                        continue
                    }
                    images += AgentModelClient.ModelImage(
                        reference = "data:$mimeType;base64,$data",
                        mimeType = mimeType,
                        bytes = bytes,
                        source = "mcp",
                    )
                    imageBytes += bytes
                }
                "resource" -> {
                    val resource = item.optJSONObject("resource")
                    val resourceText = resource?.optString("text").orEmpty()
                    val remaining = MAX_TEXT_BYTES - textBytes
                    if (resourceText.isNotBlank() && remaining > 0) {
                        val bounded = resourceText.takeUtf8Bytes(remaining)
                        textItems.put(bounded)
                        textBytes += bounded.toByteArray().size
                        if (bounded.length < resourceText.length) truncated = true
                    } else if (resource?.has("blob") == true || resourceText.isNotBlank()) {
                        omittedItems += 1
                    }
                }
                "resource_link" -> {
                    val uri = item.optString("uri")
                    if (uri.isNotBlank()) {
                        val label = item.optString("name").ifBlank { item.optString("title") }
                        val rendered = if (label.isBlank()) uri else "$label: $uri"
                        val remaining = MAX_TEXT_BYTES - textBytes
                        if (remaining > 0) {
                            val bounded = rendered.takeUtf8Bytes(remaining)
                            textItems.put(bounded)
                            textBytes += bounded.toByteArray().size
                            if (bounded.length < rendered.length) truncated = true
                        } else {
                            truncated = true
                        }
                    } else {
                        omittedItems += 1
                    }
                }
                "audio" -> omittedItems += 1
                else -> omittedItems += 1
            }
        }
        val payload = JSONObject()
            .put("ok", !result.optBoolean("isError", false))
            .put("server", tool.server.name)
            .put("tool", tool.definition.name)
            .put("content", textItems)
        result.opt("structuredContent")?.takeUnless { it == JSONObject.NULL }?.let { structured ->
            val encoded = structured.toString()
            if (encoded.toByteArray().size <= MAX_STRUCTURED_BYTES) {
                payload.put("structured_content", structured)
            } else {
                truncated = true
            }
        }
        if (truncated) payload.put("truncated", true)
        if (omittedItems > 0) payload.put("omitted_items", omittedItems)
        if (result.optBoolean("isError", false)) payload.put("code", "MCP_TOOL_ERROR")
        return AgentModelClient.ToolResult(
            content = payload.toString(),
            images = images,
            sensitive = true,
        )
    }

    private fun failure(code: String, message: String): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(
            content = JSONObject()
                .put("ok", false)
                .put("code", code)
                .put("message", message)
                .toString(),
            sensitive = true,
        )

    private companion object {
        const val MAX_TEXT_BYTES = 64 * 1024
        const val MAX_STRUCTURED_BYTES = 64 * 1024
        const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
    }
}

internal fun String.takeUtf8Bytes(maxBytes: Int): String {
    if (toByteArray().size <= maxBytes) return this
    var low = 0
    var high = length
    while (low < high) {
        val middle = (low + high + 1) / 2
        if (substring(0, middle).toByteArray().size <= maxBytes) low = middle else high = middle - 1
    }
    return substring(0, low)
}

internal class RoutingToolExecutor(
    private val local: AgentModelClient.ToolExecutor,
    private val mcp: McpToolExecutor,
) : AgentModelClient.ToolExecutor, AutoCloseable {
    override fun execute(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult =
        if (mcp.contains(toolCall.name)) mcp.execute(toolCall) else local.execute(toolCall)

    override fun close() {
        runCatching { mcp.close() }
        (local as? AutoCloseable)?.let { runCatching { it.close() } }
    }
}
