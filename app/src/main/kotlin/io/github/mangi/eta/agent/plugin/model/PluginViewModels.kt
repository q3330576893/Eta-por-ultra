package io.github.mangi.eta.agent.plugin.model

import androidx.compose.runtime.Immutable

/**
 * 声明式原生插件视图节点树（@Immutable）。
 *
 * 图表与任务进度的规格类型定义在本文件末尾的兼容层中：
 * 目标仓库的 `ui.markdown.rich.RichBlockModels` 尚未包含 `ChartBlockSpec` 与
 * `TaskStatusSpec` 家族，因此在同包内提供签名一致的最小定义，等渲染层移植后可无缝替换。
 */
internal enum class PluginTone {
    NORMAL,
    MUTED,
    GOOD,
    WARN,
    BAD,
    INFO;

    companion object {
        fun parse(raw: String?): PluginTone = when (raw?.trim()?.lowercase()) {
            "muted", "secondary" -> MUTED
            "good", "success", "positive" -> GOOD
            "warn", "warning", "caution" -> WARN
            "bad", "danger", "error", "negative" -> BAD
            "info", "note" -> INFO
            else -> NORMAL
        }
    }
}

@Immutable
internal sealed interface PluginViewNode {
    @Immutable
    data class Column(
        val title: String? = null,
        val gapDp: Int = 10,
        val paddingDp: Int = 0,
        val children: List<PluginViewNode> = emptyList(),
    ) : PluginViewNode

    @Immutable
    data class Row(
        val gapDp: Int = 8,
        val children: List<PluginViewNode> = emptyList(),
    ) : PluginViewNode

    @Immutable
    data class Text(
        val text: String,
        val sizeSp: Int = 14,
        val bold: Boolean = false,
        val tone: PluginTone = PluginTone.NORMAL,
    ) : PluginViewNode

    @Immutable
    data class Metric(
        val label: String,
        val value: String,
        val caption: String? = null,
        val tone: PluginTone = PluginTone.NORMAL,
    ) : PluginViewNode

    @Immutable
    data class KeyValueItem(
        val label: String,
        val value: String,
        val tone: PluginTone = PluginTone.NORMAL,
    )

    @Immutable
    data class KeyValue(
        val items: List<KeyValueItem>,
    ) : PluginViewNode

    @Immutable
    data class Progress(
        val label: String? = null,
        val value: Float,
        val max: Float = 100f,
        val caption: String? = null,
        val tone: PluginTone = PluginTone.INFO,
    ) : PluginViewNode

    @Immutable
    data class Callout(
        val text: String,
        val tone: PluginTone = PluginTone.INFO,
    ) : PluginViewNode

    @Immutable
    data class ListRowItem(
        val title: String,
        val subtitle: String? = null,
        val trailing: String? = null,
        val tone: PluginTone = PluginTone.NORMAL,
        val action: String? = null,
    )

    @Immutable
    data class ListBlock(
        val items: List<ListRowItem>,
    ) : PluginViewNode

    @Immutable
    data class Table(
        val columns: List<String>,
        val rows: List<List<String>>,
    ) : PluginViewNode

    @Immutable
    data class Chart(
        val spec: ChartBlockSpec,
    ) : PluginViewNode

    @Immutable
    data class Steps(
        val spec: TaskStatusSpec,
    ) : PluginViewNode

    @Immutable
    data class ButtonItem(
        val text: String,
        val action: String,
        val primary: Boolean = false,
    )

    @Immutable
    data class Button(
        val text: String,
        val action: String,
        val primary: Boolean = false,
    ) : PluginViewNode

    @Immutable
    data class Actions(
        val items: List<ButtonItem>,
    ) : PluginViewNode

    @Immutable
    data class Slider(
        val label: String? = null,
        val min: Float,
        val max: Float,
        val step: Float,
        val value: Float,
        val suffix: String = "",
        val action: String,
    ) : PluginViewNode

    @Immutable
    data class Switch(
        val label: String,
        val detail: String? = null,
        val checked: Boolean,
        val action: String,
    ) : PluginViewNode

    @Immutable
    data class OptionEntry(
        val label: String,
        val value: String,
        val description: String? = null,
    )

    @Immutable
    data class Options(
        val action: String,
        val multi: Boolean = false,
        val selected: List<String> = emptyList(),
        val options: List<OptionEntry>,
    ) : PluginViewNode

    @Immutable
    data class TextInput(
        val label: String,
        val value: String = "",
        val placeholder: String = "",
        val submitLabel: String = "确认",
        val action: String,
    ) : PluginViewNode

    @Immutable
    data class Image(
        val src: String,
        val heightDp: Int = 180,
        val generation: Int = 0,
        val caption: String? = null,
    ) : PluginViewNode

    @Immutable
    data object Divider : PluginViewNode

    @Immutable
    data class Spacer(val sizeDp: Int = 8) : PluginViewNode

    @Immutable
    data class Fallback(val message: String) : PluginViewNode
}

@Immutable
internal data class PluginViewDocument(
    val root: PluginViewNode,
    val title: String? = null,
    val truncated: Boolean = false,
    val warnings: List<String> = emptyList(),
)

// ---------------------------------------------------------------------------
// 兼容层：图表 / 任务进度规格的最小本地定义
//
// 上游把这两个家族放在 `io.github.mangi.eta.ui.markdown.rich`，由 EtaBarChart /
// EtaLineChart / EtaDonutChart / EtaTaskStatusCard 消费。目标仓库目前没有这些类型与渲染器，
// 为了不越界修改 `ui/markdown/rich/RichBlockModels.kt`，此处按上游同名字段签名给出最小定义。
// 后续移植渲染层时，只需把引用切回 ui.markdown.rich 即可。
// ---------------------------------------------------------------------------

internal enum class ChartKind {
    Bar,
    Line,
    Donut,
}

@Immutable
internal data class ChartDataPoint(
    val label: String,
    val value: Float,
    val colorHex: String? = null,
)

@Immutable
internal data class ChartSeries(
    val name: String,
    val values: List<Float>,
    val colorHex: String? = null,
)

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

internal enum class TaskStepState {
    Pending,
    Running,
    Completed,
    Failed,
}

@Immutable
internal data class TaskStepSpec(
    val title: String,
    val detail: String? = null,
    val state: TaskStepState = TaskStepState.Pending,
)

@Immutable
internal data class TaskStatusSpec(
    val title: String,
    val summary: String? = null,
    val status: TaskStepState = TaskStepState.Running,
    val progress: Float? = null,
    val steps: List<TaskStepSpec> = emptyList(),
)
