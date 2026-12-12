package io.github.mangi.eta.agent.mcp.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import java.io.IOException
import java.net.BindException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Eta MCP 服务的进程内宿主：按配置启停 HTTP 监听，持有前台执行租约，
 * 并维护外部调用共享的执行会话与调用日志。
 *
 * 启停约定（真机上出现过「点开关没反应」，所以每一步都要有可见状态与留痕）：
 * - [applySettings] 同步执行到「成功 / 失败 / 超时」三者之一才返回，结果写进 [status]；
 *   阻塞的启动步骤跑在专用线程上，由看门狗限时，不会无限期占着宿主锁。
 * - 每次要改变运行状态都会让「代次」加一；过期的启动线程结果与前台服务回调一律丢弃。
 * - 关键步骤的耗时写入 [recentEvents]，供页面自检与诊断包读取（不含令牌）。
 */
internal object EtaMcpServerHost {
    data class Status(
        val running: Boolean = false,
        val port: Int? = null,
        val lanAddresses: List<String> = emptyList(),
        val error: StatusError? = null,
        /** 已受理启动请求，尚未就绪也未失败。 */
        val starting: Boolean = false,
        /** 失败的补充原因（异常类型名、耗时等），不含令牌内容。 */
        val errorDetail: String? = null,
    ) {
        /** 需要保持前台服务的状态。 */
        val active: Boolean get() = running || starting
    }

    enum class StatusError { FOREGROUND_REJECTED, BIND_FAILED, TOKEN_STORE_FAILED, START_TIMEOUT, INTERNAL_ERROR }

    internal const val ACTION_STOP = "io.github.mangi.eta.action.MCP_SERVER_STOP"
    private const val STATUS_CHANNEL = "eta_mcp_server"
    private const val GUI_NOTIFICATION_ID = 21_990
    private const val PORT_NOTIFICATION_ID = 21_991
    private const val MAX_RECORDS = 200
    private const val MAX_EVENTS = 80
    private const val IDLE_CHECK_SECONDS = 5L
    internal const val START_TIMEOUT_MS = 8_000L
    /** 外部 Agent 停止 GUI 操作超过该时长后自动释放操作权并回收后台虚拟屏。 */
    private const val GUI_IDLE_RELEASE_MS = 60_000L

    private class Running(
        val server: McpHttpServer,
        val session: McpExternalSession,
        val dispatcher: McpServerDispatcher,
        val idleChecker: ScheduledExecutorService,
        val lanEnabled: Boolean,
        val port: Int,
        val boundLanAddresses: List<String>,
        val generation: Int,
        /** 启动时令牌的存储方式；切换后必须重启服务，旧存储里的令牌不能继续被接受。 */
        val tokenCompatMode: Boolean,
    )

    /** 启动线程做出来的东西；登记为运行中之前由启动线程独自持有。 */
    private class Product(
        val server: McpHttpServer,
        val session: McpExternalSession,
        val dispatcher: McpServerDispatcher,
        val idleChecker: ScheduledExecutorService,
        val lanAddresses: List<String>,
        val port: Int,
    )

    private class PendingStart(val generation: Int, val settings: McpServerHostSettings) {
        val done = CountDownLatch(1)
        val settled = AtomicBoolean(false)
    }

    private class StartFailure(val error: StatusError, val detail: String?) : RuntimeException(detail)

    private val mutableStatus = MutableStateFlow(Status())
    val status: StateFlow<Status> = mutableStatus.asStateFlow()
    private val mutableRecords = MutableStateFlow<List<McpServerCallRecord>>(emptyList())
    val recentCalls: StateFlow<List<McpServerCallRecord>> = mutableRecords.asStateFlow()

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** 只增代次：改变运行状态时加一，旧启动线程与旧前台服务回调凭它判定自己已过期。 */
    private var generationCounter = 0
    private var running: Running? = null
    private var pendingStart: PendingStart? = null
    private val events = ArrayDeque<String>()

    /** 启动看门狗时限，超过即判启动失败；仅供单测调小。 */
    @Volatile internal var startTimeoutMs: Long = START_TIMEOUT_MS

    /**
     * 按已保存配置恢复服务，立即返回；恢复在应用级后台协程里执行，结果进入 [status]。
     * 供主界面启动与回前台调用：这两处都在主线程，绝不能同步执行启动。
     */
    fun restore(context: Context): Job = scope.launch {
        try {
            // 上一次启动已经失败过：不每次回前台都自动重试，等用户在页面上点「重试」
            if (mutableStatus.value.error != null) {
                note("restore skipped: previous start failed, waiting for manual retry")
                return@launch
            }
            applySettings(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            AndroidAgentLogger.warn("MCP host restore failed: type=${failure.safeLogType()}")
        }
    }

    /**
     * 保存设置并按新设置启停服务，立即返回。设置页的开关都走这里：协程属于应用而不是页面，
     * 页面被关掉或页面里别处出错时，用户已经点下的改动仍然会落盘并生效。
     */
    fun saveSettings(
        context: Context,
        transform: (McpServerHostSettings) -> McpServerHostSettings,
    ): Job = scope.launch {
        try {
            // 设置先落盘：开关立刻反映用户的选择，之后的启动无论快慢都有「启动中 / 运行中 / 失败」状态
            McpServerHostSettingsRepository.update(context, transform)
            applySettings(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            AndroidAgentLogger.error("MCP host settings apply failed: type=${failure.safeLogType()}", failure)
        }
    }

    /** 用户点「重试」：按已保存的设置再启动一次，不像 [restore] 那样因为上次失败而跳过。 */
    fun retryStart(context: Context): Job = scope.launch { applySettings(context) }

    /** 按当前设置启停服务并等到结果；不要在主线程调用（关闭与配置未变的路径除外）。
     *  不向调用方抛异常：任何一步出错都转成 [Status.error] 里的可见失败状态。 */
    fun applySettings(context: Context) {
        try {
            applySettingsInner(context)
        } catch (failure: Throwable) {
            AndroidAgentLogger.error("MCP host apply failed: type=${failure.safeLogType()}", failure)
            synchronized(lock) {
                stopLocked(context.applicationContext, refreshService = false)
                mutableStatus.value = Status(error = StatusError.INTERNAL_ERROR, errorDetail = failure.safeLogType())
            }
            McpServerForegroundService.refresh()
        }
    }

    /** 当前代次；仅供单测构造「过期回调」。 */
    internal fun currentGeneration(): Int = synchronized(lock) { generationCounter }

    private fun applySettingsInner(context: Context) {
        val appContext = context.applicationContext
        McpServerHostSettingsRepository.init(appContext)
        val settings = McpServerHostSettingsRepository.settings.value
        var awaited: PendingStart? = null
        synchronized(lock) {
            val current = running
            if (!settings.enabled) {
                stopLocked(appContext)
                return
            }
            if (current != null && current.lanEnabled == settings.lanEnabled && current.port == settings.port &&
                current.tokenCompatMode == settings.tokenCompatMode
            ) {
                mutableStatus.value = mutableStatus.value.copy(
                    lanAddresses = if (settings.lanEnabled) lanAddresses(appContext) else emptyList(),
                )
                McpServerForegroundService.refresh()
                return
            }
            val existing = pendingStart
            if (existing != null && existing.settings == settings) {
                // 同一份配置已在启动中（例如连点两下）：不重复拉起，一起等这一次的结果
                awaited = existing
            } else {
                if (existing != null) note("start gen=${existing.generation} superseded by settings change")
                stopLocked(appContext, refreshService = false)
                val pending = PendingStart(++generationCounter, settings)
                pendingStart = pending
                mutableStatus.value = Status(starting = true)
                note("start requested gen=${pending.generation} port=${settings.port} lan=${settings.lanEnabled}")
                awaited = pending
            }
        }
        awaited?.let { awaitStart(appContext, it) }
    }

    fun disable(context: Context) {
        McpServerHostSettingsRepository.update(context) { it.copy(enabled = false) }
        applySettings(context)
    }

    /** 重新生成配对令牌；读写出错或超时返回 null，旧令牌继续有效。 */
    fun regenerateToken(context: Context): String? {
        McpServerConfirmation.reset()
        return McpServerHostSettingsRepository.regenerateTokenOrNull(context)
    }

    // ---- 启动 ----

    /** 在专用线程上执行启动并限时等待；启动线程与看门狗二者只有一个能下结论。 */
    private fun awaitStart(context: Context, pending: PendingStart) {
        val startedAt = SystemClock.elapsedRealtime()
        val worker = Thread({
            val outcome = runCatching { startBlocking(context, pending) }
            // 先把结论落到状态上再放行等待方：否则 applySettings 可能在状态还是「启动中」时就返回了
            if (pending.settled.compareAndSet(false, true)) {
                settle(context, pending, outcome)
            } else {
                discard(pending, outcome)
            }
            pending.done.countDown()
        }, "eta-mcp-start-${pending.generation}").apply { isDaemon = true }
        worker.start()
        val completed = runCatching { pending.done.await(startTimeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!completed && pending.settled.compareAndSet(false, true)) {
            startFailed(
                context, pending.generation, StatusError.START_TIMEOUT,
                "no result in ${SystemClock.elapsedRealtime() - startedAt}ms",
            )
        }
    }

    /** 耗时步骤都在这里、且不持有宿主锁；任何一步抛出都会转成可见的失败原因。 */
    private fun startBlocking(context: Context, pending: PendingStart): Product {
        val settings = pending.settings
        var mark = SystemClock.elapsedRealtime()
        val token = McpServerHostSettingsRepository.tokenOrNull(context)
            ?: throw StartFailure(StatusError.TOKEN_STORE_FAILED, McpServerHostSettingsRepository.lastTokenFailure ?: "unknown")
        step("token", mark)
        // 工具执行器在第一次工具调用时才创建；这里只建轻量的会话与分发器
        val session = McpExternalSession(
            context = context,
            allowRoot = { McpServerHostSettingsRepository.settings.value.allowRoot },
        )
        try {
            val bridge = McpServerToolBridge(
                context = context,
                settings = { McpServerHostSettingsRepository.settings.value },
                session = { session },
                confirm = { client, tool, tier -> McpServerConfirmation.request(context, client, tool, tier) },
                onCall = ::record,
            )
            val dispatcher = McpServerDispatcher(
                backend = bridge,
                access = McpServerAccess(
                    token = McpServerHostSettingsRepository::cachedToken,
                    lanEnabled = { settings.lanEnabled },
                ),
                serverVersion = BuildConfig.VERSION_NAME,
            )
            // 逐网卡绑定：只监听 Wi‑Fi/以太网/热点局域口，排除移动数据与 VPN 链路，不绑 0.0.0.0。
            // 局域网开启但一个可用局域地址都没有时，直接给出明确失败状态。
            val lan = if (settings.lanEnabled) lanAddresses(context) else emptyList()
            val bindAddresses = when {
                settings.lanEnabled -> lan.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
                else -> listOf(InetAddress.getByName("127.0.0.1"))
            }
            if (bindAddresses.isEmpty()) throw StartFailure(StatusError.BIND_FAILED, "no usable lan address")
            mark = SystemClock.elapsedRealtime()
            val server = try {
                McpHttpServer(bindAddresses, settings.port, dispatcher::handle)
            } catch (_: BindException) {
                // 首选端口被占用：交给系统分配空闲端口，登记运行后保存，之后优先沿用新端口
                runCatching { McpHttpServer(bindAddresses, 0, dispatcher::handle) }.getOrNull()
                    ?: throw StartFailure(StatusError.BIND_FAILED, "port ${settings.port} busy and no free port")
            } catch (failure: IOException) {
                throw StartFailure(StatusError.BIND_FAILED, failure.safeLogType())
            }
            server.start()
            step("bind port=${server.port}", mark)
            val idleChecker = Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "eta-mcp-gui-idle").apply { isDaemon = true }
            }
            return Product(server, session, dispatcher, idleChecker, lan, server.port)
        } catch (failure: Throwable) {
            runCatching { session.close() }
            throw failure
        }
    }

    private fun settle(context: Context, pending: PendingStart, outcome: Result<Product>) {
        val product = outcome.getOrNull()
        if (product == null) {
            val cause = outcome.exceptionOrNull()
            val typed = cause as? StartFailure
            startFailed(
                context, pending.generation,
                typed?.error ?: StatusError.INTERNAL_ERROR,
                typed?.detail ?: cause?.safeLogType(),
            )
            return
        }
        val owner: Running
        synchronized(lock) {
            if (pendingStart !== pending || generationCounter != pending.generation) {
                closeProduct(product)
                note("stale start gen=${pending.generation} discarded")
                return
            }
            owner = Running(
                product.server, product.session, product.dispatcher, product.idleChecker,
                pending.settings.lanEnabled, product.port, product.lanAddresses, pending.generation,
                pending.settings.tokenCompatMode,
            )
            running = owner
            pendingStart = null
            mutableStatus.value = Status(running = true, port = product.port, lanAddresses = product.lanAddresses)
        }
        note("start ready gen=${owner.generation} port=${owner.port} lan=${owner.boundLanAddresses.size}")
        scheduleIdleTasks(context, owner)
        if (!isCurrent(owner.generation)) return
        // 前台服务只能从用户可见的入口启动；这里用户就在设置页或主界面上
        if (!McpServerForegroundService.start(context, owner.generation)) {
            startFailed(context, owner.generation, StatusError.FOREGROUND_REJECTED, "startForegroundService threw")
            return
        }
        McpServerForegroundService.refresh()
        if (owner.port != pending.settings.port) {
            runCatching { McpServerHostSettingsRepository.update(context) { it.copy(port = owner.port) } }
                .onFailure { AndroidAgentLogger.warn("MCP host port save failed: type=${it.safeLogType()}") }
            notifyPortChanged(context, pending.settings.port, owner.port)
        }
    }

    /** 看门狗或设置变化已经判过这次启动，启动线程晚到的结果只做清理。 */
    private fun discard(pending: PendingStart, outcome: Result<Product>) {
        outcome.getOrNull()?.let { closeProduct(it) }
        note("late start result gen=${pending.generation} discarded")
    }

    private fun closeProduct(product: Product) {
        product.idleChecker.shutdownNow()
        runCatching { product.server.close() }
        product.session.close()
    }

    private fun startFailed(context: Context, generation: Int, error: StatusError, detail: String?) {
        synchronized(lock) {
            if (generation != generationCounter) {
                note("failure gen=$generation ignored (current gen=$generationCounter)")
                return
            }
            stopLocked(context, refreshService = false)
            mutableStatus.value = Status(error = error, errorDetail = detail)
        }
        note("start failed gen=$generation error=$error detail=$detail")
        McpServerForegroundService.refresh()
    }

    private fun isCurrent(generation: Int): Boolean = synchronized(lock) { generationCounter == generation }

    private fun scheduleIdleTasks(context: Context, owner: Running) {
        owner.idleChecker.scheduleWithFixedDelay(
            { owner.session.releaseGuiIfIdle(GUI_IDLE_RELEASE_MS) },
            IDLE_CHECK_SECONDS, IDLE_CHECK_SECONDS, TimeUnit.SECONDS,
        )
        if (owner.lanEnabled) {
            // 开机后 Wi-Fi 常晚于服务就绪，热点开关也没有网络回调；Wi‑Fi 断开、切热点、VPN 变化时轮询重绑
            owner.idleChecker.scheduleWithFixedDelay(
                {
                    runCatching { refreshLanAddresses(context, owner) }
                        .onFailure { note("lan refresh failed: type=${it.safeLogType()}") }
                },
                IDLE_CHECK_SECONDS, IDLE_CHECK_SECONDS, TimeUnit.SECONDS,
            )
        }
        owner.idleChecker.scheduleWithFixedDelay(
            { runCatching { refreshGuiNotification(context, owner.session) } },
            IDLE_CHECK_SECONDS, IDLE_CHECK_SECONDS, TimeUnit.SECONDS,
        )
    }

    // ---- 前台服务回调 ----

    internal fun onForegroundRejected(context: Context, generation: Int) {
        synchronized(lock) {
            if (!isCurrentGeneration(generation)) {
                note("foreground reject gen=$generation ignored (current gen=$generationCounter)")
                return
            }
            note("foreground service rejected gen=$generation")
            stopLocked(context, refreshService = false)
            mutableStatus.value = Status(error = StatusError.FOREGROUND_REJECTED, errorDetail = "startForeground failed")
        }
    }

    internal fun onForegroundDestroyed(context: Context, generation: Int) {
        synchronized(lock) {
            if (!isCurrentGeneration(generation)) {
                note("foreground destroy gen=$generation ignored (current gen=$generationCounter)")
                return
            }
            if (running != null) {
                note("foreground service destroyed, stopping gen=$generation")
                stopLocked(context, refreshService = false)
            }
        }
    }

    private fun isCurrentGeneration(generation: Int): Boolean =
        generation != 0 && generation == generationCounter

    /** 服务是否处于「前台服务应存在」的状态；由前台服务在主线程读取。 */
    internal fun foregroundWanted(): Boolean = mutableStatus.value.active

    // ---- 停止 ----

    private fun stopLocked(context: Context, refreshService: Boolean = true) {
        val current = running
        if (current != null) {
            running = null
            note("stop gen=${current.generation}")
            current.idleChecker.shutdownNow()
            runCatching { current.server.close() }
            McpServerConfirmation.reset()
            current.session.close()
            runCatching { context.getSystemService(NotificationManager::class.java).cancel(GUI_NOTIFICATION_ID) }
        }
        pendingStart?.let { note("pending start gen=${it.generation} cancelled") }
        pendingStart = null
        // 让仍在跑的旧启动线程与旧前台服务回调失效
        generationCounter++
        if (mutableStatus.value.active || mutableStatus.value.error != null) mutableStatus.value = Status()
        if (refreshService) McpServerForegroundService.refresh()
    }

    private fun refreshLanAddresses(context: Context, owner: Running) {
        synchronized(lock) {
            if (running !== owner) return
            val addresses = lanAddresses(context)
            if (addresses == owner.boundLanAddresses) return
            rebindLocked(context, owner, addresses)
            if (running === owner) mutableStatus.value = mutableStatus.value.copy(lanAddresses = addresses)
        }
        McpServerForegroundService.refresh()
    }

    /** 网络变化（Wi‑Fi 断开、切热点、VPN 上/下线）后按新网卡地址重绑 HTTP 监听，会话与空闲检查保持不变。 */
    private fun rebindLocked(context: Context, owner: Running, addresses: List<String>) {
        if (running !== owner) return
        val bindAddresses = addresses.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
        val rebuilt = if (bindAddresses.isEmpty()) {
            null
        } else {
            runCatching { McpHttpServer(bindAddresses, owner.port, owner.dispatcher::handle).start() }
                .onFailure { note("rebind failed: type=${it.safeLogType()}") }
                .getOrNull()
        }
        if (rebuilt == null) {
            // 可用局域地址全部消失（Wi-Fi 断开且无热点/以太网）或重绑失败：不留空监听口，置失败状态等用户重试。
            stopLocked(context, refreshService = true)
            mutableStatus.value = Status(
                error = StatusError.BIND_FAILED,
                errorDetail = if (bindAddresses.isEmpty()) "no usable lan address" else "rebind failed",
            )
            return
        }
        runCatching { owner.server.close() }
        running = Running(
            rebuilt, owner.session, owner.dispatcher, owner.idleChecker,
            owner.lanEnabled, rebuilt.port, addresses, owner.generation, owner.tokenCompatMode,
        )
        note("rebind gen=${owner.generation} port=${rebuilt.port} lan=${addresses.size}")
    }

    private fun refreshGuiNotification(context: Context, session: McpExternalSession) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (session.hasRecentGui(GUI_IDLE_RELEASE_MS)) {
            ensureStatusChannel(context, manager)
            val stop = PendingIntent.getBroadcast(
                context, GUI_NOTIFICATION_ID,
                Intent(context, McpServerActionReceiver::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            manager.notify(
                GUI_NOTIFICATION_ID,
                Notification.Builder(context, STATUS_CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(context.getString(R.string.mcp_host_gui_active_title))
                    .setContentText(context.getString(R.string.mcp_host_gui_active_text))
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .addAction(Notification.Action.Builder(null, context.getString(R.string.mcp_host_action_stop), stop).build())
                    .build(),
            )
        } else {
            manager.cancel(GUI_NOTIFICATION_ID)
        }
    }

    private fun record(call: McpServerCallRecord) {
        mutableRecords.value = (listOf(call) + mutableRecords.value).take(MAX_RECORDS)
    }

    private fun notifyPortChanged(context: Context, previous: Int, current: Int) {
        val manager = context.getSystemService(NotificationManager::class.java)
        ensureStatusChannel(context, manager)
        manager.notify(
            PORT_NOTIFICATION_ID,
            Notification.Builder(context, STATUS_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.mcp_host_port_changed_title))
                .setContentText(context.getString(R.string.mcp_host_port_changed_text, previous, current))
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun ensureStatusChannel(context: Context, manager: NotificationManager) {
        manager.createNotificationChannel(
            NotificationChannel(STATUS_CHANNEL, context.getString(R.string.mcp_host_title), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    // ---- 排错留痕 ----

    /** 记录一个带耗时的启动步骤。 */
    private fun step(name: String, sinceMs: Long) {
        note("$name took ${SystemClock.elapsedRealtime() - sinceMs}ms")
    }

    /** 记录一条服务事件（调用方保证不含令牌），同时写入运行日志；页面自检与诊断包都能看到。 */
    internal fun note(message: String) {
        val line = "t=${SystemClock.elapsedRealtime()} $message"
        synchronized(events) {
            events.addLast(line)
            while (events.size > MAX_EVENTS) events.removeFirst()
        }
        AndroidAgentLogger.info("MCP host: $message")
    }

    /** 最近的启动、停止与失败事件，最新的在最后。 */
    fun recentEvents(): List<String> = synchronized(events) { events.toList() }

    /** 供诊断包使用的只读快照；不含令牌。 */
    fun diagnosticReport(): String = buildString {
        val current = status.value
        appendLine("MCP 本地服务")
        appendLine("状态：${if (current.starting) "启动中" else if (current.running) "运行中" else "已停止"}")
        appendLine("失败原因：${current.error ?: "无"} ${current.errorDetail.orEmpty()}")
        appendLine("端口：${current.port ?: "-"}　局域网地址数：${current.lanAddresses.size}")
        appendLine("启动看门狗时限：${startTimeoutMs}ms")
        appendLine("令牌最近一次读写失败：${McpServerHostSettingsRepository.lastTokenFailure ?: "无"}")
        appendLine("最近事件：")
        recentEvents().forEach { appendLine("  $it") }
    }

    /** 必须排除的链路：移动数据与 VPN 接口。 */
    private fun excludedInterfaces(context: Context): Set<String> = runCatching {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        connectivity.allNetworks.mapNotNullTo(mutableSetOf()) { network ->
            val capabilities = connectivity.getNetworkCapabilities(network) ?: return@mapNotNullTo null
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            ) connectivity.getLinkProperties(network)?.interfaceName else null
        }
    }.getOrDefault(emptySet())

    /**
     * 当前可供局域网监听的 IPv4 地址（私有网段与 100.64/10）。移动数据网卡与 VPN 接口排除在外；
     * 热点、USB 共享不在 ConnectivityManager 的网络列表里，按排除法保留。
     */
    fun lanAddresses(context: Context): List<String> {
        val excluded = excludedInterfaces(context)
        return runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !McpServerAccess.isExcludedInterface(it.name, excluded, excluded) }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .filter { McpServerAccess.isPrivateNetwork(it) }
                .mapNotNull { it.hostAddress }
                .distinct()
        }.getOrDefault(emptyList())
    }
}
