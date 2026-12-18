package io.github.mangi.eta.agent.browser

import java.util.Locale

/**
 * 浏览器实时画面（Browser Use live view）的纯逻辑骨架。
 *
 * 上游 v4.0.2 的对应物是 `BrowserLiveSurfaceHost` / `BrowserFrameBridge` /
 * `BrowserTelemetryState`：宿主负责 WebView、帧通道和渲染，本文件只留可单测的状态机部分。
 * 这里没有任何 Android / 协程 / 定时器依赖——输入事件、输出新状态，先把规则在 JVM 上钉死，
 * 再让真正的画面容器接进来。
 *
 * 与 [AgentBrowserSession] 的约定：
 * - 事件里的动作名就是 `SUPPORTED_ACTIONS` 里的 action 字符串（`navigate`、`click`、
 *   `snapshot` …）。本层不再维护第二份 action 清单，避免两处枚举漂移。
 * - 失败文案与结果信封里的 `message` 同源：session 的 `failureResult` 已把它翻成中文，
 *   这里只保存原文，不重新造句。
 * - 标题来自 `WebChromeClient.onReceivedTitle`；事件集里没有 TitleChanged，
 *   宿主拿到标题时用 `copy(title = …)` 更新，reducer 不猜标题。
 * - 抓帧字节数的语义与 [BrowserImage.bytes] 一致（编码后的图片大小）。
 */

/**
 * 实时画面当前处在哪个阶段。取值刻意少而互斥，宿主可以直接按它选占位文案。
 */
internal enum class BrowserLivePhase {
    /** 没有页面，或画面已关闭。 */
    IDLE,

    /** 正在导航到新地址/历史记录，还没有可展示的页面。 */
    NAVIGATING,

    /** 页面已就绪，正在持续出帧。 */
    CAPTURING,

    /** Agent 正在执行会改变页面的动作（click / type / scroll / snapshot …）。 */
    ACTING,

    /** 正在等网页条件（wait_for_selector）或动作后的页面稳定。 */
    WAITING,

    /** 最近一次动作或抓帧失败；原因在 [BrowserLiveSurfaceState.lastError]。 */
    FAILED,
}

/**
 * 实时画面的一份不可变快照。
 *
 * 字段与 session 侧状态一一对应：`url`/`title` 取自 [BrowserSessionSnapshot]，
 * `lastError` 取自同一个 `error`（失败文案），`frameCount` 是本次画面会话的累计帧数。
 */
internal data class BrowserLiveSurfaceState(
    val phase: BrowserLivePhase,
    val title: String,
    val url: String,
    val lastAction: String?,
    val lastError: String?,
    val frameCount: Long,
    val updatedAtEpochMs: Long,
) {
    /**
     * 界面标题：空标题回退 [FALLBACK_TITLE]。
     *
     * 兜底放在读侧而不是写侧，这样原始 `title` 始终是上游原值（空就是空），
     * 测试和日志能看出“页面确实还没有标题”，不会被占位文案污染。
     */
    val displayTitle: String get() = title.trim().ifBlank { FALLBACK_TITLE }

    /** 是否已经有可展示的页面。只看 URL，不依赖 WebView 是否还活着。 */
    val hasPage: Boolean get() = url.isNotBlank()

    companion object {
        /** 还没有标题时的占位文案，与浏览器页自己的空态叫法保持一致。 */
        const val FALLBACK_TITLE: String = "浏览器"

        /** 初始态与关闭后的状态：一切归零。 */
        fun idle(): BrowserLiveSurfaceState = BrowserLiveSurfaceState(
            phase = BrowserLivePhase.IDLE,
            title = FALLBACK_TITLE,
            url = "",
            lastAction = null,
            lastError = null,
            frameCount = 0L,
            updatedAtEpochMs = 0L,
        )
    }
}

/**
 * 实时画面能收到的全部事件，由宿主在对应回调里发出：
 *
 * - `WebViewClient.onPageStarted` / `doUpdateVisitedHistory`（主框架换文档）→ [NavigationStarted]
 * - 帧通道拿到一帧 → [FrameCaptured]
 * - `AgentBrowserSession.executeInternal` 的动作前后 → [ActionStarted] / [ActionFinished]
 * - 绘制/编码失败、帧通道断开 → [CaptureFailed]
 * - `reset`、`onRenderProcessGone`、用户关掉浏览器页 → [Closed]
 */
internal sealed interface BrowserLiveEvent {
    /** 主框架开始导航。[url] 是目标地址，允许空串（上游拿不到 URL 时不猜）。 */
    data class NavigationStarted(val url: String) : BrowserLiveEvent

    /**
     * 一帧画面已经拿到。
     *
     * [byteSize] 是编码后的图片字节数（同 [BrowserImage.bytes]），`<= 0` 视为没有画面；
     * [atEpochMs] 由宿主用一个固定时钟打点（`System.currentTimeMillis()` 或
     * `SystemClock.elapsedRealtime()` 二选一，不要混用，否则时间戳会倒退）。
     */
    data class FrameCaptured(val byteSize: Int, val atEpochMs: Long) : BrowserLiveEvent

    /** 动作开始。[name] 取 `SUPPORTED_ACTIONS` 的 action 名。 */
    data class ActionStarted(val name: String) : BrowserLiveEvent

    /**
     * 动作结束。
     *
     * [failed] 对应结果信封的 `ok == false`，[message] 对应信封的 `message`
     * （`ActionFinished` 成功时通常是 null）。
     */
    data class ActionFinished(
        val name: String,
        val failed: Boolean,
        val message: String? = null,
    ) : BrowserLiveEvent

    /** 抓帧失败。[message] 是给用户看的中文原因，空串按“没有原因”处理。 */
    data class CaptureFailed(val message: String) : BrowserLiveEvent

    /** 画面关闭：WebView 销毁、会话重置、渲染进程退出。 */
    data object Closed : BrowserLiveEvent
}

/**
 * 事件 → 新状态的唯一入口。
 *
 * 纯函数：同样的 (state, event) 永远得到同样的结果，不读时钟、不读全局、不抛异常。
 */
internal object BrowserLiveSurfaceReducer {

    /**
     * 归约一条事件。
     *
     * 字段规则（按字段对账，比按事件更好查）：
     * - `url`：只有 [BrowserLiveEvent.NavigationStarted] 替换它，其余事件一律保留。
     *   页面内滚动、`doUpdateVisitedHistory` 里的 hash 变化不该改写地址栏语义。
     * - `title`：本层从不写。没有标题事件时维护旧标题，空标题由
     *   [BrowserLiveSurfaceState.displayTitle] 兜底成「浏览器」。
     * - `frameCount`：只有 [BrowserLiveEvent.FrameCaptured] 且 `byteSize > 0` 时加一；
     *   [BrowserLiveEvent.Closed] 归零。导航**不**清零——它是这个画面会话的累计帧数，
     *   换页后继续累加，关闭才重置。
     * - `updatedAtEpochMs`：只有带时间戳的 [BrowserLiveEvent.FrameCaptured] 刷新，
     *   其余事件保持原值。reducer 不读系统时钟，测试才能确定性断言时间戳。
     * - `lastAction`：`ActionStarted` / `ActionFinished` 写入 trim 后的动作名
     *   （空名字记 null）；`Closed` 清空。
     * - `lastError`：`ActionFinished(failed = true)` 与 `CaptureFailed` 写入 trim 后的
     *   message，空白按“没有错误”记 null；`ActionStarted`、成功的 `ActionFinished`、
     *   `NavigationStarted` 清空——新动作/新导航意味着上一次失败已经翻篇。
     * - `phase`：按下面的优先级决定。
     *
     * 阶段规则：
     * - `ActionStarted("wait_for_selector")` → [BrowserLivePhase.WAITING]；
     *   其余动作 → [BrowserLivePhase.ACTING]。
     * - `ActionFinished(failed = true)` → [BrowserLivePhase.FAILED]，否则回 [BrowserLivePhase.IDLE]
     *   （动作结束、页面可交互）。
     * - `NavigationStarted` → [BrowserLivePhase.NAVIGATING]（同时清掉上一次错误）。
     * - `FrameCaptured` → 当前是 IDLE / NAVIGATING / CAPTURING 时进入 [BrowserLivePhase.CAPTURING]；
     *   ACTING / WAITING / FAILED 保持原阶段。理由：动作、等待、报错是 Agent 侧的语义，
     *   优先级高于“画面在刷新”；而 NAVIGATING 没有对应的完成事件（事件集里没有
     *   NavigationFinished / PageReady），若帧顶不掉它，[BrowserLivePhase.CAPTURING]
     *   在真实时序里永远到不了。
     * - `CaptureFailed` → [BrowserLivePhase.FAILED]。
     * - `Closed` → 整份 [BrowserLiveSurfaceState.idle]。
     *
     * 事件不做配对校验（`ActionFinished` 不核对 `lastAction`）：session 的动作可能被
     * interrupt / 超时打断，严格配对会把界面永久卡在 ACTING。
     */
    fun reduce(state: BrowserLiveSurfaceState, event: BrowserLiveEvent): BrowserLiveSurfaceState =
        when (event) {
            is BrowserLiveEvent.NavigationStarted -> state.copy(
                phase = BrowserLivePhase.NAVIGATING,
                url = event.url.trim(),
                lastError = null,
            )

            is BrowserLiveEvent.FrameCaptured -> onFrameCaptured(state, event)

            is BrowserLiveEvent.ActionStarted -> state.copy(
                phase = if (event.name.trim().lowercase(Locale.ROOT) == WAIT_ACTION) {
                    BrowserLivePhase.WAITING
                } else {
                    BrowserLivePhase.ACTING
                },
                lastAction = event.name.trim().ifEmpty { null },
                lastError = null,
            )

            is BrowserLiveEvent.ActionFinished -> state.copy(
                phase = if (event.failed) BrowserLivePhase.FAILED else BrowserLivePhase.IDLE,
                lastAction = event.name.trim().ifEmpty { null },
                lastError = if (event.failed) cleanMessage(event.message) else null,
            )

            is BrowserLiveEvent.CaptureFailed -> state.copy(
                phase = BrowserLivePhase.FAILED,
                lastError = cleanMessage(event.message),
            )

            BrowserLiveEvent.Closed -> BrowserLiveSurfaceState.idle()
        }

    private fun onFrameCaptured(
        state: BrowserLiveSurfaceState,
        event: BrowserLiveEvent.FrameCaptured,
    ): BrowserLiveSurfaceState {
        // 空帧（编码失败/占位帧）不算画面：不推进计数，也不刷新“最后更新时间”。
        if (event.byteSize <= 0) return state
        val phase = when (state.phase) {
            // 动作、等待、报错是 Agent 侧语义，优先级高于“画面在刷新”。
            BrowserLivePhase.ACTING, BrowserLivePhase.WAITING, BrowserLivePhase.FAILED -> state.phase

            // 其余阶段一旦出帧就说明画面真的在跑：IDLE 是关闭后重开，
            // NAVIGATING 没有 NavigationFinished 可等，只能由这一帧接管。
            BrowserLivePhase.IDLE,
            BrowserLivePhase.NAVIGATING,
            BrowserLivePhase.CAPTURING,
            -> BrowserLivePhase.CAPTURING
        }
        return state.copy(
            phase = phase,
            frameCount = state.frameCount + 1L,
            updatedAtEpochMs = event.atEpochMs,
        )
    }

    private fun cleanMessage(message: String?): String? =
        message?.trim()?.ifEmpty { null }

    /** 只等网页条件、不产生副作用的动作，界面上更接近“等待”而不是“操作中”。 */
    private const val WAIT_ACTION: String = "wait_for_selector"
}

/**
 * 一行诊断文本，给日志和“画面为什么不动”的排查用。
 *
 * 形如 `ACTING · frames=12 · action=click · error=网页元素操作失败`：
 * 阶段与帧数恒在（0 也是有效值），动作和错误为空时整段不出现，
 * 不会留下 `action=null` / `error=` 这类噪声。
 */
internal object BrowserLiveTelemetry {
    private const val SEPARATOR: String = " · "

    fun summarize(state: BrowserLiveSurfaceState): String {
        val parts = ArrayList<String>(4)
        parts += state.phase.name
        parts += "frames=${state.frameCount}"
        state.lastAction?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += "action=$it" }
        state.lastError?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += "error=$it" }
        return parts.joinToString(SEPARATOR)
    }
}
