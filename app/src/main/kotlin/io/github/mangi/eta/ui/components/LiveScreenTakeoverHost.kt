package io.github.mangi.eta.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import kotlin.math.roundToInt

/**
 * 聊天页「实时观看 / 接管灵屏」的宿主逻辑层。
 *
 * 与 [LiveScreenTakeoverPanel] 的分工：
 * - 本文件只做纯判定（何时显示、显示成什么状态）与一处宿主接线，不持有 Compose 状态；
 * - 面板本身只负责外观与点击语义，不读会话状态，标题/提示/是否接管都由调用方传入；
 * - 「灵屏是否活跃」的真实入口是 `VirtualScreenSession.isActive()` 与
 *   `VirtualScreenSession.isActive(owner)`，位于
 *   `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenSession.kt:474`（无参）
 *   与同文件 `:478`（按 owner）。二者都要求会话未关闭且 helper 进程仍存活；
 *   调用方取其结果作为 [LiveScreenTakeoverPolicy.resolve] 的 `sessionActive` 入参。
 */

/**
 * 聊天内灵屏面板的一次解析结果。
 *
 * @property visible 是否在聊天列里显示面板；false 时宿主直接渲染原聊天内容，不留空位。
 * @property active 当前是否处于「接管中」，由 `sessionActive && !userCollapsed` 决定；
 *   它只描述会话与用户收起状态，不随 `available` 变化，因此 `visible == false` 时仍可能为 true。
 * @property placement 面板停靠位置，始终由窗口宽高经 [resolveLiveScreenPlacement] 求出。
 * @property title 面板标题，原样透传给 [LiveScreenTakeoverPanel]。
 * @property hint 面板提示文案：`streaming` 时取出帧提示，否则取空闲提示。
 */
internal data class LiveScreenTakeoverState(
    val visible: Boolean,
    val active: Boolean,
    val placement: LiveScreenTakeoverPlacement,
    val title: String,
    val hint: String,
)

/**
 * 面板的三个点击回落动作。
 *
 * 与状态分开建一个 CompositionLocal，是因为底部输入区由 [AgentChatScaffold] 再往下拆了两层，
 * 逐层透传四个参数会把 `AgentChatBody` 的签名撑得更长；状态与动作都只由 `AgentChatBody`
 * 一处提供，底部条只读，不存在跨页面共享的问题。
 */
internal data class LiveScreenTakeoverActions(
    val request: () -> Unit = {},
    val returnToChat: () -> Unit = {},
    val collapse: () -> Unit = {},
)

/** 当前聊天页的灵屏接管面板状态；没有人提供时保持不可见，底部条照常渲染。 */
internal val LocalLiveScreenTakeoverState = staticCompositionLocalOf {
    LiveScreenTakeoverState(
        visible = false,
        active = false,
        placement = LiveScreenTakeoverPlacement.PHONE_ABOVE_INPUT,
        title = "",
        hint = "",
    )
}

/** 当前聊天页的面板动作；默认全是空动作，避免未接线时出现可点但无效的入口。 */
internal val LocalLiveScreenTakeoverActions = staticCompositionLocalOf { LiveScreenTakeoverActions() }

/**
 * 「何时显示、显示成什么状态」的唯一判定入口；纯函数，不碰 Android / 会话单例。
 *
 * 规则（与 [LiveScreenTakeoverHost] 的渲染契约一一对应）：
 * 1. `available == false` 或 `userCollapsed == true` → `visible = false`：宿主不占位，直接渲染聊天内容。
 * 2. 其余情况 `visible = true`：只要灵屏功能可用且用户没有收起，就把面板挂上；
 *    注意「会话此刻是否活跃」不影响 `visible`，没有活跃会话时面板正好是「点击进入接管」的入口。
 * 3. `active = sessionActive && !userCollapsed`：表示当前处于接管中；接管中面板顶部浮出「返回对话」，
 *    否则整块可点去请求接管。
 * 4. `placement = resolveLiveScreenPlacement(screenWidthDp, screenHeightDp)`：
 *    宽 ≥ [LIVE_SCREEN_TABLET_MIN_WIDTH_DP] 走右侧分栏，否则贴输入框；与是否显示无关，总是给出确定值。
 * 5. `streaming` 只切换 `hint` 文案（`streamingHint` / `idleHint`），不参与 `visible` / `active` 判定：
 *    有没有实时画面都由同一块面板承载。
 * 6. `title` 原样透传，便于调用方按会话/设备替换文案，也避免新增资源键。
 */
internal object LiveScreenTakeoverPolicy {
    /**
     * 解析一次面板状态；入参都是调用方算好的快照值，函数本身无副作用。
     *
     * @param available 灵屏功能当前是否可用（开关、Root、设备能力等由调用方汇总）。
     * @param sessionActive 当前会话的灵屏是否活跃，通常取 `VirtualScreenSession.isActive(owner)`。
     * @param userCollapsed 用户是否手动收起了聊天内预览。
     * @param screenWidthDp 聊天窗口宽度（dp），可带小数，内部四舍五入后交给 [resolveLiveScreenPlacement]。
     * @param screenHeightDp 聊天窗口高度（dp），可带小数，目前只作为 [resolveLiveScreenPlacement] 的完整尺寸入参。
     * @param streaming 当前是否有实时画面在出帧，只影响提示文案。
     * @param title 面板标题。
     * @param streamingHint 有实时画面时的提示文案。
     * @param idleHint 没有实时画面时的提示文案。
     */
    fun resolve(
        available: Boolean,
        sessionActive: Boolean,
        userCollapsed: Boolean,
        screenWidthDp: Float,
        screenHeightDp: Float,
        streaming: Boolean,
        title: String,
        streamingHint: String,
        idleHint: String,
    ): LiveScreenTakeoverState = LiveScreenTakeoverState(
        visible = available && !userCollapsed,
        active = sessionActive && !userCollapsed,
        placement = resolveLiveScreenPlacement(
            screenWidthDp = screenWidthDp.roundToInt(),
            screenHeightDp = screenHeightDp.roundToInt(),
        ),
        title = title,
        hint = if (streaming) streamingHint else idleHint,
    )
}

/**
 * 聊天内灵屏面板的宿主层：按 [state] 决定「不显示」还是「显示为面板」。
 *
 * - `state.visible == false`：直接渲染 [content]，不加容器、不留空位；
 * - `state.visible == true`：把 [content] 作为 [LiveScreenTakeoverPanel] 的画面内容，
 *   由面板负责尺寸、圆角、整块点击与「返回对话」浮层。
 *
 * 这里不读会话状态、不做 IPC 接线：`visible` / `active` / 文案全部来自 [LiveScreenTakeoverPolicy]。
 */
@Composable
internal fun LiveScreenTakeoverHost(
    state: LiveScreenTakeoverState,
    onRequestTakeover: () -> Unit,
    onReturnToChat: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!state.visible) {
        content()
        return
    }
    LiveScreenTakeoverPanel(
        placement = state.placement,
        active = state.active,
        title = state.title,
        hint = state.hint,
        onRequestTakeover = onRequestTakeover,
        onReturnToChat = onReturnToChat,
        modifier = modifier,
    ) {
        content()
    }
}
