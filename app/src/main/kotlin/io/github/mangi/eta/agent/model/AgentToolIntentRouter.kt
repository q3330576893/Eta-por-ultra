package io.github.mangi.eta.agent.model

import java.util.Locale

/**
 * 轻量「意图 → 工具集」规则路由。
 *
 * 不做模型分类，只按关键词把用户首条请求归到四档：
 * - [ToolIntent.TRANSLATE] / [ToolIntent.SUMMARIZE] / [ToolIntent.CHAT]：纯文本任务，只给极少工具；
 * - [ToolIntent.GENERAL]：默认任务，给常驻核心工具，并按关键词预开相关工具组。
 *
 * 规则保持保守：拿不准就归 [ToolIntent.GENERAL]，宁可多给工具，不要漏能力。
 */
internal enum class ToolIntent {
    TRANSLATE,
    SUMMARIZE,
    CHAT,
    GENERAL,
}

internal object AgentToolIntentRouter {

    /**
     * 纯文本意图下仍保留的只读工具：追问澄清、当前时间位置，以及屏幕/文件/图片这类只读观察
     * 能力；动作类工具（启动应用、跳转链接、写计划）不下发，需要时再由 tool_search 解锁。
     */
    private val MINIMAL_TOOLS = setOf(
        "ask_user", "get_current_context", "observe_screen", "search_apps",
        "web_search", "fetch_url", "read_file", "list_directory", "read_image", "get_plan",
    )

    /**
     * 表示「需要先动设备/读资料」的混合任务词：句子里出现这些词时，即使带翻译/总结关键词也
     * 归 GENERAL，避免把"把屏幕上那条通知翻译成文字"这类任务误收进纯文本档。
     */
    private val TOOL_DEMAND_KEYWORDS = listOf(
        "屏幕", "通知", "文件", "读取", "短信", "截图", "网页", "浏览器", "应用", "目录",
        "图片", "录音", "账单", "联系人", "相册", "剪贴板", "历史", "链接", "网址",
    )

    /** 翻译类关键词。 */
    private val TRANSLATE_KEYWORDS = listOf(
        "翻译", "译成", "翻成", "转写", "translate", "translat", "render into",
    )

    /** 总结/提炼类关键词。 */
    private val SUMMARIZE_KEYWORDS = listOf(
        "总结", "概括", "摘要", "复述", "归纳", "梳理", "提要", "提炼",
        "summarize", "summary", "recap", "abstract", "digest",
    )

    /** 寒暄/闲聊类关键词。 */
    private val CHAT_KEYWORDS = listOf(
        "你好", "您好", "在吗", "在不在", "谢谢", "感谢", "辛苦了", "嗨", "hi", "hello", "hey", "闲聊",
    )

    /** 关键词 → 工具组；命中即把整组工具预开给模型。 */
    private val GROUP_KEYWORDS: Map<String, List<String>> = mapOf(
        AgentToolCatalogIndex.GROUP_SCREEN to listOf(
            "屏幕", "截图", "界面", "点击", "点一下", "点开", "滑动", "手势", "长按", "下拉",
            "按钮", "图标", "输入框", "定位到", "弹窗", "回到", "刷新", "微信", "qq",
        ),
        AgentToolCatalogIndex.GROUP_WEB to listOf(
            "网页", "浏览器", "网站", "网址", "链接", "抓取", "查资料", "搜一下资料", "站点",
        ),
        AgentToolCatalogIndex.GROUP_TERMINAL to listOf(
            "终端", "命令行", "shell", "脚本", "编译", "git", "代码", "目录", "apk", "安装包", "root", "日志",
        ),
        AgentToolCatalogIndex.GROUP_DEVICE to listOf(
            "闹钟", "计时器", "音量", "铃声", "勿扰", "静音", "亮度", "飞行模式", "播放", "暂停",
            "下一首", "手电筒", "热点", "蓝牙", "wifi", "定位", "通知", "网络", "卸载", "安装",
            "电量", "内存", "存储", "剪贴板",
        ),
        AgentToolCatalogIndex.GROUP_PHONE to listOf(
            "日程", "日历", "提醒", "会议", "约会", "行程", "联系人", "短信", "通话", "便签",
            "录音", "相册", "照片", "账单", "待办", "订单", "收藏", "机票", "酒店", "火车",
        ),
        AgentToolCatalogIndex.GROUP_MEMORY to listOf("记住", "记忆", "偏好", "以后"),
        AgentToolCatalogIndex.GROUP_SKILL to listOf("技能", "skill"),
        AgentToolCatalogIndex.GROUP_TASK to listOf("定时任务", "自动任务", "提醒任务", "周期任务", "计划任务"),
    )

    /** 一次预开最多几个组，避免路由把核心档又扩成全量。 */
    private const val MAX_PREDICTED_GROUPS = 3

    fun classify(prompt: String): ToolIntent {
        val text = normalize(prompt)
        if (text.isEmpty()) return ToolIntent.GENERAL
        // 翻译/总结只在「短句纯文本」时判定；句子里带需要动设备/读资料的词，或句子过长，
        // 都归 GENERAL，按混合任务给足工具，避免把屏幕/文件类任务误收进纯文本档。
        val needsTool = TOOL_DEMAND_KEYWORDS.any { text.contains(it) }
        if (text.length <= 12 && !needsTool && TRANSLATE_KEYWORDS.any { text.contains(it) }) {
            return ToolIntent.TRANSLATE
        }
        if (text.length <= 12 && !needsTool && SUMMARIZE_KEYWORDS.any { text.contains(it) }) {
            return ToolIntent.SUMMARIZE
        }
        // 寒暄只在「短句纯问候」时判定；带任务内容的长开场白仍归 GENERAL，避免误收工具。
        if (text.length <= 12 && CHAT_KEYWORDS.any { text.contains(it) }) return ToolIntent.CHAT
        return ToolIntent.GENERAL
    }

    /**
     * 该意图下常驻下发的工具：纯文本意图只给最少工具，其余给核心全集。
     */
    fun coreForIntent(intent: ToolIntent): Set<String> = when (intent) {
        ToolIntent.TRANSLATE, ToolIntent.SUMMARIZE, ToolIntent.CHAT -> MINIMAL_TOOLS
        ToolIntent.GENERAL -> AgentToolCatalogIndex.coreNames
    }

    /**
     * 按强关键词预测需要预开的工具组；返回稳定排序的组 id，最多 [MAX_PREDICTED_GROUPS] 个。
     * 纯文本意图不预开任何组。
     */
    fun predictGroups(prompt: String, intent: ToolIntent): Set<String> {
        if (intent != ToolIntent.GENERAL) return emptySet()
        val text = normalize(prompt)
        if (text.isEmpty()) return emptySet()
        val hits = GROUP_KEYWORDS.entries.mapNotNull { (groupId, keywords) ->
            if (keywords.any { text.contains(it) }) groupId else null
        }
        return hits.sorted().take(MAX_PREDICTED_GROUPS).toSet()
    }

    private fun normalize(prompt: String): String =
        prompt.trim().lowercase(Locale.ROOT)
}
