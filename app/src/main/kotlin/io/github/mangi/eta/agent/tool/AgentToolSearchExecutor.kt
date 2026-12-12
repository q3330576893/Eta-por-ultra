package io.github.mangi.eta.agent.tool

import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.model.AgentToolDeferredIndex
import io.github.mangi.eta.agent.model.AgentToolSearch
import org.json.JSONObject

/**
 * `tool_search` 的执行侧：从本次运行的延迟目录里检索候选工具，并按预算带回参数文档。
 *
 * 目录快照由 `AgentToolDirectory` 在组装请求时刷新；这里只做只读检索与回执拼装，
 * 不持有任何执行状态。参数非法或快照为空时返回结构化错误，不抛异常到工具分发层。
 */
internal object AgentToolSearchExecutor {

    fun execute(arguments: JSONObject): AgentModelClient.ToolResult {
        val query = arguments.optString("query").trim()
        if (query.isEmpty()) {
            return AgentModelClient.ToolResult(
                content = JSONObject()
                    .put("ok", false)
                    .put("code", "BAD_ARGUMENTS")
                    .put("message", "query 不能为空：用中文关键词或用途描述要找的工具。")
                    .toString(),
            )
        }

        val maxResults = arguments.optInt("max_results", AgentToolSearch.DEFAULT_RESULTS)
        val runKey = arguments.optString(AgentToolDeferredIndex.RUN_KEY_ARG).ifBlank { null }
        // 指定了归属键却没有本次运行的目录快照：不回落别的任务快照，返回空目录回执。
        if (runKey != null && !AgentToolDeferredIndex.hasSnapshot(runKey)) {
            return AgentModelClient.ToolResult(content = AgentToolSearch.receiptNoDirectory(query).toString())
        }
        val hits = AgentToolSearch.search(
            query = query,
            entries = AgentToolDeferredIndex.all(runKey),
            maxResults = maxResults,
        )
        val receipt = AgentToolSearch.receipt(hits = hits, query = query)
        return AgentModelClient.ToolResult(content = receipt.toString())
    }
}
