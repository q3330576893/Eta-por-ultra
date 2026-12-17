package io.github.mangi.eta.ui.model

/**
 * 长对话滚动决策。
 *
 * 流式输出时消息列表不断在底部追加内容，如果用户此时向上翻历史，LibreChat 式的
 * 「自动跟底」会把人拽回底部，读不下去。这里把「该不该加载更早历史」和「该不该跟随
 * 最新内容」抽成纯函数，UI 层只负责把 [HistoryScrollSnapshot] 喂进来再按返回的
 * [HistoryScrollAction] 执行，避免滚动策略散落在各个 `LaunchedEffect` 里。
 */
internal data class HistoryScrollSnapshot(
    val firstVisibleItemIndex: Int,
    val firstVisibleItemScrollOffset: Int,
    val totalItems: Int,
    val isStreaming: Boolean,
    val userScrolledAwayFromBottom: Boolean,
    val loadingEarlier: Boolean,
    val hasMoreEarlier: Boolean,
)

internal enum class HistoryScrollAction {
    NONE,
    LOAD_EARLIER,
    FOLLOW_LATEST,
    KEEP_POSITION,
}

/**
 * 顶部阈值触发加载更早历史。
 *
 * 加载中或没有更多时不再请求；流式输出期间也允许加载，因为这时用户多半正在往回读。
 */
internal fun shouldLoadEarlier(snapshot: HistoryScrollSnapshot, threshold: Int = 3): Boolean {
    if (snapshot.totalItems <= 0) return false
    if (!snapshot.hasMoreEarlier || snapshot.loadingEarlier) return false
    return snapshot.firstVisibleItemIndex <= threshold
}

/**
 * 流式新增内容时是否应该自动跟到底部。
 *
 * 用户主动上翻后一律不跟随，否则会打断阅读；加载更早历史期间同样不跟随，避免与
 * 恢复滚动位置的逻辑打架；空列表没有「底部」可跟。
 */
internal fun shouldFollowLatest(snapshot: HistoryScrollSnapshot): Boolean =
    snapshot.totalItems > 0 &&
        !snapshot.userScrolledAwayFromBottom &&
        !snapshot.loadingEarlier

/**
 * 一次滚动事件的综合决策，优先级：加载更早 > 跟随最新 > 保持位置 > 不动。
 *
 * 顺序不能反：用户已经翻到顶部（`firstVisibleItemIndex <= threshold`）时，他的意图是继续
 * 往上读，此时跟随最新会把他拽回底部；只有不在顶部、又在底部看着流式输出时才跟随。
 */
internal fun resolveHistoryScrollAction(
    snapshot: HistoryScrollSnapshot,
    threshold: Int = 3,
): HistoryScrollAction = when {
    shouldLoadEarlier(snapshot, threshold) -> HistoryScrollAction.LOAD_EARLIER
    snapshot.isStreaming && shouldFollowLatest(snapshot) -> HistoryScrollAction.FOLLOW_LATEST
    snapshot.userScrolledAwayFromBottom -> HistoryScrollAction.KEEP_POSITION
    else -> HistoryScrollAction.NONE
}

/**
 * 上翻阅读时把新到达的消息「压住」：返回 true 表示这一帧不要锚定到底部。
 */
internal fun shouldHoldAnchorWhileReading(snapshot: HistoryScrollSnapshot): Boolean =
    snapshot.userScrolledAwayFromBottom && snapshot.isStreaming
