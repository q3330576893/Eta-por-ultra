package io.github.mangi.eta.agent.tool

import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.introspection.RuntimeInspectionEngine
import io.github.mangi.eta.agent.device.introspection.RuntimeInspectionTier
import io.github.mangi.eta.agent.device.introspection.RuntimeViewNode
import io.github.mangi.eta.agent.device.introspection.RuntimeViewTree
import io.github.mangi.eta.agent.device.introspection.ViewHierarchyParser
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.model.AppRuntimeInspectToolCatalog
import org.json.JSONArray
import org.json.JSONObject

/**
 * `app_runtime_inspect` 的执行与呈现。
 *
 * 只做三件事：把 Root 输出交给 [RuntimeInspectionEngine]（固定命令、参数白名单），
 * 用 [ViewHierarchyParser] 解析成节点树（顺带脱敏），再压成模型能直接读的紧凑文本。
 * 不在这里读写设置，深度档由调用方注入 [deepEnabled]。
 */
internal class AppRuntimeInspectTool(
    private val root: BoundedRootCommandExecutor,
    private val deepEnabled: () -> Boolean,
) {
    private val engine = RuntimeInspectionEngine { command, timeoutMillis ->
        val result = root.execute(command, timeoutMillis = timeoutMillis, maxOutputBytes = 512 * 1024)
        if (!result.ok) null else result.stdout.ifBlank { result.stderr }
    }

    fun execute(args: JSONObject): AgentModelClient.ToolResult {
        val target = args.optString("target", "view_tree").trim().ifEmpty { "view_tree" }
        val tier = if (deepEnabled()) RuntimeInspectionTier.DEEP else RuntimeInspectionTier.STANDARD
        val outcome = engine.execute(target, args, tier)
        val error = outcome.error
        if (!outcome.ok) {
            return failure(error?.code() ?: "RUNTIME_INSPECT_FAILED", error?.message().orEmpty())
        }
        return when (target) {
            "windows" -> success(envelope(target, outcome.output.trim().take(MAX_RAW_CHARS)), sensitive = false)
            "self_check" -> success(envelope(target, outcome.output.trim().take(MAX_RAW_CHARS)), sensitive = false)
            "heap_instances" -> success(envelope(target, outcome.output.trim().take(MAX_RAW_CHARS)), sensitive = true)
            else -> {
                val tree = ViewHierarchyParser.parse(outcome.output)
                val body = when (target) {
                    "list" -> renderRows(tree)
                    "find" -> renderFind(tree, args.optString("query"))
                    else -> renderTree(tree)
                }
                success(envelope(target, body, tree), sensitive = true)
            }
        }
    }

    private fun envelope(target: String, body: String, tree: RuntimeViewTree? = null): String =
        JSONObject().apply {
            put("target", target)
            if (tree != null) {
                put("package", tree.packageName.orEmpty())
                put("activity", tree.activity.orEmpty())
                put("nodes", tree.totalNodes)
                put("truncated", tree.truncated)
            }
            put("content", body)
            put("notice", MASK_NOTICE)
        }.toString()

    private fun renderTree(tree: RuntimeViewTree, limit: Int = MAX_TREE_LINES): String {
        if (tree.nodes.isEmpty()) return NO_VIEW_HIERARCHY
        val lines = ArrayList<String>(limit)
        fun walk(node: RuntimeViewNode) {
            if (lines.size >= limit) return
            lines += buildString {
                repeat(node.depth.coerceAtMost(12)) { append("  ") }
                append(node.shortClassName)
                node.resourceId?.let { append(" #").append(it.substringAfter('/')) }
                node.bounds?.let { append(" [").append(it.left).append(',').append(it.top).append(']') }
                if (node.children.isEmpty()) node.text?.let { append(" \" ").append(it.take(MAX_TEXT_CHARS)).append(" \"") }
            }
            node.children.forEach(::walk)
        }
        tree.nodes.forEach(::walk)
        val header = "${tree.activity ?: tree.packageName.orEmpty()} 共 ${tree.totalNodes} 个节点"
        return (listOf(header) + lines + if (tree.truncated) listOf("…已截断，可用 find 精确查找") else emptyList())
            .joinToString("\n")
    }

    private fun renderRows(tree: RuntimeViewTree): String {
        val rows = tree.listRows()
        if (rows.isEmpty()) return "没有提取到成行的列表项，可改用 target=view_tree 看层级。"
        return rows.mapIndexed { index, row -> "${index + 1}. ${row.text}" }.joinToString("\n")
    }

    private fun renderFind(tree: RuntimeViewTree, query: String): String {
        if (query.isBlank()) return "find 需要 query（文字片段或 app:id/xxx）。"
        val hits = tree.find(query)
        if (hits.isEmpty()) return "没有匹配「$query」的节点。"
        return hits.map { node ->
            buildString {
                append(node.shortClassName)
                node.resourceId?.let { append(" #").append(it) }
                node.bounds?.let { append(" [").append(it.top).append(']') }
                node.text?.let { append(" \"").append(it.take(MAX_TEXT_CHARS)).append('"') }
            }
        }.joinToString("\n")
    }

    private fun success(payload: String, sensitive: Boolean): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(content = payload, sensitive = sensitive)

    private fun failure(code: String, message: String): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(
            content = JSONObject().put("ok", false).put("code", code).put("message", message).toString(),
        )

    companion object {
        const val MAX_TREE_LINES = 200
        const val MAX_TEXT_CHARS = 120
        const val MAX_RAW_CHARS = 12_000
        const val NO_VIEW_HIERARCHY = "没有读到视图层级：目标应用可能未在前台，或该窗口禁止 dump。"
        const val MASK_NOTICE = "密码框与鉴权字段已脱敏"
    }
}
