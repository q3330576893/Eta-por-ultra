package io.github.mangi.eta.agent.memory

/**
 * ETA-19：记忆注入预算的唯一口径。
 *
 * 预览与运行时必须用同一份快照：[MemoryBudget.snapshot] 是唯一入口，内部只调用
 * [AgentMemoryContextBuilder.coreBudgetChars]——也就是运行时真正用来截断的那个函数。
 * 任何新代码都不应自己按 context/16 重算预算，否则预览与实际注入会再次分叉。
 */
internal enum class MemoryBudgetUnit {
    /**
     * UTF-16 code unit（Kotlin `String.length`），与 [AgentMemoryContextBuilder] 里
     * `unicodePrefix` 的长度口径一致。不是字节数，也不是 token 数：
     * 常用中文字符算 1，😀 这样的代理对算 2，组合表情可能更多。
     */
    UTF16_CHARS,
}

/**
 * 预算里的固定预留：不参与条目竞争；实际注入量另外报告。
 *
 * @param id 稳定标识，供 UI/日志解释"这段是什么"，不要翻译。
 * @param chars 该段占用的 UTF-16 字符数（含它自带的分隔换行）。
 */
internal data class MemoryFixedSegment(
    val id: String,
    val chars: Int,
) {
    init {
        require(chars >= 0) { "fixed segment chars must be >= 0" }
    }
}

/**
 * 一次注入的预算快照：总量、固定段、以及留给条目的可用量。
 *
 * 快照只由上下文窗口决定（见 [MemoryBudget.snapshot]），不随记忆内容变化，
 * 因此预览读到的数字与运行时截断用的数字必然相同。
 */
internal data class MemoryBudgetSnapshot(
    val totalChars: Int,
    val fixedSegments: List<MemoryFixedSegment>,
    val unit: MemoryBudgetUnit = MemoryBudgetUnit.UTF16_CHARS,
) {
    init {
        require(totalChars >= 0) { "totalChars must be >= 0" }
    }

    /** 固定段合计；先于任何条目从总预算里扣掉。 */
    val fixedChars: Int get() = fixedSegments.sumOf { it.chars }

    /** 真正可供条目使用的长度；固定段吃满预算时为 0，绝不为负。 */
    val availableChars: Int get() = (totalChars - fixedChars).coerceAtLeast(0)

    companion object {
        /** 测试与预览用：不依赖上下文窗口的自定义快照。 */
        fun of(
            totalChars: Int,
            vararg fixedSegments: MemoryFixedSegment,
        ): MemoryBudgetSnapshot = MemoryBudgetSnapshot(totalChars, fixedSegments.toList())
    }
}

internal object MemoryBudget {
    /** 注入块的结构前缀：`# 核心记忆` 及其后的换行。 */
    const val CORE_HEADING_ID: String = "core_heading"

    /** 结构前缀占用的字符数：标题 6 字 + 分隔换行 1 字。 */
    val CORE_HEADING_CHARS: Int = MEMORY_CORE_HEADING.length + 1

    /**
     * 运行时与预览共用的预算快照。
     *
     * 固定段说明（UI 上需要照实标出）：
     * - `core_heading`：注入块的结构前缀 `# 核心记忆` + 换行，共 7 个 UTF-16 字符。
     *   `<memory_core>` 包裹标签、revision 行、截断提示行、标题索引都不在这份预算里。
     *
     * 即使当前文档没有「# 核心记忆」标题（运行时走"取文件开头"兜底），也照常预留。
     * 预留不代表已注入：[MemoryBudgetReport.fixedInjectedChars] 单独记录实际结构长度。
     */
    fun snapshot(contextWindow: Int?): MemoryBudgetSnapshot = MemoryBudgetSnapshot(
        totalChars = AgentMemoryContextBuilder.coreBudgetChars(contextWindow),
        fixedSegments = listOf(MemoryFixedSegment(CORE_HEADING_ID, CORE_HEADING_CHARS)),
    )
}

/** Limit by UTF-16 code units without leaving half of a surrogate pair. */
internal fun unicodePrefix(value: String, limit: Int): String {
    var end = minOf(value.length, limit.coerceAtLeast(0))
    if (end > 0 && end < value.length && value[end - 1].isHighSurrogate() && value[end].isLowSurrogate()) end--
    return value.substring(0, end)
}
