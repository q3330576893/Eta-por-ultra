# 第三轮调研：酷安 / B站帖子与各 fork 能力对照（2026-12-12）

> 这篇是第三轮的调研记录，配合 `ROUND3_BRIEF.md` 第 3 节的结论看。
> 口径先说清楚：查到什么写什么，查不到就写“没查到 / 抓取受限”；帖子标题、作者、日期、链接、功能点都不编。README、提交说明里写的功能只算“作者宣称”，不等于在真机上跑通过。
> 本轮调研没有跑 Gradle、没有做任何 git 写操作；本机没有安卓设备，涉及真机的结论都标了“未真机验证”。

## 1. 这轮看了哪些地方

| 来源 | 拿到了什么 | 边界 / 受限情况 |
| --- | --- | --- |
| 上游与各 fork 本地克隆 `C:\Users\Administrator\eta-build\upstream-eta` | 上游 HEAD `3dc41f2`（Mangi-11/Eta）；fork 引用 `samfic/main`、`donglihu/main`、`mariusarva/main`、`etax/main`、`fj/main`、`timeiu/main`，可直接 `git log` / `git show` 读提交和源码 | 克隆是无 blob 版本，首次看某次提交可能经 SSH 按需拉取；本机访问 github.com HTTPS 时通时断，所以优先走本地克隆和 gh API |
| 本仓工作树 `C:\Users\Administrator\Desktop\Eta-por-main\Eta-por-main` | 读源码、grep 关键词、看文件行数；当前分支 `fix/deep-audit-p0-p1`，HEAD `d0a5f3a4` | 同一工作树里还有其他代理在改代码，本文描述的是撰写那一刻的工作树状态，最终以集成阶段跑出的构建和测试为准 |
| GitHub REST API（`gh api`） | 各仓库的 owner、父仓库、star 数、创建时间、最后推送时间、提交列表 | API 偶发限流；star 数是 2026-12-12 当天读数 |
| 酷安 | 直抓到 1 条带正文的动态（见第 2 节） | 酷安站内搜索入口网页抓取失败；不带分享参数的链接只显示扫码页；正文里的截图本轮没打开看过，不评价界面好不好看 |
| B站 | 直抓到 2 条与 Eta 相关的视频（见第 2 节） | B站搜索页合规拦截打不开；推荐位里混着 OpenClaw、Mika、PokeClaw 等同类但不同项目的视频，已剔除，没算作 Eta 帖子 |
| 仓库内历史调研文档 | `docs/FORK_STATE.md`、`docs/COOLAPK_ETA_COMPARISON_2026-11-27.md`、`docs/GITHUB_RESEARCH_ROUND2_2026-11-18.md`、`docs/DEEP_AUDIT_2026-12-12.md` | 前两轮已经查过的内容不再重复列；本文只补第三轮新核实到的部分 |
| 第三方介绍 / 下载聚合页 | LSPosed 模块仓库、heatdrop、devlist、whimread、devtrends、9K9K 三个页面、TimeShining / codeKK 等 | 这些是转载介绍或下载站，不是用户帖，里面的功能描述同样未在本机验证 |

## 2. 酷安与 B站上能找到的 ETA 相关帖子

### 2.1 酷安：只拿到 1 条正文

**C1（已拿到正文）**

- 标题：`root 相关问题已经解决了，可以正常用...`（原标题被省略号截断，页面上就这么显示）
- 作者：向阳865828
- 发帖设备：iQOO Neo10
- 日期：页面只显示“2个星期前”这种相对时间，**精确日期查不到**，不补写
- 链接：<https://www.coolapk.com/feed/75252458?s=MzVjMTIxYTQxYzg4MzVkZzZiMDg0YzRkega1670>
- 作者宣称的功能点（按正文整理，未核实）：
  1. 超多 MCP 连接器：邮箱、云盘、代码开发、搜索、GitHub、生图；
  2. Agent 浏览器升级：调试控制台 + 多标签页；
  3. 自己开发的一批工具；
  4. ADB 适配：ADB 虚拟屏、ADB Frida，以及部分工具适配 ADB；
  5. 运行中插话：排队、打断、引导等选项；AI 称呼、AI 自称、字体大小调节等自定义；
  6. 访问与命令审批：每次询问、自动审批、完全允许几档；
  7. “加深的记忆”；
  8. OriginOS 适配：原子笔记 CLI 令牌、OriginOS 7 上岛。
- 吐槽 / 诉求：正文开头说 root 相关问题刚解决、现在能正常用，等于承认之前 root 链路有问题。
- 证据边界（沿用上一轮文档的口径）：这条动态**没有可核对的 GitHub 链接**；作者身份和某个 GitHub fork 的对应关系没建立起来，不能把任何仓库写成这条帖的源码；本轮没拿到该构建的 APK、源码或运行轨迹；正文截图未打开看过，不评价卡片形状、字体、玻璃效果和动效。

**没找到的部分（如实说明）**

- 换了“ETA 手机 Agent”“Eta MCP”“Mangi Eta”“ETA 无障碍 Agent”“Eta 灵屏”“Eta-por”等关键词搜，网页搜索没再返回第二条带正文的酷安动态。
- 酷安站内搜索页抓取失败（链接爬取受限），所以**不能断言酷安上只有这一条相关帖子**；本轮拿到的就是 1 条。

### 2.2 B站：核实到 2 条

**B1（上游作者自己发的介绍视频）**

- 标题：`Eta AI Agent，在ColorOS 上实现类似豆包手机的系统级 GUI Agent，并凭借 Root 终端能力覆盖 Android 世界中更广泛的任务`
- UP主：Mangi-11（空间：<https://space.bilibili.com/688711089/>）
- 发布时间：2026-07-20 18:57:22
- 页面读数：播放 1.4 万、弹幕 2、点赞 414、投币 194、收藏 493（2026-12-12 读取）
- 链接：<https://www.bilibili.com/video/BV1UVKm6hEpc/>
- 简介：`详情见 GitHub : https://github.com/Mangi-11/Eta`
- 标签：小布助手、Siri AI、Claude Code、豆包、OPPO、小爱同学、Codex、AI手机、豆包手机、Mangi-11
- 说明：这是上游作者本人发的项目介绍，**不是第三方评测**；视频内容本轮没有逐帧看，不评价演示效果。

**B2（对应关系未核实，谨慎收录）**

- 标题：`ETA破甲调用rea逆向程序保姆级教程`
- UP主：开始怎么写（空间：<https://space.bilibili.com/1042130814/>）
- 发布时间：2026-10-27 14:19:23
- 页面读数：播放 1009、点赞 18、投币 5、收藏 36（2026-12-12 读取）
- 链接：<https://www.bilibili.com/video/BV1xCxM6KE67/>
- 简介：只给了一个飞书 wiki 链接，标签是 deepseek、eta、保姆级。
- 证据边界：**页面上没写明这个“ETA”是不是 Mangi-11/Eta**，也可能是同类手机 harness；本文不把它认作 Eta 的用户反馈帖，具体功能点不摘录。

**没找到的部分**

- B站搜索页被合规拦截打不开；除上面两条外，搜索结果里的 OpenClaw 装机、Mika、PokeClaw、Pisper、Personal Agent 等视频都是别的项目，已剔除。
- 没找到第三方对 Eta 做的横评、跑分或长测视频；现有公开内容里缺可比的真机数据。

### 2.3 第三方介绍 / 下载聚合页（不是用户帖，列出来备查）

| 页面 | 链接 | 内容性质 |
| --- | --- | --- |
| LSPosed 模块仓库 · Eta | <https://modules.lsposed.org/module/fuck.andes/> | 上游模块介绍，含能力清单；页面版本标注 v2.5.1，偏旧 |
| heatdrop · Mangi-11/Eta | <https://heatdrop.ai/repo/Mangi-11/Eta> | 仓库聚合介绍，star 读数约 3.5k |
| DevList · Eta | <https://devlist.app/listings/eta> | 仓库聚合介绍，2026-10-02 收录 |
| WhimRead · eta | <https://whimread.com/en/project/eta> | 仓库聚合页，最后更新 2026-11-28 |
| DevTrends 俄文介绍 | <https://devtrends.ru/kotlin/mangi-11-eta> | 2026-12-03 发布的俄文科普文 |
| 9K9K · Eta AI（v3.0.0） | <https://m.9k9k.com/app/107740.html> | 下载站转载介绍，附使用步骤和常见问题 |
| 9K9K · Eta AI（v2.5.1） | <https://m.9k9k.com/app/106825.html> | 下载站转载介绍 |
| 9K9K · EtaAI（v3.0.3） | <https://m.9k9k.com/app/108290.html> | 下载站转载介绍 |
| TimeShining / codeKK · fuck-andes | <https://p.timeshining.com/detail/Android/wowohut/fuck-andes> ；<https://p.codekk.com/detail/Android/wowohut/fuck-andes> | 开源站转载介绍，含快速开始步骤 |

注意：下载站的版本号、截图和功能描述没人核过，不能当成当前 Eta Ultra 的实际状态。

## 3. 逐项能力对照表

> 结论方向沿用 `ROUND3_BRIEF.md` 第 3 节；下表补了本轮在源码和提交记录里核实到的依据。“本仓现状”指撰写那一刻的工作树，不等于已发布 APK。

### 3.1 本仓已经有了，不用再做

| 能力 | 来源 | 本仓现状（本轮核实） | 本轮结论 | 原因 / 备注 |
| --- | --- | --- | --- | --- |
| 界面缩放（`appearance.interfaceScale`） | 本仓源码 | 缩放相关设置在 9 个源码文件里出现 | 已有，不做 | 历史交接文档 `FORK_STATE.md` 已记录，本轮不重复实现 |
| 会话分类与“移动到分类” | 本仓源码 + `FORK_STATE.md` §4.8 | 分类归属、移动链路在代码里；之前分类丢失的问题已修过一轮 | 已有，不做 | 注意 mariusarva 也做了“移动到分类”，属于同能力，不算新增 |
| 会话置顶 | 本仓源码 | `pinned` 相关字段与 UI 在 25 个文件里出现 | 已有，不做 | — |
| KaTeX 公式渲染 | 本仓源码 | 公式渲染走 `MathBlock.kt` 等 2 处 KaTeX 相关实现 | 已有，不做 | Time-IU 另外接的 RaTeX 属于同类，见 3.4 |
| 聊天背景 | 本仓源码 | 背景层、预设、设置段在 9 个文件里出现 | 已有，不做 | FvcJier 的聊天壁纸属于同类，见 3.4 |
| 小爱接入 | 本仓源码 + `docs/VIVO_XIAOV.md` 等 | 小爱 / 厂商助手接入相关代码在 9 个文件里出现 | 已有，不做 | 上游新版已移除小布 / 超级小爱 Hook 接管，本仓保留的是既有接入链路 |
| 内置提供商：智谱 GLM、火山方舟、腾讯混元、Moonshot、MiniMax、硅基流动、OpenRouter、DeepSeek | 本仓源码 `BuiltinProviders.kt` | 逐个核对名称与 baseUrl 均命中 | 已有，不做 | 目录里有模板不等于每个服务都实测连通，连接状态要以实际配置为准 |
| 413 丢图重发 | 本仓 HEAD `ff41a249`；`DEEP_AUDIT.md` ETA2-014 | 发送前裁图 + 被拒后去图重发 + 图片预算减半两层都在 | 已有，不做 | 新移植的链路（如 MCP 服务）不能绕开这套已有逻辑 |
| 请求快照瘦身 | 本仓 HEAD `d0a5f3a4`；`DEEP_AUDIT.md` ETA2-020 | 正文按配置指纹共用一份，快照只留指纹和长度 | 已有，不做 | 快照份数没压到 0，是因为护栏检查依赖最新一份 system 全文 |

### 3.2 本轮实施 / 移植的

| 能力 | 来源 | 本仓现状（本轮核实） | 本轮结论 | 原因 / 备注 |
| --- | --- | --- | --- | --- |
| Eta MCP 服务：手机开局域网 MCP 服务，电脑上的外部 Agent 调用手机工具 | 上游 `39f42ca`（26 个文件）、`6dd8b1d`（排除移动数据网卡）、`95d8525`（独立前台通知）、`b6da91b`（命名分组） | 工作树已出现 `agent/mcp/server/` 目录及对应界面文件，工单 A 落地中 | 本轮移植 | 默认关闭、配对令牌、局域网绑定、敏感工具走本仓既有确认机制；不绕过 413、快照、图片预算 |
| 四个稳定性小修 | 上游 `da635d4`（前台服务按 startId 停止）、`ebd1f93`（服务销毁清遗留操作权暂停）、`b176b42`（用完清屏幕常亮标志）、`4f3f188`（press_key 先校验按键名） | 对应服务与设备控制器文件已在本轮改动列表里 | 本轮移植 | 都是上游修过的真实崩溃 / 误报问题，按本仓代码对齐，不生搬 |
| 主循环轮次 / 成本预算（ETA2-011） | 本仓工单 | 工作树已有 `AgentRunBudget.kt`：默认 400 轮、300 次工具调用、15 分钟、30 万 token，用到 80% 发提醒；到上限不直接杀，发事件暂停，给“继续 / 停止”，继续后重新计数、可多次继续 | 本轮实施 | 正常长任务不应被误杀；超限提醒只发一次；已有 413 和快照逻辑不能破坏 |
| 工具 schema 渐进加载与 `tool_search`（ETA2-015） | 本仓工单 + Sam-Fic 做法（`f643b9ff` 渐进加载回执按预算带参数文档、中文关键词可搜） | 工作树已有 `AgentToolSearch.kt`、`AgentToolSearchExecutor.kt`、`AgentToolDeferredIndex.kt`、`AgentToolCatalogIndex.kt` 及对应测试；默认只带核心工具，其余进可检索目录 | 本轮实施 | 保留 FULL 调试档，默认自动档；召回率和 schema 体积目标以集成阶段单测为准 |
| 巨石文件拆分第一批（ETA2-016） | 本仓工单 + 上游拆法 `3f1cba2`、`d8bf038`、`86a0e5f`、`bfc6e6a8` | 撰写时实测：`AgentAppState.kt` 4172 行（原 4281），拆出 `AgentAppStateSupport.kt` 126 行；`AgentAccessibilityService.kt` 1422 行（原 2334） | 本轮实施（纯搬家，不改行为） | 拆不到 800 行以下不凑数；对外方法签名和状态语义不变。`AgentLocalTools.kt`、`BreenoHooks.kt`、`AgentChatBody.kt` 本轮不动 |
| 灵屏多开内存治理（ETA2-022）+ 闹钟工具对齐 donglihu 修复 | 本仓工单 + donglihu 提交 `6e539bf7`、`047ca475`、`d397e70f`、`a47723ba` | 工作树已有 `VirtualScreenMemoryPolicy.kt`、`VirtualScreenReclaimPolicy.kt`、`VirtualScreenIdleTimer.kt` 等；闹钟对齐需在集成阶段对照本仓代码确认是否存在同类问题 | 本轮实施 | 本机无真机，8GB 设备开 3–6 屏不 OOM 的口径**未真机压测**；代码侧先把泄漏分支、内存档位策略、空闲回收做实 |
| Lint 基线清理（ETA2-017） | 本仓工单 | 属波次二（工单 E1），调研写成后才动手清理 | 本轮实施 | 目标：基线降到 200 条以内，`PrivateApi`、`ExportedContentProvider` 两类清零；最终数字以集成阶段实际跑出的 lint 结果为准，见 `docs/DEEP_AUDIT_2026-12-12.md` |
| 版本与文档同步（ETA2-024） | 本仓工单 | 属波次二（工单 E2）；调研写成时工作树还是 `3.5.37` / `2026122600`，随后已升到 `3.6.0` / `2026122700` | 本轮实施 | 已同步 release notes、中英文 README 和过期文档；release 面板里的新版本提交号与校验值由发布流水线在打包后刷新 |

### 3.3 用户明确决定不做（不是暂缓，也不是待办）

| 能力 | 来源 | 本轮结论 | 原因 |
| --- | --- | --- | --- |
| 浏览器跨会话 Cookie 隔离 | —（用户原话：“这一个不要去动”） | **不做** | Android `CookieManager` 是全应用单例，做不到每会话一套 Cookie；可行方案是切会话归属时清空 Cookie 和 WebStorage，代价是网页登录态会丢。`DEEP_AUDIT.md` 里“需拍板后再做”的旧表述要改成“用户决定不做” |
| 平板大屏适配 | 上游 `80751ad`（平板大屏与横竖屏自适应布局、转场动画） | **不做** | 本轮按用户决定不移植；本仓界面以手机竖屏为主 |
| MCP OAuth 2.1 与连接器目录（icexxl） | EtaX `a0cc3998`（精选连接器目录、多鉴权 / OAuth 2.1、运行时审批护栏） | **不做** | 本轮按用户决定不搬；本仓连接器是另一套目录模板，鉴权链路不混用 |
| OpenClaw 远程消息 | EtaX `d43ce9ec`、`90b20d1b`、`e65a4282`（OpenClaw SSE / FCM 推送、系统分享直发、多附件收发） | **不做** | 本轮按用户决定不搬；不走 OpenClaw 远端渠道这条线 |

### 3.4 暂缓：差异大或需真机验证，本轮没做

> 下面只客观写“本轮没做、卡在哪”，不写成强烈建议以后做。

| 能力 | 来源 | 本轮结论 | 暂缓原因 |
| --- | --- | --- | --- |
| 项目分组与工作目录 | 上游 `c092c8f`（可折叠项目分组、可选工作目录） | 暂缓 | 本仓已有会话分类、工作区面板和提示词工坊，交互模型和上游这套差异较大；要做需要重新设计入口和归属规则，最好有真机对照 |
| 子代理同构重构 | 上游 `c623e39`（去角色化同构子智能体架构） | 暂缓 | 架构级重构，回归面大；本仓现有子代理链路（`SubagentExecutor`、子代理配置目录）先不动 |
| 能力胶囊（mariusarva） | mariusarva `61943bb9`（输入框上方能力胶囊：MCP / 技能 / 内存）、`131d5e27`（移到输入框右上角） | 暂缓 | 这是 UI 形态改动，要对照本仓现有胶囊和输入框组件体系再定，本轮不动界面 |
| 备份导入容错（Sam-Fic） | samfic `af2f6d3c`（导入时 Linux 环境 / 模型恢复失败改为跳过并上报）、`2a614354`（runtime 不可用不再 fail-closed）、`3ddf381e`（白名单放行 `recipes/*.json`） | 暂缓 | 本仓备份已有解压上限四道闸（ETA2-002 / 023）；这几条容错针对 Sam-Fic 分叉后的导入链路，要先对照本仓备份格式和恢复代码评估，不能直接搬 |
| 备份体积闸门（donglihu） | donglihu `24811c02`（自动备份加体积闸门，超预算降级 JSON 并先落盘） | 暂缓 | 本仓已限制解压总量和单文件大小；导出侧的体积策略要结合本仓备份格式再定，本轮不做 |

### 3.5 不做：本仓已有同等能力

| 能力 | 来源 | 本轮结论 | 原因 |
| --- | --- | --- | --- |
| RaTeX 原生 LaTeX 公式（Time-IU） | timeiu `aaec9526` | 不做 | 本仓已有 KaTeX 公式渲染（见 3.1），同类能力不重复接 |
| 聊天壁纸（FvcJier） | fj `118f8d9a`（外观设置里加纯色 / 预设 / 个人照片壁纸，调模糊度和卡片透明度） | 不做 | 本仓已有聊天背景和预设（见 3.1），同类能力不重复接 |
| CI 失败评论（Celld3） | Celld3 `a6e32de`（构建失败自动把编译错误摘成提交评论），后续多轮故意编译错误验证 | 不做 | 本仓 CI 已在阻断错误；提交评论属于排查便利项，本轮不加 |

## 4. 各 fork 一页纸小传

> star 数、创建时间、最后推送时间来自 GitHub API（2026-12-12 读数）；“值不值得抄”是基于提交记录和 README 的调研判断，不是性能排名。各 fork README 里的功能介绍都没有在本机跑过。

### 4.1 Mangi-11/Eta（上游，本仓的代码源头）

- 仓库：<https://github.com/Mangi-11/Eta>
- 读数：3553 stars，最后推送 2026-12-10；本地克隆 HEAD `3dc41f2`。
- 是什么：系统级安卓 AI Agent 的骨架，Agent Runtime、GUI 自动化、内置浏览器、Android/Alpine 终端、Skills、MCP 都在这里。
- 本轮关系：本仓从上游移植了 MCP 服务、四个稳定性小修；巨石拆分参考了上游 `3f1cba2`、`d8bf038` 等拆法。
- 值不值得抄：上游仍在活跃更新，但本仓已经叠了不少自研东西（灵屏、工具档、会话分类等），不能整段回滚对齐。

### 4.2 Sam-Fic/EtaExpressive

- 仓库：<https://github.com/Sam-Fic/EtaExpressive>
- 读数：13 stars，父仓库 Mangi-11/Eta，创建 2026-10-11，最后推送 2026-12-11。
- 比上游多出什么：包名分叉成 samfic；Material Design 3 Expressive 主题；自配置 MCP 工具（`AgentSelfMcpTools`，list/add/update/delete/refresh/set_tool）；本地 Skill 安装工具（`skills_install_local`）；工具渐进加载回执按预算带参数文档、中文关键词可搜（`f643b9ff`）；备份导入容错（`af2f6d3c`、`2a614354`、`3ddf381e`）；米家设置页、语音取码反馈、会话行懒挂载等细节改动。
- 值不值得抄：渐进加载回执的思路本轮工单 C 已经参考；备份容错暂缓。整套 Expressive 主题不值得搬——本仓已有自己的玻璃组件体系，换组件库成本高、收益不明确。

### 4.3 donglihu/Eta-por

- 仓库：<https://github.com/donglihu/Eta-por>
- 读数：2 stars，父仓库 Oo0520/Eta-por（本仓的上游链路），创建 2026-11-06，最后推送 2026-12-12。
- 比上游多出什么：ColorOS 流体云实时活动、可配置悬浮胶囊、虚拟屏小窗边缘折叠、工作区文件浏览；闹钟工具修复（不再按厂商白名单丢闹钟、`list_alarms` 恒失败、改删走 item URI、私有库读取不吞异常，`6e539bf7` / `047ca475` / `d397e70f` / `a47723ba`）；备份体积闸门（`24811c02`）；会话内存 OOM 七病灶修复（`d8f58e3b`）；定时任务引擎与双风格管理界面（`8eb7393c`）；消息队列 reducer 区分排队 / 插话 / 停止后留队。
- 值不值得抄：闹钟修复本轮工单 F 对齐了；OOM 修复思路本仓 #006 已经做过同类。体积闸门暂缓。注意它 README 的比较基线是上游 3.3.3，**不能当成对当前 Ultra 的缺失清单**；并发会话标为实验性质，本轮没有并发性能数据。

### 4.4 mariusarva/Eta

- 仓库：<https://github.com/mariusarva/Eta>
- 读数：17 stars，父仓库 Mangi-11/Eta，创建 2026-11-18，最后推送 2026-12-11。
- 比上游多出什么：输入框上方能力胶囊（MCP / 技能 / 内存，`61943bb9`、`131d5e27`）；会话长按菜单“移动到分类”（`13bde09b`、`2e78bb99`）；单条消息 / 整轮删除接线与确认（`b28b80dd`、`7c2cf1ff`、`09b887fe`）；侧栏玻璃层延迟到首次展开再创建、行坐标测量只在菜单打开时注册（`9a45117f`）；对话列表合并无障碍语义、压缩流式期间大事务（`beb705a2`、`9d745bdb`）；versionCode 随 fork 序号递增（`9bd8a1c2`）；CI 自动清理旧 run（`1cea576c`）。
- 值不值得抄：删除链路和侧栏延迟创建这类性能细节可以对照参考；能力胶囊暂缓。会话分类移动本仓已有，不重复。

### 4.5 icexxl/EtaX

- 仓库：<https://github.com/icexxl/EtaX>
- 读数：1 star，父仓库 Mangi-11/Eta，创建 2026-10-20，最后推送 2026-12-10。
- 比上游多出什么：OpenClaw 远端 Agent 渠道（SSE 实时流、ETag/304 缓存、长轮询降级、FCM 推送唤醒，`d43ce9ec`、`90b20d1b`、`e65a4282`）；免 Root 后台虚拟屏 Stellar（Shizuku 兼容特权服务托管 shell 用户服务，`:vscreen-core` + `:stellar-api`）；精选连接器目录 + 多鉴权 / OAuth 2.1 + 运行时审批护栏（`a0cc3998`）；模块化拆分、品牌统一。
- 值不值得抄：按用户决定，OAuth 2.1 / 连接器目录、OpenClaw 远程消息不做。免 Root 虚拟屏依赖 Stellar / Shizuku 生态，和本仓灵屏路线不同，本轮未移植。

### 4.6 FvcJier/Eta_FJ

- 仓库：<https://github.com/FvcJier/Eta_FJ>
- 读数：1 star，父仓库 Mangi-11/Eta，创建 2026-12-03，最后推送 2026-12-11。
- 比上游多出什么：聊天附件最近图片多选、长按排序、拍照 / 加文件目录；多图叠卡横滑；维基共享和 Pixiv 搜图；生图改图、提示词重跑、全屏对比；会话搜索定位到消息；模型一键批量测速、故障提示；聊天壁纸（`118f8d9a`）；备用模型故障转移链；按服务商 / 模型的花费台账和日 / 月预算上限；结构化记忆事实库、对话后自动提取确认、本地 BM25 检索。
- 值不值得抄：壁纸本仓已有不做。记忆检索、预算台账是另一套完整实现，本轮没逐项对照评估，不列为待办。

### 4.7 Time-IU/Eta

- 仓库：<https://github.com/Time-IU/Eta>
- 读数：10 stars，父仓库 Mangi-11/Eta，创建 2026-11-15，最后推送 2026-12-07；README 称整合了 Oo0520/Eta-por 的部分改动。
- 比上游多出什么：RaTeX 原生 LaTeX 公式（`aaec9526`）；富回复（折线 / 柱状 / 环形图、Mermaid 离线预览全屏、图片网格、表单回填草稿、长文卡片编辑导出、代码高亮）；远程图片本地缓存；COUI / Miuix 定制外观；多引擎离线识别及模型管理；后台画布接管与授权裁决呈现调整。
- 值不值得抄：RaTeX 本仓已有同等公式渲染，不做。富回复和图片缓存本仓有对应组件（图表块、Mermaid、图片网格等），本轮没逐项对照，不列为待办。

### 4.8 Celld3/Eta

- 仓库：<https://github.com/Celld3/Eta>
- 读数：1 star，父仓库 Mangi-11/Eta，创建 2026-10-31，最后推送 2026-11-30。
- 比上游多出什么：CI 构建失败时自动把编译错误摘成提交评论（`a6e32de`）；失败日志兼容纯文本与 zip；按 job 取日志、重试等适配；前后多轮故意插入编译错误做验证。
- 值不值得抄：本仓 CI 已阻断错误，评论增益有限，不做。

### 4.9 Bxdj99/Eta-por

- 仓库：<https://github.com/Bxdj99/Eta-por>
- 读数：0 stars，创建 2026-11-14，最后推送 2026-12-10；默认分支 `por66-snapshot`。
- 比上游多出什么：聚焦插队链路，队列 reducer 与测试覆盖队首插话、撤回合并草稿、主动停止后保留队列等分支。
- 值不值得抄：本仓 reducer 已有相近状态转换，适合拿来对回归用例，不整段替换。

### 4.10 其余 0 星近拷贝

GitHub 搜索里还有一大批 `amos023/Eta`、`pkczc/Eta`、`Feiman55/Eta`、`123eyu/Eta`、`marathon21314/Eta`、`zhaosongbing/Eta`、`NicoKam/Eta`、`soilllak/Eta`、`onepve/Eta` 等仓库，描述与上游一致、0 star，提交记录里没看到独立改动。本轮不逐一评估，也不把它们的 README 功能当作各 fork 原创能力。

## 5. 本轮之后还剩什么

### 5.1 暂缓项（本轮没做，原因见 3.4）

1. 项目分组与工作目录（上游 `c092c8f`）：和本仓既有分类 / 工作区面板差异大，需重新设计入口与归属规则。
2. 子代理同构重构（上游 `c623e39`）：架构级改动，回归面大。
3. 能力胶囊（mariusarva `61943bb9` / `131d5e27`）：UI 形态需对照本仓组件体系再定。
4. 备份导入容错（Sam-Fic `af2f6d3c` / `2a614354` / `3ddf381e`）：需先对照本仓备份格式和恢复代码评估。
5. 备份体积闸门（donglihu `24811c02`）：导出侧体积策略要结合本仓备份格式再定。

### 5.2 已知没验证 / 没做完的部分

- **灵屏多开没有真机压测**：本机没有安卓设备，“8GB 设备开 3–6 屏不 OOM”的验收口径没有在真机上跑过；代码侧先修了泄漏分支、内存档位策略和空闲回收，实际稳定性要等真机或云设备验证。
- **本轮波次一代码没跑全量构建**：本调研按要求没跑 Gradle；编译、单测、lint 结果以集成阶段组织者统一跑出的为准。闹钟工具对齐 donglihu 的修复，也要在集成阶段对照本仓代码确认是否存在同类问题。
- **Lint 基线清理、版本与文档同步属波次二**：撰写时还没落地；版本号升到 `3.6.0`、版本代码 `2026122700` 及 README / release notes 同步以 E2 最终改动为准。
- **公开信息覆盖不全**：酷安只拿到 1 条正文，不代表平台上只有这一条；B站只核实到 2 条，搜索入口受限；没找到第三方横评或真机跑分，公开材料里缺可比的性能、内存、任务成功率数据。
- 各 fork README、提交说明里的功能，除本仓已对照源码的部分外，都没有在本机构建或安装验证。

## 6. 参考链接汇总

**上游与本仓**

- Mangi-11/Eta：<https://github.com/Mangi-11/Eta>
- 本仓 Eta-por-ultra：<https://github.com/q3330576893/Eta-por-ultra>
- 本仓 PR #14（`fix/deep-audit-p0-p1` → `main`）：<https://github.com/q3330576893/Eta-por-ultra/pull/14>

**各 fork**

- Sam-Fic/EtaExpressive：<https://github.com/Sam-Fic/EtaExpressive>
- donglihu/Eta-por：<https://github.com/donglihu/Eta-por>
- mariusarva/Eta：<https://github.com/mariusarva/Eta>
- icexxl/EtaX：<https://github.com/icexxl/EtaX>
- FvcJier/Eta_FJ：<https://github.com/FvcJier/Eta_FJ>
- Time-IU/Eta：<https://github.com/Time-IU/Eta>
- Celld3/Eta：<https://github.com/Celld3/Eta>
- Bxdj99/Eta-por：<https://github.com/Bxdj99/Eta-por>

**酷安 / B站**

- 酷安 C1（向阳865828）：<https://www.coolapk.com/feed/75252458?s=MzVjMTIxYTQxYzg4MzVkZzZiMDg0YzRkega1670>
- B站 B1（Mangi-11）：<https://www.bilibili.com/video/BV1UVKm6hEpc/>
- B站 B2（开始怎么写，对应关系未核实）：<https://www.bilibili.com/video/BV1xCxM6KE67/>

**第三方介绍 / 聚合页**

- LSPosed 模块仓库：<https://modules.lsposed.org/module/fuck.andes/>
- heatdrop：<https://heatdrop.ai/repo/Mangi-11/Eta>
- DevList：<https://devlist.app/listings/eta>
- WhimRead：<https://whimread.com/en/project/eta>
- DevTrends：<https://devtrends.ru/kotlin/mangi-11-eta>
- 9K9K v3.0.0：<https://m.9k9k.com/app/107740.html>
- 9K9K v2.5.1：<https://m.9k9k.com/app/106825.html>
- 9K9K v3.0.3：<https://m.9k9k.com/app/108290.html>
- TimeShining：<https://p.timeshining.com/detail/Android/wowohut/fuck-andes>
- codeKK：<https://p.codekk.com/detail/Android/wowohut/fuck-andes>

**仓库内历史调研文档**

- `docs/FORK_STATE.md`
- `docs/COOLAPK_ETA_COMPARISON_2026-11-27.md`
- `docs/GITHUB_RESEARCH_ROUND2_2026-11-18.md`
- `docs/DEEP_AUDIT_2026-12-12.md`
