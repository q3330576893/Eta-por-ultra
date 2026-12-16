package io.github.mangi.eta.ui.model

/**
 * 长会话流式输出时的历史分页窗口，半开区间 `[startIndex, endIndex)`。
 *
 * 不变式：`0 <= startIndex <= anchorIndex < endIndex <= total`（total > 0 时）。
 *
 * @property startIndex 窗口在完整历史中的起始下标（含）。
 * @property endIndex 窗口的结束下标（不含）。
 * @property total 计算窗口时完整历史的条目总数（已按 `coerceAtLeast(0)` 归一）。
 */
data class HistoryWindow(
    val startIndex: Int,
    val endIndex: Int,
    val total: Int,
)

/**
 * 为流式追加中的长会话计算一个稳定的历史窗口。
 *
 * 锚点规则（anchor 不漂移）：
 * 1. 空历史（total <= 0）返回 `HistoryWindow(0, 0, 0)`。
 * 2. 参数归一：pageSize 至少为 1，visibleCount 至少为 1，anchorIndex 夹在 `[0, total - 1]`。
 * 3. 窗口起点是「包含 anchorIndex 的那一页的页首」：
 *    `startIndex = (anchorIndex / pageSize) * pageSize`。
 *    起点只由 anchorIndex 与 pageSize 决定，与 total 无关，因此流式输出把 total 增大时
 *    startIndex 不会移动，anchorIndex - startIndex（锚点在窗口内的偏移）也不变 —— anchor 不漂移。
 * 4. 窗口长度 span = max(visibleCount, pageSize)，并截断到 total；
 *    `endIndex = min(total, startIndex + span)`。
 * 5. 该公式始终满足 `startIndex >= 0`、`endIndex <= total`、`startIndex <= anchorIndex < endIndex`。
 *    pageSize > total 时首页即整个历史，返回 `[0, total)`。
 */
fun windowFor(total: Int, visibleCount: Int, anchorIndex: Int, pageSize: Int): HistoryWindow {
    val safeTotal = total.coerceAtLeast(0)
    if (safeTotal == 0) return HistoryWindow(0, 0, 0)

    val page = pageSize.coerceAtLeast(1)
    val visible = visibleCount.coerceAtLeast(1)
    val anchor = anchorIndex.coerceIn(0, safeTotal - 1)

    val span = minOf(maxOf(visible.toLong(), page.toLong()), safeTotal.toLong())
    val start = ((anchor.toLong() / page.toLong()) * page.toLong()).toInt()
    val end = minOf(safeTotal.toLong(), start.toLong() + span).toInt()
    return HistoryWindow(startIndex = start, endIndex = end, total = safeTotal)
}
