package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * 自动档下「被延迟加载」的工具快照。
 *
 * 每次目录组装时由 `AgentToolDirectory` 刷新：本地延迟工具从全量目录里剔除常驻集后登记，
 * MCP/插件工具按服务器和描述登记。执行侧的 `tool_search` 从这里取候选，避免把完整参数
 * schema 常驻进请求；命中后回执里再按预算带上对应工具的参数文档。
 *
 * 快照按「运行归属键」（runKey，取本次运行的 operationId）分组存储，不再是进程级单份：
 * 同一批内可并行跑多个子代理（`AgentLoop` 的 `supervisorScope` + `async`），后台复盘
 * 也在独立守护线程上与主运行并发，各运行的工具集（附加工具 / 白名单 / 档位）并不相同。
 * 若共用单份快照，后者组装目录会覆盖前者，导致前者检索不到自己收起的工具、或搜到自己
 * 根本没有的工具。检索时按同一归属键取快照；指定了归属键却查不到时返回空结果，绝不回落
 * 到别的任务的快照（避免串到其他运行的工具）；只有不带归属键的旧调用方才回落到最近快照兜底。
 */
internal object AgentToolDeferredIndex {

    /** `tool_search` 调用参数里携带归属键的字段名，由 `AgentModelClient` 注入。 */
    const val RUN_KEY_ARG = "runKey"

    /** 无归属键的旧调用方组装时使用的默认键（all(null) 仍走 latest 兜底）。 */
    private const val DEFAULT_KEY = "default"

    /** 快照条数上限：超出时清理最旧的归属键，避免长运行进程里 Map 无限增长。 */
    private const val MAX_KEYS = 64

    /** 一条延迟工具的可检索信息。[schema] 为原始 function 定义，未压缩；MCP 项可为空。 */
    data class DeferredEntry(
        val name: String,
        val groupId: String,
        val summary: String,
        val description: String,
        val keywords: String,
        val source: Source,
        val schema: JSONObject?,
    ) {
        enum class Source { LOCAL, MCP }
    }

    private val serverNameRegex = Regex("""MCP\s*服务器「([^」]+)」""")

    private val snapshots = mutableMapOf<String, List<DeferredEntry>>()

    /** 最近一次组装的快照，作为归属键缺失时的兜底。 */
    @Volatile
    private var latest: List<DeferredEntry> = emptyList()

    /**
     * 用本次目录的全量本地工具与附加工具重建快照，归到 [key] 名下。
     *
     * @param key 本次运行的归属键（operationId / sessionId）；为空时落到默认键。
     * @param localTools 全量本地工具（未按常驻集过滤前）。
     * @param keptNames 本次常驻下发的工具名，这些不进延迟快照。
     * @param additionalTools MCP/插件等附加工具 schema。
     */
    fun refresh(
        key: String? = null,
        localTools: JSONArray,
        keptNames: Set<String>,
        additionalTools: JSONArray,
    ) {
        val next = mutableListOf<DeferredEntry>()

        (0 until localTools.length()).forEach { index ->
            val tool = localTools.optJSONObject(index) ?: return@forEach
            val function = tool.optJSONObject("function") ?: return@forEach
            val name = function.optString("name")
            if (name.isEmpty() || name in keptNames) return@forEach
            val description = function.optString("description").orEmpty()
            val entry = AgentToolCatalogIndex.entryFor(name)
            next.add(
                DeferredEntry(
                    name = name,
                    groupId = entry?.groupId ?: AgentToolCatalogIndex.GROUP_DEVICE,
                    summary = entry?.summary ?: oneLine(description),
                    description = description,
                    keywords = entry?.keywords ?: description,
                    source = DeferredEntry.Source.LOCAL,
                    schema = function,
                ),
            )
        }

        (0 until additionalTools.length()).forEach { index ->
            val tool = additionalTools.optJSONObject(index) ?: return@forEach
            val function = tool.optJSONObject("function") ?: return@forEach
            val name = function.optString("name")
            if (name.isEmpty() || name in keptNames) return@forEach
            val description = function.optString("description").orEmpty()
            val serverName = serverNameRegex.find(description)?.groupValues?.getOrNull(1)
            next.add(
                DeferredEntry(
                    name = name,
                    groupId = "mcp:" + (serverName ?: "server"),
                    summary = oneLine(description),
                    description = description,
                    keywords = description,
                    source = DeferredEntry.Source.MCP,
                    schema = function,
                ),
            )
        }

        val resolved = key?.takeIf { it.isNotBlank() } ?: DEFAULT_KEY
        synchronized(snapshots) {
            snapshots[resolved] = next
            if (snapshots.size > MAX_KEYS) {
                val stale = snapshots.keys.filter { it != resolved }.take(snapshots.size - MAX_KEYS)
                stale.forEach { snapshots.remove(it) }
            }
        }
        latest = next
    }

    /**
     * 取归属键 [key] 名下的快照。
     *
     * 指定了归属键却没有该键快照时返回空列表（不回落别的任务快照）；归属键为空的旧调用方
     * 回落到最近一次快照兜底，不因缺键崩溃。
     */
    fun all(key: String? = null): List<DeferredEntry> {
        if (key.isNullOrBlank()) return latest
        return synchronized(snapshots) { snapshots[key] } ?: emptyList()
    }

    /** 本次运行是否存在已组装的延迟目录快照；供执行侧区分「无目录」与「目录为空」。 */
    fun hasSnapshot(key: String?): Boolean {
        if (key.isNullOrBlank()) return latest.isNotEmpty()
        return synchronized(snapshots) { snapshots.containsKey(key) }
    }

    fun lookup(name: String, key: String? = null): DeferredEntry? =
        all(key).firstOrNull { it.name == name }

    fun clear() {
        synchronized(snapshots) { snapshots.clear() }
        latest = emptyList()
    }

    private fun oneLine(text: String): String =
        text.replace(Regex("\\s+"), " ").trim().let { if (it.length > 80) it.take(79) + "…" else it }
}
