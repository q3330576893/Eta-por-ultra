package io.github.mangi.eta.agent.memory

import io.github.mangi.eta.core.LayeredSetting
import io.github.mangi.eta.core.SampleSettings
import io.github.mangi.eta.core.SettingsLayers
import io.github.mangi.eta.data.repository.AgentMemorySnapshot

/**
 * 文档知识库（KB）可复用实体：一个被索引的文档片段。
 *
 * 轻量版只做“文件名 + 全文关键词”倒排索引，不引入 embedding/向量库；
 * 成本与体积可控，边界见 [AgentFileKbIndex]。
 */
internal data class AgentKbDocument(
    val docId: String,
    val displayName: String,
    val absolutePath: String,
    /** 切分后的正文片段；全文关键词索引基于它，原文不常驻内存。 */
    val excerpt: String,
    val bytes: Long,
    val revision: String,
)

/** 单条 KB 检索命中：文件名命中与正文命中分别计分，结果有序。 */
internal data class AgentKbHit(
    val document: AgentKbDocument,
    val score: Int,
    val matchedTokens: List<String>,
)

/**
 * KB pin：把某份文档钉进会话级召回上下文，类似记忆 pin。
 * 与 [AgentMemoryContext] 不同，KB pin 只保存引用与分数，不把正文注入系统提示。
 */
internal data class AgentKbPin(
    val docId: String,
    val displayName: String,
    val absolutePath: String,
    val reason: String,
    val score: Int,
)

internal data class AgentMemoryContext(
    val enabled: Boolean,
    val revision: String,
    val byteSize: Int,
    val coreContent: String,
    val coreTruncated: Boolean,
    val headingIndex: String,
    val coreBudgetChars: Int,
    /** 本会话钉住的 KB 引用；默认空，保持旧行为与旧测试兼容。 */
    val kbPins: List<AgentKbPin> = emptyList(),
    /** Diagnostics describe the injected view only; the source document is never shortened. */
    val sourceCoreChars: Int = coreContent.length,
    val pinnedChars: Int = 0,
    val pinnedIncludedChars: Int = 0,
    val headingIndexTruncated: Boolean = false,
    val usedFallbackCore: Boolean = false,
) {
    val pinnedOverflow: Boolean get() = pinnedIncludedChars < pinnedChars
    companion object {
        val DISABLED = AgentMemoryContext(
            enabled = false,
            revision = "",
            byteSize = 0,
            coreContent = "",
            coreTruncated = false,
            headingIndex = "",
            coreBudgetChars = 0,
        )
    }
}

internal object AgentMemoryContextBuilder {
    fun empty(contextWindow: Int?): AgentMemoryContext = build(
        snapshot = AgentMemorySnapshot(
            content = "",
            revision = EMPTY_SHA256,
            byteSize = 0,
            lineCount = 0,
        ),
        contextWindow = contextWindow,
    )

    fun build(
        snapshot: AgentMemorySnapshot,
        contextWindow: Int?,
    ): AgentMemoryContext {
        val coreBudget = coreBudgetChars(contextWindow)
        val lines = snapshot.content.split('\n')
        val pinnedLines = BooleanArray(lines.size)
        lines.forEachIndexed { start, line ->
            if (PIN_HEADING.containsMatchIn(line)) {
                val level = headingLevel(line)
                var end = start + 1
                while (end < lines.size && (headingLevel(lines[end]) == 0 || headingLevel(lines[end]) > level)) end++
                for (index in start until end) pinnedLines[index] = true
            }
        }
        val coreStart = lines.indexOfFirst { it.trim() == CORE_HEADING }
        val coreRange = if (coreStart < 0) {
            0 until minOf(lines.size, CORE_FALLBACK_LINES)
        } else {
            val end = ((coreStart + 1) until lines.size)
                .firstOrNull { headingLevel(lines[it]) == 1 } ?: lines.size
            coreStart until end
        }
        val pinned = selectedLines(lines) { pinnedLines[it] }
        val ordinaryCore = selectedLines(lines) { it in coreRange && !pinnedLines[it] }
        val core = listOf(pinned, ordinaryCore).filter(String::isNotBlank).joinToString("\n\n")
        val headings = (lines.filter { PIN_HEADING.containsMatchIn(it) } +
            lines.filter { HEADING.matches(it.trimEnd()) }).distinct().joinToString("\n")
        val injected = unicodePrefix(core, coreBudget)
        return AgentMemoryContext(
            enabled = true,
            revision = snapshot.revision,
            byteSize = snapshot.byteSize,
            coreContent = injected,
            coreTruncated = core.length > injected.length,
            headingIndex = unicodePrefix(headings, MAX_HEADING_INDEX_CHARS),
            coreBudgetChars = coreBudget,
            sourceCoreChars = core.length,
            pinnedChars = pinned.length,
            pinnedIncludedChars = minOf(pinned.length, injected.length),
            headingIndexTruncated = headings.length > MAX_HEADING_INDEX_CHARS,
            usedFallbackCore = coreStart < 0,
        )
    }

    /**
     * 上下文窗口对应的核心记忆预算。
     *
     * 这是配置分层模型（3.4）的样例接入点：比例计算结果作为 DEFAULT 层注入 [LayeredSetting]，
     * 再经 [SettingsLayers.resolve] 解析。当前没有任何远端/设备/用户覆盖源接入，
     * 因此行为与改造前逐字节一致；后续接 DataStore/云控只需在此填入对应层。
     * 旧签名保持不变，所有既有调用方与测试无需改动。
     */
    fun coreBudgetChars(contextWindow: Int?): Int {
        val resolvedWindow = contextWindow?.takeIf { it > 0 } ?: DEFAULT_CONTEXT_WINDOW
        val computedDefault = (resolvedWindow / CONTEXT_WINDOW_DIVISOR)
            .coerceIn(MIN_CORE_CHARS, MAX_CORE_CHARS)
        val layered = LayeredSetting(
            key = SampleSettings.MEMORY_CORE_BUDGET_CHARS,
            default = computedDefault,
        )
        return SettingsLayers.resolve(layered)
    }

    private fun selectedLines(lines: List<String>, include: (Int) -> Boolean): String {
        val result = StringBuilder()
        var previous = -2
        lines.indices.filter(include).forEach { index ->
            if (result.isNotEmpty()) result.append(if (index == previous + 1) "\n" else "\n\n")
            result.append(lines[index])
            previous = index
        }
        return result.toString().trim()
    }

    private fun headingLevel(line: String): Int =
        ALL_HEADINGS.find(line)?.groupValues?.get(1)?.length ?: 0

    /** Budgets count UTF-16 characters, matching runtime; never leave half a surrogate pair. */
    private fun unicodePrefix(value: String, limit: Int): String {
        var end = minOf(value.length, limit.coerceAtLeast(0))
        if (end > 0 && end < value.length && value[end - 1].isHighSurrogate() && value[end].isLowSurrogate()) end--
        return value.substring(0, end)
    }

    private val ALL_HEADINGS = Regex("^(#{1,6})\\s+.+$")

    private val HEADING = Regex("^#{1,2}\\s+.+$")
    private const val CORE_HEADING = "# 核心记忆"
    /** 窗口未知时用于按比例分配记忆、世界书等注入预算的保守基准，不参与压缩判定。 */
    const val DEFAULT_CONTEXT_WINDOW = 128_000
    private const val CONTEXT_WINDOW_DIVISOR = 16
    private const val MIN_CORE_CHARS = 4_000
    private const val MAX_CORE_CHARS = 32_000
    private const val MAX_HEADING_INDEX_CHARS = 6_000
    private const val CORE_FALLBACK_LINES = 260
    private val PIN_HEADING = Regex("^#{1,3}\\s*(⛔|硬约束|最高优先级)")
    private const val EMPTY_SHA256 =
        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
}
