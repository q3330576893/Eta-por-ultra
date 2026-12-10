package io.github.mangi.eta.ui.markdown.rich

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

/**
 * Mermaid 图表的图类型。
 *
 * 与 Eta Flat 保持一致：识别不了的图一律落到 [Unknown]，由 UI 侧回落成通用「图表」文案，
 * 绝不因为语言不认识而丢弃用户内容。
 */
internal enum class MermaidDiagramKind {
    Flowchart,
    Sequence,
    ClassDiagram,
    StateDiagram,
    ErDiagram,
    Gantt,
    Pie,
    Mindmap,
    Unknown,
}

/**
 * 一段 Mermaid 围栏代码的解析结果。
 *
 * - [code] 是**逐字符保留**的原始图代码（只做首尾 trim），直接喂给离线引擎；
 * - [direction] / [theme] 只是给 UI 用的元信息，取不到就是 null，不影响渲染；
 * - [nodeCountHint] 是语句行数提示，用于卡片概览文案，不做严格图论统计；
 * - [raw] 标记「解析期发生异常，按原样透传」，此时 [kind] 恒为 [MermaidDiagramKind.Unknown]。
 */
@Immutable
internal data class MermaidBlockSpec(
    val code: String,
    val kind: MermaidDiagramKind = MermaidDiagramKind.Unknown,
    val title: String? = null,
    val direction: String? = null,
    val theme: String? = null,
    val nodeCountHint: Int = 0,
    val raw: Boolean = false,
)

/**
 * 代码词法高亮色板：后台线程生成 `AnnotatedString` 时直接取用 [forTheme]，
 * 组合期也可通过 [rememberCodeHighlightPalette] 获取完全一致的配色。
 */
@Immutable
internal data class CodeHighlightPalette(
    val plain: Color,
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val type: Color,
    val function: Color,
    val annotation: Color,
    val punctuation: Color,
) {
    companion object {
        fun forTheme(isDark: Boolean): CodeHighlightPalette = if (isDark) {
            CodeHighlightPalette(
                plain = Color(0xFFE5E7EB),
                keyword = Color(0xFFC084FC),
                string = Color(0xFF86EFAC),
                comment = Color(0xFF7B8494),
                number = Color(0xFFFCA5A5),
                type = Color(0xFF93C5FD),
                function = Color(0xFF67E8F9),
                annotation = Color(0xFFFCD34D),
                punctuation = Color(0xFF9CA3AF),
            )
        } else {
            CodeHighlightPalette(
                plain = Color(0xFF1F2937),
                keyword = Color(0xFF7C3AED),
                string = Color(0xFF047857),
                comment = Color(0xFF6B7280),
                number = Color(0xFFB91C1C),
                type = Color(0xFF1D4ED8),
                function = Color(0xFF0E7490),
                annotation = Color(0xFFB45309),
                punctuation = Color(0xFF4B5563),
            )
        }
    }
}

@Composable
internal fun rememberCodeHighlightPalette(isDark: Boolean): CodeHighlightPalette =
    remember(isDark) { CodeHighlightPalette.forTheme(isDark) }
