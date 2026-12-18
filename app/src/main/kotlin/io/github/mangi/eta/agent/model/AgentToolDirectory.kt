package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.prompt.AgentToolPolicy
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import org.json.JSONArray
import org.json.JSONObject

/**
 * 工具目录的唯一构建入口。
 *
 * 请求侧（[AgentModelClient]）与「当前生效提示词」预览共用这一份，
 * 避免两处各写一份 flag 导致"预览 19 个、实际发 34 个"这类对不上。
 *
 * 档位行为：
 * - [LocalToolProfile.CHAT]：不声明任何工具；
 * - [LocalToolProfile.FULL]：全量本地工具 + 附加工具，原样下发；
 * - [LocalToolProfile.AUTO]：只常驻核心/按意图预开的工具，其余进延迟目录，
 *   通过 `tool_search` 检索；附加工具（MCP/插件）同样延迟登记。
 */
internal object AgentToolDirectory {
    fun build(
        terminalTools: Boolean,
        browserTools: Boolean,
        deviceDirectTools: Boolean,
        deviceSensitiveReadTools: Boolean,
        deviceSensitiveActionTools: Boolean,
        appRuntimeInspectDeep: Boolean = false,
        skillGitHubDiscovery: Boolean,
        skillGitHubInstall: Boolean,
        memoryTools: Boolean,
        memoryWritable: Boolean,
        capabilities: AgentToolCapabilities,
        localWebSearch: Boolean,
        localProfile: LocalToolProfile,
        policy: AgentToolPolicy,
        additionalTools: JSONArray? = null,
        restrictedToolNames: Set<String>? = null,
        rewriteReply: Boolean = false,
        prompt: String = "",
        runKey: String? = null,
    ): JSONArray {
        if (rewriteReply) return JSONArray()
        // 纯聊天档不声明任何工具，请求里也不会带 tools 字段。
        if (localProfile == LocalToolProfile.CHAT) return JSONArray()

        val catalogTools = AgentToolCatalog.build(
            terminalTools = terminalTools,
            browserTools = browserTools,
            deviceDirectTools = deviceDirectTools,
            deviceSensitiveReadTools = deviceSensitiveReadTools,
            deviceSensitiveActionTools = deviceSensitiveActionTools,
            appRuntimeInspectDeep = appRuntimeInspectDeep,
            skillGitHubDiscovery = skillGitHubDiscovery,
            skillGitHubInstall = skillGitHubInstall,
            memoryTools = memoryTools,
            memoryWritable = memoryWritable,
            capabilities = capabilities,
            localWebSearch = localWebSearch,
        )

        val tools = if (localProfile == LocalToolProfile.AUTO) {
            progressiveLoading(catalogTools, prompt, additionalTools, restrictedToolNames, runKey, policy)
        } else {
            JSONArray().also { target ->
                appendAll(catalogTools, target)
                if (additionalTools != null) appendAll(additionalTools, target)
            }
        }

        val policyTools = policy.filterTools(tools)
        return if (restrictedToolNames == null) {
            policyTools
        } else JSONArray().also { filtered ->
            for (index in 0 until policyTools.length()) {
                val schema = policyTools.getJSONObject(index)
                if (schema.optJSONObject("function")?.optString("name") in restrictedToolNames) filtered.put(schema)
            }
        }
    }

    /**
     * 自动档渐进加载：按意图选出常驻工具集，压缩描述；全量目录与附加工具写入延迟索引，
     * 供 `tool_search` 按需检索。
     */
    private fun progressiveLoading(
        catalogTools: JSONArray,
        prompt: String,
        additionalTools: JSONArray?,
        restrictedToolNames: Set<String>?,
        runKey: String?,
        policy: AgentToolPolicy,
    ): JSONArray {
        val availableNames = namesOf(catalogTools)
        val intent = AgentToolIntentRouter.classify(prompt)
        val keep = AgentToolIntentRouter.coreForIntent(intent)
            .filter { it in availableNames }
            .toMutableSet()
        val predictedGroups = AgentToolIntentRouter.predictGroups(prompt, intent)
        AgentToolCatalogIndex.deferredEntries.forEach { entry ->
            if (entry.groupId in predictedGroups && entry.name in availableNames) keep += entry.name
        }
        // 白名单（后台审查等）显式点名的工具必须常驻，不能被渐进加载收进延迟目录。
        restrictedToolNames?.let { keep += it }

        val published = JSONArray()
        for (index in 0 until catalogTools.length()) {
            val schema = catalogTools.getJSONObject(index)
            val name = schema.optJSONObject("function")?.optString("name").orEmpty()
            if (name in keep) published.put(schema)
        }
        AgentToolSchemaCompactor.compactLocal(published)
        AgentToolSearch.appendTo(published)

        // 延迟索引只登记「本次本就有权下发」的工具：策略禁用、白名单外的工具不能被 tool_search
        // 搜到名字、用途或参数说明；执行侧三道检查之外，检索侧也不暴露未授权能力。
        val eligibleLocal = whitelistFilter(policy.filterTools(catalogTools), restrictedToolNames)
        val eligibleAdditional = whitelistFilter(
            policy.filterTools(additionalTools ?: JSONArray()),
            restrictedToolNames,
        )
        AgentToolDeferredIndex.refresh(
            key = runKey,
            localTools = eligibleLocal,
            keptNames = keep,
            additionalTools = eligibleAdditional,
        )
        return published
    }

    /** 非空白名单时只保留白名单内的工具；白名单为空（null）表示不额外裁剪。 */
    private fun whitelistFilter(tools: JSONArray, restricted: Set<String>?): JSONArray {
        if (restricted == null) return tools
        val filtered = JSONArray()
        for (index in 0 until tools.length()) {
            val schema = tools.optJSONObject(index) ?: continue
            if (schema.optJSONObject("function")?.optString("name") in restricted) filtered.put(schema)
        }
        return filtered
    }

    private fun appendAll(source: JSONArray, target: JSONArray) {
        for (index in 0 until source.length()) {
            source.opt(index)?.let { target.put(it) }
        }
    }

    private fun namesOf(tools: JSONArray): Set<String> =
        (0 until tools.length()).mapNotNull { index ->
            tools.optJSONObject(index)?.optJSONObject("function")?.optString("name")
        }.filter { it.isNotEmpty() }.toSet()
}
