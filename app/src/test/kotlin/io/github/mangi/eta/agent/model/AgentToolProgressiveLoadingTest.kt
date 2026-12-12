package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.prompt.AgentToolPolicy
import io.github.mangi.eta.agent.prompt.ToolPolicyMode
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA2-015 渐进加载与 schema 压缩的离线单测。
 * 不触碰 Android 框架以外的运行时；目录构建、意图路由、延迟检索全部在本地可复现。
 * 注意：本文件未运行，等组织者统一编译。
 */
class AgentToolProgressiveLoadingTest {

    @Test
    fun autoProfilePublishesCoreAndSearchOnly() {
        val tools = buildTools(LocalToolProfile.AUTO, "帮我打开微信看看")
        val names = toolNames(tools)

        AgentToolCatalogIndex.coreNames.forEach { core ->
            assertTrue("核心工具 $core 必须常驻下发", core in names)
        }
        listOf("search_contacts", "terminal", "set_alarm", "grep_files", "browser_use")
            .forEach { deferred ->
                assertFalse("延迟工具 $deferred 不应常驻下发", deferred in names)
            }
        assertTrue("必须附带 tool_search 检索工具", "tool_search" in names)
    }

    @Test
    fun autoSchemaSerializedBytesWithinSixtyKb() {
        val tools = buildTools(LocalToolProfile.AUTO, "帮我打开微信看看")
        val bytes = tools.toString().toByteArray(Charsets.UTF_8)
        // 验收口径：默认请求 schema ≤ 60KB；实测值在断言消息里一并打印。
        assertTrue("自动档 schema 体积 ${bytes.size} 字节，应 ≤ 60000", bytes.size <= 60_000)
    }

    @Test
    fun fullProfileKeepsEveryCatalogTool() {
        val full = toolNames(buildTools(LocalToolProfile.FULL, "随便聊聊"))
        val catalog = AgentToolCatalog.build(
            terminalTools = true,
            browserTools = true,
            deviceDirectTools = true,
            deviceSensitiveReadTools = true,
            deviceSensitiveActionTools = true,
            skillGitHubDiscovery = true,
            skillGitHubInstall = true,
            memoryTools = true,
            memoryWritable = true,
            capabilities = AgentToolCapabilities(rootAvailable = true),
            localWebSearch = true,
        ).let(::toolNames)
        assertTrue("FULL 档必须保留目录全部工具", full.containsAll(catalog))
    }

    @Test
    fun chatProfileEmitsNoTools() {
        assertEquals(0, buildTools(LocalToolProfile.CHAT, "你好").length())
    }

    @Test
    fun intentRouterClassifiesOfflineSamples() {
        val samples = listOf(
            "你好，在吗" to ToolIntent.CHAT,
            "帮我把这段中文翻译成英文" to ToolIntent.TRANSLATE,
            "总结一下这篇文档的要点" to ToolIntent.SUMMARIZE,
            "现在几点了" to ToolIntent.GENERAL,
            "打开微信看看" to ToolIntent.GENERAL,
        )
        samples.forEach { (prompt, expected) ->
            assertEquals("意图分类：$prompt", expected, AgentToolIntentRouter.classify(prompt))
        }
    }

    @Test
    fun minimalIntentOnlyKeepsClarificationAndReadOnlyTools() {
        // 纯文本档保留追问澄清与屏幕/文件/图片等只读观察能力；动作类工具不下发。
        val expected = setOf(
            "ask_user", "get_current_context", "observe_screen", "search_apps",
            "web_search", "fetch_url", "read_file", "list_directory", "read_image", "get_plan",
        )
        listOf(ToolIntent.CHAT, ToolIntent.TRANSLATE, ToolIntent.SUMMARIZE).forEach { intent ->
            val kept = AgentToolIntentRouter.coreForIntent(intent)
            assertEquals(expected, kept)
        }
        assertTrue(
            "通用意图应保留核心全集",
            AgentToolIntentRouter.coreForIntent(ToolIntent.GENERAL).containsAll(AgentToolCatalogIndex.coreNames),
        )
    }

    @Test
    fun deferredToolSearchRecallsAtLeastNinetyFivePercent() {
        // 先构建一次自动档目录，刷新延迟索引。
        buildTools(LocalToolProfile.AUTO, "通用任务")

        val samples = listOf(
            "帮我定个明天早上 7 点的闹钟" to "set_alarm",
            "查一下我通讯录里的张三" to "search_contacts",
            "提取最近短信里的验证码" to "read_sms_code",
            "查一下我最近的账单消费" to "search_bills",
            "查一下我收藏保存的地点" to "search_saved_places",
            "看看最近录音里说了什么" to "search_recording_summaries",
            "搜一下微信聊天里的图片" to "search_wechat_chat_images",
            "把当前亮度调高一点" to "set_brightness",
            "给我新建一条系统便签" to "create_note",
            "查一下我订的酒店" to "search_hotels",
            "看看手机音量是多少" to "get_sound_state",
            "查一下系统闹钟列表" to "list_alarms",
            "用浏览器打开一个网页" to "browser_use",
            "找文件里包含某段文字的位置" to "grep_files",
            "跑一条 shell 命令" to "terminal",
            "记住用户的这个偏好" to "memory_write",
            "查看已安装的技能列表" to "skills_list",
            "建一个每天早上 8 点的定时任务" to "tasks_create",
            "在灵屏里打开一个应用" to "lingscreen_open_app",
            "读取之前的执行历史" to "conversation_history",
        )

        var matched = 0
        val misses = mutableListOf<String>()
        samples.forEach { (query, expected) ->
            val hits = AgentToolSearch.search(query, AgentToolDeferredIndex.all(), maxResults = 10)
            val selected = hits.map { it.entry.name }.toSet()
            if (expected in selected) matched++ else misses.add("$query -> 期望 $expected，实际 $selected")
        }

        val recall = matched.toDouble() / samples.size
        assertTrue("召回率 $recall 应 ≥ 0.95；未命中：${misses.joinToString("；")}", recall >= 0.95)
    }

    @Test
    fun searchReceiptBundlesDocsWithinBudget() {
        buildTools(LocalToolProfile.AUTO, "通用任务")
        val hits = AgentToolSearch.search("闹钟", AgentToolDeferredIndex.all(), maxResults = 5)
        assertTrue("应有命中候选", hits.isNotEmpty())

        val receipt = AgentToolSearch.receipt(hits, "闹钟", docsBudget = AgentToolSearch.DEFAULT_DOCS_BUDGET)
        val matches = receipt.getJSONArray("matches")
        val docs = receipt.getJSONArray("tool_docs")
        assertEquals(hits.size, matches.length())
        assertTrue("预算内至少带一条参数文档", docs.length() >= 1)

        var used = 0
        for (index in 0 until docs.length()) {
            used += docs.getJSONObject(index).toString().length
        }
        assertTrue("文档总长度应在预算内", used <= AgentToolSearch.DEFAULT_DOCS_BUDGET)
        assertTrue("未带文档的候选数已如实统计", receipt.getInt("docs_omitted") >= 0)
    }

    @Test
    fun everyBuiltInCatalogToolIsIndexed() {
        val catalog = AgentToolCatalog.build(
            terminalTools = true,
            browserTools = true,
            deviceDirectTools = true,
            deviceSensitiveReadTools = true,
            deviceSensitiveActionTools = true,
            skillGitHubDiscovery = true,
            skillGitHubInstall = true,
            memoryTools = true,
            memoryWritable = true,
            capabilities = AgentToolCapabilities(rootAvailable = true),
            localWebSearch = true,
        )
        val unindexed = toolNames(catalog).filterNot { AgentToolCatalogIndex.isIndexed(it) }
        assertTrue("内置工具都应登记索引，未登记：$unindexed", unindexed.isEmpty())
    }

    @Test
    fun mcpDeferredSearchBundlesSchemaAndUnlocksCall() {
        val mcpTools = JSONArray().put(
            JSONObject()
                .put("type", "function")
                .put(
                    "function",
                    JSONObject()
                        .put("name", "mcp_weather")
                        .put("description", "MCP 服务器「weather」提供的工具：查询指定城市的天气")
                        .put(
                            "parameters",
                            JSONObject()
                                .put("type", "object")
                                .put(
                                    "properties",
                                    JSONObject().put("city", JSONObject().put("type", "string")),
                                )
                                .put("required", JSONArray().put("city")),
                        ),
                ),
        )
        AgentToolDeferredIndex.refresh(key = null, localTools = JSONArray(), keptNames = emptySet(), additionalTools = mcpTools)

        val hits = AgentToolSearch.search("天气", AgentToolDeferredIndex.all(), maxResults = 5)
        assertTrue("MCP 工具应被检索命中", hits.any { it.entry.name == "mcp_weather" })

        val receipt = AgentToolSearch.receipt(hits, "天气")
        val docs = receipt.getJSONArray("tool_docs")
        assertTrue("MCP 命中工具应在预算内带回参数文档", docs.length() >= 1)
        val doc = docs.getJSONObject(0)
        val parameters = doc.optJSONObject("parameters")
        assertTrue("参数文档应保留 city 参数", parameters?.optJSONObject("properties")?.has("city") == true)
        assertTrue("参数文档应保留必填声明", parameters?.optJSONArray("required")?.toString()?.contains("city") == true)

        // 回执命中后登记解锁集合，闸口放行该 MCP 工具。
        val state = AgentToolUnlockState()
        state.unlockAll(hits.map { it.entry.name })
        assertTrue("解锁后的 MCP 工具应通过闸口", state.allows("mcp_weather", emptySet()))
        assertFalse("未解锁的其他 MCP 工具仍被拦截", state.allows("mcp_other", emptySet()))
    }

    @Test
    fun autoProfileIsListedAndFallbackIsAuto() {
        assertTrue("档位列表必须包含 AUTO", LocalToolProfile.values().contains(LocalToolProfile.AUTO))
        assertEquals("未知存储值兜底到 AUTO", LocalToolProfile.AUTO, LocalToolProfile.fromId(null))
        assertEquals("未知 id 兜底到 AUTO", LocalToolProfile.AUTO, LocalToolProfile.fromId("legacy-unknown"))
        assertEquals("持久化读不到偏好时兜底 AUTO", LocalToolProfile.AUTO, LocalToolProfileStore.current(null, null))
    }

    @Test
    fun deferredIndexExcludesPolicyAndWhitelistDeniedTools() {
        val allowed = setOf("read_file", "write_file")
        val policy = AgentToolPolicy(mode = ToolPolicyMode.ALLOW_LIST, allowedTools = allowed)
        AgentToolDeferredIndex.clear()
        AgentToolDirectory.build(
            terminalTools = true,
            browserTools = true,
            deviceDirectTools = true,
            deviceSensitiveReadTools = true,
            deviceSensitiveActionTools = true,
            skillGitHubDiscovery = true,
            skillGitHubInstall = true,
            memoryTools = true,
            memoryWritable = true,
            capabilities = AgentToolCapabilities(rootAvailable = true),
            localWebSearch = true,
            localProfile = LocalToolProfile.AUTO,
            policy = policy,
            restrictedToolNames = null,
            prompt = "通用任务",
            runKey = "p1a-run",
        )
        val deferred = AgentToolDeferredIndex.all("p1a-run").map { it.name }.toSet()
        assertTrue("延迟索引不应为空", deferred.isNotEmpty())
        assertTrue("策略/白名单外的工具不能进延迟索引", deferred.all { it in allowed })
        assertTrue("白名单内被收起的 write_file 仍可检索", "write_file" in deferred)
        val hits = AgentToolSearch.search("联系人", AgentToolDeferredIndex.all("p1a-run"), maxResults = 10)
        assertTrue("白名单外的联系人工具搜不到", hits.none { it.entry.name == "search_contacts" })
    }

    @Test
    fun mixedScreenTranslationRoutesGeneralAndKeepsReadOnlyTools() {
        val mixed = "把屏幕上那条通知翻译成文字"
        assertEquals("混合屏幕/通知任务不应归纯文本档", ToolIntent.GENERAL, AgentToolIntentRouter.classify(mixed))
        val tools = buildTools(LocalToolProfile.AUTO, mixed)
        val names = toolNames(tools)
        assertTrue("混合任务保留只读观察工具 observe_screen", "observe_screen" in names)
        assertTrue("混合任务保留只读文件工具 read_file", "read_file" in names)
        assertEquals("纯翻译短句仍归 TRANSLATE", ToolIntent.TRANSLATE, AgentToolIntentRouter.classify("把这段话翻译成英文"))
    }

    private fun buildTools(profile: LocalToolProfile, prompt: String): JSONArray =
        AgentToolDirectory.build(
            terminalTools = true,
            browserTools = true,
            deviceDirectTools = true,
            deviceSensitiveReadTools = true,
            deviceSensitiveActionTools = true,
            skillGitHubDiscovery = true,
            skillGitHubInstall = true,
            memoryTools = true,
            memoryWritable = true,
            capabilities = AgentToolCapabilities(rootAvailable = true),
            localWebSearch = true,
            localProfile = profile,
            policy = AgentToolPolicy(),
            prompt = prompt,
        )

    private fun toolNames(tools: JSONArray): Set<String> =
        (0 until tools.length()).mapNotNull { index ->
            tools.optJSONObject(index)?.optJSONObject("function")?.optString("name")
        }.filter { it.isNotEmpty() }.toSet()
}
