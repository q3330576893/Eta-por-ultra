package io.github.mangi.eta.agent.mcp.server

import android.content.Context
import android.os.SystemClock
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityKeeper
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.display.VirtualScreenSession
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.tool.AgentLocalTools
import io.github.mangi.eta.agent.tool.AgentToolRequirements
import io.github.mangi.eta.agent.tool.ToolExecutionDecision
import io.github.mangi.eta.core.AndroidAgentLogger
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.json.JSONObject

/**
 * 外部 MCP 客户端共享的一份工具执行上下文。MCP 2026-07-28 无会话，
 * observation_id、终端 session_id 等句柄都作为普通参数往返，因此一份长生命周期的 [AgentLocalTools] 即可承载。
 * 调用逐个串行，避免外部并发请求同时操作屏幕或终端会话。
 */
internal class McpExternalSession(
    context: Context,
    allowRoot: () -> Boolean,
) : AutoCloseable {
    private val runId: String = "mcp-external-${UUID.randomUUID()}"
    private val virtualScreenOwner: String = runId
    private val appContext = context.applicationContext
    private val controller = AgentRunController()
    private val lock = ReentrantLock(true)
    @Volatile private var lastGuiAtMs = 0L
    @Volatile private var usedVirtualDisplay = false
    private val rootAvailable = { allowRoot() && RootAccess.isGranted }
    // AgentLocalTools 构造较重：服务启动不依赖它，第一次真正调用工具时（HTTP 工作线程）才创建。
    private val lazyTools = lazy {
        AgentLocalTools(
            context = appContext,
            logger = AndroidAgentLogger,
            browserRunId = runId,
            memoryToolsEnabled = { false },
            memoryWritable = false,
            rootAvailable = rootAvailable,
            beforeToolExecution = ::beforeToolExecution,
            onVirtualTaskCancelled = { controller.cancel() },
            isRunCancelled = { controller.isCancelled },
        )
    }
    private val tools get() = lazyTools.value

    /** 仅供诊断与单测：工具执行器是否已经创建。 */
    val toolsInitialized: Boolean get() = lazyTools.isInitialized()

    fun execute(name: String, arguments: JSONObject): AgentModelClient.ToolResult = lock.withLock {
        val call = AgentModelClient.ToolCall(
            id = "mcp-${UUID.randomUUID()}",
            name = name,
            argumentsJson = arguments.toString(),
        )
        try {
            tools.execute(call)
        } finally {
            if (AgentToolRequirements.requiresAccessibility(name)) {
                lastGuiAtMs = SystemClock.elapsedRealtime()
                if (VirtualScreenSession.isOwnedBy(virtualScreenOwner)) usedVirtualDisplay = true
            }
        }
    }

    /** 最近一次 GUI 操作距现在是否超过 idleMs；供宿主判断是否释放后台虚拟屏。 */
    fun hasRecentGui(idleMs: Long): Boolean = SystemClock.elapsedRealtime() - lastGuiAtMs < idleMs

    /**
     * 外部 Agent 常常忘记主动交还操作权；空闲超时后代为释放，避免锁住 Eta 自己的对话。
     * 外部会话没有"运行结束"时机，因此同时回收本会话用过的后台虚拟屏，对齐 Eta 运行结束时的清理。
     */
    fun releaseGuiIfIdle(idleMs: Long) {
        if (SystemClock.elapsedRealtime() - lastGuiAtMs < idleMs) return
        if (!usedVirtualDisplay) return
        if (!lock.tryLock(0, TimeUnit.MILLISECONDS)) return
        try {
            if (VirtualScreenSession.isOwnedBy(virtualScreenOwner)) {
                VirtualScreenSession.releaseRun(virtualScreenOwner, runId, retain = true, cancelled = false)
                usedVirtualDisplay = false
            }
        } catch (_: RuntimeException) {
        } finally {
            lock.unlock()
        }
    }

    override fun close() {
        controller.cancel()
        if (lazyTools.isInitialized()) runCatching { tools.close() }
    }

    private fun beforeToolExecution(toolName: String): ToolExecutionDecision {
        // 确认通知在 SystemUI 中无法保护；等待确认期间冻结屏幕工具，防止外部 Agent 自己下拉通知点"允许"
        if (AgentToolRequirements.requiresAccessibility(toolName) && McpServerConfirmation.hasPending()) {
            return ToolExecutionDecision.Reject(
                "CONFIRMATION_PENDING",
                "手机主人正在确认一项敏感调用，确认结束前屏幕工具暂不可用；稍后重试",
            )
        }
        if (!AgentToolRequirements.requiresAccessibility(toolName)) return ToolExecutionDecision.Allow
        val accessibility = AgentAccessibilityKeeper.ensureEnabledForGuiOperation(appContext)
        return if (accessibility.available) {
            ToolExecutionDecision.Allow
        } else {
            ToolExecutionDecision.Reject(accessibility.code, accessibility.message)
        }
    }
}
