package io.github.mangi.eta.agent.model

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * 渐进加载的检索入口：`tool_search` 工具的 schema 定义、离线匹配与回执组装。
 *
 * 匹配规则（纯本地、无模型）：
 * - 英文/数字按下划线拆成词，中文按单字做子串匹配；
 * - 先按「全部词命中」(AND) 收窄，为空再回退到「任一词命中」(OR)；
 * - `+词` 表示必须命中；`select:名字` 按工具名精确匹配；
 * - 打分后按分数降序、名字升序稳定排序，结果顺序不随轮次抖动。
 */
internal object AgentToolSearch {

    const val TOOL_NAME = "tool_search"

    /** 回执里附带参数文档的字符预算（JSON 序列化后）。 */
    const val DEFAULT_DOCS_BUDGET = 6_000

    /** 单次返回候选上限。 */
    const val MAX_RESULTS = 20

    internal const val DEFAULT_RESULTS = 5

    fun appendTo(tools: JSONArray) {
        tools.put(
            AgentToolSchema.function(
                name = TOOL_NAME,
                description =
                    "检索本次未常驻下发的延迟工具（本地设备/文件/终端/个人数据与 MCP 工具），" +
                        "按名称、用途说明和中文关键词匹配。返回候选工具的用途、所属组与参数文档；" +
                        "需要用某个工具时先调用本工具找到它，再按返回的参数名调用目标工具。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put(
                                "query",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "想找的能力或关键词，例如「闹钟」「联系人」「shell 命令」「账单」"),
                            )
                            .put(
                                "max_results",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("minimum", 1)
                                    .put("maximum", MAX_RESULTS)
                                    .put("description", "最多返回候选数量，默认 $DEFAULT_RESULTS，上限 $MAX_RESULTS"),
                            ),
                    )
                    .put("required", JSONArray().put("query")),
            ),
        )
    }

    data class Hit(
        val entry: AgentToolDeferredIndex.DeferredEntry,
        val score: Int,
    )

    fun search(
        query: String,
        entries: List<AgentToolDeferredIndex.DeferredEntry>,
        maxResults: Int = DEFAULT_RESULTS,
    ): List<Hit> {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isEmpty()) return emptyList()
        val parsed = parseQuery(normalizedQuery)
        if (parsed.required.isEmpty() && parsed.optional.isEmpty()) return emptyList()

        val scored = entries.map { entry ->
            val exact = parsed.exactName != null && entry.name.equals(parsed.exactName, ignoreCase = true)
            val score = score(entry, parsed.exactName, parsed.required, parsed.optional)
            MatchCandidate(entry, score, exact)
        }

        val matched = scored.filter { candidate ->
            if (parsed.exactName != null) candidate.exact
            else {
                val requiredHit = parsed.required.all { term -> hits(candidate.entry, term) }
                requiredHit && (parsed.optional.isEmpty() || parsed.optional.any { hits(candidate.entry, it) })
            }
        }

        val andMatches = matched.filter { candidate ->
            parsed.optional.isNotEmpty() && parsed.optional.all { hits(candidate.entry, it) }
        }
        val pool = when {
            andMatches.isNotEmpty() -> andMatches
            matched.isNotEmpty() -> matched
            else -> scored.filter { candidate ->
                parsed.required.isEmpty() && parsed.optional.any { hits(candidate.entry, it) }
            }
        }

        return pool
            .filter { it.score > 0 }
            .sortedWith(compareByDescending<MatchCandidate> { it.score }.thenBy { it.entry.name })
            .take(maxResults.coerceIn(1, MAX_RESULTS))
            .map { Hit(it.entry, it.score) }
    }

    /** 本次运行没有可检索的延迟目录时的回执：不回落别的任务快照，提示直接调用或重发任务。 */
    fun receiptNoDirectory(query: String): JSONObject =
        JSONObject()
            .put("ok", true)
            .put("query", query)
            .put("count", 0)
            .put("matches", JSONArray())
            .put("tool_docs", JSONArray())
            .put("docs_omitted", 0)
            .put("message", "本次运行没有可检索的工具目录，请直接调用需要的工具或重新发起任务。")

    /** 组装搜索回执：候选清单 + 预算内的参数文档。 */
    fun receipt(
        hits: List<Hit>,
        query: String,
        docsBudget: Int = DEFAULT_DOCS_BUDGET,
    ): JSONObject {
        val matches = JSONArray()
        val docs = JSONArray()
        var used = 0
        var omitted = 0

        hits.forEach { hit ->
            val entry = hit.entry
            matches.put(
                JSONObject()
                    .put("tool", entry.name)
                    .put("group", entry.groupId)
                    .put("group_label", AgentToolCatalogIndex.groupLabel(entry.groupId))
                    .put("summary", entry.summary),
            )
            val schema = entry.schema
            if (schema != null) {
                val docText = schema.toString()
                if (used + docText.length <= docsBudget) {
                    used += docText.length
                    docs.put(schema)
                } else {
                    omitted += 1
                }
            } else {
                omitted += 1
            }
        }

        return JSONObject()
            .put("ok", true)
            .put("query", query)
            .put("count", hits.size)
            .put("matches", matches)
            .put("tool_docs", docs)
            .put("docs_omitted", omitted)
            .put(
                "message",
                if (hits.isEmpty()) "没有匹配的延迟工具；换更短的中文关键词或直接描述要做的事。"
                else "按返回的 tool 名调用目标工具；参数名以 tool_docs 中的 schema 为准。",
            )
    }

    private data class MatchCandidate(
        val entry: AgentToolDeferredIndex.DeferredEntry,
        val score: Int,
        val exact: Boolean,
    )

    private fun score(
        entry: AgentToolDeferredIndex.DeferredEntry,
        exactName: String?,
        required: List<String>,
        optional: List<String>,
    ): Int {
        if (exactName != null) return if (entry.name.equals(exactName, ignoreCase = true)) 100 else 0
        val terms = required + optional
        var total = 0
        terms.forEach { term ->
            when {
                entry.name.equals(term, ignoreCase = true) -> total += 100
                entry.name.contains(term, ignoreCase = true) -> total += 40
                entry.keywords.contains(term, ignoreCase = true) -> total += 20
                entry.summary.contains(term, ignoreCase = true) -> total += 10
                entry.description.contains(term, ignoreCase = true) -> total += 6
            }
        }
        return total
    }

    private fun hits(entry: AgentToolDeferredIndex.DeferredEntry, term: String): Boolean =
        entry.name.contains(term, ignoreCase = true) ||
            entry.keywords.contains(term, ignoreCase = true) ||
            entry.summary.contains(term, ignoreCase = true) ||
            entry.description.contains(term, ignoreCase = true)

    private data class ParsedQuery(
        val exactName: String?,
        val required: List<String>,
        val optional: List<String>,
    )

    private fun parseQuery(query: String): ParsedQuery {
        val lower = query.lowercase(Locale.ROOT)
        var exactName: String? = null
        val selectMatches = Regex("select:([a-z0-9_]+)").findAll(lower).toList()
        selectMatches.forEach { match -> exactName = match.groupValues[1] }
        val wordsOnly = selectMatches.fold(lower) { text, match -> text.replace(match.value, " ") }

        val required = mutableListOf<String>()
        val optional = mutableListOf<String>()
        Regex("[+]?[a-z0-9_]+").findAll(wordsOnly).forEach { match ->
            val raw = match.value
            if (raw.startsWith("+")) required += raw.substring(1) else optional += raw
        }
        wordsOnly.toCharArray().filter { it.code in 0x4E00..0x9FFF }.forEach { optional += it.toString() }
        return ParsedQuery(exactName, required.distinct(), optional.filter { it.isNotBlank() }.distinct())
    }
}
