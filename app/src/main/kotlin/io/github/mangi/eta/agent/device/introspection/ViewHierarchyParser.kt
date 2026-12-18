package io.github.mangi.eta.agent.device.introspection

/**
 * 应用运行时透视的纯解析层：把 `dumpsys activity top` / `ViewDebug` 的层级文本
 * 还原成节点树，并在文本层做脱敏。
 *
 * 只做字符串处理，不碰 Android API：真机执行、Root 校验与超时控制都在
 * [RuntimeInspectionEngine] 里，这一层因此可以在纯 JVM 单测里跑满所有分支。
 */
internal data class RuntimeViewBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

/** 视图树里的一个节点；[depth] 与 [index] 都是解析顺序，便于模型按序引用。 */
internal data class RuntimeViewNode(
    val index: Int,
    val depth: Int,
    val className: String,
    val shortClassName: String,
    val resourceId: String? = null,
    val hash: String? = null,
    val visibility: String? = null,
    val bounds: RuntimeViewBounds? = null,
    val text: String? = null,
    val inputType: Int? = null,
    val children: List<RuntimeViewNode> = emptyList(),
) {
    /** 有没有可以展示的正文（脱敏后仍非空才算）。 */
    val hasText: Boolean get() = !text.isNullOrBlank()
}

/** 一次解析的结果；[truncated] 表示节点数超过上限被截断。 */
internal data class RuntimeViewTree(
    val packageName: String?,
    val activity: String?,
    val nodes: List<RuntimeViewNode>,
    val totalNodes: Int,
    val truncated: Boolean,
) {
    /** 先序展开：父节点在前，子节点随后，顺序与 dump 一致。 */
    fun flatten(): List<RuntimeViewNode> {
        val out = ArrayList<RuntimeViewNode>(totalNodes.coerceAtMost(4096))
        fun visit(node: RuntimeViewNode) {
            out += node
            node.children.forEach(::visit)
        }
        nodes.forEach(::visit)
        return out
    }

    /** 按正文/资源 id 做包含匹配，大小写不敏感；[limit] 限制返回条数。 */
    fun find(query: String, limit: Int = 40): List<RuntimeViewNode> {
        if (query.isBlank()) return emptyList()
        val needle = query.trim().lowercase()
        return flatten()
            .asSequence()
            .filter { node ->
                node.text?.lowercase()?.contains(needle) == true ||
                    node.resourceId?.lowercase()?.contains(needle) == true ||
                    node.shortClassName.lowercase().contains(needle)
            }
            .take(limit.coerceIn(1, 200))
            .toList()
    }

    /**
     * 列表批量提取：把「一行一个条目」的可视节点按纵向位置聚成行。
     *
     * 规则很简单但够用——有正文的节点按 [RuntimeViewBounds.top] 分桶（同一行容差
     * [rowTolerancePx]），每行取最靠左的一条正文，从上到下输出。滚动容器的复用项
     * 在 dump 里本身就是一批子节点，因此不需要识别 RecyclerView。
     */
    fun listRows(rowTolerancePx: Int = 8, limit: Int = 120): List<RuntimeListRow> {
        val candidates = flatten().filter { it.hasText && it.bounds != null }
        val bucketTolerance = rowTolerancePx.coerceIn(1, 64)
        val rows = ArrayList<RuntimeListRow>()
        for (node in candidates) {
            val bounds = node.bounds ?: continue
            val existing = rows.firstOrNull { kotlin.math.abs(it.top - bounds.top) <= bucketTolerance }
            if (existing == null) {
                rows += RuntimeListRow(top = bounds.top, left = bounds.left, text = node.text.orEmpty(), nodeIndex = node.index)
            } else if (bounds.left < existing.left) {
                val index = rows.indexOf(existing)
                rows[index] = existing.copy(left = bounds.left, text = node.text.orEmpty(), nodeIndex = node.index)
            }
        }
        return rows.sortedBy { it.top }.take(limit.coerceIn(1, 400))
    }
}

/** [RuntimeViewTree.listRows] 的一行。 */
internal data class RuntimeListRow(
    val top: Int,
    val left: Int,
    val text: String,
    val nodeIndex: Int,
)

/**
 * 敏感信息脱敏：密码输入框、鉴权头、令牌串一律抹掉。
 *
 * 脱敏在解析出节点之后、交给模型之前执行，且没有「关闭」开关——透视默认只读，
 * 但读到的凭据同样不该进上下文与日志。
 */
internal object RuntimeInspectionMask {
    private const val MASK = "***"
    private const val PASSWORD_MASK = "••••"

    /** 输入类型里的密码位（`InputType.TYPE_TEXT_VARIATION_PASSWORD`）。 */
    private const val INPUT_TYPE_PASSWORD = 0x80
    /** 常见鉴权/令牌键名，命中后只保留键名。 */
    private val sensitiveKeys = listOf(
        "authorization",
        "access_token",
        "refresh_token",
        "id_token",
        "token",
        "password",
        "passwd",
        "secret",
        "api_key",
        "apikey",
        "session_id",
        "sessionid",
    )
    /** Cookie 头要整行抹，避免 `; Path=/` 之类的尾部把值漏出来。 */
    private val cookieKeys = listOf("cookie", "set-cookie")
    private val tokenValuePatterns = listOf(
        Regex("""(?i)\bbearer\s+[A-Za-z0-9._\-]{8,}"""),
        Regex("""\beyJ[A-Za-z0-9_\-]{8,}\.[A-Za-z0-9_\-]{8,}\.[A-Za-z0-9_\-]{4,}"""),
        Regex("""\bsk-[A-Za-z0-9_\-]{12,}"""),
        Regex("""\bghp_[A-Za-z0-9]{20,}"""),
        Regex("""\bAKIA[0-9A-Z]{12,}"""),
    )

    /** 密码输入框：`inputType` 带 0x80，或类名是 EditText 且 dump 里带 password。 */
    fun isPasswordField(node: RuntimeViewNode): Boolean {
        val inputType = node.inputType
        if (inputType != null && (inputType and INPUT_TYPE_PASSWORD) != 0) return true
        if (node.className.contains("EditText") && node.text?.contains("password", ignoreCase = true) == true) {
            return true
        }
        return false
    }

    /** 整段文本是否含需要掩码的内容（用于快速判定，不改变文本）。 */
    fun isSensitiveText(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        if (tokenValuePatterns.any { it.containsMatchIn(text) }) return true
        val lower = text.lowercase()
        return sensitiveKeys.any { lower.contains("$it=") || lower.contains("$it:") }
    }

    /**
     * 掩码一行文本：先按键名抹值，再抹独立令牌串；非字符串原样返回。
     *
     * - `Authorization: Bearer abcdefgh` → `Authorization: ***`
     * - `access_token=xyz` → `access_token=***`
     * - `sk-...`/`ghp_...`/`AKIA...`/JWT → `***`
     */
    fun maskText(text: String?): String? {
        if (text.isNullOrBlank()) return text
        var masked: String = text
        // Cookie 头后面常跟 `; Path=/` 之类的属性，整行抹掉比只抹首段更安全。
        for (key in cookieKeys) {
            masked = Regex("""(?i)\b(${Regex.escape(key)})\s*[:=].*$""").replace(masked) { match ->
                "${match.groupValues[1]}=$MASK"
            }
        }
        for (key in sensitiveKeys) {
            masked = Regex(
                """(?i)\b(${Regex.escape(key)})\s*[:=]\s*["']?(?:(?:Bearer|Basic|Token)\s+)?([^\s"',;&]{1,4096})""",
            ).replace(masked) { match -> "${match.groupValues[1]}=$MASK" }
        }
        for (pattern in tokenValuePatterns) {
            masked = pattern.replace(masked, MASK)
        }
        return masked
    }

    /** 按节点类型套用脱敏：密码框整段替换，其余走文本规则。 */
    fun maskNodeText(node: RuntimeViewNode): String? =
        if (isPasswordField(node)) PASSWORD_MASK else maskText(node.text)
}

/**
 * `dumpsys activity top` 的 View 层级解析器。
 *
 * 容错策略：
 * - 找不到 `View Hierarchy:` 段就返回空树（调用方据此报「没有可读视图」）；
 * - 缩进按「出现过的缩进增量」推断父层级，2/4/8 空格混用都能对齐；
 * - 任何一行格式不对就跳过，绝不抛异常，保证 Root 输出脏一点也不会打断一次工具调用。
 */
internal object ViewHierarchyParser {
    private const val DEFAULT_MAX_NODES = 1200
    private const val DEFAULT_MAX_TEXT_CHARS = 400

    private val nodeLine = Regex("""^\s*(?<class>[A-Za-z_$][\w.$]*)\{(?<body>[^}]*)}.*$""")
    private val activityLine = Regex("""(?m)^\s*ACTIVITY\s+(?<name>[\w.$]+/[\w.$]+)""")
    private val taskLine = Regex("""(?m)^\s*TASK\s+(?<pkg>[\w.]+)""")
    private val textLine = Regex("""^\s*(?:text|mText)\s*[=:]\s*(?<value>.*)$""")
    private val boundsRange = Regex("""(?<l>-?\d+),(?<t>-?\d+)-(?<r>-?\d+),(?<b>-?\d+)""")
    private val boundsBracket = Regex("""\[\s*(?<l>-?\d+)\s*,\s*(?<t>-?\d+)\s*]\s*\[\s*(?<r>-?\d+)\s*,\s*(?<b>-?\d+)\s*]""")
    private val resourceIdPattern = Regex("""(?<id>(?:[A-Za-z_][\w.]*:)?id/[\w]+)""")
    private val inputTypePattern = Regex("""inputType\s*[=:]\s*(?<value>0x[0-9a-fA-F]+|\d+)""")
    private val hashPattern = Regex("""\b(?<hash>[0-9a-f]{6,10})\b""")
    private val visibilityPattern = Regex("""(?<flags>V[.A-Za-z-]{6,12})(?=\s|$)""")

    fun parse(
        dump: String,
        maxNodes: Int = DEFAULT_MAX_NODES,
        maxTextChars: Int = DEFAULT_MAX_TEXT_CHARS,
    ): RuntimeViewTree {
        if (dump.isBlank()) return RuntimeViewTree(null, null, emptyList(), 0, false)
        val lines = dump.lineSequence().toList()
        val start = lines.indexOfFirst { it.contains("View Hierarchy", ignoreCase = true) }
        val packageName = taskLine.find(dump)?.groups?.get("pkg")?.value
            ?: activityLine.find(dump)?.groups?.get("name")?.value?.substringBefore('/')
        val activity = activityLine.find(dump)?.groups?.get("name")?.value
        if (start < 0) return RuntimeViewTree(packageName, activity, emptyList(), 0, false)

        val root = NodeBuilder(index = 0, depth = 0)
        val builders = ArrayList<NodeBuilder>()
        builders += root
        // 缩进宽度 -> 逻辑深度；先收集再归一，避免 2/4 空格混排时层级错位。
        val indentWidths = sortedSetOf<Int>()
        var pendingTextFor: NodeBuilder? = null
        var total = 0
        var truncated = false

        for (raw in lines.drop(start + 1)) {
            val line = raw.trimEnd()
            if (line.isBlank()) continue
            val textMatch = textLine.find(line)
            if (textMatch != null) {
                val owner = pendingTextFor ?: continue
                if (owner.text == null) {
                    owner.text = clampText(textMatch.groups["value"]?.value, maxTextChars)
                }
                continue
            }
            val match = nodeLine.find(line) ?: continue
            if (total >= maxNodes) {
                truncated = true
                break
            }
            val indent = line.length - line.trimStart().length
            indentWidths += indent
            val classToken = match.groups["class"]?.value ?: continue
            val builder = NodeBuilder(index = total, depth = 0)
            builder.rawIndent = indent
            builder.className = classToken
            builder.shortClassName = classToken.substringAfterLast('.').ifBlank { classToken }
            val body = match.groups["body"]?.value.orEmpty()
            builder.hash = hashPattern.find(body)?.groups?.get("hash")?.value
            builder.visibility = visibilityPattern.find(body)?.groups?.get("flags")?.value
            builder.resourceId = resourceIdPattern.find(body)?.groups?.get("id")?.value
            builder.bounds = parseBounds(body)
            builder.inputType = inputTypePattern.find(body)?.groups?.get("value")?.value?.let(::parseIntSafe)
            builders += builder
            pendingTextFor = builder
            total += 1
        }

        if (builders.size <= 1) return RuntimeViewTree(packageName, activity, emptyList(), 0, truncated)

        // 深度归一：第 k 个缩进档就是第 k 层（首个缩进档为 1）。
        val indentLevels = indentWidths.sorted()
        val children = HashMap<NodeBuilder, MutableList<NodeBuilder>>()
        val tops = ArrayList<NodeBuilder>()
        val stack = ArrayDeque<NodeBuilder>()
        for (builder in builders.drop(1)) {
            val level = indentLevels.indexOf(builder.rawIndent).coerceAtLeast(0)
            builder.depth = level
            while (stack.isNotEmpty() && stack.last().depth >= level) stack.removeLast()
            val parent = stack.lastOrNull()
            if (parent == null) tops += builder else children.getOrPut(parent) { ArrayList() } += builder
            stack.addLast(builder)
        }
        val masked = builders.drop(1).associateWith { maskBuilderText(it) }
        fun build(builder: NodeBuilder): RuntimeViewNode = RuntimeViewNode(
            index = builder.index,
            depth = builder.depth,
            className = builder.className,
            shortClassName = builder.shortClassName,
            resourceId = builder.resourceId,
            hash = builder.hash,
            visibility = builder.visibility,
            bounds = builder.bounds,
            text = masked[builder],
            inputType = builder.inputType,
            children = children[builder]?.map(::build).orEmpty(),
        )
        val nodes = tops.map(::build)
        val builtCount = nodes.sumOf { countNodes(it) }
        return RuntimeViewTree(packageName, activity, nodes, builtCount, truncated)
    }

    private fun maskBuilderText(builder: NodeBuilder): String? {
        val node = RuntimeViewNode(
            index = builder.index,
            depth = builder.depth,
            className = builder.className,
            shortClassName = builder.shortClassName,
            text = builder.text,
            inputType = builder.inputType,
        )
        return RuntimeInspectionMask.maskNodeText(node)
    }

    private fun countNodes(node: RuntimeViewNode): Int =
        1 + node.children.sumOf { countNodes(it) }

    private fun clampText(raw: String?, maxChars: Int): String? {
        if (raw == null) return null
        val value = raw.trim().trim('\'', '"')
        if (value.isEmpty()) return null
        val limit = maxChars.coerceIn(16, 4000)
        return if (value.length <= limit) value else value.take(limit) + "…"
    }

    private fun parseBounds(body: String): RuntimeViewBounds? {
        boundsBracket.find(body)?.let { match ->
            return RuntimeViewBounds(
                left = match.groups["l"]!!.value.toInt(),
                top = match.groups["t"]!!.value.toInt(),
                right = match.groups["r"]!!.value.toInt(),
                bottom = match.groups["b"]!!.value.toInt(),
            )
        }
        boundsRange.find(body)?.let { match ->
            return RuntimeViewBounds(
                left = match.groups["l"]!!.value.toInt(),
                top = match.groups["t"]!!.value.toInt(),
                right = match.groups["r"]!!.value.toInt(),
                bottom = match.groups["b"]!!.value.toInt(),
            )
        }
        return null
    }

    private fun parseIntSafe(raw: String): Int? = raw.toIntOrNull()
        ?: raw.removePrefix("0x").removePrefix("0X").toIntOrNull(16)

    private class NodeBuilder(val index: Int, var depth: Int) {
        var className: String = ""
        var shortClassName: String = ""
        var resourceId: String? = null
        var hash: String? = null
        var visibility: String? = null
        var bounds: RuntimeViewBounds? = null
        var text: String? = null
        var inputType: Int? = null
        var rawIndent: Int = 0
    }
}
