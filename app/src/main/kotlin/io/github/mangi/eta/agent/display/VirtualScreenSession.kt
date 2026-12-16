package io.github.mangi.eta.agent.display

import android.app.KeyguardManager
import android.content.Context
import android.util.Base64
import android.os.SystemClock
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.display.dashboard.AgentInjectionGate
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentExecutionService
import io.github.mangi.eta.data.datastore.SettingsDataStore
import java.io.BufferedReader
import java.io.BufferedWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/**
 * 灵屏会话表：**每个会话（owner）一块屏**，可以多开。
 *
 * - [sessions] 以 owner（会话 id）为键；同一个会话跨 run 复用同一块屏；
 * - 并发上限 [MAX_SESSIONS]，超限时先回收别的会话里空闲（无 run 租约）的屏；
 * - 工具全部按 owner 路由，A 会话的操作不会落到 B 的屏上；
 * - [state] 只镜像「焦点屏」的视图状态，供悬浮窗/查看页显示；切焦点时把该屏的快照推出去。
 *
 * 宿主面（直通出帧）按 owner 分槽：焦点屏拿得到 Surface 就走直通，其余屏自动回落到
 * 整帧 JPEG 管线，画面不会互相抢占。
 */
internal object VirtualScreenSession {
    private val lock = Any()

    /**
     * 手机是否处于锁屏（亮屏锁屏也算）。
     *
     * helper 是裸 app_process，Android 17 上它自己问不到 KeyguardManager（构造会碰
     * WindowManagerGlobal → ApplicationSharedMemory），所以由主进程算好随 create / lifecycle 下发。
     */
    internal fun mainScreenLocked(context: Context): Boolean =
        runCatching { context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true }
            .getOrDefault(false)

    private val deadlines = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "eta-display-deadline").apply { isDaemon = true }
    }

    /** owner → 屏。LinkedHashMap 保持创建顺序，回收时先尝试最早的。 */
    private val sessions = LinkedHashMap<String, Session>()

    /** 只用于锁外中断 transport；有序会话/焦点状态仍由 [lock] 保护。 */
    private val cancellationTargets = ConcurrentHashMap<String, Session>()

    private data class AdmissionState(val epoch: Long = 0, val revokers: Int = 0)
    private val admission = AtomicReference(AdmissionState())

    /** null 记住调用发生于撤销期间；即使稍后重新开放，也不接受这次旧准入。 */
    internal fun captureAdmission(): Long? = admission.get().takeIf { it.revokers == 0 }?.epoch

    private fun checkAdmission(epoch: Long?) {
        val current = admission.get()
        check(epoch != null && current.revokers == 0 && current.epoch == epoch) { "DISPLAY_CANCELLED" }
    }

    /** execute 在等待全局锁前捕获准入；create 的阻塞启动不改变这个 token。 */
    internal fun <T> withSessionAdmission(block: (Long?) -> T): T {
        val epoch = captureAdmission()
        return synchronized(lock) { block(epoch) }
    }

    /** 焦点屏镜像：浮窗与查看页只订阅它。 */
    private val viewerState = MutableStateFlow(VirtualScreenViewerState())
    val state = viewerState.asStateFlow()

    @Volatile
    private var focusedOwner: String? = null

    /**
     * 灵屏多开由内存档位把关（ETA2-022）：档位决定最多几屏、默认分辨率、帧率上限，
     * 可用内存再做二次把关。纯判据在 [VirtualScreenMemoryPolicy]，这里只负责读 meminfo。
     */
    private fun memoryAdmission(existingCount: Int): VirtualScreenAdmission {
        val lines = runCatching { java.io.File("/proc/meminfo").readLines() }.getOrDefault(emptyList())
        return VirtualScreenMemoryPolicy.admitOrDefault(lines, existingCount)
    }

    /**
     * 已关闭会话的轻量快照：回收空闲屏时保留 owner 与最后画面信息，
     * 后面再调用可以据此恢复，不把上下文一起丢掉。最多留 [MAX_RETAINED] 条。
     */
    internal data class RetainedSnapshot(
        val owner: String,
        val display: VirtualDisplayInfo?,
        val retainedAtMs: Long,
    )

    private val retained = LinkedHashMap<String, RetainedSnapshot>()

    /** 回收快照最多保留条数；超出删最旧的。 */
    private const val MAX_RETAINED = 6

    /** 当前保留下来的会话快照（只读拷贝，供恢复入口取用）。 */
    fun recentSnapshots(): List<RetainedSnapshot> = synchronized(lock) {
        retained.values.toList()
    }

    /**
     * 回收超过空闲时长、且没有活动租约的屏。返回被回收的 owner 列表。
     * 被回收屏的会话信息先记入 [retained]，不随进程一起销毁。
     */
    fun reclaimIdleSessions(nowMs: Long, timeoutMinutes: Int): List<String> = synchronized(lock) {
        val reclaimed = mutableListOf<String>()
        sessions.values.toList().forEach { session ->
            if (VirtualScreenReclaimPolicy.shouldReclaim(
                    session.lastActiveAtMs, nowMs, session.runLease.isActive(), timeoutMinutes,
                )
            ) {
                session.close()
                reclaimed += session.owner
            }
        }
        reclaimed
    }

    private val gestureIds = AtomicLong()

    /** 编码长边上限：q100 下的性能红线（见 create 里的注释）。 */
    private const val MAX_ENCODE_LONG_SIDE = 1760

    /**
     * 出帧档位。只在没走直通（JPEG 回落管线）时生效；直通建立后由合成器直出，与档位无关。
     *
     * - [FLOAT]：浮窗展开可见，25fps / q80，跟手优先；
     * - [FLOAT_COLLAPSED]：浮窗贴边收起成气泡或渐变条，画面已隐藏，5fps 只为偶尔瞄一眼；
     * - [TAKEOVER]：接管页在前台，帧间隔对齐真机屏幕刷新率，质量 q90。
     */
    internal enum class WatchProfile(val intervalMs: Int, val quality: Int, val label: String) {
        /** 浮窗展开：25fps。 */
        FLOAT(40, 80, "浮窗"),

        /** 浮窗收起：5fps。 */
        FLOAT_COLLAPSED(200, 80, "浮窗收起"),

        /** 接管页：intervalMs 留 0，下发时按真机刷新率换算。 */
        TAKEOVER(0, 90, "接管"),
    }

    /**
     * 读屏档（无人在看）：5fps / q80，与浮窗收起同档。
     * 区别只在 helper 侧：读屏档还要满足「有客户端在取帧」才编码，纯挂机时不烧 CPU。
     */
    private const val READ_SCREEN_INTERVAL_MS = 200
    private const val READ_SCREEN_QUALITY = 80

    /** 灵屏合成刷新率上限：再高对「Agent 读屏 + 人工接管」没有收益，只多耗电。 */
    private const val MAX_TARGET_HZ = 90

    /** 空闲屏回收扫描周期：一分钟一次，低频不烧 CPU。 */
    private const val RECLAIM_SWEEP_PERIOD_MS = 60_000L

    /** 可用的刷新率档位，从高到低匹配设备能力。 */
    private val REFRESH_TIERS = listOf(MAX_TARGET_HZ, 60)

    /** 各来源当前申请的档位（float / takeover），全部释放后回落到读屏档。 */
    private val watchProfiles = LinkedHashMap<String, WatchProfile>()

    /** 合并后的当前档位；null = 读屏档（自适应 1–3fps + 用户设置的质量）。 */
    @Volatile
    private var watchProfile: WatchProfile? = null

    /** 最近一次 execute 的 App 上下文：给刷新率查询用，避免为了一个数字去抢 [lock]。 */
    @Volatile
    private var appContext: android.content.Context? = null

    /**
     * 屏幕刷新率档位：取「设备主屏支持的最高刷新率」与 [MAX_TARGET_HZ] 的较小值，
     * 对齐到 60 / 90 / 120 三档。
     *
     * 绝不能无条件报 120：设备只有 60Hz 时虚屏声明 120Hz，App 会按 8.3ms 排帧、
     * 实际 vsync 只有 16.6ms，动画反而比自己声明 60Hz 更卡。
     */
    private fun targetRefreshHz(): Int {
        val maxHz = runCatching {
            val ctx = appContext ?: return 60
            val dm = ctx.getSystemService(android.hardware.display.DisplayManager::class.java)
                ?: return 60
            val display = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return 60
            display.supportedModes.maxOfOrNull { it.refreshRate } ?: display.refreshRate
        }.getOrDefault(60f)
        return REFRESH_TIERS.firstOrNull { it <= maxHz + 0.5f } ?: 60
    }

    /** 接管档据此对齐屏刷新率；与 [targetRefreshHz] 同源，不再单独读 display.refreshRate。 */
    private fun mainRefreshHz(): Float = targetRefreshHz().toFloat()

    private val operationIds = AtomicLong()

    /** 会被写入灵屏的输入类动作；接管态下一律要过注入门。 */
    private val AGENT_INPUT_ACTIONS = setOf("tap", "swipe", "touch", "long_press", "text", "key", "back")

    private val cleanup = Executors.newSingleThreadExecutor { r ->
        Thread(r, "eta-display-cleanup").apply { isDaemon = true }
    }

    /** 空闲屏低频回收：有屏时每分钟扫一次；没屏不调度，避免空转耗电。 */
    private val reclaimTimer = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "eta-display-reclaim").apply { isDaemon = true }
    }
    private val reclaimScheduled = AtomicBoolean(false)
    private var reclaimFuture: java.util.concurrent.ScheduledFuture<*>? = null

    private fun scheduleReclaimSweep() = synchronized(lock) {
        if (reclaimScheduled.get() || sessions.isEmpty()) return
        reclaimScheduled.set(true)
        reclaimFuture = reclaimTimer.scheduleAtFixedRate(
            {
                runCatching {
                    val timeout = runBlocking { SettingsDataStore.settings() }.virtualScreenIdleTimeoutMinutes
                    reclaimIdleSessions(SystemClock.elapsedRealtime(), timeout)
                    // 屏都回收完了就取消后续调度，不再空转。
                    if (sessions.isEmpty()) {
                        reclaimFuture?.cancel(false)
                        reclaimScheduled.set(false)
                    }
                }
            },
            RECLAIM_SWEEP_PERIOD_MS,
            RECLAIM_SWEEP_PERIOD_MS,
            TimeUnit.MILLISECONDS,
        )
    }

    /** destroy 也可能阻塞；每个终止独立调度，不占 timer 或 Reader.close 的单线程队列。 */
    private val terminations = Executors.newCachedThreadPool { r ->
        Thread(r, "eta-display-terminate").apply { isDaemon = true }
    }

    private fun scheduleDeadline(action: () -> Unit): AutoCloseable {
        val deadline = deadlines.schedule({ action() }, 15, TimeUnit.SECONDS)
        return AutoCloseable { deadline.cancel(false) }
    }

    internal class ResourceReleases(
        val wakeLock: (Session) -> Unit = { VirtualScreenWakeLock.closed(it.id) },
        val notification: (Session) -> Unit = { VirtualScreenNotification.cancel(it.context, it.id) },
        val executionLease: (Session) -> Unit = { AgentExecutionService.release("virtual-screen-${it.id}") },
    )

    private fun releaseSessionResources(session: Session, releases: ResourceReleases) {
        // 每项独立尝试；某项失败也不跳过余项，Session 的 cleanupStarted 保证只进入一次。
        runCatching { releases.wakeLock(session) }
        runCatching { releases.notification(session) }
        runCatching { releases.executionLease(session) }
    }

    internal class Session(
        val context: Context,
        val owner: String,
        val process: java.lang.Process,
        val input: BufferedWriter,
        val output: BufferedReader,
        var width: Int,
        var height: Int,
        val allowOff: Boolean,
        runId: String?,
        private val deadlineScheduler: (() -> Unit) -> AutoCloseable = ::scheduleDeadline,
        private val resourceReleases: ResourceReleases = ResourceReleases(),
        internal val admissionEpoch: Long? = captureAdmission(),
    ) {
        val id = UUID.randomUUID().toString()
        var displayId: Int = -1
        val closed = AtomicBoolean()
        private val cleanupStarted = AtomicBoolean()
        val runLease = VirtualScreenRunLease(runId)
        private val inputGeneration = AtomicLong()
        private val inputSequence = AtomicLong()
        private val inputIdentityLock = Any()
        private val inputBinding = AtomicReference<VirtualScreenInputBinding?>(null)
        @Volatile private var inputProtocolReady = false

        fun negotiateInput(response: JSONObject) {
            inputProtocolReady = VirtualScreenInputProtocol.supports(response) && response.optString("inputSessionId") == id
        }

        fun inputProtocolAvailable(): Boolean = inputProtocolReady

        fun currentInputBinding(): VirtualScreenInputBinding? = inputBinding.get().takeIf { !closed.get() }

        fun isInputBindingCurrent(binding: VirtualScreenInputBinding): Boolean =
            !closed.get() && inputProtocolReady && cancellationTargets[owner] === this &&
                inputBinding.get() == binding && binding.sessionId == id

        fun invalidateInput(binding: VirtualScreenInputBinding) {
            inputBinding.compareAndSet(binding, null)
        }

        /** Each bind consumes a generation, including an unsuccessful handshake. IO caller only. */
        fun bindInput(): VirtualScreenInputBindResult = synchronized(lock) {
            if (!inputProtocolReady) return@synchronized VirtualScreenInputBindResult(null, "INPUT_LEGACY", legacy = true)
            if (closed.get() || cancellationTargets[owner] !== this) return@synchronized VirtualScreenInputBindResult(null, "INPUT_BINDING_STALE")
            inputBinding.set(null)
            val generation = inputGeneration.incrementAndGet()
            if (generation <= 0) return@synchronized VirtualScreenInputBindResult(null, "INPUT_GENERATION_EXHAUSTED")
            val binding = VirtualScreenInputBinding(VirtualScreenInputProtocol.VERSION, id, generation)
            try {
                val response = exchange(VirtualScreenInputProtocol.bindRequest(binding))
                if (!VirtualScreenInputProtocol.parseBind(binding, response) || closed.get() || cancellationTargets[owner] !== this) {
                    return@synchronized VirtualScreenInputBindResult(null, "INPUT_BIND_REJECTED")
                }
                synchronized(inputIdentityLock) { inputSequence.set(0); inputBinding.set(binding) }
                VirtualScreenInputBindResult(binding, "INPUT_BOUND")
            } catch (_: Exception) {
                abortTransport() // Never retry a handshake against an uncertain stream/helper identity.
                VirtualScreenInputBindResult(null, "INPUT_BIND_UNKNOWN")
            }
        }

        fun newInputEnvelope(binding: VirtualScreenInputBinding, args: JSONObject): VirtualScreenInputEnvelope? = synchronized(inputIdentityLock) {
            if (!isInputBindingCurrent(binding) || inputSequence.get() == Long.MAX_VALUE) return@synchronized null
            val sequence = inputSequence.get() + 1
            val envelope = runCatching { VirtualScreenInputProtocol.envelope(binding, sequence, args) }.getOrNull()
                ?: return@synchronized null
            inputSequence.set(sequence)
            envelope
        }

        fun dispatchInput(binding: VirtualScreenInputBinding, envelope: VirtualScreenInputEnvelope): VirtualScreenInputAck {
            fun result(state: VirtualScreenInputTerminal, code: String) = VirtualScreenInputProtocol.terminal(envelope, state, code)
            if (binding != envelope.binding || !isInputBindingCurrent(binding)) return result(VirtualScreenInputTerminal.CANCELLED, "INPUT_BINDING_STALE")
            return try {
                val response = exchangeRequest(envelope.toRequest(), envelope) {}
                if (!isInputBindingCurrent(binding)) result(VirtualScreenInputTerminal.UNKNOWN, "INPUT_BINDING_RETIRED") else {
                    VirtualScreenInputProtocol.parseAck(envelope, response)
                        ?: result(VirtualScreenInputTerminal.UNKNOWN, "INPUT_ACK_MISMATCH")
                }
            } catch (error: InputExchangeException) {
                val state = when {
                    error.timedOut -> VirtualScreenInputTerminal.TIMED_OUT
                    !error.sent -> VirtualScreenInputTerminal.CANCELLED
                    else -> VirtualScreenInputTerminal.UNKNOWN
                }
                abortTransport()
                result(state, if (error.timedOut) "INPUT_TIMED_OUT" else if (error.sent) "INPUT_RESULT_UNKNOWN" else "INPUT_CANCELLED")
            } catch (_: Exception) {
                result(VirtualScreenInputTerminal.UNKNOWN, "INPUT_RESULT_UNKNOWN")
            }
        }

        private class InputExchangeException(val timedOut: Boolean, val sent: Boolean, cause: Exception) : Exception(cause)

        /** 这块屏自己的视图状态；只有它是焦点时才抄到外层的 [viewerState]。 */
        val viewer = MutableStateFlow(
            VirtualScreenViewerState(
                taskPhase = if (runId == null) VirtualScreenTaskPhase.IDLE else VirtualScreenTaskPhase.RUNNING,
                activeRunId = runId,
            ),
        )

        /** 最近一次活动时间（elapsedRealtime ms），空闲回收据此判断；0 表示尚未活动过。 */
        @Volatile var lastActiveAtMs: Long = 0L

        /** timer/取消线程只 CAS 并提交一次；阻塞的 destroy 不阻止别的会话超时。 */
        fun abortTransport() {
            if (!closed.compareAndSet(false, true)) return
            inputBinding.set(null)
            terminations.execute {
                try {
                    runCatching { process.destroy() }.onFailure {
                        runCatching { process.destroyForcibly() }
                    }
                } finally {
                    try {
                        cleanup.execute {
                            runCatching { process.outputStream.close() }
                            runCatching { input.close() }
                            runCatching { output.close() }
                        }
                    } finally {
                        // 状态回收不排在 Reader.close 后面，也不在唯一的 timer 线程上等待。
                        close()
                    }
                }
            }
        }

        fun close() {
            abortTransport()
            synchronized(lock) {
                if (!cleanupStarted.compareAndSet(false, true)) return
                cancellationTargets.remove(owner, this)
                // 迟到的旧 helper 退出/timeout 只释放旧 UUID 的资源，不改同 owner 的新屏。
                if (sessions[owner] === this) {
                    // 先留一份轻量快照：回收 / 退出后还能按 owner 恢复，不把画面信息一起丢掉。
                    retained[owner] = RetainedSnapshot(owner, viewer.value.display, SystemClock.elapsedRealtime())
                    while (retained.size > MAX_RETAINED) retained.remove(retained.keys.first())
                    sessions.remove(owner)
                    if (focusedOwner == owner) focusedOwner = sessions.keys.lastOrNull()
                    viewerState.value = focusedOwner?.let { sessions[it]?.viewer?.value }
                        ?: VirtualScreenViewerState()
                }
            }
            viewer.update { it.copy(display = null, gesture = null, activeRunId = null) }
            releaseSessionResources(this, resourceReleases)
        }

        /** create 与后续指令共用原有 JSON 行写入/读取语义，仍由同一把锁串行。 */
        fun exchange(args: JSONObject, onSent: () -> Unit = {}): JSONObject = exchangeRequest(args, null, onSent)

        private fun exchangeRequest(args: JSONObject, expected: VirtualScreenInputEnvelope?, onSent: () -> Unit): JSONObject = synchronized(lock) {
            check(!closed.get()) { "DISPLAY_GONE" }
            checkAdmission(admissionEpoch)
            val timedOut = AtomicBoolean()
            var sent = false
            val deadline = deadlineScheduler { timedOut.set(true); abortTransport() }
            try {
                checkAdmission(admissionEpoch)
                check(!closed.get()) { "DISPLAY_CANCELLED" }
                if (expected != null) check(isInputBindingCurrent(expected.binding)) { "INPUT_BINDING_STALE" }
                sent = true // A failed write/flush can still have partially reached the helper.
                input.write(args.toString()); input.newLine(); input.flush()
                onSent()
                readResponse(output, expected).also { check(!closed.get()) { "DISPLAY_CANCELLED" } }
            } catch (error: Exception) {
                if (expected != null) throw InputExchangeException(timedOut.get(), sent, error)
                throw error
            } finally {
                deadline.close()
                if (closed.get()) close()
            }
        }
    }

    /** create 携带启动前 token 提交；撤销期间迟到的进程只终止，不进入会话表/请求读写。 */
    internal fun attachSession(current: Session) = synchronized(lock) {
        try {
            check(!current.closed.get()) { "DISPLAY_GONE" }
            checkAdmission(current.admissionEpoch)
            sessions[current.owner] = current
            retained.remove(current.owner)
            cancellationTargets[current.owner] = current
            checkAdmission(current.admissionEpoch)
            if (focusedOwner == current.owner) viewerState.value = current.viewer.value else focus(current)
            scheduleReclaimSweep()
        } catch (failure: Exception) {
            current.close()
            throw failure
        }
    }

    /** 把仍在表内的当前实例抄到焦点镜像，旧 helper 的迟到更新不得覆盖替代屏。 */
    private fun publish(session: Session) {
        if (focusedOwner == session.owner && cancellationTargets[session.owner] === session && !session.closed.get()) {
            viewerState.value = session.viewer.value
        }
    }

    /** 切焦点：浮窗/查看页立刻换成这块屏。 */
    private fun focus(session: Session) {
        if (focusedOwner == session.owner) return
        VscrDiag.line("灵屏焦点 " + (focusedOwner?.take(8) ?: "无") + " → " + session.owner.take(8))
        focusedOwner = session.owner
        viewerState.value = session.viewer.value
        VirtualScreenHostSurfaces.setFocusOwner(session.owner)
    }

    fun isActive(): Boolean = synchronized(lock) {
        sessions.values.any { !it.closed.get() && it.process.isAlive }
    }

    fun isActive(owner: String): Boolean = synchronized(lock) {
        sessions[owner]?.let { !it.closed.get() && it.process.isAlive } == true
    }

    /** 定向单测用：空闲回收扫描是否已挂起。 */
    internal fun reclaimScheduled(): Boolean = reclaimScheduled.get()

    /** 定向单测用：复位回收扫描调度状态，避免用例之间串状态。 */
    internal fun resetReclaimSweepForTest() {
        synchronized(lock) {
            reclaimFuture?.cancel(false)
            reclaimFuture = null
            reclaimScheduled.set(false)
        }
    }

    /** 取某归属方回收前保留的快照（可恢复入口）；没有返回 null。 */
    fun retainedSnapshot(owner: String): RetainedSnapshot? = synchronized(lock) { retained[owner] }

    private fun mainScreenWidth(context: android.content.Context): Int =
        context.resources.displayMetrics.widthPixels

    private fun mainScreenHeight(context: android.content.Context): Int =
        context.resources.displayMetrics.heightPixels

    private fun mainScreenDensity(context: android.content.Context): Int =
        context.resources.displayMetrics.densityDpi

    /** 当前是否有任何一块灵屏活着（用于让 UI 工具自动跟随路由）。 */
    fun hasActiveSession(): Boolean = synchronized(lock) {
        sessions.values.any { !it.closed.get() && it.process.isAlive }
    }

    fun isOwnedBy(owner: String): Boolean = isActive(owner)

    fun currentOwner(): String? = synchronized(lock) { focusedOwner }

    fun activeOwners(): List<String> = synchronized(lock) {
        sessions.values.filter { !it.closed.get() && it.process.isAlive }.map { it.owner }
    }

    private fun aliveSession(owner: String): Session? = sessions[owner]?.takeIf {
        !it.closed.get() && it.process.isAlive
    }

    /**
     * 进入工具前准备：本会话已有屏就走租约；没有屏则在上限内允许新建。
     * 别的会话的屏不再挡住本会话（多开），只有到上限时才尝试回收对方空闲的屏。
     */
    fun prepareForRun(owner: String, runId: String): Boolean = synchronized(lock) {
        sessions[owner]?.takeIf { it.closed.get() || !it.process.isAlive }?.let { stale ->
            stale.close()
        }

        val current = aliveSession(owner)
        if (current != null) {
            val acquired = current.runLease.acquire(runId)
            if (acquired) {
                current.lastActiveAtMs = SystemClock.elapsedRealtime()
                // 只有当前没有可用的聚焦会话时才切画面。
                // 早前这里无条件 focus：B 会话一开跑就把 A 的浮窗画面顶掉，
                // 用户看到的是 B 的屏、A 的操作却在 A 的屏生效 —— 就是「串台」。
                val focused = focusedOwner?.let { sessions[it] }
                if (focused == null || focused.closed.get()) focus(current)
                if (current.viewer.value.activeRunId != runId) {
                    current.viewer.update { it.beginRun(runId) }
                    publish(current)
                    updateIdleTimeout(owner)
                }
            }
            return@synchronized acquired
        }
        // 内存档位把关：够就再开一块；撞了屏数上限时先回收一轮无租约的空闲屏再判；
        // 可用内存不足则明确拒绝，不硬抢别人正在用的屏。
        val settings = runBlocking { SettingsDataStore.settings() }
        var admission = memoryAdmission(sessions.size)
        if (admission.denied && admission.reason == VirtualScreenMemoryPolicy.REASON_SESSION_LIMIT) {
            reclaimIdleSessions(SystemClock.elapsedRealtime(), settings.virtualScreenIdleTimeoutMinutes)
            admission = memoryAdmission(sessions.size)
        }
        if (admission.allowed) return@synchronized true
        VscrDiag.line(
            "灵屏 内存不足，拒绝新建 现有=" + sessions.size +
                " 档位=" + admission.tier.name + " 原因=" + admission.reason
        )
        false
    }

    fun releaseRun(owner: String, runId: String, retain: Boolean, cancelled: Boolean = false) = synchronized(lock) {
        val current = sessions[owner] ?: return@synchronized
        if (!current.runLease.release(runId, retain)) return@synchronized
        current.lastActiveAtMs = SystemClock.elapsedRealtime()
        current.viewer.update { it.finishRun(runId, retain, cancelled) }
        publish(current)
        if (!retain) current.close() else updateIdleTimeout(owner)
    }

    fun updateIdleTimeout(owner: String? = null) = synchronized(lock) {
        val targets = if (owner != null) listOfNotNull(sessions[owner]) else sessions.values.toList()
        if (targets.isEmpty()) return@synchronized
        val settings = runBlocking { SettingsDataStore.settings() }
        val profile = watchProfile
        val interval = when {
            profile == null -> READ_SCREEN_INTERVAL_MS
            profile == WatchProfile.TAKEOVER ->
                (1000f / mainRefreshHz()).toInt().coerceIn(4, 200)
            else -> profile.intervalMs
        }
        val quality = profile?.quality ?: READ_SCREEN_QUALITY
        targets.forEach { current ->
            execute(
                current.context,
                current.owner,
                JSONObject().put("action", "lifecycle")
                    .put("idleTimeoutMinutes", settings.virtualScreenIdleTimeoutMinutes)
                    .put("activeRun", current.viewer.value.activeRunId != null)
                    .put("mainScreenLocked", mainScreenLocked(current.context))
                    .put("frameIntervalMs", interval)
                    .put("jpegQuality", quality)
                    .put("watchMode", profile != null),
            )
        }
        Unit
    }

    /**
     * 申请/释放某个来源的出帧档位。多来源各占一个名额，取最激进的那个生效：
     * 接管页开着时浮窗即使收起也不会把帧率拖到 5fps。
     * 传 null 表示该来源释放。无会话时只记档位，下次建屏随 create 生效。
     */
    fun setWatchProfile(source: String, profile: WatchProfile?): Boolean {
        val snapshot: List<WatchProfile>
        val detail: String
        synchronized(watchProfiles) {
            if (profile == null) watchProfiles.remove(source) else watchProfiles[source] = profile
            snapshot = watchProfiles.values.toList()
            detail = watchProfiles.entries.joinToString(",") { it.key + "=" + it.value.label }
        }
        // 最激进 = 间隔最小（接管档按真机刷新率算）。放在锁外：resolveInterval 可能去问 DisplayManager。
        val merged = snapshot.minByOrNull { resolveInterval(it) }
        if (watchProfile == merged) return false
        watchProfile = merged
        VscrDiag.line(
            "出帧档位=" + (merged?.label ?: "读屏") +
                (if (merged == null) "" else " interval=" + resolveInterval(merged) + "ms q=" + merged.quality) +
                " 来源=[" + detail + "]"
        )
        runCatching { updateIdleTimeout() }
        return true
    }

    private fun resolveInterval(profile: WatchProfile): Int =
        if (profile == WatchProfile.TAKEOVER) (1000f / mainRefreshHz()).toInt().coerceIn(4, 200)
        else profile.intervalMs

    fun currentWatchProfile(): WatchProfile? = watchProfile

    /** 当前生效的出帧间隔（ms）。浮窗的拉帧节奏与 helper 出帧共用同一口径。 */
    fun currentFrameIntervalMs(): Int =
        watchProfile?.let { resolveInterval(it) } ?: READ_SCREEN_INTERVAL_MS

    fun recordOperation(owner: String, runId: String?, name: String, success: Boolean, manual: Boolean = false) {
        val current = synchronized(lock) { sessions[owner]?.takeIf { !it.closed.get() } } ?: return
        current.lastActiveAtMs = SystemClock.elapsedRealtime()
        val operation = VirtualScreenOperation(operationIds.incrementAndGet(), name, System.currentTimeMillis(), success, manual)
        current.viewer.update {
            if (runId != null && it.activeRunId != runId) it else it.record(operation)
        }
        publish(current)
    }

    fun execute(
        context: Context,
        owner: String,
        args: JSONObject,
        isCancelled: () -> Boolean = { false },
        runId: String? = null,
        appRestartApproved: Boolean = false,
        /** true = 用户在悬浮窗/查看页里的手动输入；不参与注入门控。 */
        manual: Boolean = false,
    ): AgentModelClient.ToolResult = withSessionAdmission { admissionEpoch ->
        try {
            checkAdmission(admissionEpoch)
            if (appContext == null) appContext = context.applicationContext
            check(!isCancelled()) { "DISPLAY_CANCELLED" }
            require(android.os.Build.VERSION.SDK_INT >= 34) { "DEVICE_UNSUPPORTED" }
            val settings = runBlocking { SettingsDataStore.settings() }
            require(settings.virtualScreenEnabled) { "VIRTUAL_SCREEN_DISABLED" }
            if (!RootAccess.isGranted) {
                VscrDiag.line("RootAccess 未授权，主动申请一次")
                runBlocking { runCatching { RootAccess.request(context).join() } }
                VscrDiag.line("RootAccess 申请结果 granted=" + RootAccess.isGranted)
            }
            require(RootAccess.isGranted) { "ROOT_REQUIRED" }
            val action = args.getString("action")
            // 用户接管期间，模型不许再往屏里塞手势/按键；用户自己的输入（manual）不受影响。
            if (!manual && action in AGENT_INPUT_ACTIONS) {
                require(AgentInjectionGate.isOpen()) { "USER_TAKEOVER" }
            }
            if (action == "launch" && args.optBoolean("restartApp")) {
                require(appRestartApproved || settings.virtualScreenAutoRestartApps) { "APP_RESTART_PERMISSION_REQUIRED" }
            }
            if (action == "create") {
                require(owner.isNotBlank()) { "DISPLAY_OWNER_REQUIRED" }
                sessions[owner]?.takeIf { it.closed.get() || !it.process.isAlive }?.let { stale ->
                    stale.close()
                }
                require(sessions[owner] == null) { "DISPLAY_ALREADY_ACTIVE" }
                // 内存档位把关：先按现有屏数判，撞了屏数上限就回收一轮无租约的空闲屏再判。
                var admission = memoryAdmission(sessions.size)
                if (admission.denied && admission.reason == VirtualScreenMemoryPolicy.REASON_SESSION_LIMIT) {
                    reclaimIdleSessions(SystemClock.elapsedRealtime(), settings.virtualScreenIdleTimeoutMinutes)
                    admission = memoryAdmission(sessions.size)
                }
                if (admission.denied) {
                    VscrDiag.line("灵屏 拒绝建屏 现有=" + sessions.size +
                        " 档位=" + admission.tier.name + " 原因=" + admission.reason)
                    val code = if (admission.reason == VirtualScreenMemoryPolicy.REASON_SESSION_LIMIT) {
                        "SCREEN_LIMIT_REACHED"
                    } else {
                        "INSUFFICIENT_MEMORY"
                    }
                    error(code)
                }
                val allowOff = args.optBoolean("allowScreenOff", false)
                require(!allowOff || settings.virtualScreenOffEnabled) { "SCREEN_OFF_PERMISSION_REQUIRED" }
                val tier = admission.tier
                val profile = VirtualScreenProfile.from(context)
                // 回收后再开屏：沿用快照里的画面尺寸/密度作为基线，不当成全新会话。
                val restored = retained[owner]
                val restoredDisplay = restored?.display
                // 横屏设备：档位默认宽高按方向调换，不再一律用竖屏尺寸。
                val landscape = mainScreenWidth(context) > mainScreenHeight(context)
                val defaultWidth = if (landscape) tier.defaultHeight else tier.defaultWidth
                val defaultHeight = if (landscape) tier.defaultWidth else tier.defaultHeight
                var width = bounded(args, "width", 320, VirtualScreenProfile.MAX_WIDTH,
                    restoredDisplay?.width ?: defaultWidth)
                var height = bounded(args, "height", 480, VirtualScreenProfile.MAX_HEIGHT,
                    restoredDisplay?.height ?: defaultHeight)
                // JPEG 质量固定 100 后，原生 1440x3168 单帧编码要几百毫秒，回落管线直接黑屏。
                // 统一把长边压到 1760 以内：q100 下编码 ~120ms，3fps 能跑满，文字依旧清晰。
                var density = bounded(args, "density", 120, VirtualScreenProfile.MAX_DENSITY,
                    restoredDisplay?.density ?: profile.density)
                val longSide = maxOf(width, height)
                if (longSide > MAX_ENCODE_LONG_SIDE) {
                    val scale = MAX_ENCODE_LONG_SIDE.toFloat() / longSide
                    width = ((width * scale).roundToInt() / 2 * 2).coerceAtLeast(320)
                    height = ((height * scale).roundToInt() / 2 * 2).coerceAtLeast(480)
                    // 关键：像素缩小后 density 必须同比缩，否则布局宽度从 360dp 掉到 200dp，
                    // 应用会以为屏幕变窄（实测酷安 viewport=200x440，字巨大、卡片竖排）。
                    density = (density * scale).roundToInt()
                        .coerceIn(120, VirtualScreenProfile.MAX_DENSITY)
                }
                io.github.mangi.eta.core.EtaTrace.log(
                    "vscr",
                    "helper 启动 runId=$runId owner=$owner ${width}x$height" +
                        " density=$density allowOff=$allowOff 多开=${sessions.size + 1} 块",
                )
                HelperExitLog.started()
                VscrDiag.line("helper 启动 " + width + "x" + height + " d=" + density + " owner=" + owner)
                val apk = context.applicationInfo.sourceDir
                fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"
                val process = ProcessBuilder(
                    "su",
                    "-c",
                    "CLASSPATH=${quote(apk)} app_process /system/bin io.github.mangi.eta.agent.display.RootDisplayCommandMain"
                ).start()
                VscrDiag.line("helper 进程已创建")
                val current: Session = run {
                    try {
                        Thread {
                            runCatching {
                                // 持续排空，同时把诊断文本留给 HelperExitLog；它只收短行，
                                // 超长行与疑似 base64 数据一律丢弃，不会带出画面或私有数据。
                                process.errorStream.bufferedReader().use { reader ->
                                    while (true) {
                                        val line = reader.readLine() ?: break
                                        HelperExitLog.stderr(line)
                                        VscrDiag.line("helper stderr: " + line)
                                    }
                                }
                            }
                        }.apply { isDaemon = true; start() }
                        val input = process.outputStream.bufferedWriter()
                        val output = process.inputStream.bufferedReader()
                        val session = Session(
                            context.applicationContext, owner, process, input, output, width, height, allowOff, runId,
                            admissionEpoch = admissionEpoch,
                        )
                        attachSession(session)
                        session
                    } catch (failure: Exception) {
                        // 流创建 / 挂表中途失败：进程不能留在后台当孤儿。挂表成功后由 close() 负责终止。
                        runCatching { process.destroyForcibly() }
                        throw failure
                    }
                }
                current.lastActiveAtMs = SystemClock.elapsedRealtime()
                VirtualScreenWakeLock.opened(context, current.id, settings.virtualScreenKeepScreenOn)
                Thread {
                    val exitCode = runCatching { process.waitFor() }.getOrDefault(-1)
                    // 退出码是判断 native 崩溃还是被系统回收的唯一线索，必须留下。
                    io.github.mangi.eta.core.EtaTrace.log("vscr", "helper 退出 owner=$owner exitCode=$exitCode")
                    HelperExitLog.finished(exitCode)
                    VscrDiag.line("helper 退出 owner=" + owner + " exitCode=" + exitCode)
                    current.close()
                }.apply { name = "eta-display-exit"; isDaemon = true; start() }
                if (!AgentExecutionService.acquire(context, "virtual-screen-${current.id}", onStop = current::close)) {
                    current.close(); error("DISPLAY_LIFECYCLE_UNAVAILABLE")
                }
                if (isCancelled() || current.closed.get()) {
                    AgentExecutionService.release("virtual-screen-${current.id}")
                    current.close(); error("DISPLAY_CANCELLED")
                }
                val response = try {
                    current.exchange(
                        JSONObject().put("action", "create").put("width", width)
                            .put("height", height).put("density", density)
                            // 显示尺寸由 App 下发：helper 是 app_process 起的，
                            // 部分机型上 getRealMetrics 拿不到主屏，dispW 会退化成采集尺寸（800x1760），
                            // 于是所有坐标都被钳在半屏范围内。
                            .put("displayWidth", mainScreenWidth(context))
                            .put("displayHeight", mainScreenHeight(context))
                            .put("displayDensity", mainScreenDensity(context))
                            .put("sessionId", current.id)
                            .put("inputProtocolVersion", VirtualScreenInputProtocol.VERSION)
                            .put("inputCapabilities", org.json.JSONArray(VirtualScreenInputProtocol.CAPABILITIES.toList()))
                            .put("owner", owner)
                            .put("selfPackage", context.packageName)
                            .put("surfaceToken", VirtualScreenHostSurfaces.token)
                            .put("idleTimeoutMinutes", settings.virtualScreenIdleTimeoutMinutes)
                            // 虚拟屏自身的合成刷新率：按设备实际支持的最高档取，再被内存档位压住；
                            // 与出帧档位无关（档位只决定往 App 传图的频率）。
                            .put("refreshRate", targetRefreshHz().coerceAtMost(tier.refreshHzCap))
                            .put("frameIntervalMs", READ_SCREEN_INTERVAL_MS)
                            .put("jpegQuality", READ_SCREEN_QUALITY)
                            .put("watchMode", watchProfile != null)
                            .put("activeRun", runId != null)
                            .put("allowScreenOff", allowOff)
                            .put("mainScreenLocked", mainScreenLocked(context))
                    ) { VscrDiag.line("create 已发送，等待 helper 响应") }
                } catch (error: Exception) {
                    VscrDiag.line("create 等待失败: " + error.message)
                    current.close(); throw error
                }
                VscrDiag.line("helper 响应: " + response.toString().take(300))
                if (!response.optBoolean("ok") || response.optInt("displayId") <= 0 || current.closed.get()) {
                    current.close()
                    error(response.optString("code", "ROOT_DISPLAY_UNAVAILABLE"))
                }
                current.displayId = response.getInt("displayId")
                current.negotiateInput(response)
                // helper 用宿主面建屏成功才允许界面切直通；否则保持整帧管线。
                VirtualScreenHostSurfaces.setLive(owner, response.optBoolean("direct"))
                current.viewer.value = VirtualScreenViewerState(
                    // width/height 取 helper 回传的 display 坐标系（与主屏一致），
                    // 触摸注入就按它算；采集尺寸更小，仅用于画面等比显示。
                    display = VirtualDisplayInfo(
                        current.id, owner, current.displayId,
                        response.optInt("width", width),
                        response.optInt("height", height),
                        density = response.optInt("density", density),
                        captureWidth = response.optInt("captureWidth", width),
                        captureHeight = response.optInt("captureHeight", height),
                    ),
                    lastAction = "create",
                    taskPhase = if (runId == null) VirtualScreenTaskPhase.IDLE else VirtualScreenTaskPhase.RUNNING,
                    activeRunId = runId,
                )
                publish(current)
                VirtualScreenNotification.show(context, current.id)
                if (current.closed.get()) {
                    current.viewer.update { VirtualScreenViewerState() }
                    publish(current)
                    VirtualScreenNotification.cancel(context, current.id)
                    error("DISPLAY_CANCELLED")
                }
                return@withSessionAdmission AgentModelClient.ToolResult(response.toString())
            }
            val current = sessions[owner] ?: error("NO_VIRTUAL_SCREEN")
            require(!current.closed.get() && current.process.isAlive) { "DISPLAY_GONE" }
            require(!current.allowOff || settings.virtualScreenOffEnabled) { "SCREEN_OFF_PERMISSION_REQUIRED" }
            focus(current)
            publishGesture(current, args)
            val result = if (action in VirtualScreenInputProtocol.INPUT_ACTIONS) {
                if (!current.inputProtocolAvailable()) {
                    current.exchange(args).put("inputLegacy", true).put("verified", false)
                } else {
                    val binding = current.currentInputBinding() ?: current.bindInput().binding
                    if (binding == null) JSONObject().put("ok", false).put("code", "INPUT_BIND_REQUIRED").put("verified", false) else {
                        val envelope = current.newInputEnvelope(binding, args)
                        if (envelope == null) JSONObject().put("ok", false).put("code", "INPUT_ARGUMENT_REJECTED").put("verified", false)
                        else VirtualScreenInputProtocol.response(envelope, current.dispatchInput(binding, envelope)).put("displayId", current.displayId)
                    }
                }
            } else current.exchange(args)
            if (result.optBoolean("ok")) {
                // 横屏应用会让 Root 进程把 display 换成横屏尺寸，这里同步尺寸供小窗、坐标系与截图共用。
                val nextWidth = result.optInt("width", 0)
                val nextHeight = result.optInt("height", 0)
                if (nextWidth > 0 && nextHeight > 0) {
                    current.width = nextWidth
                    current.height = nextHeight
                }
                if (action in setOf("observe", "probe", "launch", "switch_task", "move_task_to_main")) {
                    current.viewer.update { state -> state.copy(display = state.display?.let { info ->
                        info.copy(
                            width = current.width,
                            height = current.height,
                            focusedPackage = when (action) {
                                "probe" -> result.optString("packageName")
                                // 任务被交还主屏后，灵屏里没有前台应用了。
                                "launch", "switch_task", "move_task_to_main" -> ""
                                else -> info.focusedPackage
                            },
                        )
                    }) }
                    publish(current)
                }
            }
            if (action !in setOf("observe", "probe")) {
                current.lastActiveAtMs = SystemClock.elapsedRealtime()
                current.viewer.update { it.copy(lastAction = action) }
                publish(current)
            }
            if (action == "close") {
                current.close()
            }
            val encoded = result.optString("image")
            result.remove("image")
            val images = if (encoded.isNotBlank() && result.optBoolean("ok")) listOf(
                AgentModelClient.ModelImage(
                    "data:image/jpeg;base64,$encoded",
                    "image/jpeg",
                    encoded.length * 3 / 4,
                    current.width,
                    current.height,
                    "virtual_display",
                    true
                )
            ) else emptyList()
            AgentModelClient.ToolResult(result.toString(), images, sensitive = true)
        } catch (error: Exception) {
            VscrDiag.line("execute 失败 action=" + args.optString("action") + " 原因=" + error.message)
            sessions[owner]?.let { current ->
                if (current.closed.get() || !current.process.isAlive ||
                    error.message in setOf("ROOT_REQUIRED", "VIRTUAL_SCREEN_DISABLED", "SCREEN_OFF_PERMISSION_REQUIRED")) {
                    current.close()
                }
            }
            AgentModelClient.ToolResult(
                JSONObject().put("ok", false).put(
                    "code",
                    if (error is IllegalArgumentException || error is IllegalStateException) error.message
                        ?: "VIRTUAL_SCREEN_FAILED" else "VIRTUAL_SCREEN_FAILED"
                )
                    .put(
                        "message",
                        "灵屏操作未执行；不会回退到主屏。请确认 Root、灵屏开关和设备接口。"
                    ).toString()
            )
        }
    }

    /** A′ 直通：宿主面变了（查看页/小窗重建、互切），让 helper 立刻重新取面。 */
    fun notifyHostSurface(context: Context) = synchronized(lock) {
        val targets = sessions.values.toList()
        if (targets.isEmpty()) VscrDiag.line("直通 notify 无会话")
        targets.forEach { current ->
            if (current.closed.get()) return@forEach
            val result = execute(context, current.owner, JSONObject().put("action", "host_surface"))
            val payload = runCatching { JSONObject(result.content) }.getOrNull()
            val direct = payload?.optBoolean("direct") == true
            val info = payload?.optString("info").orEmpty()
            VirtualScreenHostSurfaces.setLive(current.owner, direct)
            VscrDiag.line(
                "直通 notify owner=" + current.owner.take(8) +
                    " direct=" + direct +
                    (if (info.isEmpty()) "" else " info=" + info) +
                    (if (payload?.optBoolean("ok") == true) ""
                    else " 原样=" + result.content.take(160))
            )
        }
    }

    /** 顶层 Activity 最近一次回传的方向诉求：true=横屏，false=竖屏，null=未知/跟随。 */
    @Volatile
    var lastLandscape: Boolean? = null
        private set

    /** 只探尺寸与前台包，不拉整帧：直通模式下小窗靠它跟上灵屏的横竖屏切换。 */
    fun refreshForViewer(context: Context, owner: String? = null): AgentModelClient.ToolResult = synchronized(lock) {
        val target = chooseSession(owner) ?: return@synchronized failure("NO_VIRTUAL_SCREEN")
        execute(context, target.owner, JSONObject().put("action", "probe"))
    }

    fun observeForViewer(context: Context, afterFrameId: Long = 0, owner: String? = null): AgentModelClient.ToolResult = synchronized(lock) {
        val target = chooseSession(owner) ?: return@synchronized failure("NO_VIRTUAL_SCREEN")
        execute(context, target.owner, JSONObject().put("action", "observe").put("afterFrameId", afterFrameId))
    }

    /** Blocking handshake: callers bind on an IO worker and capture this result for their host. */
    fun bindInput(sessionId: String): VirtualScreenInputBindResult {
        val current = cancellationTargets.values.firstOrNull { it.id == sessionId }
            ?: return VirtualScreenInputBindResult(null, "INPUT_BINDING_STALE")
        return current.bindInput()
    }

    fun currentInputBinding(sessionId: String): VirtualScreenInputBinding? =
        cancellationTargets.values.firstOrNull { it.id == sessionId }?.currentInputBinding()

    /** This path does not wait on the global transport lock. */
    fun isInputBindingCurrent(binding: VirtualScreenInputBinding): Boolean =
        cancellationTargets.values.firstOrNull { it.id == binding.sessionId }?.isInputBindingCurrent(binding) == true

    fun invalidateInput(binding: VirtualScreenInputBinding) {
        cancellationTargets.values.firstOrNull { it.id == binding.sessionId }?.invalidateInput(binding)
    }

    fun newInputEnvelope(binding: VirtualScreenInputBinding, args: JSONObject): VirtualScreenInputEnvelope? =
        cancellationTargets.values.firstOrNull { it.id == binding.sessionId }?.newInputEnvelope(binding, args)

    fun dispatchInput(binding: VirtualScreenInputBinding, envelope: VirtualScreenInputEnvelope): VirtualScreenInputAck {
        val current = cancellationTargets.values.firstOrNull { it.id == binding.sessionId }
            ?: return VirtualScreenInputProtocol.terminal(envelope, VirtualScreenInputTerminal.CANCELLED, "INPUT_BINDING_STALE")
        return current.dispatchInput(binding, envelope)
    }

    /** Legacy caller has no captured host generation; it cannot assert strong IME acknowledgement. */
    fun inputForViewer(context: Context, sessionId: String, args: JSONObject): AgentModelClient.ToolResult = synchronized(lock) {
        val current = sessions.values.firstOrNull { it.id == sessionId }
        if (current == null || args.optString("action") !in setOf("tap", "swipe", "long_press", "back", "key", "switch_task", "text", "touch", "ime")) {
            return@synchronized failure("STALE_VIRTUAL_SCREEN")
        }
        // 直通拖动每秒上百个事件：只有按下和抬起值得记一条历史。
        val liveMove = args.optString("action") == "touch" && args.optString("phase") in setOf("down", "move")
        if (!liveMove) {
            current.viewer.update { state -> state.copy(display = state.display?.let {
                it.copy(manualInputGeneration = it.manualInputGeneration + 1)
            }) }
            publish(current)
        }
        execute(context, current.owner, args, manual = true).also { result ->
            if (!liveMove) {
                val name = if (args.optString("action") == "key") args.optString("button").lowercase() else args.optString("action")
                recordOperation(current.owner, null, name, JSONObject(result.content).optBoolean("ok"), manual = true)
            }
        }
    }

    fun tasksForViewer(context: Context, sessionId: String): AgentModelClient.ToolResult = synchronized(lock) {
        val current = sessions.values.firstOrNull { it.id == sessionId } ?: return@synchronized failure("STALE_VIRTUAL_SCREEN")
        execute(context, current.owner, JSONObject().put("action", "tasks"))
    }

    /** 手动在小窗里点开某个应用：只在 display 内启动，绝不把主屏任务迁进来。 */
    fun launchForViewer(context: Context, sessionId: String, component: String): AgentModelClient.ToolResult = synchronized(lock) {
        val current = sessions.values.firstOrNull { it.id == sessionId } ?: return@synchronized failure("STALE_VIRTUAL_SCREEN")
        execute(context, current.owner, JSONObject().put("action", "launch").put("component", component)).also { result ->
            recordOperation(current.owner, null, "launch", JSONObject(result.content).optBoolean("ok"), manual = true)
        }
    }

    /**
     * 灵屏 → 物理主屏无缝手交：把当前顶层任务原样搬回 DEFAULT_DISPLAY（不重启应用、不丢状态）。
     *
     * 与 [launchForViewer] 方向相反：这里是「离开隔离环境」的用户显式动作，
     * 因此允许迁移任务；helper 侧用 moveRootTaskToDisplay 完成，失败原样回传错误码。
     */
    fun moveTaskToMainForViewer(context: Context, sessionId: String): AgentModelClient.ToolResult = synchronized(lock) {
        val current = sessions.values.firstOrNull { it.id == sessionId } ?: return@synchronized failure("STALE_VIRTUAL_SCREEN")
        val focused = current.viewer.value.display?.focusedPackage.orEmpty()
        execute(
            context,
            current.owner,
            JSONObject().put("action", "move_task_to_main").put("package", focused),
        ).also { result ->
            recordOperation(
                current.owner,
                null,
                "move_task_to_main",
                JSONObject(result.content).optBoolean("ok"),
                manual = true,
            )
        }
    }

    /** 在 display 内打开 Eta 自带导航页；mode 用 HOME / MENU / APPS。 */
    fun homeForViewer(context: Context, sessionId: String, mode: String): AgentModelClient.ToolResult = synchronized(lock) {
        val current = sessions.values.firstOrNull { it.id == sessionId } ?: return@synchronized failure("STALE_VIRTUAL_SCREEN")
        val action = mode.takeIf { it in setOf("HOME", "MENU", "APPS") } ?: return@synchronized failure("VIRTUAL_ACTION_UNSUPPORTED")
        execute(context, current.owner, JSONObject().put("action", "key").put("button", action))
    }

    /** Probe the Root process while holding the same lock as manual input and other tools. */
    fun withDisplay(
        context: Context,
        owner: String,
        isCancelled: () -> Boolean = { false },
        block: (VirtualDisplayInfo) -> AgentModelClient.ToolResult,
    ): AgentModelClient.ToolResult = synchronized(lock) {
        val probe = execute(context, owner, JSONObject().put("action", "probe"), isCancelled)
        if (!JSONObject(probe.content).optBoolean("ok")) return@synchronized probe
        val info = sessions[owner]?.viewer?.value?.display ?: return@synchronized failure("NO_VIRTUAL_SCREEN")
        block(info.copy(focusedPackage = JSONObject(probe.content).optString("packageName")))
    }

    fun showNodeGesture(info: VirtualDisplayInfo, action: String, x: Int, y: Int, durationMs: Int = 500, endX: Int = x, endY: Int = y) {
        val current = synchronized(lock) { sessions.values.firstOrNull { it.id == info.sessionId } } ?: return
        publishGesture(current, JSONObject().put("action", action).put("x", x).put("y", y)
            .put("x1", x).put("y1", y).put("x2", endX).put("y2", endY).put("durationMs", durationMs))
    }

    private fun publishGesture(current: Session, args: JSONObject) {
        val action = args.optString("action")
        if (action !in setOf("tap", "long_press", "swipe")) return
        val x = args.optInt(if (action == "swipe") "x1" else "x", -1)
        val y = args.optInt(if (action == "swipe") "y1" else "y", -1)
        val endX = if (action == "swipe") args.optInt("x2", -1) else x
        val endY = if (action == "swipe") args.optInt("y2", -1) else y
        if (x !in 0 until current.width || y !in 0 until current.height || endX !in 0 until current.width || endY !in 0 until current.height) return
        current.viewer.update { state -> state.copy(gesture = VirtualScreenGesture(
            gestureIds.incrementAndGet(), current.id, action, x, y, endX, endY,
            args.optInt("durationMs", 500), SystemClock.elapsedRealtime(),
        )) }
        publish(current)
    }

    private fun chooseSession(owner: String? = null): Session? {
        val target = if (owner != null) sessions[owner] else sessions[focusedOwner.orEmpty()]
        return target ?: sessions.values.lastOrNull { !it.closed.get() }
    }

    private fun failure(code: String) = AgentModelClient.ToolResult(
        JSONObject().put("ok", false).put("code", code).toString(), sensitive = true,
    )

    fun closeOwner(owner: String) {
        // execute 可能正持锁读 pipe；取消查找不能排在它后面。
        cancellationTargets[owner]?.close()
    }

    fun revokePermission() {
        // 先推进 epoch/关闭准入，再查取消索引或等待全局锁；不增加相反方向的锁。
        admission.updateAndGet { it.copy(epoch = it.epoch + 1, revokers = it.revokers + 1) }
        try {
            cancellationTargets.values.toList().forEach { it.abortTransport() }
            synchronized(lock) {
                sessions.values.toList().forEach { it.close() }
            }
        } finally {
            // 并发撤销各自退出；直到最后一项结束才允许新的 execute 准入。
            admission.updateAndGet { it.copy(revokers = it.revokers - 1) }
        }
    }

    private fun readResponse(output: BufferedReader, expected: VirtualScreenInputEnvelope? = null): JSONObject {
        repeat(20) {
            val line = output.readLine() ?: error("ROOT_DISPLAY_DISCONNECTED")
            require(line.length <= 2_800_000) { "DISPLAY_OUTPUT_TOO_LARGE" }
            if (line.startsWith("ETA_DISPLAY_RESULT:")) {
                val response = JSONObject(line.removePrefix("ETA_DISPLAY_RESULT:"))
                if (expected == null || VirtualScreenInputProtocol.parseAck(expected, response) != null) return response
            }
        }
        error("DISPLAY_OUTPUT_INVALID")
    }

    private fun bounded(args: JSONObject, name: String, min: Int, max: Int, default: Int): Int {
        if (!args.has(name)) return default
        val value = args.get(name)
        require(
            value is Number && value.toDouble() == value.toInt()
                .toDouble() && value.toInt() in min..max
        ) { "INVALID_DISPLAY_DIMENSIONS" }
        return value.toInt()
    }
}
