package io.github.mangi.eta.agent.memory

/**
 * ETA-19：一条可注入的记忆条目。
 *
 * 条目是"按条目边界切"的最小单位：空行分隔的段落。正常按整条取舍；首条自身超预算时
 * 可单独标注为部分注入，不计作完整条目。`index` 从 1 开始，与 UI 上的"第 N 条"一致。
 */
internal data class MemoryEntry(
    val index: Int,
    val text: String,
) {
    /** 计入预算的长度：UTF-16 字符数，与 [MemoryBudgetUnit.UTF16_CHARS] 同口径。 */
    val chars: Int get() = text.length

    /** 折叠预览的首行，用于 UI 展开项。 */
    val headLine: String
        get() = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    /** 折叠预览的末行；单行条目返回空串，避免重复显示。 */
    val tailLine: String
        get() = text.lineSequence().lastOrNull { it.isNotBlank() }?.trim()
            ?.takeIf { it != headLine }.orEmpty()
}

/** 连续被排除的条目区间（含首尾，1 基）。 */
internal data class MemoryExcludedRange(
    val fromEntry: Int,
    val toEntry: Int,
) {
    val count: Int get() = toEntry - fromEntry + 1
}

/** [MemoryPreviewResult] 的轻量投影：只留 UI 需要的计数与首尾行，不重复持有正文。 */
internal data class MemoryExcludedPreview(
    val index: Int,
    val chars: Int,
    val headLine: String,
    val tailLine: String,
)

/**
 * 预算使用报告：注入这份记忆时实际发生了什么。
 *
 * 由 [MemoryPreview.plan] 生成，由 [AgentMemoryContext] 持有；预览 UI 直接读它，
 * 不去二次推断，因此不会出现"预览说截断了、运行时没截断"的分叉。
 */
internal data class MemoryBudgetReport(
    val budget: MemoryBudgetSnapshot,
    val entryCount: Int,
    val includedCount: Int,
    val excludedCount: Int,
    val usedChars: Int,
    val excludedRanges: List<MemoryExcludedRange>,
    val excludedPreviews: List<MemoryExcludedPreview>,
    /** 首条本身就超预算时，运行时是否退化为按字符硬截断（并如实标注不是完整条目）。 */
    val oversizedClipped: Boolean = false,
    val oversizedInjectedChars: Int = 0,
    /** 被硬截断的那一条的下标（1 基）；未发生硬截断时为 null。 */
    val oversizedEntryIndex: Int? = null,
    /** 实际注入的结构字符数；无核心标题时为 0，只有标题时不计未输出的换行。 */
    val fixedInjectedChars: Int = budget.fixedChars,
) {
    val reservedUnusedChars: Int get() = (budget.fixedChars - fixedInjectedChars).coerceAtLeast(0)
    val totalChars: Int get() = budget.totalChars
    val fixedChars: Int get() = budget.fixedChars
    val availableChars: Int get() = budget.availableChars
    val remainingChars: Int get() = (budget.totalChars - usedChars).coerceAtLeast(0)
    val truncated: Boolean get() = excludedCount > 0 || oversizedClipped
    val excludedFrom: Int get() = excludedRanges.firstOrNull()?.fromEntry ?: 0
    val excludedTo: Int get() = excludedRanges.firstOrNull()?.toEntry ?: 0
}

/** 一次预算规划的结果：谁进了、谁没进、为什么、占了多少。 */
internal data class MemoryPreviewResult(
    val budget: MemoryBudgetSnapshot,
    val entries: List<MemoryEntry>,
    val included: List<MemoryEntry>,
    val excluded: List<MemoryEntry>,
    val excludedRanges: List<MemoryExcludedRange>,
    val usedChars: Int,
    val oversizedEntry: MemoryEntry? = null,
    val oversizedInjectedChars: Int = 0,
    /** 已完成 Unicode 边界截断的正文；运行时直接使用，避免规划后再次截断。 */
    val injectedBody: String = "",
    val fixedInjectedChars: Int = budget.fixedChars,
) {
    val totalChars: Int get() = budget.totalChars
    val fixedChars: Int get() = budget.fixedChars
    val availableChars: Int get() = budget.availableChars
    val remainingChars: Int get() = (budget.totalChars - usedChars).coerceAtLeast(0)
    val includedChars: Int get() = included.sumOf { it.chars }
    val truncated: Boolean get() = excluded.isNotEmpty()

    fun toReport(): MemoryBudgetReport = MemoryBudgetReport(
        budget = budget,
        entryCount = entries.size,
        includedCount = included.size,
        excludedCount = excluded.size,
        usedChars = usedChars,
        excludedRanges = excludedRanges,
        excludedPreviews = excluded.take(MAX_REPORTED_EXCLUDED_PREVIEWS).map { entry ->
            MemoryExcludedPreview(
                index = entry.index,
                chars = entry.chars,
                headLine = unicodePrefix(entry.headLine, MAX_PREVIEW_LINE_CHARS),
                tailLine = unicodePrefix(entry.tailLine, MAX_PREVIEW_LINE_CHARS),
            )
        },
        oversizedClipped = oversizedEntry != null && oversizedInjectedChars > 0,
        oversizedInjectedChars = oversizedInjectedChars,
        oversizedEntryIndex = oversizedEntry?.index,
        fixedInjectedChars = fixedInjectedChars,
    )

    private companion object {
        /** 报告最多带这么多条折叠预览，区间数字仍然覆盖全部被排除条目。 */
        const val MAX_REPORTED_EXCLUDED_PREVIEWS = 12
        const val MAX_PREVIEW_LINE_CHARS = 120
    }
}

/**
 * ETA-19：按预算切分记忆条目。纯函数，不碰 I/O，也不改原文。
 *
 * 规则（写进实现，避免以后被"顺手优化"改坏）：
 * 1. 固定预留先扣：条目只能花 `availableChars`；最终已用量只计实际输出的固定段和正文。
 * 2. 顺序优先：条目按记忆里的先后顺序进入，先到先得。
 * 3. 整条进出：某条放不下就整条排除，既不切半，也不跳过它去捡后面更小的条目——
 *    后面的条目优先级更低，插队会让"第 N 条被截断"的区间变得不可解释。
 * 4. 首条独占超预算：整份记忆一条都进不去时，[clipOversizedFirstEntry] 为 true 才允许
 *    按字符硬截断，并把这件事记在 [MemoryPreviewResult.oversizedEntry] 上；纯逻辑默认不截。
 */
internal object MemoryPreview {
    /** 条目之间用空行连接（"\n\n"），每条额外占 2 个字符。 */
    const val ENTRY_SEPARATOR_CHARS: Int = 2

    /** 段落分隔：一个换行 + 可选空白/回车 + 至少一个换行。 */
    private val ENTRY_BREAK = Regex("\\n[ \\t\\r]*\\n")

    /**
     * 把注入正文切成条目。
     *
     * 空白条目直接丢弃：它们不占预算，也不该出现在"被截断"列表里。
     */
    fun splitEntries(text: String): List<MemoryEntry> {
        if (text.isBlank()) return emptyList()
        return text.split(ENTRY_BREAK)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { index, body -> MemoryEntry(index = index + 1, text = body) }
    }

    fun plan(
        entries: List<MemoryEntry>,
        budget: MemoryBudgetSnapshot,
        clipOversizedFirstEntry: Boolean = false,
        fixedInjectedChars: Int = budget.fixedChars,
    ): MemoryPreviewResult {
        require(fixedInjectedChars in 0..budget.fixedChars)
        // 调用方可能传进来空白条目或乱序下标：这里重排成 1..n，保证"第几条"可复现。
        val normalized = entries
            .map { it.text.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { index, body -> MemoryEntry(index = index + 1, text = body) }

        var used = budget.fixedChars
        val included = mutableListOf<MemoryEntry>()
        val excluded = mutableListOf<MemoryEntry>()
        for (entry in normalized) {
            if (excluded.isNotEmpty()) {
                excluded += entry
                continue
            }
            val cost = entry.chars + if (included.isEmpty()) 0 else ENTRY_SEPARATOR_CHARS
            if (used + cost <= budget.totalChars) {
                included += entry
                used += cost
            } else {
                excluded += entry
            }
        }

        val oversized = normalized.firstOrNull()?.takeIf { included.isEmpty() && excluded.isNotEmpty() }
        val clippedBody = if (oversized != null && clipOversizedFirstEntry) {
            unicodePrefix(oversized.text, budget.availableChars)
        } else {
            ""
        }
        val injectedBody = if (included.isNotEmpty()) included.joinToString("\n\n") { it.text } else clippedBody

        val ranges = if (excluded.isEmpty()) {
            emptyList()
        } else {
            listOf(MemoryExcludedRange(excluded.first().index, excluded.last().index))
        }

        return MemoryPreviewResult(
            budget = budget,
            entries = normalized,
            included = included,
            excluded = excluded,
            excludedRanges = ranges,
            usedChars = fixedInjectedChars + injectedBody.length,
            oversizedEntry = oversized,
            oversizedInjectedChars = clippedBody.length,
            injectedBody = injectedBody,
            fixedInjectedChars = fixedInjectedChars,
        )
    }
}
