package io.github.mangi.eta.agent.terminal

/*
 * 终端输出的纯逻辑滑窗：64 KB 字节预算 + 跟底决策。
 *
 * 设计约束：
 * - 不依赖 Android / Compose / 协程，可在 JVM 单测里直接跑；
 * - 所有预算按 UTF-8 字节数计算（中文 3 字节、emoji 4 字节），绝不使用 String.length；
 * - 全部函数都是纯函数，输入不被修改，输出是新的不可变快照；
 * - 不做 ANSI 转义处理、不做换行折叠，只负责「行列表 + 字节预算 + 跟底建议」。
 */

/**
 * 滑窗中的一行（严格说是「行片断」，超长逻辑行会被切成多段）。
 *
 * @property text 行文本，已按 [TerminalScrollbackWindow.MAX_LINE_BYTES] 切分到不超过上限，
 *   切分点永远落在 code point 边界，不会出现半个字符。
 * @property bytes 该文本的 UTF-8 字节数，恒等于 [TerminalScrollbackWindow.utf8ByteCount] 的结果。
 * @property isContinuation 该片断是否属于同一逻辑行被切分后的续行（首片断为 false）。
 */
data class TerminalScrollbackLine(
    val text: String,
    val bytes: Int,
    val isContinuation: Boolean = false,
)

/**
 * 终端滑窗快照。
 *
 * 不变量（[TerminalScrollbackWindow.apply] 的产出保证）：
 * 1. `lines` 是逻辑输出流的**尾部**窗口，顺序为时间正序，内容连续（只会整行/整片断丢弃头部）；
 * 2. `lines.sumOf { it.bytes } <= maxBytes`（最近一次 apply 传入的预算，允许等于）；
 * 3. 单逻辑行 UTF-8 字节数超过 [TerminalScrollbackWindow.MAX_LINE_BYTES] 时被切成多段，
 *    首段 `isContinuation = false`，其余段 `isContinuation = true`，切片不丢内容；
 * 4. [droppedLines] / [droppedBytes] 是窗口生命周期内的**累计**裁剪量，只增不减；
 * 5. [truncated] 单调：一旦发生过裁剪就恒为 true，不会回退。
 *
 * 典型用法（宿主接线）：
 * ```
 * var window = TerminalScrollbackWindow.EMPTY
 * window = TerminalScrollbackWindow.apply(window, chunk)       // 每次 PTY 输出
 * val follow = TerminalScrollbackWindow.decideFollow(...)      // 每次渲染前
 * ```
 */
data class TerminalScrollbackWindow(
    val lines: List<TerminalScrollbackLine>,
    val droppedLines: Int,
    val droppedBytes: Int,
    val truncated: Boolean,
) {
    /** 当前保留内容的 UTF-8 总字节数。O(n)，需要在渲染循环里频繁读时请自行缓存。 */
    fun totalBytes(): Int = lines.sumOf { it.bytes }

    companion object {
        /** 默认字节预算：64 KB。 */
        const val DEFAULT_MAX_BYTES: Int = 64 * 1024

        /** 单逻辑行上限：4 KB，超出即切分为续行片断。 */
        const val MAX_LINE_BYTES: Int = 4 * 1024

        /**
         * 尾部保留行数下限（200）。
         *
         * 注意：这是一个**渲染侧提示**，不参与 [apply] 的字节裁剪——字节预算是硬约束，
         * 当每行都很长时保留行数必然少于该值。宿主可用它作为可见列表的最小尾窗行数/
         * 预取窗口，或用于判断「窗口是否已经短到无法回看」。
         */
        const val KEEP_TAIL_LINES_MIN: Int = 200

        /** 空窗口，可直接作为累加起点。 */
        val EMPTY: TerminalScrollbackWindow = TerminalScrollbackWindow(
            lines = emptyList(),
            droppedLines = 0,
            droppedBytes = 0,
            truncated = false,
        )

        /**
         * 追加一段终端输出，并按 UTF-8 字节预算从头部整行裁剪。
         *
         * 语义细节（宿主接线必须知道）：
         * - [incoming] 必须**按行边界对齐**：本函数不会把新内容拼到 [existing] 的最后一行上，
         *   PTY 读到半行时请由调用方缓冲到下一个 `\n` 再调用（窗口没有「未闭合行」字段）。
         * - `\n` 分行；紧挨 `\n` 的 `\r` 会被去掉（CRLF），行尾孤立的 `\r` 保留。
         * - 输入以 `\n` 结尾时不会产生多余的空尾行；连续 `\n` 之间的空行会保留（bytes = 0）。
         * - 超长单行按 [MAX_LINE_BYTES] 切段，首段 `isContinuation = false`，后续段为续行；
         *   这是**切分不是丢失**，内容仍能拼回原文。
         * - 裁剪粒度是「行片断」：如果头部被裁的是一条长逻辑行，保留下来的首段可能是
         *   `isContinuation = true` 的片断。
         * - [maxBytes] 小于单行字节数时，整行会被丢弃（窗口可为空），因为字节预算是硬约束。
         *   传 0 表示只保留 bytes = 0 的空行。负数按 0 处理。
         * - 无新内容且未超预算时原样返回 [existing]，避免无意义拷贝。
         *
         * @param existing 现有窗口（不会被修改）。
         * @param incoming 新到的输出文本，需按行边界对齐。
         * @param maxBytes 裁剪后的 UTF-8 字节上限，默认 [DEFAULT_MAX_BYTES]。
         */
        fun apply(
            existing: TerminalScrollbackWindow,
            incoming: String,
            maxBytes: Int = DEFAULT_MAX_BYTES,
        ): TerminalScrollbackWindow {
            val limit = maxBytes.coerceAtLeast(0)
            val existingLines = existing.lines
            val appended = ArrayList<TerminalScrollbackLine>()
            appendIncomingLines(incoming, appended)
            val totalCount = existingLines.size + appended.size

            fun lineAt(index: Int): TerminalScrollbackLine =
                if (index < existingLines.size) existingLines[index] else appended[index - existingLines.size]

            var totalBytes = 0
            var index = 0
            while (index < totalCount) {
                totalBytes += lineAt(index).bytes
                index++
            }

            if (totalBytes <= limit) {
                if (appended.isEmpty()) return existing
                val merged = ArrayList<TerminalScrollbackLine>(totalCount)
                merged.addAll(existingLines)
                merged.addAll(appended)
                return TerminalScrollbackWindow(
                    lines = merged,
                    droppedLines = existing.droppedLines,
                    droppedBytes = existing.droppedBytes,
                    truncated = existing.truncated,
                )
            }

            // 从尾部回扫，找出「满足字节上限的最长尾部窗口」；一次遍历，不做逐行删除。
            var cutIndex = totalCount
            var keptBytes = 0
            index = totalCount - 1
            while (index >= 0) {
                val lineBytes = lineAt(index).bytes
                if (keptBytes + lineBytes > limit) break
                keptBytes += lineBytes
                cutIndex = index
                index--
            }

            val kept = ArrayList<TerminalScrollbackLine>(totalCount - cutIndex)
            for (position in cutIndex until totalCount) {
                kept.add(lineAt(position))
            }
            return TerminalScrollbackWindow(
                lines = kept,
                droppedLines = existing.droppedLines + cutIndex,
                droppedBytes = existing.droppedBytes + (totalBytes - keptBytes),
                truncated = true,
            )
        }

        /**
         * 视口是否仍然锚定在底部。
         *
         * 判定条件：`(totalLines - 1) - firstVisibleLine <= toleranceLines`。
         * 即「第一条可见行之后只剩不超过 toleranceLines 行」。
         *
         * @param firstVisibleLine 视口顶部可见行下标（0 基）；负值按 0 处理，越界按末行处理。
         * @param totalLines 当前总行数；<= 0 时视为锚定（空列表天然贴底）。
         * @param toleranceLines 容差行数，负数按 0 处理。
         */
        fun isAnchoredToBottom(
            firstVisibleLine: Int,
            totalLines: Int,
            toleranceLines: Int = 2,
        ): Boolean {
            if (totalLines <= 0) return true
            val lastIndex = totalLines - 1
            if (firstVisibleLine >= lastIndex) return true
            val tolerance = toleranceLines.coerceAtLeast(0)
            return lastIndex - firstVisibleLine <= tolerance
        }

        /**
         * 新输出到达后的跟底建议。判定顺序（优先级从高到低）：
         *
         * 1. `newLines <= 0` → [TerminalFollowDecision.STAY]（没有任何新增行，什么都不做）；
         * 2. 用户没有上滚 → [TerminalFollowDecision.STAY]（宿主继续自动贴底）；
         * 3. 用户上滚但 `distanceFromBottom <= threshold` → [TerminalFollowDecision.STAY]
         *    （接近底部，不打扰用户，也无需按钮）；
         * 4. 其余 → [TerminalFollowDecision.SHOW_BUTTON]（显示「回到底部」按钮）。
         *
         * 第 1 条优先于第 3 条：用户上滚且离底部很远、但本次没有新增行时依然返回 STAY，
         * 避免按钮在空闲时反复闪现。
         *
         * @param userScrolledAway 用户是否已主动上滚离开底部（由滚动状态机给出）。
         * @param newLines 本次新增行数。
         * @param distanceFromBottom 距底部的行数（负值按 0 参与比较）。
         * @param threshold 容差，默认 2，负数按 0 处理。
         */
        fun decideFollow(
            userScrolledAway: Boolean,
            newLines: Int,
            distanceFromBottom: Int,
            threshold: Int = 2,
        ): TerminalFollowDecision {
            if (newLines <= 0) return TerminalFollowDecision.STAY
            if (!userScrolledAway) return TerminalFollowDecision.STAY
            val tolerance = threshold.coerceAtLeast(0)
            return if (distanceFromBottom <= tolerance) {
                TerminalFollowDecision.STAY
            } else {
                TerminalFollowDecision.SHOW_BUTTON
            }
        }

        /**
         * 文本的 UTF-8 字节数，按 code point 逐个累加（中文 3 字节、emoji 4 字节）。
         *
         * 不走 `String.length`（UTF-16 码元数），也不为每行分配 `ByteArray`。
         * 孤立代理项（正常 UTF-8 解码不会产生）按 3 字节计，属于 WTF-8 口径。
         */
        fun utf8ByteCount(text: String): Int {
            var bytes = 0
            var index = 0
            while (index < text.length) {
                val codePoint = text.codePointAt(index)
                bytes += utf8WidthOfCodePoint(codePoint)
                index += Character.charCount(codePoint)
            }
            return bytes
        }

        /**
         * 截取文本的尾部窗口：保留最后 [maxBytes] 字节以内的完整行，并在前面标注省略了多少行。
         *
         * 工具回传的终端输出用 `take(n)` 砍头会丢掉错误现场（报错几乎都在末尾），还会把 emoji /
         * 中文切成半个代理项。这里先按行对齐（[TerminalLineAccumulator] 补全半行），再走 [apply]
         * 的字节预算，保证结果一定能被 UTF-8 解码。
         *
         * 未超预算时原样返回入参，调用方可据此判断「无需提示」。
         */
        fun tail(text: String, maxBytes: Int = DEFAULT_MAX_BYTES): String {
            if (text.isEmpty()) return text
            val limit = maxBytes.coerceAtLeast(0)
            if (utf8ByteCount(text) <= limit) return text
            val accumulator = TerminalLineAccumulator()
            val lines = ArrayList<String>()
            lines.addAll(accumulator.feed(text))
            accumulator.flush()?.let { lines.add(it) }
            if (lines.isEmpty()) return ""
            val window = apply(EMPTY, lines.joinToString("\n"), limit)
            val body = window.lines.joinToString("\n") { it.text }
            if (window.droppedLines <= 0) return body
            return "…（前 ${window.droppedLines} 行已省略）\n$body"
        }
    }
}

/** 新输出到达后的跟底决策。 */
enum class TerminalFollowDecision {
    /** 保持现状：未上滚时含义是「继续自动贴底」，上滚但在阈值内时含义是「不弹按钮」。 */
    STAY,

    /**
     * 回到末尾。
     *
     * 保留值：[TerminalScrollbackWindow.decideFollow] 永远不返回它（规则见该函数文档），
     * 供宿主在用户点击「回到底部」或主动重置锚定时使用。
     */
    JUMP_TO_BOTTOM,

    /** 显示「回到底部」按钮，不移动视口。 */
    SHOW_BUTTON,
}

/** UTF-8 编码某个 code point 需要的字节数（孤立代理项按 3 字节计）。 */
private fun utf8WidthOfCodePoint(codePoint: Int): Int = when {
    codePoint < 0x80 -> 1
    codePoint < 0x800 -> 2
    codePoint < 0x10000 -> 3
    else -> 4
}

/**
 * 把一段新输出拆成行并写进 [out]，超长行按 [TerminalScrollbackWindow.MAX_LINE_BYTES] 切段。
 *
 * 行边界规则：`\n` 分行；紧挨 `\n` 的 `\r` 去掉；输入以 `\n` 结尾时不产生多余空尾行。
 */
private fun appendIncomingLines(incoming: String, out: MutableList<TerminalScrollbackLine>) {
    if (incoming.isEmpty()) return
    val segments = incoming.split('\n')
    val endsWithNewline = incoming.endsWith('\n')
    val lineCount = if (endsWithNewline) segments.size - 1 else segments.size
    for (index in 0 until lineCount) {
        val newlineTerminated = endsWithNewline || index < segments.lastIndex
        var text = segments[index]
        if (newlineTerminated && text.endsWith('\r')) {
            text = text.substring(0, text.length - 1)
        }
        appendSegmentedLine(text, out)
    }
}

/** 追加一条逻辑行的片断：不超上限就整行，超了就切成 1 个首段 + N 个续行段。 */
private fun appendSegmentedLine(text: String, out: MutableList<TerminalScrollbackLine>) {
    val maxLineBytes = TerminalScrollbackWindow.MAX_LINE_BYTES
    val totalBytes = TerminalScrollbackWindow.utf8ByteCount(text)
    if (totalBytes <= maxLineBytes) {
        out.add(TerminalScrollbackLine(text = text, bytes = totalBytes, isContinuation = false))
        return
    }
    var isFirst = true
    for (segment in splitByUtf8Bytes(text, maxLineBytes)) {
        out.add(
            TerminalScrollbackLine(
                text = segment,
                bytes = TerminalScrollbackWindow.utf8ByteCount(segment),
                isContinuation = !isFirst,
            ),
        )
        isFirst = false
    }
}

/** 按 UTF-8 字节上限切分字符串，切点只落在 code point 边界。 */
private fun splitByUtf8Bytes(text: String, limitBytes: Int): List<String> {
    val limit = limitBytes.coerceAtLeast(1)
    val segments = ArrayList<String>(2)
    val builder = StringBuilder(limit)
    var usedBytes = 0
    var index = 0
    while (index < text.length) {
        val codePoint = text.codePointAt(index)
        val charCount = Character.charCount(codePoint)
        val width = utf8WidthOfCodePoint(codePoint)
        // 已经在段里有内容且再放一个 code point 会超限 -> 收段重开。
        // 单个 code point 自身就超过 limit（limit < 4）时仍会落到下一段，保证不死循环、不丢字符。
        if (usedBytes > 0 && usedBytes + width > limit) {
            segments.add(builder.toString())
            builder.setLength(0)
            usedBytes = 0
        }
        builder.append(text, index, index + charCount)
        usedBytes += width
        index += charCount
    }
    if (builder.isNotEmpty()) {
        segments.add(builder.toString())
    }
    return segments
}
