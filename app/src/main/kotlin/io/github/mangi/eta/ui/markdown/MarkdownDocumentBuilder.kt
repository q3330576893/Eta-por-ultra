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
 * 鎶?GFM AST 杞垚 [MarkdownDocument]銆?
 *
 * 鍚屼竴浼氳瘽鍐呰繛缁瀯寤烘椂锛屾簮鐮佸垏鐗囨湭鍙樼殑椤跺眰鍧楃洿鎺ュ鐢ㄤ笂涓€娆＄殑瀹炰緥锛氭祦寮忚緭鍑哄彧鏀瑰姩
 * 灏鹃儴鍧楋紝鍓嶉潰鐨勬钀姐€佽〃鏍间笌浠ｇ爜鍧楁棦涓嶉噸鏂扮敓鎴?AnnotatedString锛岀粍鍚堟湡涔熷洜瀹炰緥鐩稿悓
 * 鑰岃烦杩囥€傝鍐呮牱寮忔垨閾炬帴琛ㄥ彉鍖栵紙涓婚鍒囨崲銆佺粓鎬佽ˉ榻愬紩鐢ㄩ摼鎺ワ級鏃剁紦瀛樻暣浣撳け鏁堛€?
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
        // 鏈敮鎸佺殑鍧楋紙HTML 鍧楃瓑锛夋寜鍘熸枃鏄剧ず锛氬畞鍙湶鍑烘爣璁帮紝涔熶笉鑳借鍐呭鍑┖娑堝け銆?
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
        // 娈佃惤閲屽彧鏀剧嫭绔嬪浘鐗囷紙妯″瀷甯歌鐨?`![](url)` 杩炵画杈撳嚭锛夋椂鐩存帴鑱氬悎鎴愬浘闆嗗崱鐗囷紝
        // 閬垮厤閫€鍖栨垚涓€寮犲紶鏁ｅ浘锛涜秴杩?4 寮犮€佹贩鏈夋枃瀛楁垨鏉ユ簮涓嶅彲娓叉煋鏃朵粛鎸夋櫘閫氭钀借蛋銆?
        extractStandaloneImages(meaningful)?.let { grid ->
            return MarkdownImageGrid(node.startOffset, grid)
        }
        val text = inline(node.children)
        return if (text.isEmpty()) null else MarkdownParagraph(node.startOffset, text)
    }

    /**
     * 鍙帴鍙椼€屾暣娈甸兘鏄浘鐗囥€嶇殑鎯呭喌锛氫换鎰忎竴涓潪 IMAGE 鑺傜偣銆佽秴杩?4 寮犮€佹垨鏉ユ簮涓嶆槸鍙洿鎺ュ姞杞界殑
     * 鍥剧墖鍦板潃锛堢浉瀵硅矾寰勩€侀潪娉?scheme銆佹祦寮忔湭闂悎鐨勫熬宸达級閮芥斁寮冭仛鍚堬紝浜ょ粰鏅€氭钀芥覆鏌撱€?
     */
    private fun extractStandaloneImages(
        meaningful: List<ASTNode>,
    ): io.github.mangi.eta.ui.markdown.rich.ImageGridSpec? {
        if (meaningful.isEmpty() || meaningful.size > 4) return null
        if (meaningful.any { it.type != MarkdownElementTypes.IMAGE }) return null
        val items = ArrayList<io.github.mangi.eta.ui.markdown.rich.ImageGridItemSpec>(meaningful.size)
        for (imageNode in meaningful) {
            // 娴佸紡鏈粨鏉熸垨铏氭嫙闂悎灏鹃儴鐨勪笉瀹屾暣鍥剧墖璇硶鏆備笉鍙戣捣鍥剧墖鍔犺浇銆?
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
     * 鍥存爮鍐呭鐢?CODE_FENCE_CONTENT 涓?EOL 浜ゆ浛缁勬垚锛涘垪琛ㄦ垨寮曠敤閲岀殑缂╄繘鏄嫭绔嬬殑
     * WHITE_SPACE 鑺傜偣锛屽睘浜庡灞傜粨鏋勶紝鎷兼帴鏃惰烦杩囥€?
     */
    private fun codeFence(node: ASTNode): MarkdownBlock {
        // 淇濈暀瀹屾暣 info string锛歚markdown file=/path` 鐨勬枃浠跺崱鐗囧埢搴﹁闈犲畠锛涙樉绀烘椂鍐嶅彇棣栬瘝銆?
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
        // GFM锛氬浣欑殑鍗曞厓鏍间涪寮冿紝缂哄皯鐨勮ˉ绌猴紝鎵€鏈夎涓庤〃澶村垪鏁颁竴鑷淬€?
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
     * 涓や釜杩炵画 EOL 鍗虫簮鐮佷腑鐨勭┖琛岋紱鍑虹幇鍦ㄥ垪琛ㄩ」涔嬮棿鎴栧垪琛ㄩ」鍐呴儴鏃讹紝璇ュ垪琛ㄤ负鏉炬暎鍒楄〃銆?
     * 鏈熬鐨勭┖琛屽睘浜庡垪琛ㄤ箣鍚庣殑鍐呭锛屼笉璁″叆銆?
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

/** 鍒楄〃椤?marker 鐨勬樉绀烘椂鏈猴細椤瑰唴鎸夋簮鐮侀『搴忕涓€涓湁鏂囧瓧鐨勫潡寮€濮嬫樉鐜版椂銆?*/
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
