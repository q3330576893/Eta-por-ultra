package io.github.mangi.eta.ui.markdown.rich

import androidx.compose.runtime.Immutable

/**
 * 图表富块的不可变数据契约（由 [ChartBlockParser] 从 `eta-chart` / `chart` 围栏解析而来）。
 *
 * 独立成文件，避免与其他并行移植的子系统共用 RichBlockModels.kt 时产生冲突；
 * 全部类型为 `internal`，与包内既有 [ImageGridSpec] / [VideoCardSpec] 的可见性一致。
 */
internal enum class ChartKind {
    Bar,
    Line,
    Donut,
}

/** 环形图切片：名称 + 数值 + 可选自定义颜色。 */
@Immutable
internal data class ChartDataPoint(
    val label: String,
    val value: Float,
    val colorHex: String? = null,
)

/** 折线/柱状系列：名称 + 各分组数值 + 可选自定义颜色。 */
@Immutable
internal data class ChartSeries(
    val name: String,
    val values: List<Float>,
    val colorHex: String? = null,
)

/**
 * 一个图表块的完整渲染契约。
 *
 * [labels] 为 X 轴分组名（长度可大于系列长度，绘制侧按 `max(labels, series)` 取点数）；
 * [slices] 仅环形图使用。
 */
@Immutable
internal data class ChartBlockSpec(
    val kind: ChartKind,
    val title: String? = null,
    val subtitle: String? = null,
    val unit: String? = null,
    val labels: List<String> = emptyList(),
    val series: List<ChartSeries> = emptyList(),
    val slices: List<ChartDataPoint> = emptyList(),
)

/**
 * 图表交互状态契约。
 *
 * 参考版的三个图表（折线游标 / 柱状选中分组 / 环形选中扇区）均为卡片内 `remember` 局部状态，
 * 不依赖全局交互宿主；本仓库也不存在参考版的 `RichMarkdownInteraction.kt`。
 * 这里集中声明一个不可变快照模型，供后续需要跨卡片同步选中态时复用，
 * 当前三个图表仍用局部 `remember`，以避免跨消息作用域的状态耦合与无谓重组。
 */
@Immutable
internal data class ChartInteractionState(
    val selectedIndex: Int? = null,
    val visibleSeries: Set<Int> = emptySet(),
)
