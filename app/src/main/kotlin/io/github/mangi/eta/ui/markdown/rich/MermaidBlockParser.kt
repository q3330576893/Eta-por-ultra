package io.github.mangi.eta.ui.markdown.rich

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Mermaid 围栏解析器（纯 Kotlin，无 Android 依赖，可在 JVM 单测里直接跑）。
 *
 * 设计约束：
 * 1. **绝不丢内容**：无法识别的一律回落 [MermaidDiagramKind.Unknown]，[MermaidBlockSpec.code]
 *    逐字符保留原文（只 trim 首尾），保证喂给离线引擎的代码与用户书写一致；
 * 2. **绝不抛异常**：任何解析分支都包在 `runCatching` 里，异常输入返回 `raw = true` 的透传结果；
 * 3. 只做轻量元信息抽取（kind / direction / theme / title / 行数提示），不做图论校验。
 */
internal object MermaidBlockParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val FENCE_OPEN = Regex("^```+[ \\t]*([A-Za-z0-9_+.#-]*)[ \\t]*$", RegexOption.MULTILINE)
    private val FENCE_CLOSE = Regex("^```+[ \\t]*$", RegexOption.MULTILINE)
    private val INIT_DIRECTIVE = Regex("%%\\{[ \\t]*init[ \\t]*:", RegexOption.IGNORE_CASE)
    private val THEME_PATTERN = Regex("[\"']?theme[\"']?[ \\t]*[:=][ \\t]*[\"']?([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE)
    private val DIRECTION_PATTERN = Regex("^[ \\t]*direction[ \\t]+([A-Za-z]{2})[ \\t]*$", RegexOption.IGNORE_CASE)
    private val GRAPH_DIRECTION = Regex("^[ \\t]*(?:flowchart|graph)[ \\t]+([A-Za-z]{2})\\b", RegexOption.IGNORE_CASE)
    private val TITLE_LINE = Regex("^[ \\t]*title[ \\t]+(.+)$", RegexOption.IGNORE_CASE)
    private val FRONT_MATTER_TITLE = Regex("^[ \\t]*title[ \\t]*:[ \\t]*(.+)$", RegexOption.IGNORE_CASE)
    private val ALT_TEXT_PREFIX = Regex("^[ \\t]*alt[ \\t]*text[ \\t]*:[ \\t]*", RegexOption.IGNORE_CASE)

    private val VALID_DIRECTIONS = setOf("LR", "RL", "TB", "TD", "BT")

    /** 是否 Mermaid 围栏语言标记（供中央接线复用，避免各处分叉判断）。 */
    fun isMermaidFence(language: String?): Boolean =
        normalizeLanguage(language) == "mermaid" || normalizeLanguage(language) == "mmd"

    private fun normalizeLanguage(language: String?): String =
        language?.trim()?.lowercase()?.substringBefore(' ')?.substringBefore(',')?.trim().orEmpty()

    /**
     * 解析一段 Mermaid 围栏正文。
     *
     * 支持三种输入形态：
     * - 裸图代码（最常见）：`flowchart LR ...`
     * - 带围栏的整段：首行 ```` ```mermaid ````、末行 ```` ``` ````
     * - JSON 包装：`{"code": "...", "direction": "LR", "theme": "dark", "title": "..."}`
     *
     * @return 永不返回 null；异常输入返回 `MermaidBlockSpec(code = 原文, raw = true)`。
     */
    fun parseMermaid(rawBody: String): MermaidBlockSpec {
        val fallback = MermaidBlockSpec(
            code = rawBody.trim(),
            kind = MermaidDiagramKind.Unknown,
            raw = true,
        )
        return runCatching { parseInternal(rawBody) }.getOrElse { fallback }
    }

    private fun parseInternal(rawBody: String): MermaidBlockSpec {
        val stripped = stripFences(rawBody.trim())
        if (stripped.isEmpty()) {
            return MermaidBlockSpec(code = "", kind = MermaidDiagramKind.Unknown, raw = true)
        }

        // JSON 包装：只有整体是一个 JSON 对象时才尝试，避免误吞 `{}` 节点语法。
        val jsonSpec = if (stripped.startsWith("{") && stripped.endsWith("}")) {
            parseJsonWrapper(stripped)
        } else {
            null
        }
        if (jsonSpec != null) return jsonSpec

        val code = stripped
        val lines = code.lineSequence()
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }
            .toList()

        var title: String? = null
        var direction: String? = null
        var theme: String? = null
        var firstDirective: String? = null
        var statementCount = 0
        var inFrontMatter = false

        for (line in lines) {
            val trimmed = line.trim()
            when {
                // YAML front matter（`---` 包裹的元数据块）只用于取 title，不计入语句。
                trimmed == "---" -> {
                    inFrontMatter = !inFrontMatter
                    continue
                }

                inFrontMatter -> {
                    if (title == null) {
                        FRONT_MATTER_TITLE.find(trimmed)?.let {
                            title = it.groupValues[1].trim().takeIf(String::isNotEmpty)
                        }
                    }
                    continue
                }

                // 注释行：`%%{init: ...}%%` 是配置指令，必须保留在 code 里，且从中抽 theme。
                trimmed.startsWith("%%") -> {
                    if (INIT_DIRECTIVE.containsMatchIn(trimmed) && theme == null) {
                        theme = THEME_PATTERN.find(trimmed)?.groupValues?.get(1)
                    }
                    continue
                }

                ALT_TEXT_PREFIX.containsMatchIn(trimmed) -> continue
            }

            if (theme == null) {
                theme = THEME_PATTERN.find(trimmed)?.groupValues?.get(1)
            }

            if (firstDirective == null) {
                firstDirective = trimmed
            } else {
                statementCount += 1
            }

            if (direction == null) {
                val direct = DIRECTION_PATTERN.find(trimmed)?.groupValues?.get(1)
                    ?: GRAPH_DIRECTION.find(trimmed)?.groupValues?.get(1)
                if (direct != null && direct.uppercase() in VALID_DIRECTIONS) {
                    direction = direct.uppercase()
                }
            }

            if (title == null) {
                TITLE_LINE.find(trimmed)?.let {
                    title = it.groupValues[1].trim().takeIf(String::isNotEmpty)
                }
            }
        }

        val kind = detectKind(firstDirective.orEmpty())
        val nodeHint = when {
            statementCount > 0 -> statementCount
            lines.isNotEmpty() -> 1
            else -> 0
        }
        return MermaidBlockSpec(
            code = code,
            kind = kind,
            title = title,
            direction = direction,
            theme = theme,
            nodeCountHint = nodeHint,
            raw = false,
        )
    }

    private fun parseJsonWrapper(body: String): MermaidBlockSpec? {
        val element = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
        val code = stringProp(element, "code", "chart", "diagram", "source", "text", "content", "mermaid")
            ?: return null
        val cleaned = stripFences(code.trim())
        if (cleaned.isEmpty()) return null
        val firstDirective = cleaned.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("%%") && !it.startsWith("---") }
            .orEmpty()
        val direction = stringProp(element, "direction", "dir")?.uppercase()?.takeIf { it in VALID_DIRECTIONS }
            ?: DIRECTION_PATTERN.find(firstDirective)?.groupValues?.get(1)?.uppercase()
            ?: GRAPH_DIRECTION.find(firstDirective)?.groupValues?.get(1)?.uppercase()
        val statementCount = cleaned.lineSequence().count { it.isNotBlank() }
        return MermaidBlockSpec(
            code = cleaned,
            kind = detectKind(firstDirective),
            title = stringProp(element, "title", "name", "heading"),
            direction = direction,
            theme = stringProp(element, "theme", "mode", "colorScheme")
                ?: THEME_PATTERN.find(cleaned)?.groupValues?.get(1),
            nodeCountHint = statementCount,
            raw = false,
        )
    }

    /** 去掉首尾围栏；只有首行确实是围栏（含 `mermaid` 或裸围栏）时才处理。 */
    private fun stripFences(body: String): String {
        if (!body.startsWith("```")) return body
        val lines = body.lines()
        val firstMatch = FENCE_OPEN.find(lines.first().trimEnd()) ?: return body
        val declared = firstMatch.groupValues[1].trim().lowercase()
        if (declared.isNotEmpty() && declared != "mermaid" && declared != "mmd") return body
        var end = lines.size
        for (i in lines.indices.reversed()) {
            if (i == 0) break
            if (FENCE_CLOSE.matches(lines[i].trim())) {
                end = i
                break
            }
        }
        if (end <= 1) return ""
        return lines.subList(1, end).joinToString("\n").trim()
    }

    private fun detectKind(firstDirective: String): MermaidDiagramKind {
        val head = firstDirective.trim().lowercase()
        if (head.isEmpty()) return MermaidDiagramKind.Unknown
        val token = head.substringBefore(' ').substringBefore('\t')
        return when {
            token.startsWith("flowchart") || token == "graph" -> MermaidDiagramKind.Flowchart
            token.startsWith("sequencediagram") -> MermaidDiagramKind.Sequence
            token.startsWith("classdiagram") -> MermaidDiagramKind.ClassDiagram
            token.startsWith("statediagram") -> MermaidDiagramKind.StateDiagram
            token.startsWith("erdiagram") -> MermaidDiagramKind.ErDiagram
            token.startsWith("gantt") -> MermaidDiagramKind.Gantt
            token.startsWith("pie") -> MermaidDiagramKind.Pie
            token.startsWith("mindmap") -> MermaidDiagramKind.Mindmap
            else -> MermaidDiagramKind.Unknown
        }
    }

    private fun stringProp(obj: JsonObject, vararg keys: String): String? {
        for (key in keys) {
            val value = (obj[key] as? JsonPrimitive)?.contentOrNull?.trim()
            if (!value.isNullOrEmpty()) return value
        }
        return null
    }
}
