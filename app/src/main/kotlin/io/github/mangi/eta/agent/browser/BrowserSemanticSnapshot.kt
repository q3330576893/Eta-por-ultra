package io.github.mangi.eta.agent.browser

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Locale

/**
 * 浏览器语义快照的数据模型与纯函数工具。
 *
 * 这一层不依赖 Android：JS 脚本（[BrowserSemanticScripts]）把 DOM 快照序列化成
 * 上游 `BrowserSnapshotScript.captureSnapshot` 的 JSON 形状，本文件负责解析，
 * 并对元素做过滤、裁剪、编号和紧凑文本格式化。
 */
data class BrowserSemanticBounds(
    val x: Int = 0,
    val y: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height
    val isEmpty: Boolean get() = width <= 0 || height <= 0
    val centerX: Float get() = x + width / 2f
    val centerY: Float get() = y + height / 2f
}

/**
 * 元素最近的一个可滚动祖先（滚动容器）。
 *
 * 坐标与尺寸沿用元素坐标：相对顶层视口、含 iframe 偏移（单位 CSS px）。
 */
data class BrowserSemanticScrollContainer(
    val tag: String = "",
    val x: Int = 0,
    val y: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val scrollX: Int = 0,
    val scrollY: Int = 0,
    val scrollWidth: Int = 0,
    val scrollHeight: Int = 0,
) {
    val overflowX: Int get() = (scrollWidth - width).coerceAtLeast(0)
    val overflowY: Int get() = (scrollHeight - height).coerceAtLeast(0)
    val scrollable: Boolean get() = overflowX > 0 || overflowY > 0
}

/**
 * 语义快照里的一个可交互元素节点。
 *
 * 字段与上游 `BrowserSnapshotElement` / `captureSnapshot` 的 item 对齐：
 * `ref` 是稳定句柄（`e1`、`e2` ...），`role/name/text` 是给模型看的语义标签，
 * `bounds` 是 CSS px 的页面坐标（含 iframe 偏移），`inViewport` 表示是否在视口内。
 * [visible] 是额外的过滤位：`false` 的节点不应进入紧凑列表（[BrowserSemanticSnapshot.filterVisible]）。
 */
data class BrowserSemanticElement(
    val ref: String,
    val role: String = "generic",
    val name: String = "",
    val text: String = "",
    val value: String? = null,
    val disabled: Boolean = false,
    val checked: Boolean? = null,
    val selected: Boolean? = null,
    val expanded: Boolean? = null,
    val sensitive: Boolean = false,
    val inViewport: Boolean = true,
    val visible: Boolean = true,
    val clickable: Boolean = true,
    val bounds: BrowserSemanticBounds = BrowserSemanticBounds(),
    val scrollContainer: BrowserSemanticScrollContainer? = null,
    val frameId: String? = null,
    val frameOrigin: String? = null,
) {
    val label: String get() = name.ifBlank { text }
    val isRendered: Boolean get() = visible && !bounds.isEmpty

    fun normalizedCenter(viewportWidth: Int, viewportHeight: Int): Pair<Float, Float>? {
        if (viewportWidth <= 0 || viewportHeight <= 0) return null
        val nx = (bounds.centerX / viewportWidth).coerceIn(0f, 1f)
        val ny = (bounds.centerY / viewportHeight).coerceIn(0f, 1f)
        return nx to ny
    }
}

/**
 * 跨源/同源 iframe 的占地信息。上游只记录跨源 iframe（无法遍历其 DOM），
 * 这里 `crossOrigin` 为 false 时表示同源帧的内容已并入 elements，并带 frameId。
 */
data class BrowserSemanticFrame(
    val id: String,
    val src: String = "",
    val origin: String = "",
    val bounds: BrowserSemanticBounds = BrowserSemanticBounds(),
    val crossOrigin: Boolean = true,
)

/**
 * 一次语义快照的完整结果。
 *
 * 默认值即「空结果」：解析失败、空输入、畸形输入都返回它，不抛异常。
 */
data class BrowserSemanticSnapshotResult(
    val snapshotId: String = "",
    val scope: String = "viewport",
    val viewportWidth: Int = 0,
    val viewportHeight: Int = 0,
    val scrollX: Int = 0,
    val scrollY: Int = 0,
    val scrollWidth: Int = 0,
    val scrollHeight: Int = 0,
    val documentWidth: Int = 0,
    val documentHeight: Int = 0,
    val url: String = "",
    val title: String = "",
    val mode: String = "mobile",
    val total: Int = 0,
    val offset: Int = 0,
    val nextOffset: Int? = null,
    val truncated: Boolean = false,
    val elements: List<BrowserSemanticElement> = emptyList(),
    val frames: List<BrowserSemanticFrame> = emptyList(),
    val crossOriginFrames: Int = 0,
) {
    val isEmpty: Boolean get() = elements.isEmpty()
    val hasMore: Boolean get() = nextOffset != null
}

/**
 * `BrowserSemanticSnapshot` 的纯函数入口：无状态、无 Android 依赖、可单测。
 */
object BrowserSemanticSnapshot {
    const val DEFAULT_MAX_NODES: Int = 120
    const val DEFAULT_MAX_CHARS: Int = 8_500
    const val MAX_LABEL_CHARS: Int = 96
    const val MAX_VALUE_CHARS: Int = 72
    const val MAX_URL_CHARS: Int = 240
    const val MAX_TITLE_CHARS: Int = 100

    private val WHITESPACE = Regex("\\s+")

    /**
     * 解析 [BrowserSemanticScripts.captureSnapshot] 返回的 JSON 字符串。
     *
     * 接受三种常见形态：上游 `{ok:true, value:{...}}` 信封、`value` 对象本身、
     * 以及 WebView `evaluateJavascript` 的 JSON 编码字符串（再 decode 一层）。
     * 空值、非法 JSON、非对象、缺字段的畸形节点一律返回空 [BrowserSemanticSnapshotResult]，不抛异常。
     */
    fun parse(raw: String?): BrowserSemanticSnapshotResult {
        if (raw.isNullOrBlank()) return BrowserSemanticSnapshotResult()
        return try {
            val first = JSONTokener(raw).nextValue()
            val decoded = if (first is String) JSONTokener(first).nextValue() else first
            val root = decoded as? JSONObject ?: return BrowserSemanticSnapshotResult()
            fromJson(root)
        } catch (_: Exception) {
            BrowserSemanticSnapshotResult()
        }
    }

    private fun fromJson(root: JSONObject): BrowserSemanticSnapshotResult {
        val envelopeValue = root.optJSONObject("value")
        val isEnvelope = envelopeValue != null && root.has("ok")
        if (isEnvelope && !root.optBoolean("ok", true)) return BrowserSemanticSnapshotResult()
        val obj = if (isEnvelope) envelopeValue else root

        val rawElements: JSONArray? = obj.optJSONArray("elements")
        val elements = ArrayList<BrowserSemanticElement>()
        if (rawElements != null) {
            for (index in 0 until rawElements.length()) {
                val item = rawElements.optJSONObject(index) ?: continue
                val ref = item.optString("ref", "").trim()
                if (ref.isEmpty()) continue
                elements.add(parseElement(item, ref))
            }
        }
        val frames = parseFrames(obj)
        val countedCrossOrigin = frames.count { it.crossOrigin }
        return BrowserSemanticSnapshotResult(
            snapshotId = obj.optString("snapshot_id", ""),
            scope = obj.optString("scope", "viewport").ifBlank { "viewport" },
            viewportWidth = obj.optInt("viewport_width", 0).coerceAtLeast(0),
            viewportHeight = obj.optInt("viewport_height", 0).coerceAtLeast(0),
            scrollX = obj.optInt("scroll_x", 0).coerceAtLeast(0),
            scrollY = obj.optInt("scroll_y", 0).coerceAtLeast(0),
            scrollWidth = obj.optInt("scroll_width", 0).coerceAtLeast(0),
            scrollHeight = obj.optInt("scroll_height", 0).coerceAtLeast(0),
            documentWidth = obj.optInt("document_width", 0).coerceAtLeast(0),
            documentHeight = obj.optInt("document_height", 0).coerceAtLeast(0),
            url = obj.optString("url", ""),
            title = obj.optString("title", ""),
            mode = obj.optString("mode", "mobile").ifBlank { "mobile" },
            total = obj.optInt("total", elements.size).coerceAtLeast(elements.size),
            offset = obj.optInt("offset", 0).coerceAtLeast(0),
            nextOffset = obj.optIntOrNull("next_offset"),
            truncated = obj.optBoolean("truncated", false),
            elements = elements,
            frames = frames,
            crossOriginFrames = obj.optInt("cross_origin_frames", countedCrossOrigin),
        )
    }

    private fun parseElement(item: JSONObject, ref: String): BrowserSemanticElement {
        val width = item.optInt("width", 0).coerceAtLeast(0)
        val height = item.optInt("height", 0).coerceAtLeast(0)
        val bounds = BrowserSemanticBounds(
            x = item.optInt("x", 0),
            y = item.optInt("y", 0),
            width = width,
            height = height,
        )
        return BrowserSemanticElement(
            ref = ref,
            role = item.optString("role", "").trim().ifEmpty { "generic" },
            name = item.optString("name", ""),
            text = item.optString("text", ""),
            value = item.optStringOrNull("value"),
            disabled = item.optBoolean("disabled", false),
            checked = item.optBooleanOrNull("checked"),
            selected = item.optBooleanOrNull("selected"),
            expanded = item.optBooleanOrNull("expanded"),
            sensitive = item.optBoolean("sensitive", false),
            inViewport = item.optBoolean("in_viewport", true),
            visible = item.optBoolean("visible", true) && !bounds.isEmpty,
            clickable = item.optBoolean("clickable", true),
            bounds = bounds,
            scrollContainer = item.optJSONObject("scroll_container")?.let(::parseScrollContainer),
            frameId = item.optStringOrNull("frame_id"),
            frameOrigin = item.optStringOrNull("frame_origin"),
        )
    }

    private fun parseScrollContainer(obj: JSONObject): BrowserSemanticScrollContainer =
        BrowserSemanticScrollContainer(
            tag = obj.optString("tag", ""),
            x = obj.optInt("x", 0),
            y = obj.optInt("y", 0),
            width = obj.optInt("width", 0).coerceAtLeast(0),
            height = obj.optInt("height", 0).coerceAtLeast(0),
            scrollX = obj.optInt("scroll_x", 0).coerceAtLeast(0),
            scrollY = obj.optInt("scroll_y", 0).coerceAtLeast(0),
            scrollWidth = obj.optInt("scroll_width", 0).coerceAtLeast(0),
            scrollHeight = obj.optInt("scroll_height", 0).coerceAtLeast(0),
        )

    private fun parseFrames(obj: JSONObject): List<BrowserSemanticFrame> {
        val array = obj.optJSONArray("iframes") ?: obj.optJSONArray("frames") ?: return emptyList()
        val frames = ArrayList<BrowserSemanticFrame>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id", "").ifBlank { "f${index + 1}" }
            frames.add(
                BrowserSemanticFrame(
                    id = id,
                    src = item.optString("src", ""),
                    origin = item.optString("origin", ""),
                    bounds = BrowserSemanticBounds(
                        x = item.optInt("x", 0),
                        y = item.optInt("y", 0),
                        width = item.optInt("width", 0).coerceAtLeast(0),
                        height = item.optInt("height", 0).coerceAtLeast(0),
                    ),
                    crossOrigin = item.optBoolean("cross_origin", true),
                ),
            )
        }
        return frames
    }

    /**
     * 丢弃不可见节点：`visible == false` 或 bounds 为空（宽/高 <= 0）的都不渲染。
     * `inViewport == false` 的**不**丢弃 —— 只是 `[offscreen]`，滚动后仍可能是目标。
     */
    fun filterVisible(elements: List<BrowserSemanticElement>): List<BrowserSemanticElement> =
        elements.filter { it.isRendered }

    /**
     * 按输入顺序重编 ref：e1、e2、... 连续无洞。
     * 仅用于本地新造/重排的列表；从 JS 快照解析出的 ref 是页面内句柄，不要重编。
     */
    fun annotate(elements: List<BrowserSemanticElement>, startIndex: Int = 1): List<BrowserSemanticElement> {
        val start = startIndex.coerceAtLeast(1)
        return elements.mapIndexed { index, element -> element.copy(ref = "e${start + index}") }
    }

    fun annotate(snapshot: BrowserSemanticSnapshotResult, startIndex: Int = 1): BrowserSemanticSnapshotResult =
        snapshot.copy(elements = annotate(snapshot.elements, startIndex))

    /**
     * 裁剪：先丢不可见节点，再取前 [maxNodes] 个，再按 [formatElementLine] 的字符数做
     * [maxChars] 预算（含每行换行符，严格不超过）。**保留原 ref**，保证可回传点击。
     */
    fun trim(
        elements: List<BrowserSemanticElement>,
        maxNodes: Int = DEFAULT_MAX_NODES,
        maxChars: Int = DEFAULT_MAX_CHARS,
    ): List<BrowserSemanticElement> {
        if (maxNodes <= 0 || maxChars <= 0) return emptyList()
        val limited = filterVisible(elements).take(maxNodes)
        if (limited.isEmpty()) return emptyList()
        val kept = ArrayList<BrowserSemanticElement>(limited.size)
        var used = 0
        for (element in limited) {
            val lineChars = formatElementLine(element).length + 1
            if (used + lineChars > maxChars) break
            kept.add(element)
            used += lineChars
        }
        return kept
    }

    /**
     * 一条元素的紧凑可读行（与上游 `formatCompactTree` 的元素行同形）：
     * `[e1] button "提交" [disabled] @(0.50,0.50)`。
     */
    fun formatElementLine(
        element: BrowserSemanticElement,
        viewportWidth: Int = 0,
        viewportHeight: Int = 0,
        indent: String = "",
    ): String = buildString {
        append(indent)
        append('[').append(element.ref.ifBlank { "?" }).append("] ")
        append(element.role.ifBlank { "generic" })
        val label = clean(element.label).take(MAX_LABEL_CHARS).replace("\"", "'")
        if (label.isNotEmpty()) append(" \"").append(label).append('"')
        if (element.sensitive) {
            append(" [sensitive]")
        } else {
            element.value?.let { rawValue ->
                val value = clean(rawValue).take(MAX_VALUE_CHARS).replace("\"", "'")
                if (value.isNotEmpty()) append(" val=\"").append(value).append('"')
            }
        }
        if (element.disabled) append(" [disabled]")
        element.checked?.let { append(if (it) " [checked]" else " [unchecked]") }
        if (element.selected == true) append(" [selected]")
        element.expanded?.let { append(if (it) " [expanded]" else " [collapsed]") }
        if (!element.inViewport) append(" [offscreen]")
        element.normalizedCenter(viewportWidth, viewportHeight)?.let { center ->
            append(" @(")
                .append(String.format(Locale.US, "%.2f", center.first))
                .append(',')
                .append(String.format(Locale.US, "%.2f", center.second))
                .append(')')
        }
    }

    /**
     * 把快照转成上游 `formatCompactTree` 同形的紧凑文本：
     *
     * `[page] url="..." title="..." mode=mobile viewport=390x844 scroll=0/2000`
     * `[e1] button "登录" @(0.50,0.50)`
     *
     * 自动过滤不可见节点、按 [DEFAULT_MAX_NODES] 截断、严格不超过 [maxChars] 字符。
     */
    fun formatCompact(
        snapshot: BrowserSemanticSnapshotResult,
        url: String = snapshot.url,
        title: String = snapshot.title,
        mode: String = snapshot.mode,
        maxChars: Int = DEFAULT_MAX_CHARS,
    ): String {
        if (maxChars <= 0) return ""
        val header = buildString {
            append("[page] url=\"")
            append(clean(url).take(MAX_URL_CHARS).replace("\"", "'"))
            append("\" title=\"")
            append(clean(title).take(MAX_TITLE_CHARS).replace("\"", "'"))
            append("\" mode=").append(mode.ifBlank { "mobile" })
            append(" viewport=").append(snapshot.viewportWidth).append('x').append(snapshot.viewportHeight)
            append(" scroll=").append(snapshot.scrollY).append('/').append(snapshot.scrollHeight)
            append('\n')
        }
        if (header.length >= maxChars) return header.take(maxChars)

        val sb = StringBuilder(header)
        var stopped = false

        fun appendLine(line: String): Boolean {
            if (stopped) return false
            if (sb.length + line.length + 1 > maxChars) {
                stopped = true
                return false
            }
            sb.append(line).append('\n')
            return true
        }

        val budgeted = trim(snapshot.elements, DEFAULT_MAX_NODES, (maxChars - header.length).coerceAtLeast(0))
        val frameIds = snapshot.frames.map { it.id }.toSet()

        for (element in budgeted) {
            if (element.frameId == null) {
                if (!appendLine(formatElementLine(element, snapshot.viewportWidth, snapshot.viewportHeight))) break
            }
        }
        if (!stopped) {
            for (frame in snapshot.frames) {
                val members = budgeted.filter { it.frameId == frame.id }
                if (members.isEmpty()) continue
                val origin = frame.origin.ifBlank { frame.src }.let { clean(it).take(MAX_URL_CHARS).replace("\"", "'") }
                if (!appendLine("[frame ${frame.id} origin=\"$origin\"]")) break
                for (element in members) {
                    if (!appendLine(formatElementLine(element, snapshot.viewportWidth, snapshot.viewportHeight, "  "))) break
                }
                if (stopped) break
            }
        }
        if (!stopped) {
            for (element in budgeted) {
                val frameId = element.frameId ?: continue
                if (frameId in frameIds) continue
                if (!appendLine("[frame $frameId origin=\"\"]")) break
                if (!appendLine(formatElementLine(element, snapshot.viewportWidth, snapshot.viewportHeight, "  "))) break
            }
        }
        return sb.toString()
    }

    /**
     * 一条龙裁剪：过滤不可见 -> 节点/字符预算 -> 可选按新序号重编 -> 标记 truncated。
     * `renumberRefs` 默认 false（保留 JS 分配的 ref 句柄）。
     */
    fun reduce(
        snapshot: BrowserSemanticSnapshotResult,
        maxNodes: Int = DEFAULT_MAX_NODES,
        maxChars: Int = DEFAULT_MAX_CHARS,
        renumberRefs: Boolean = false,
    ): BrowserSemanticSnapshotResult {
        val kept = trim(snapshot.elements, maxNodes, maxChars)
        val elements = if (renumberRefs) annotate(kept) else kept
        val dropped = snapshot.elements.size - elements.size
        return snapshot.copy(
            elements = elements,
            total = maxOf(snapshot.total, elements.size),
            truncated = snapshot.truncated || dropped > 0 || snapshot.nextOffset != null,
        )
    }

    /** 解析 raw JSON 并输出紧凑文本的便捷入口。 */
    fun compact(
        raw: String?,
        url: String = "",
        title: String = "",
        mode: String = "",
        maxChars: Int = DEFAULT_MAX_CHARS,
        maxNodes: Int = DEFAULT_MAX_NODES,
    ): String {
        val snapshot = parse(raw)
        val reduced = reduce(snapshot, maxNodes, maxChars)
        return formatCompact(
            snapshot = reduced,
            url = url.ifBlank { snapshot.url },
            title = title.ifBlank { snapshot.title },
            mode = mode.ifBlank { snapshot.mode },
            maxChars = maxChars,
        )
    }

    private fun clean(value: String): String = value.replace(WHITESPACE, " ").trim()

    private fun JSONObject.optStringOrNull(name: String): String? {
        if (!has(name) || isNull(name)) return null
        val value = opt(name) ?: return null
        if (value === JSONObject.NULL) return null
        return value as? String ?: value.toString()
    }

    private fun JSONObject.optBooleanOrNull(name: String): Boolean? {
        if (!has(name) || isNull(name)) return null
        return when (val value = opt(name)) {
            is Boolean -> value
            is String -> when (value.lowercase(Locale.ROOT)) {
                "true" -> true
                "false" -> false
                else -> null
            }
            else -> null
        }
    }

    private fun JSONObject.optIntOrNull(name: String): Int? {
        if (!has(name) || isNull(name)) return null
        return when (val value = opt(name)) {
            is Number -> value.toInt()
            is String -> value.toIntOrNull()
            else -> null
        }
    }
}
