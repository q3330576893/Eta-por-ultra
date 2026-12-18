package io.github.mangi.eta.agent.model

/**
 * 内置工具的静态索引（渐进加载的目录事实源）。
 *
 * 这里只登记「名字 / 所属组 / 一句话用途 / 中文检索词」，不复制任何执行逻辑：
 * - [coreNames]：自动档常驻下发的核心工具；
 * - 其余工具全部进延迟目录，模型用 `tool_search` 按关键词找到后再按需暴露；
 * - 组 id 稳定、排序固定，避免前缀随轮次抖动。
 *
 * 新增工具时必须在对应组补一条登记，否则自动档下它既不会常驻、也搜不到。
 */
internal object AgentToolCatalogIndex {

    /** 索引条目。[summary] 给模型看一句话用途，[keywords] 只参与关键词匹配与加分。 */
    data class Entry(
        val name: String,
        val groupId: String,
        val summary: String,
        val keywords: String,
        val core: Boolean = false,
    )

    const val GROUP_BASIC = "basic"
    const val GROUP_SCREEN = "screen"
    const val GROUP_WEB = "web"
    const val GROUP_FILE = "file"
    const val GROUP_TERMINAL = "terminal"
    const val GROUP_DEVICE = "device"
    const val GROUP_PHONE = "phone"
    const val GROUP_PERSONAL = "personal"
    const val GROUP_MEMORY = "memory"
    const val GROUP_SKILL = "skill"
    const val GROUP_TASK = "task"
    const val GROUP_VIRTUAL = "virtual"
    const val GROUP_CONVERSATION = "conversation"

    /** 组面向模型的短名；与 [summary] 配合出现在搜索回执里。 */
    fun groupLabel(groupId: String): String = when (groupId) {
        GROUP_BASIC -> "基础交互"
        GROUP_SCREEN -> "屏幕观察与 GUI 操作"
        GROUP_WEB -> "网页读取与浏览器"
        GROUP_FILE -> "文件读写"
        GROUP_TERMINAL -> "终端与命令"
        GROUP_DEVICE -> "设备控制与状态读取"
        GROUP_PHONE -> "日程、便签与系统开关"
        GROUP_PERSONAL -> "个人数据读取"
        GROUP_MEMORY -> "持久记忆"
        GROUP_SKILL -> "技能"
        GROUP_TASK -> "定时/自动化任务"
        GROUP_VIRTUAL -> "灵屏（虚拟显示）"
        GROUP_CONVERSATION -> "执行历史"
        else -> groupId
    }

    private val ENTRIES: List<Entry> = listOf(
        // —— 核心（常驻）——
        Entry("ask_user", GROUP_BASIC, "向用户提一个带选项的问题，本轮暂停等待选择。", "用户提问 选择 确认 拍板 ask user", core = true),
        Entry("ask_user_question", GROUP_BASIC, "弹出原生交互式选择框（多题、多选、推荐项），用户提交后继续。", "用户提问 选择框 澄清 偏好 方案分歧 ask user question", core = true),
        Entry("get_current_context", GROUP_BASIC, "获取当前时间、时区和最近位置。", "时间 今天 明天 位置 地点 context", core = true),
        Entry("observe_screen", GROUP_BASIC, "观察当前屏幕，返回 UI 树与节点，必要时附截图。", "屏幕 截图 界面 观察 节点 observe screen", core = true),
        Entry("search_apps", GROUP_BASIC, "搜索本机已安装应用，返回名称和包名。", "应用 安装 包名 搜索 apps", core = true),
        Entry("launch_app", GROUP_BASIC, "在真机上启动一个已安装应用。", "打开 应用 启动 launch app", core = true),
        Entry("open_uri", GROUP_BASIC, "把确定有效的 URI 交给外部应用处理。", "链接 网址 跳转 uri deep link", core = true),
        Entry("web_search", GROUP_BASIC, "本地联网搜索网页，返回标题、链接和摘要。", "搜索 联网 网页 资料 web search", core = true),
        Entry("fetch_url", GROUP_BASIC, "读取静态 HTTP(S) 网页正文。", "网页 抓取 链接 正文 fetch url", core = true),
        Entry("read_file", GROUP_BASIC, "读取 UTF-8 文本文件。", "文件 读取 读文件 read file", core = true),
        Entry("list_directory", GROUP_BASIC, "列出目录下的直接子项。", "目录 文件夹 列出 list directory", core = true),
        Entry("read_image", GROUP_BASIC, "读取一张图片或视频帧内容。", "图片 读图 视频帧 image", core = true),
        Entry("get_plan", GROUP_BASIC, "读取本轮运行已保存的任务计划和成功回执。", "计划 步骤 回执 plan", core = true),
        Entry("update_plan", GROUP_BASIC, "创建/更新本轮多步任务计划。", "计划 步骤 更新 任务 plan", core = true),

        // —— 屏幕观察与 GUI 操作 ——
        Entry("tap", GROUP_SCREEN, "点击屏幕坐标。", "点击 触摸 tap"),
        Entry("tap_area", GROUP_SCREEN, "点击坐标区域。", "点击区域 坐标 tap area"),
        Entry("tap_smart", GROUP_SCREEN, "灵屏智能点击（仅灵屏会话可用）。", "智能点击 tap smart"),
        Entry("locate_on_screen", GROUP_SCREEN, "按最新 UI 树文字/描述定位候选节点。", "定位 查找节点 locate"),
        Entry("tap_element", GROUP_SCREEN, "点击 UI 树中的节点。", "点击元素 控件 tap element"),
        Entry("long_press", GROUP_SCREEN, "长按坐标。", "长按 long press"),
        Entry("long_press_element", GROUP_SCREEN, "长按 UI 树节点。", "长按元素 控件 long press element"),
        Entry("swipe", GROUP_SCREEN, "滑动坐标。", "滑动 拖动 swipe"),
        Entry("scroll", GROUP_SCREEN, "按方向滚动屏幕。", "滚动 翻页 scroll"),
        Entry("scroll_element", GROUP_SCREEN, "滚动 UI 树节点。", "滚动元素 列表 scroll element"),
        Entry("type_text", GROUP_SCREEN, "向输入框写入文本。", "输入 打字 键入 type text"),
        Entry("input_text", GROUP_SCREEN, "旧版输入文本（兼容旧会话）。", "输入文本 填写"),
        Entry("replace_text", GROUP_SCREEN, "旧版替换文本（兼容旧会话）。", "替换文本 改写"),
        Entry("clear_text", GROUP_SCREEN, "旧版清空文本（兼容旧会话）。", "清空 清除输入"),
        Entry("paste_text", GROUP_SCREEN, "旧版粘贴文本（兼容旧会话）。", "粘贴"),
        Entry("set_clipboard", GROUP_SCREEN, "写入系统剪贴板。", "剪贴板 复制 写入 clipboard"),
        Entry("get_clipboard", GROUP_SCREEN, "读取系统剪贴板。", "剪贴板 读取 clipboard"),
        Entry("press_key", GROUP_SCREEN, "按系统按键（返回等）。", "按键 返回键 主页键 press key"),
        Entry("wait", GROUP_SCREEN, "等待指定毫秒。", "等待 停顿 wait"),
        Entry("wait_for_text", GROUP_SCREEN, "等待界面出现指定文字。", "等待文字 等待出现"),
        Entry("wait_for_package", GROUP_SCREEN, "等待指定应用/页面出现。", "等待应用 等待页面"),
        Entry("open_system_panel", GROUP_SCREEN, "打开系统面板/下拉栏。", "系统面板 控制中心 下拉栏"),

        // —— 网页 ——
        Entry("browser_use", GROUP_WEB, "离屏浏览器执行 JS、登录、页面交互。", "浏览器 网页 登录 打开网站 browser"),
        Entry("image_search", GROUP_WEB, "联网搜索图片。", "图片 搜图 插画 image search"),

        // —— 文件 ——
        Entry("write_file", GROUP_FILE, "创建或完整覆盖/追加 UTF-8 文件。", "文件 写入 保存 write file"),
        Entry("edit_file", GROUP_FILE, "精确替换文件中的旧文本。", "编辑文件 修改文件 edit file"),
        Entry("stat_file", GROUP_FILE, "查询文件/目录路径、类型、大小。", "文件属性 文件信息 stat"),
        Entry("glob_files", GROUP_FILE, "按路径模式递归查找文件。", "通配 查找文件 glob"),
        Entry("grep_files", GROUP_FILE, "在文本文件中搜索字面内容。", "搜索文件 文本搜索 grep"),

        // —— 终端 ——
        Entry("terminal", GROUP_TERMINAL, "Android/Linux Shell 命令会话。", "终端 命令行 shell 命令"),
        Entry("terminal_job", GROUP_TERMINAL, "提交后台终端任务并在完成时通知。", "终端 后台任务 定时命令 job"),
        Entry("terminal_daemon", GROUP_TERMINAL, "常驻后台终端服务。", "终端 常驻服务 daemon"),

        // —— 设备控制与状态读取 ——
        Entry("device_info", GROUP_DEVICE, "读取设备状态、网络、应用详情、显示/声音/开关状态、内存与存储排行、系统设置与日志。", "设备状态 电量 电池 网络 应用信息 显示 亮度 声音 音量 开关 热点 内存 存储 排行 设置 日志 status network device info"),
        Entry("device_control", GROUP_DEVICE, "调节音量、媒体播放、手电筒、亮度、息屏、铃声、勿扰、热点、系统开关与设置、应用状态。", "音量 媒体 播放 手电筒 亮度 息屏 铃声 静音 震动 勿扰 热点 开关 设置 应用状态 停止 冻结 volume media flashlight brightness dnd hotspot control"),
        Entry("read_credentials", GROUP_DEVICE, "提取最近短信验证码或读取已保存的 Wi-Fi 密码。", "验证码 短信验证码 无线 密码 wifi credentials otp"),
        Entry("inspect_app", GROUP_DEVICE, "读取应用版本、UID、安装来源与权限。", "应用信息 查看应用 inspect app"),
        Entry(
            "app_runtime_inspect",
            GROUP_DEVICE,
            "读取前台应用的视图树、窗口栈或按文字找节点；有 Root 时零注入。",
            "运行时透视 视图树 界面结构 view tree 控件",
        ),
        Entry("set_alarm", GROUP_DEVICE, "直接创建系统闹钟。", "闹钟 新建闹钟 alarm"),
        Entry("set_timer", GROUP_DEVICE, "直接创建系统计时器。", "计时器 定时器 倒计时 timer"),
        Entry("device_status", GROUP_DEVICE, "读取电池、内存、存储、版本、开机时长。", "设备状态 电量 电池 status"),
        Entry("network_info", GROUP_DEVICE, "读取联网方式、验证状态、Wi‑Fi 信息。", "网络 网络信息 流量 network"),
        Entry("top_memory_apps", GROUP_DEVICE, "按内存占用列出最高进程。", "内存 占用排行 memory apps"),
        Entry("top_storage_apps", GROUP_DEVICE, "按存储占用列出最高应用。", "存储 空间占用 storage apps"),
        Entry("media_control", GROUP_DEVICE, "直接控制当前媒体会话。", "音乐 播放 暂停 媒体 下一首 media"),
        Entry("set_volume", GROUP_DEVICE, "设置系统音量。", "音量 调音量 volume"),
        Entry("get_setting", GROUP_DEVICE, "读取 Android Settings 值。", "设置项 读取设置 setting"),
        Entry("set_setting", GROUP_DEVICE, "修改 Android Settings 值。", "设置 修改设置 setting"),
        Entry("set_device_state", GROUP_DEVICE, "直接开关 Wi‑Fi/蓝牙/定位/NFC 等系统状态。", "设备状态 开关 蓝牙 wifi 定位"),
        Entry("app_state_control", GROUP_DEVICE, "停止/冻结/解冻指定应用。", "应用状态 启动 停止 强杀"),
        Entry("wifi_credentials", GROUP_DEVICE, "读取保存的 Wi‑Fi 名称与密码。", "无线 密码 网络 wifi"),
        Entry("recent_notifications", GROUP_DEVICE, "读取通知栏标题正文。", "通知 最近通知 notifications"),
        Entry("search_notification_history", GROUP_DEVICE, "检索最近 7 天已记录通知。", "通知 通知历史 消息"),
        Entry("recent_app_activity", GROUP_DEVICE, "读取最近打开应用顺序。", "最近应用 使用记录"),
        Entry("app_usage_summary", GROUP_DEVICE, "按前台时长汇总应用使用。", "应用使用 使用时长 usage"),
        Entry("get_current_location", GROUP_DEVICE, "读取最近系统位置。", "定位 位置 经纬度 location"),
        Entry("get_device_environment", GROUP_DEVICE, "读取锁屏/勿扰/铃声/音频/显示器状态。", "设备环境 运行环境 environment"),
        Entry("list_alarms", GROUP_DEVICE, "读取闹钟列表。", "闹钟 闹钟列表 alarms"),
        Entry("list_active_timers", GROUP_DEVICE, "读取运行/暂停中的计时器。", "计时器 倒计时 timers"),
        Entry("search_clipboard_history", GROUP_DEVICE, "检索输入法剪贴板历史。", "剪贴板历史 复制记录"),
        Entry("get_health_summary", GROUP_DEVICE, "汇总步数/睡眠/运动/心率等健康数据。", "健康 运动 步数 health"),
        Entry("read_sms_code", GROUP_DEVICE, "从最近短信提取验证码。", "验证码 短信验证码 sms code"),
        Entry("get_logcat", GROUP_DEVICE, "读取设备日志有界样本。", "日志 logcat 调试"),
        Entry("search_media", GROUP_DEVICE, "检索媒体库图片元数据。", "媒体 图片 视频 相册 media"),
        Entry("search_audio", GROUP_DEVICE, "检索音乐和音频文件。", "音频 录音 声音 audio"),
        Entry("search_recordings", GROUP_DEVICE, "检索本机录音文件。", "录音 通话录音 recordings"),
        Entry("search_files", GROUP_DEVICE, "检索共享存储文档和下载文件。", "文件 查找文件 files"),
        Entry("search_downloads", GROUP_DEVICE, "检索系统下载记录。", "下载 下载文件 downloads"),
        Entry("search_coloros_recordings", GROUP_DEVICE, "检索 ColorOS 录音应用录音。", "录音 厂商录音 recordings"),
        Entry("search_recording_summaries", GROUP_DEVICE, "检索 ColorOS 录音转写摘要。", "录音 录音摘要 summaries"),
        Entry("search_system_memories", GROUP_DEVICE, "查询系统记忆历史索引与原文。", "记忆 收藏 摘录 memories"),
        Entry("search_saved_places", GROUP_DEVICE, "检索系统记忆保存/识别的地点。", "收藏 地点 收藏夹 places"),
        Entry("search_personal_orders", GROUP_DEVICE, "检索外卖/购物/快递/票券/出行订单。", "订单 购物 外卖 快递 orders"),
        Entry("search_qq_chat_images", GROUP_DEVICE, "检索 QQ 聊天图片缓存。", "聊天图片 QQ"),
        Entry("search_wechat_chat_images", GROUP_DEVICE, "检索微信聊天图片缓存。", "聊天图片 微信"),

        // —— 日程、便签与系统开关 ——
        Entry("calendar", GROUP_PHONE, "列出日历、检索与读取日程，创建、批量创建、修改或删除日程。", "日历 日程 行程 新建日程 修改日程 删除日程 calendar"),
        Entry("alarm", GROUP_PHONE, "查看闹钟与计时器，新建闹钟或倒计时，改时间、开关或删除闹钟。", "闹钟 计时器 倒计时 闹钟列表 alarm timer"),
        Entry("note", GROUP_PHONE, "检索、读取、创建与回收系统便签。", "便签 备忘录 新建便签 note"),
        Entry("personal_activity", GROUP_PHONE, "读取应用使用统计、最近应用、健康摘要、最近位置与设备环境。", "应用使用 使用时长 最近应用 健康 步数 位置 设备环境 activity usage health"),
        Entry("get_flashlight", GROUP_PHONE, "查询手电筒状态。", "手电筒 闪光灯 flashlight"),
        Entry("set_flashlight", GROUP_PHONE, "开/关手电筒。", "手电筒 闪光灯 flashlight"),
        Entry("get_device_state", GROUP_PHONE, "查询指定系统开关状态。", "系统开关 设备状态"),
        Entry("get_display_state", GROUP_PHONE, "查询亮度/自动亮度/旋转/息屏。", "屏幕状态 显示状态 display"),
        Entry("set_brightness", GROUP_PHONE, "设置屏幕亮度。", "亮度 屏幕亮度 brightness"),
        Entry("set_screen_timeout", GROUP_PHONE, "设置自动息屏秒数。", "息屏时间 屏幕超时 timeout"),
        Entry("get_sound_state", GROUP_PHONE, "读取音量/响铃/勿扰状态。", "声音 音量状态 sound"),
        Entry("set_sound_mode", GROUP_PHONE, "设置正常/静音/振动模式。", "铃声 静音 震动 响铃 sound mode"),
        Entry("set_do_not_disturb", GROUP_PHONE, "设置勿扰策略。", "勿扰 免打扰 dnd"),
        Entry("get_hotspot", GROUP_PHONE, "查询热点是否开启。", "热点 hotspot"),
        Entry("set_hotspot", GROUP_PHONE, "开/关个人热点。", "热点 个人热点 hotspot"),
        Entry("list_calendars", GROUP_PHONE, "列出可写日历 ID 和名称。", "日历 日程 列表 calendars"),
        Entry("read_calendar_event", GROUP_PHONE, "按 event_id 读取日程详情。", "日程 日历 读取 calendar"),
        Entry("create_calendar_event", GROUP_PHONE, "直接创建日程和提醒。", "日程 日历 新建日程 calendar"),
        Entry("create_calendar_events", GROUP_PHONE, "批量创建多条日程。", "日程 日历 批量新建"),
        Entry("update_calendar_event", GROUP_PHONE, "修改日程字段和提醒。", "日程 日历 修改日程"),
        Entry("delete_calendar_event", GROUP_PHONE, "删除精确日程。", "日程 日历 删除日程"),
        Entry("update_alarm_time", GROUP_PHONE, "修改闹钟时间。", "闹钟 改时间 alarm"),
        Entry("set_alarm_enabled", GROUP_PHONE, "启用/关闭精确闹钟。", "闹钟 启用 关闭闹钟"),
        Entry("delete_alarm", GROUP_PHONE, "删除精确闹钟。", "闹钟 删除闹钟"),
        Entry("create_note", GROUP_PHONE, "创建系统便签。", "便签 新建便签 备忘录 note"),
        Entry("read_note", GROUP_PHONE, "按 note_id 读取便签正文。", "便签 读便签 note"),
        Entry("delete_note", GROUP_PHONE, "便签移入回收站。", "便签 删除便签 note"),

        // —— 个人数据读取 ——
        Entry("search_bills", GROUP_PERSONAL, "按商户/内容/时间查找账单。", "账单 消费 bills"),
        Entry("search_todos", GROUP_PERSONAL, "查询系统提取的待办线索。", "待办 任务 todos"),
        Entry("search_calendar_todos", GROUP_PERSONAL, "查询日历待办及计划时间。", "待办 日程待办"),
        Entry("search_memory_collections", GROUP_PERSONAL, "查找已保存记忆合集。", "记忆 收藏 摘录 collections"),
        Entry("search_daily_events", GROUP_PERSONAL, "查找系统记录/推断的生活事件。", "生活事件 日常 events"),
        Entry("search_flights", GROUP_PERSONAL, "按航班/机场/时间检索行程。", "航班 机票 flights"),
        Entry("search_hotels", GROUP_PERSONAL, "按酒店/地址/订单检索预订。", "酒店 宾馆 hotels"),
        Entry("search_trains", GROUP_PERSONAL, "按车次/车站/时间检索行程。", "火车 高铁 车票 trains"),
        Entry("personal_search", GROUP_PERSONAL, "一次性检索联系人、通话、短信、便签、订单、航班、酒店、火车、账单、媒体、收藏、录音、聊天图片等个人数据；返回 ref 可再读详情。", "个人数据 检索 联系人 通讯录 通话 短信 便签 备忘录 订单 外卖 快递 航班 机票 酒店 火车 高铁 车票 账单 消费 媒体 图片 相册 录音 收藏 地点 聊天 图片 personal search contacts sms audio recordings media"),
        Entry("read_personal_item", GROUP_PERSONAL, "按查询返回的 ref 读取详情。", "个人数据 读取 personal item"),
        Entry("summarize_bills", GROUP_PERSONAL, "汇总匹配账单的收支。", "账单 汇总 bills summary"),
        Entry("search_calendar_events", GROUP_PERSONAL, "检索实时日历事件。", "日程 日历 查询 搜索日程"),
        Entry("search_contacts", GROUP_PERSONAL, "检索通讯录联系人。", "联系人 通讯录 电话簿 contacts"),
        Entry("search_call_history", GROUP_PERSONAL, "检索通话记录。", "通话记录 通话 打电话 calls"),
        Entry("search_messages", GROUP_PERSONAL, "检索短信。", "短信 短消息 messages"),
        Entry("search_notes", GROUP_PERSONAL, "按标题/正文/时间查询便签。", "便签 备忘录 notes"),

        // —— 记忆 ——
        Entry("memory_get", GROUP_MEMORY, "读取持久记忆章节。", "记忆 读取 memory get"),
        Entry("memory_write", GROUP_MEMORY, "写入/替换持久记忆章节。", "记忆 记住 写入记忆 memory write"),

        // —— 技能 ——
        Entry("skills_list", GROUP_SKILL, "列出已安装技能。", "技能 列表 skills list"),
        Entry("skills_read", GROUP_SKILL, "读取技能 SKILL.md 正文。", "技能 读取 skill read"),
        Entry("skills_read_resource", GROUP_SKILL, "读取技能内文本资源。", "技能 资源 skill resource"),
        Entry("skills_manage", GROUP_SKILL, "创建/更新程序化技能。", "技能 编写 skill manage"),
        Entry("skills_list_curated", GROUP_SKILL, "列出公开精选目录可安装技能。", "技能 安装目录 curated"),
        Entry("skills_inspect_github", GROUP_SKILL, "检查 GitHub 仓库的技能目录。", "技能 GitHub 查看"),
        Entry("skills_install_from_github", GROUP_SKILL, "从 GitHub 安装选定技能目录。", "技能 安装 GitHub"),

        // —— 定时/自动化任务 ——
        Entry("tasks_triggers", GROUP_TASK, "查看可用自动化触发条件。", "定时任务 触发器 tasks triggers"),
        Entry("tasks_list", GROUP_TASK, "列出已保存助手任务。", "任务 列表 tasks list"),
        Entry("tasks_create", GROUP_TASK, "持久化一个定时/自动化任务。", "定时任务 创建 tasks create"),
        Entry("tasks_update", GROUP_TASK, "更新任务字段。", "任务 更新 tasks update"),
        Entry("tasks_delete", GROUP_TASK, "删除任务。", "任务 删除 tasks delete"),
        Entry("tasks_run", GROUP_TASK, "立即排队运行一次任务。", "任务 立即运行 tasks run"),
        Entry("tasks_cancel", GROUP_TASK, "取消排队/运行中的任务。", "任务 取消 tasks cancel"),
        Entry("tasks_history", GROUP_TASK, "读取任务执行历史。", "任务 历史 tasks history"),

        // —— 灵屏 ——
        Entry("virtual_screen", GROUP_VIRTUAL, "灵屏显示尺寸与生命周期控制。", "虚拟屏 副屏 灵屏 virtual screen"),
        Entry("lingscreen_open_app", GROUP_VIRTUAL, "在灵屏独立显示中打开应用。", "灵屏 打开应用 lingscreen"),

        // —— 执行历史 ——
        Entry("conversation_history", GROUP_CONVERSATION, "读取不可变原始执行历史。", "历史 会话记录 history"),
    )

    private val BY_NAME: Map<String, Entry> = ENTRIES.associateBy(Entry::name)

    /** 常驻核心工具名。 */
    val coreNames: Set<String> = BY_NAME.filterValues { it.core }.keys

    /** 内置工具全集（含核心与延迟）。 */
    val localToolNames: Set<String> = BY_NAME.keys

    /** 延迟工具条目（非核心），按登记顺序稳定返回。 */
    val deferredEntries: List<Entry> = ENTRIES.filterNot { it.core }

    fun entryFor(name: String): Entry? = BY_NAME[name]

    fun groupOf(name: String): String? = BY_NAME[name]?.groupId

    fun summaryOf(name: String): String = BY_NAME[name]?.summary ?: name

    /** 名字是否登记在静态索引里（MCP/插件工具不在此列）。 */
    fun isIndexed(name: String): Boolean = name in BY_NAME
}
