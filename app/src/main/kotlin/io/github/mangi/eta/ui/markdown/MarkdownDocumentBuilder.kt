package io.github.mangi.eta.ui.markdown

import androidx.compose.ui.text.AnnotatedString
import io.github.mangi.eta.ui.markdown.rich.ChartBlockParser
import io.github.mangi.eta.ui.markdown.rich.CodeHighlightPalette
import io.github.mangi.eta.ui.markdown.rich.CodeSyntaxHighlighter
import io.github.mangi.eta.ui.markdown.rich.MermaidBlockParser
import io.github.mangi.eta.ui.markdown.rich.RichBlockParser
import io.github.mangi.eta.ui.markdown.rich.TaskBlockParser
import io.github.mangi.eta.ui.markdown.rich.TaskRichBlock
import io.github.mangi.eta.ui.markdown.rich.parseVideoCard
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.LinkMap

/**
 * 把 GFM AST 转成 [MarkdownDocument]。
 *
 * 同一会话内连续构建时，源码切片未变的顶层块直接复用上一次的实例：流式输出只改动
 * 尾部块，前面的段落、表格与代码块既不重新生成 AnnotatedString，组合期也因实例相同
 * 而跳过。行内样式或链接表变化（主题切换、终态补齐引用链接）时缓存整体失效。
 */
internal class MarkdownDocumentBuilder {
    private var cache = emptyMap<Int, CachedBlock>()
    private var cacheStyle: MarkdownInlineStyle? = null
    private var cacheLinks: LinkMap? = null

    fun build(
        root: ASTNode,
        source: String,
        links: LinkMap?,
        style: MarkdownInlineStyle,
    ): MarkdownDocument {
        if (style != cacheStyle || links !== cacheLinks) {
            cache = emptyMap()
            cacheStyle = style
            cacheLinks = links
        }
        val converter = BlockConverter(source, links, style)
        val nextCache = HashMap<Int, CachedBlock>()
        val blocks = root.children.mapNotNull { node ->
            val slice = source.substring(node.startOffset, node.endOffset)
            val reused = cache[node.startOffset]?.takeIf { it.source == slice }?.block
            val block = reused ?: converter.convert(node) ?: return@mapNotNull null
            nextCache[node.startOffset] = CachedBlock(slice, block)
            block
        }
        cache = nextCache
        return MarkdownDocument(blocks = blocks, revealKeys = blocks.revealKeys(), inlineStyle = style)
    }

    private class CachedBlock(val source: String, val block: MarkdownBlock)
}

private class BlockConverter(
    private val source: String,
    private val links: LinkMap?,
    private val style: MarkdownInlineStyle,
) {
    fun convert(node: ASTNode): MarkdownBlock? = when (node.type) {
        MarkdownTokenTypes.EOL,
        MarkdownTokenTypes.WHITE_SPACE,
        MarkdownTokenTypes.BLOCK_QUOTE,
        MarkdownElementTypes.LINK_DEFINITION,
        -> null

        MarkdownElementTypes.PARAGRAPH -> paragraph(node)
        MarkdownElementTypes.ATX_1 -> heading(node, 1, MarkdownTokenTypes.ATX_CONTENT)
        MarkdownElementTypes.ATX_2 -> heading(node, 2, MarkdownTokenTypes.ATX_CONTENT)
        MarkdownElementTypes.ATX_3 -> heading(node, 3, MarkdownTokenTypes.ATX_CONTENT)
        MarkdownElementTypes.ATX_4 -> heading(node, 4, MarkdownTokenTypes.ATX_CONTENT)
        MarkdownElementTypes.ATX_5 -> heading(node, 5, MarkdownTokenTypes.ATX_CONTENT)
        MarkdownElementTypes.ATX_6 -> heading(node, 6, MarkdownTokenTypes.ATX_CONTENT)
        MarkdownElementTypes.SETEXT_1 -> heading(node, 1, MarkdownTokenTypes.SETEXT_CONTENT)
        MarkdownElementTypes.SETEXT_2 -> heading(node, 2, MarkdownTokenTypes.SETEXT_CONTENT)
        MarkdownElementTypes.CODE_FENCE -> codeFence(node)
        MarkdownElementTypes.CODE_BLOCK -> indentedCode(node)
        MarkdownElementTypes.BLOCK_QUOTE -> MarkdownQuote(node.startOffset, children(node))
        GFMElementTypes.ALERT -> alert(node)
        MarkdownElementTypes.UNORDERED_LIST -> list(node, ordered = false)
        MarkdownElementTypes.ORDERED_LIST -> list(node, ordered = true)
        GFMElementTypes.TABLE -> table(node)
        MarkdownTokenTypes.HORIZONTAL_RULE -> MarkdownRule(node.startOffset)
        // 不支持的块（HTML 块等）按原文显示：宁可露出标记，也不能让内容凭空消失。
        else -> raw(node)
    }

    private fun children(node: ASTNode): List<MarkdownBlock> = node.children.mapNotNull(::convert)

    private fun paragraph(node: ASTNode): MarkdownBlock? {
        val meaningful = node.children.filterNot { it.isWhitespaceLike() }
        val math = meaningful.singleOrNull()?.takeIf { it.type == GFMElementTypes.BLOCK_MATH }
        if (math != null) {
            return MarkdownCode(
                offset = node.startOffset,
                language = MATH_LANGUAGE,
                text = AnnotatedString(mathSource(math)),
                isMath = true,
            )
        }
        // 段落里只有独立图片（模型常见的 `![](url)` 连续输出）时直接聚合成图集卡片，
        // 避免退化成一张张散图；超过 4 张、混有文字或来源不可渲染时仍按普通段落走。
        extractStandaloneImages(meaningful)?.let { grid ->
            return MarkdownImageGrid(node.startOffset, grid)
        }
        val text = inline(node.children)
        return if (text.isEmpty()) null else MarkdownParagraph(node.startOffset, text)
    }

    /**
     * 只接受「整段都是图片」的情况：任意一个非 IMAGE 节点、超过 4 张、或来源不是可直接加载的
     * 图片地址（相对路径、非法 scheme、流式未闭合的尾巴）都放弃聚合，交给普通段落渲染。
     */
    private fun extractStandaloneImages(
        meaningful: List<ASTNode>,
    ): io.github.mangi.eta.ui.markdown.rich.ImageGridSpec? {
        if (meaningful.isEmpty() || meaningful.size > 4) return null
        if (meaningful.any { it.type != MarkdownElementTypes.IMAGE }) return null
        val items = ArrayList<io.github.mangi.eta.ui.markdown.rich.ImageGridItemSpec>(meaningful.size)
        for (imageNode in meaningful) {
            // 流式未结束或虚拟闭合尾部的不完整图片语法暂不发起图片加载。
            if (imageNode.endOffset > source.length) return null
            val inlineLink = imageNode.child(MarkdownElementTypes.INLINE_LINK)
            val fullRefLink = if (inlineLink == null) {
                imageNode.child(MarkdownElementTypes.FULL_REFERENCE_LINK)
            } else {
                null
            }
            val shortRefLink = if (inlineLink == null && fullRefLink == null) {
                imageNode.child(MarkdownElementTypes.SHORT_REFERENCE_LINK)
            } else {
                null
            }
            val rawAlt: String
            val destination: String?
            when {
                inlineLink != null -> {
                    rawAlt = inlineLink.child(MarkdownElementTypes.LINK_TEXT)?.text()
                        ?.removeSurrounding("[", "]")?.trim().orEmpty()
                    destination = inlineLink.child(MarkdownElementTypes.LINK_DESTINATION)?.text()
                        ?.removeSurrounding("<", ">")?.trim()
                }
                fullRefLink != null -> {
                    rawAlt = fullRefLink.child(MarkdownElementTypes.LINK_TEXT)?.text()
                        ?.removeSurrounding("[", "]")?.trim().orEmpty()
                    val label = fullRefLink.child(MarkdownElementTypes.LINK_LABEL)?.text()
                    destination = label?.let { links?.getLinkInfo(it)?.destination?.toString()?.trim() }
                }
                shortRefLink != null -> {
                    rawAlt = shortRefLink.child(MarkdownElementTypes.LINK_TEXT)?.text()
                        ?.removeSurrounding("[", "]")?.trim().orEmpty()
                    val label = shortRefLink.child(MarkdownElementTypes.LINK_LABEL)?.text()
                    destination = label?.let { links?.getLinkInfo(it)?.destination?.toString()?.trim() }
                }
                else -> return null
            }
            val url = destination?.takeIf(::isRenderableImageSource) ?: return null
            items += io.github.mangi.eta.ui.markdown.rich.ImageGridItemSpec(
                url = url,
                caption = rawAlt,
            )
        }
        if (items.isEmpty()) return null
        return io.github.mangi.eta.ui.markdown.rich.ImageGridSpec(items = items)
    }

    private fun isRenderableImageSource(source: String): Boolean {
        val trimmed = source.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
        return trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("data:image/", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true) ||
            trimmed.startsWith("/")
    }

    private fun heading(node: ASTNode, level: Int, contentType: org.intellij.markdown.IElementType): MarkdownBlock {
        val content = node.child(contentType)?.children.orEmpty()
        return MarkdownHeading(node.startOffset, level, inline(content))
    }

    /**
     * 围栏内容由 CODE_FENCE_CONTENT 与 EOL 交替组成；列表或引用里的缩进是独立的
     * WHITE_SPACE 节点，属于外层结构，拼接时跳过。
     */
    private fun codeFence(node: ASTNode): MarkdownBlock {
        // 保留完整 info string：`markdown file=/path` 的文件卡片刻度要靠它；显示时再取首词。
        val language = node.child(MarkdownTokenTypes.FENCE_LANG)
            ?.text()?.trim()?.takeIf(String::isNotEmpty)
        val body = StringBuilder()
        var inBody = false
        for (child in node.children) {
            when (child.type) {
                MarkdownTokenTypes.CODE_FENCE_END -> break
                MarkdownTokenTypes.EOL -> if (inBody) body.append('\n') else inBody = true
                MarkdownTokenTypes.CODE_FENCE_CONTENT -> if (inBody) body.append(child.text())
            }
        }
        if (body.endsWith('\n')) body.setLength(body.length - 1)
        val rawBody = body.toString()
        if (MermaidBlockParser.isMermaidFence(language)) {
            return MarkdownMermaid(
                offset = node.startOffset,
                spec = MermaidBlockParser.parseMermaid(rawBody),
            )
        }
        when (RichBlockParser.normalizeLanguage(language)) {
            "eta-gallery", "eta-images" -> {
                val spec = RichBlockParser.parseImageGrid(rawBody)
                if (spec != null) return MarkdownImageGrid(node.startOffset, spec)
            }
            "eta-video", "video" -> {
                val spec = parseVideoCard(rawBody)
                if (spec != null) return MarkdownVideoCard(node.startOffset, spec)
            }
            "eta-chart", "chart" -> {
                val spec = ChartBlockParser.parseChart(rawBody)
                if (spec != null) return MarkdownChart(node.startOffset, spec)
            }
            "eta-task", "eta-status", "eta-ui", "eta-form", "eta-doc", "eta-writing", "eta-document" -> {
                when (val taskBlock = TaskBlockParser.parseFence(language, rawBody)) {
                    is TaskRichBlock.Task -> return MarkdownTaskCard(node.startOffset, taskBlock.spec)
                    is TaskRichBlock.Form -> return MarkdownInteractiveUi(node.startOffset, taskBlock.spec)
                    is TaskRichBlock.Document -> return MarkdownDocumentCard(node.startOffset, taskBlock.spec)
                    null -> Unit
                }
            }
        }
        if (RichBlockParser.isRichJsonFence(language)) {
            return MarkdownRichPlaceholder(
                offset = node.startOffset,
                kindLabel = RichBlockParser.placeholderLabelFor(language),
                text = AnnotatedString(rawBody),
            )
        }
        val highlighted = CodeSyntaxHighlighter.highlight(
            code = rawBody,
            language = language,
            palette = CodeHighlightPalette.forTheme(style.isDark),
        )
        return MarkdownCode(node.startOffset, language, highlighted)
    }

    private fun indentedCode(node: ASTNode): MarkdownBlock {
        val body = buildString {
            node.children.forEach { child ->
                when (child.type) {
                    MarkdownTokenTypes.CODE_LINE -> append(child.text().removeIndent(4))
                    MarkdownTokenTypes.EOL -> append('\n')
                }
            }
        }.trimEnd('\n')
        val indentedHighlighted = CodeSyntaxHighlighter.highlight(
            code = body,
            language = null,
            palette = CodeHighlightPalette.forTheme(style.isDark),
        )
        return MarkdownCode(node.startOffset, language = null, text = indentedHighlighted)
    }

    private fun alert(node: ASTNode): MarkdownBlock {
        val title = node.child(GFMTokenTypes.ALERT_TITLE)?.text().orEmpty()
        val kind = when (title.removeSurrounding("[!", "]").uppercase()) {
            "TIP" -> MarkdownAlertKind.Tip
            "IMPORTANT" -> MarkdownAlertKind.Important
            "WARNING" -> MarkdownAlertKind.Warning
            "CAUTION" -> MarkdownAlertKind.Caution
            else -> MarkdownAlertKind.Note
        }
        val blocks = node.children.filterNot { it.type == GFMTokenTypes.ALERT_TITLE }.mapNotNull(::convert)
        return MarkdownAlert(node.startOffset, kind, blocks)
    }

    private fun list(node: ASTNode, ordered: Boolean): MarkdownBlock {
        val itemNodes = node.children.filter { it.type == MarkdownElementTypes.LIST_ITEM }
        val start = if (ordered) {
            itemNodes.firstOrNull()?.child(MarkdownTokenTypes.LIST_NUMBER)
                ?.text()?.takeWhile(Char::isDigit)?.toIntOrNull() ?: 1
        } else {
            null
        }
        val items = itemNodes.mapIndexed { index, item ->
            val blocks = item.children.mapNotNull { child ->
                when (child.type) {
                    MarkdownTokenTypes.LIST_BULLET,
                    MarkdownTokenTypes.LIST_NUMBER,
                    GFMTokenTypes.CHECK_BOX,
                    -> null
                    else -> convert(child)
                }
            }
            MarkdownListItem(
                offset = item.startOffset,
                number = start?.plus(index),
                checked = item.child(GFMTokenTypes.CHECK_BOX)?.text()?.let { box -> 'x' in box || 'X' in box },
                blocks = blocks,
                markerRevealKey = blocks.firstRevealKey(),
            )
        }
        val loose = node.hasBlankLine() || itemNodes.any { it.hasBlankLine() }
        return MarkdownList(node.startOffset, ordered, loose, items)
    }

    private fun table(node: ASTNode): MarkdownBlock? {
        val header = node.child(GFMElementTypes.HEADER)?.cells() ?: return null
        val columns = header.size
        val alignments = node.children
            .firstOrNull { it.type == GFMTokenTypes.TABLE_SEPARATOR && '-' in it.text() }
            ?.text()?.parseAlignments(columns)
            ?: List(columns) { MarkdownColumnAlign.Start }
        // GFM：多余的单元格丢弃，缺少的补空，所有行与表头列数一致。
        val rows = node.children.filter { it.type == GFMElementTypes.ROW }.map { row ->
            val cells = row.cells()
            List(columns) { column ->
                cells.getOrNull(column) ?: MarkdownTableCell(row.endOffset, AnnotatedString(""))
            }
        }
        return MarkdownTable(node.startOffset, alignments, header, rows)
    }

    private fun ASTNode.cells(): List<MarkdownTableCell> = children
        .filter { it.type == GFMTokenTypes.CELL }
        .map { cell -> MarkdownTableCell(cell.startOffset, inline(cell.children)) }

    private fun raw(node: ASTNode): MarkdownBlock? {
        val text = node.text().trim()
        return if (text.isEmpty()) null else MarkdownParagraph(node.startOffset, AnnotatedString(text))
    }

    private fun inline(nodes: List<ASTNode>): AnnotatedString = inlineText(nodes, source, links, style)

    private fun mathSource(node: ASTNode): String {
        val children = node.children
        if (children.size < 2) return node.text()
        return source.substring(children.first().endOffset, children.last().startOffset).trim('\n', ' ')
    }

    private fun ASTNode.text(): String = source.substring(startOffset, endOffset)

    /**
     * 两个连续 EOL 即源码中的空行；出现在列表项之间或列表项内部时，该列表为松散列表。
     * 末尾的空行属于列表之后的内容，不计入。
     */
    private fun ASTNode.hasBlankLine(): Boolean {
        val lastContent = children.indexOfLast { it.type != MarkdownTokenTypes.EOL }
        return (1..lastContent).any { index ->
            children[index - 1].type == MarkdownTokenTypes.EOL && children[index].type == MarkdownTokenTypes.EOL
        }
    }

    private fun ASTNode.isWhitespaceLike(): Boolean =
        type == MarkdownTokenTypes.WHITE_SPACE || type == MarkdownTokenTypes.EOL

    private companion object {
        const val MATH_LANGUAGE = "LaTeX"
    }
}

private fun String.parseAlignments(columns: Int): List<MarkdownColumnAlign> {
    val specs = trim().removePrefix("|").removeSuffix("|").split('|').map(String::trim)
    return List(columns) { index ->
        val spec = specs.getOrNull(index).orEmpty()
        when {
            spec.startsWith(':') && spec.endsWith(':') -> MarkdownColumnAlign.Center
            spec.endsWith(':') -> MarkdownColumnAlign.End
            else -> MarkdownColumnAlign.Start
        }
    }
}

private fun String.removeIndent(max: Int): String {
    var index = 0
    while (index < length && index < max && this[index] == ' ') index += 1
    return substring(index)
}

internal fun List<MarkdownBlock>.revealKeys(): Set<RevealBlockKey> = buildSet {
    fun collect(block: MarkdownBlock) {
        when (block) {
            is MarkdownTextBlock -> if (block.text.isNotEmpty()) add(block.revealKey)
            is MarkdownQuote -> block.blocks.forEach(::collect)
            is MarkdownAlert -> block.blocks.forEach(::collect)
            is MarkdownList -> block.items.forEach { item -> item.blocks.forEach(::collect) }
            is MarkdownTable -> (block.header + block.rows.flatten()).forEach(::collect)
            is MarkdownRule -> Unit
            is MarkdownImageGrid, is MarkdownVideoCard, is MarkdownChart,
            is MarkdownMermaid, is MarkdownTaskCard, is MarkdownInteractiveUi, is MarkdownDocumentCard,
            -> Unit
        }
    }
    this@revealKeys.forEach(::collect)
}

/** 列表项 marker 的显示时机：项内按源码顺序第一个有文字的块开始显现时。 */
private fun List<MarkdownBlock>.firstRevealKey(): RevealBlockKey? = asSequence()
    .mapNotNull { block ->
        when (block) {
            is MarkdownTextBlock -> block.revealKey.takeIf { block.text.isNotEmpty() }
            is MarkdownQuote -> block.blocks.firstRevealKey()
            is MarkdownAlert -> block.blocks.firstRevealKey()
            is MarkdownList -> block.items.firstOrNull()?.markerRevealKey
            is MarkdownTable -> block.header.firstOrNull { it.text.isNotEmpty() }?.revealKey
            is MarkdownRule -> null
            is MarkdownImageGrid, is MarkdownVideoCard, is MarkdownChart,
            is MarkdownMermaid, is MarkdownTaskCard, is MarkdownInteractiveUi, is MarkdownDocumentCard,
            -> null
        }
    }
    .firstOrNull()
