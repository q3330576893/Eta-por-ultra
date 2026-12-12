package io.github.mangi.eta.agent.mcp.server

import android.app.NotificationManager
import android.content.Context
import android.view.MotionEvent
import io.github.mangi.eta.core.safeLogType
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 本地 MCP 服务页的触摸留痕：记录页面收到多少次触摸、其中多少次因为来自无障碍注入而被拦下。
 * 拦截本身由界面层决定；这里只计数，供页面提示与自检使用。仅在主线程读写。
 */
internal object McpServerTouchGuard {
    private const val FLAG_IS_ACCESSIBILITY_EVENT = 0x800

    var seen = 0
        private set
    private var blocked = 0

    /** 被拦截次数的可见状态：页面据此提示「本页不接受无障碍注入的点击」。 */
    private val mutableBlocked = MutableStateFlow(0)
    val blockedCount: StateFlow<Int> = mutableBlocked.asStateFlow()

    /** 记录一次触摸；该事件来自无障碍注入时返回 true，由调用方丢弃。 */
    fun onTouch(event: MotionEvent): Boolean = record(isAccessibilityInjected(event.flags))

    /** 只有「无障碍注入」这一位（0x800）算；0x8 是系统手势，0x80000000 是污染标记，都不是。 */
    internal fun isAccessibilityInjected(flags: Int): Boolean = flags and FLAG_IS_ACCESSIBILITY_EVENT != 0

    /** 按调用方判定好的结果登记一次触摸；返回是否属于应丢弃的无障碍注入事件。 */
    internal fun record(injected: Boolean): Boolean {
        seen++
        if (injected) mutableBlocked.value = ++blocked
        return injected
    }

    fun counts(): Pair<Int, Int> = seen to blocked

    internal fun reset() {
        seen = 0
        blocked = 0
        mutableBlocked.value = 0
    }
}

/**
 * 本地 MCP 服务的「服务自检」：把启动链路逐项检查一遍并给出结果与耗时。
 * 真机上出现「点开关没反应」时，用户不用接电脑也能看出卡在哪一步。
 *
 * 结果里只含状态、原因类型与耗时，不含令牌内容。
 */
internal object McpServerSelfCheck {
    enum class StepKey { SETTINGS, TOKEN, ADDRESS, PORT, FOREGROUND, NOTIFICATION, TOUCH }
    enum class Verdict { PASS, FAIL, SKIPPED }

    data class Step(
        val key: StepKey,
        val verdict: Verdict,
        /** 给人看的补充说明（地址数量、失败原因类型、HTTP 状态行等），不含令牌。 */
        val detail: String,
        val durationMs: Long = 0L,
    )

    data class Report(val steps: List<Step>, val events: List<String>) {
        val failed: Boolean get() = steps.any { it.verdict == Verdict.FAIL }
    }

    /** 各项检查的可替换实现，便于单测覆盖成功、失败与超时。 */
    internal data class Probes(
        val settings: () -> McpServerHostSettings,
        val status: () -> EtaMcpServerHost.Status,
        /** 返回令牌是否可用；实现负责超时。 */
        val token: (timeoutMs: Long) -> String?,
        val tokenFailure: () -> String?,
        val lanAddresses: () -> List<String>,
        /** 对本机端口发一个不带令牌的请求，返回 HTTP 状态行；连不上返回 null。 */
        val portStatusLine: (host: String, port: Int, timeoutMs: Int) -> String?,
        val foregroundActive: () -> Boolean,
        val notificationsEnabled: () -> Boolean,
        /** 页面打开以来收到 / 被拦截的触摸次数。 */
        val touches: () -> Pair<Int, Int>,
        val events: () -> List<String>,
        val clock: () -> Long = System::nanoTime,
    )

    fun run(context: Context): Report = run(
        Probes(
            settings = { McpServerHostSettingsRepository.settings.value },
            status = { EtaMcpServerHost.status.value },
            token = { timeoutMs -> McpServerHostSettingsRepository.tokenOrNull(context, timeoutMs) },
            tokenFailure = { McpServerHostSettingsRepository.lastTokenFailure },
            lanAddresses = { EtaMcpServerHost.lanAddresses(context) },
            portStatusLine = { host, port, timeoutMs -> probePort(host, port, timeoutMs) },
            foregroundActive = { McpServerForegroundService.isForegroundActive() },
            notificationsEnabled = {
                context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
            },
            touches = { McpServerTouchGuard.counts() },
            events = { EtaMcpServerHost.recentEvents() },
        ),
    )

    internal fun run(probes: Probes): Report {
        val steps = mutableListOf<Step>()
        val settings = probes.settings()
        val status = probes.status()
        measure(probes, StepKey.SETTINGS) {
            val text = "enabled=${settings.enabled} lan=${settings.lanEnabled} port=${settings.port}"
            Step(
                StepKey.SETTINGS,
                if (settings.enabled == status.running || !settings.enabled || status.error != null || status.starting) {
                    Verdict.PASS
                } else {
                    Verdict.FAIL
                },
                "$text state=${if (status.starting) "starting" else if (status.running) "running" else "stopped"}" +
                    " error=${status.error ?: "-"}",
            )
        }.let(steps::add)

        measure(probes, StepKey.TOKEN) {
            val token = probes.token(TOKEN_PROBE_TIMEOUT_MS)
            Step(
                StepKey.TOKEN,
                if (token != null) Verdict.PASS else Verdict.FAIL,
                if (token != null) "ok (length=${token.length})" else "failed: ${probes.tokenFailure() ?: "unknown"}",
            )
        }.let(steps::add)

        measure(probes, StepKey.ADDRESS) {
            val addresses = probes.lanAddresses()
            Step(
                StepKey.ADDRESS,
                if (settings.lanEnabled && addresses.isEmpty()) Verdict.FAIL else Verdict.PASS,
                if (settings.lanEnabled) "${addresses.size} lan address(es)" else "loopback only",
            )
        }.let(steps::add)

        measure(probes, StepKey.PORT) {
            val port = status.port ?: settings.port
            if (!status.running) {
                Step(StepKey.PORT, Verdict.SKIPPED, "service not running (port $port)")
            } else {
                val line = probes.portStatusLine("127.0.0.1", port, PORT_PROBE_TIMEOUT_MS)
                // 不带令牌的请求应被拒绝（401）：既证明端口通，也证明鉴权在工作
                Step(
                    StepKey.PORT,
                    if (line?.contains(" 401 ") == true) Verdict.PASS else Verdict.FAIL,
                    line ?: "connect failed on port $port",
                )
            }
        }.let(steps::add)

        measure(probes, StepKey.FOREGROUND) {
            val active = probes.foregroundActive()
            Step(
                StepKey.FOREGROUND,
                when {
                    !settings.enabled -> Verdict.SKIPPED
                    active -> Verdict.PASS
                    else -> Verdict.FAIL
                },
                if (active) "foreground notification active" else "not in foreground",
            )
        }.let(steps::add)

        measure(probes, StepKey.NOTIFICATION) {
            val enabled = probes.notificationsEnabled()
            Step(
                StepKey.NOTIFICATION,
                if (enabled) Verdict.PASS else Verdict.FAIL,
                if (enabled) "enabled" else "disabled (sensitive calls will be rejected)",
            )
        }.let(steps::add)

        measure(probes, StepKey.TOUCH) {
            val (seen, blocked) = probes.touches()
            Step(
                StepKey.TOUCH,
                if (seen > 0 && blocked == seen) Verdict.FAIL else Verdict.PASS,
                "seen=$seen blocked=$blocked",
            )
        }.let(steps::add)
        return Report(steps, probes.events())
    }

    private inline fun measure(probes: Probes, key: StepKey, block: () -> Step): Step {
        val startedAt = probes.clock()
        val step = try {
            block()
        } catch (failure: Throwable) {
            Step(key, Verdict.FAIL, "check crashed: ${failure.safeLogType()}", 0L)
        }
        return step.copy(durationMs = (probes.clock() - startedAt) / 1_000_000L)
    }

    /** 对本机监听口发一个不带令牌的 POST，读回状态行；任何异常都返回 null。 */
    private fun probePort(host: String, port: Int, timeoutMs: Int): String? = try {
        Socket().use { socket ->
            socket.soTimeout = timeoutMs
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            socket.getOutputStream().apply {
                write(
                    ("POST /mcp HTTP/1.1\r\nHost: $host:$port\r\nContent-Type: application/json\r\n" +
                        "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1),
                )
                flush()
            }
            socket.getInputStream().bufferedReader(Charsets.ISO_8859_1).readLine()
        }
    } catch (_: IOException) {
        null
    }

    private const val TOKEN_PROBE_TIMEOUT_MS = 3_000L
    private const val PORT_PROBE_TIMEOUT_MS = 1_500
}
