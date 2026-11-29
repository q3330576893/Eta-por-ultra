# Eta 本地可靠性研究笔记（静态证据）

日期：2026-11-28。仓库：`C:\Users\Administrator\Desktop\Eta-por-main\Eta-por-main`；HEAD：`aea88cc1ea3efe6aaba2097e9f5596b22b1dd586`。本次实读工作树与 AGENTS.md、docs/FORK_STATE.md；起始 `git status --short --untracked-files=no` 为空。用户提供公开版本为 3.5.6.29，本笔记不据此推定本地与已发布 APK 的行为完全相同。

边界：只做源码研究；未改产品代码、未提交推送、未读取凭据、未运行 Gradle/设备/网络复现测试。外部 issue 仅为线索，以下路径均相对于上述仓库根目录。技能目录已审阅，无匹配普通源码可靠性研究的技能；reverse-engineer-anything 明确排除此类普通源码架构分析，因此使用 read/grep/glob 与只读 git 元数据。

证据等级：**已证实**=当前源码的明确行为；**静态风险**=从完整可见调用链推断的问题；**待复现**=需要测试端点/设备/性能数据验证的用户现象。本笔记的验收均为后续工单建议，未声称执行通过。

## R1 / P1：同轮 raw JSON 历史统一过滤空 reasoning_content（#334）

- 现状：**部分解决；空字段出网路径已证实，Mistral 422 待端点复现。** DTO 路径已经过滤 blank；同一 run 的 raw JSON 工具轮历史仍保留空字符串。
- 证据：`app/src/main/kotlin/io/github/mangi/eta/agent/model/AgentConversationCodec.kt:50` 用 `message.reasoningContent.isNotBlank()` 保护 DTO→JSON；同文件 `:118` 的 assistantHistoryMessage 在 `:134-135` 只检查 has/isNull，未检查 blank。`OpenAiChatCompletionsProvider.kt:303-304` 流解析结果无条件放入 `reasoning_content = reasoningContent.toString()`；`AgentLoop.kt:210-215` 把 assistantHistoryMessage 加到 messages/transcript，再在 `:227-236` 执行工具、进入下一轮；`OpenAiRequestMessages.kt:28-48` 拷贝消息并去掉 Eta 元数据，没有删空 reasoning；`OpenAiChatCompletionsProvider.kt:109-113` 使用该投影生成出网 messages。
- 建议：只改 assistantHistoryMessage 的 blank 判断，并在 Chat Completions 出网投影做幂等兜底；保留非空 reasoning、content:null 与 tool_calls。与父代理已核对的 PR341 两处修复边界一致。
- 验收：矩阵覆盖字段缺失、JSON null、空串、空白、非空；从模拟 SSE「无 reasoning + tool_call」走两轮，第二轮 outbound JSON 不含空 reasoning；DTO roundtrip 与 rawJSON 结果一致；非空 reasoning 保留；Mistral 兼容端点复现/回归另记 HTTP 状态。避免把局部字段存在直接写成已复现 422。

## R2 / P1：把持久脱敏记录与模型可复用工具历史分层（#323）

- 现状：**脱敏已实现；redacted:true 回流模型上下文的静态风险存在。** 不能通过去掉脱敏解决，且这不是工具立即用 redacted 参数重执行的已证实漏洞。
- 证据：`app/src/main/kotlin/io/github/mangi/eta/agent/model/AgentConversationCodec.kt:193-235` transcript 识别敏感工具，`:225` 替换结果文本，`:232` 把 function.arguments 改成 `{"redacted":true}`；`:243-253` sanitizeMessage 保留 toolCallsJson；`:53-54` toJsonObject 原样还原 tool_calls。`AgentPromptBuilder.kt:30-35` 将 history 的 toJsonObject 加入新请求（只有纯聊天档跳过工具记录）。`AgentContextSession.kt:50-59,114-120` 持久快照也经 transcript 脱敏。`OpenAiRequestMessages.kt:28-48` 不移除此标记。`ChatToolCallHistory.kt:23-70` 只修复完整配对的调用 ID，不修复 redacted 参数。
- 既有覆盖：`app/src/test/kotlin/io/github/mangi/eta/agent/model/AgentSensitiveTranscriptTest.kt:44-85` 明确断言原参数/结果消失且含 redacted，覆盖隐私契约，但未覆盖脱敏持久历史的后续出网语义。
- 建议：设计版本化的脱敏标记/模型投影；跨 run 对敏感调用转成明确的不可执行历史说明，或整对转换 assistant/tool，保留必要的成功状态；不要孤立删除 tool result 破坏配对，也不要把敏感原文重新落盘。
- 验收：set_setting、memory_write、mcp_* 等 fixture 经 transcript→存储→加载→buildInitialMessages→provider builder 后，不把 `{"redacted":true}` 当真实历史参数发送；敏感值在存储/诊断中仍缺席；tool_call_id 配对合法；非敏感历史不变；重启前后输出一致。模型模仿占位参数的实际发生率属于待复现。

## R3 / P1：checkpoint 恢复改为离线批量归约、一次发布（#280）

- 现状：**部分解决；逐事件重放的复杂度风险仍在。** Snapshot.withMutableSnapshot 只批量发布 Compose 快照，并未消除逐事件集合复制/排序；未测得本机 ANR。
- 证据：`app/src/main/kotlin/io/github/mangi/eta/ui/app/AgentAppState.kt:550-558` 先等待目标会话加载，再进入 Dispatchers.Main；`:567,590` 在此调用 restoreCheckpointTrace。`:634-691` 恢复轨迹，其中 `:656` 调 restoreRunEvents；`:3258-3273` resetForReplay 后 events.forEach→applyRunEvent。`:3336-3357` delta/subagent 不刷摘要，其他可见事件仍走 updateRunTrace；`:3459-3464` 有变化即 refreshConversationSummaries；`:3489-3504` 更新消息，`:3572` 使用 `conversationsById + (id to state)` 复制会话 map；`:3597-3603` 摘要每次排序全部会话。`AgentRunMessageProjector.kt:182-221` 文本 delta 对消息列表 map、拼接字符串。
- 判断：E 个事件、C 个会话、M 条消息下，存在逐事件 O(C) map 复制与 O(M) 消息遍历；可见非 delta 还反复 O(C log C) 排序。不能把所有事件一概写成会排序；但原 #280 类型的 O(E*C) 放大路径未完全消失。
- 建议：后台纯 reducer 一次重建每个 run/会话的消息与轨迹，Main 只交换最终状态；恢复时抑制草稿保存、时间戳与摘要刷新，最后各做一次；保留 resetForReplay 幂等与补充输入语义。
- 验收：参数化 E=1k/10k、C=1/100/1000、长消息 fixture；给 updateConversation/summary/sort/持久化加计数断言，恢复每个会话最终发布与摘要排序为常数次；结果与原语义逐事件 projector 等价、二次恢复不重复；设备记录 Main 最长占用与恢复耗时，目标阈值由基线后定，不凭静态分析声称 ANR 已发生。

## R4 / P2：冷启动按需加载已有改善，补选中巨大会话/错位修复压力验收（#280）

- 现状：**已证实实现按会话懒加载；巨大会话与多错位会话仍有静态内存/恢复延迟风险。** 旧「所有会话正文一起加载」描述不适用于当前工作树。
- 证据：`app/src/main/kotlin/io/github/mangi/eta/ui/app/AgentConversationStore.kt:255-260` fullyLoadedIds=misalignedIds+selected；`:276-290` 其他会话使用 placeholder；`:269-274` 侧栏预览单独取 index。`:313-318` 单会话读取在 IO；`:325-334` messagesPage 循环把全部页收集到一个列表，再反序列化全部消息；`:338-350` 同时读 journal/history。`AgentAppState.kt:284-299` 初始化恢复从 IO 发起，并非整个冷启动恢复都在 Main。
- 建议：保留已有懒加载，选中会话优先加载尾页、旧消息按需补齐；错位修复后台分批，不让所有错位会话成为同次冷启动全量正文集合；上下文与可见 UI 历史分别按需要加载。先补基线工单，再决定结构改动。
- 验收：上千休眠会话不触发正文/上下文全读；选中单会话 10k 消息、大 checkpoint、100 个 misaligned 会话分别测量查询数、堆峰值、首屏时间；占位状态保存不覆盖历史；fixture 恢复后消息/顺序/上下文完整。现有分页查询不是 UI 级内存分页，勿误判为已消除大数据常驻。

## R5 / P1：关闭语音浮窗与停止任务应有独立语义（#329）

- 现状：**已证实关闭会取消运行。** 用户可见的 close/back 不是仅隐藏；ForegroundOperation 特殊隐藏另有不取消路径，不能混为一谈。
- 证据：`app/src/main/kotlin/io/github/mangi/eta/agent/voice/EtaAssistantOverlayService.kt:563-564` onStop=stopCurrentRun、onClose=dismissAndStop；`:685` 系统返回也映射 dismissAndStop；`:1150-1160` 关闭立即 cancelCurrentRun 后延时 removeWindow/stopSelf；`:1037-1053` cancelCurrentRun 清 activeRunId、调用 runtimeClient.cancelRun、取消观察 Job。`:290-301` onDestroy 也取消；`:316-327` showEntry 重入也先取消当前运行。相比之下 `:1070-1073` hideForForegroundOperation 只 removeWindow。`:1164-1165` 活跃 run 时禁止 openConversation。
- 建议：明确「关闭/隐藏继续后台」与「停止」两种动作；分离窗口/音频资源、run ownership、观察订阅；后台运行由 runtime 通知/会话记录接续。若保留现有关闭即取消，则明确文案，避免被理解为隐藏；产品决策应先落工单。
- 验收：运行中的模型请求/本地工具分别点击关闭、返回、重开浮窗、跳主界面；期望隐藏时原 runId 继续且仅执行一次、结果可找回，显式停止恰发一次 cancel；前台操作自动隐藏不取消；异常服务销毁策略可验证。现有 EtaVoicePanelTouchTest 仅面板触摸 fixture，不足以证明 service 生命周期语义。

## R6 / P1：统一灵屏最后会话退出的 WakeLock 释放（#330 的本地相关风险）

- 现状：**原始「普通聊天终态未 clear FLAG」未证实；另有更具体 WakeLock 静态释放缺口。** 全部 production Kotlin 搜索 KEEP_SCREEN_ON/keepScreenOn/屏幕类锁，Activity flag 只见接管页；不能据此直接移植上游终态 clearFlags。
- 证据：`app/src/main/kotlin/io/github/mangi/eta/agent/display/TakeoverActivity.kt:121` 接管窗口加 FLAG_KEEP_SCREEN_ON，`:499-518` onDestroy 释放观察资源，未显式 clear；Activity 窗口销毁本身不等同永久锁泄漏。真正独立的 `VirtualScreenWakeLock.kt:18-35` 在 enabled 时持 SCREEN_DIM_WAKE_LOCK（非引用计数），超时 4 小时，`:41-45` release。`VirtualScreenSession.kt:471` 创建/同步时按设置启用该锁；`:298-304` releaseRun(!retain) 直接 current.close()；Session.close `:182-203` 从 sessions 移除、销毁进程，却未按 sessions.isEmpty 放锁；仅 closeOwner `:754-762` 与 revokePermission `:765-772` 显式 release。`app/src/main/kotlin/io/github/mangi/eta/agent/tool/AgentLocalTools.kt:186` 正常工具生命周期会调用 releaseRun，cancelled 强制 retain=false。
- 建议：把「最后会话消失释放」收敛到所有 close 路径共享的位置；保留多会话任一仍需屏幕时继续持锁；retain 后的完成会话是否继续常亮另定产品语义。不要只修某个 onDestroy。
- 验收：单会话成功/失败/取消/超时/直接 close 最后都释放 eta:lingscreen:keepon；多会话关闭一个仍持锁、最后一个结束释放；设置关闭即时释放；retain 与关闭 viewer 的组合列矩阵；设备用 dumpsys power/窗口 flags 核对，4h timeout 不作为正常清理。上述漏释放影响需设备复现。

## R7 / P2：诊断中展示实际模型网络/系统代理状态（#318）

- 现状：**诊断缺口的静态证据；全局代理必然造成故障尚未证实。** 未见显式代理覆盖不等于 OkHttp 绕过系统代理。
- 证据：`app/src/main/kotlin/io/github/mangi/eta/agent/model/AgentHttpClient.kt:19-40` 默认 OkHttp.Builder，共享池，模型客户端 300s read timeout、retryOnConnectionFailure(false)，没有显式 proxy/proxySelector 或路由诊断。限定 production Kotlin 搜索 ProxySelector、proxySelector、proxyHost、proxyPort、httpProxy、defaultProxy、java.net.Proxy 没有网络代理配置命中。`AgentModelFailure.kt:153,212,239-244,402-406` 提示检查网络/代理但不带实际观察结果。`app/src/main/kotlin/io/github/mangi/eta/ui/screens/diagnostics/DiagnosticsCenterScreen.kt:80-117` 当前诊断入口为崩溃/诊断包收集导出；所读代码未见代理探针。
- 建议：只读展示系统代理、VPN/网络类型、实际 client 代理选择与失败阶段；提供用户主动触发的连通性诊断，使用模型真实 transport，不创建绕过真实配置的第二套客户端。诊断仅记录脱敏主机/协议/阶段，排除 Authorization、URL query 与请求正文。
- 验收：直连、手动 HTTP 代理、PAC、VPN、TLS 证书失败、DNS 失败下显示实际路径与分类；provider/chat/compaction 使用的一致性可追踪；导出包不含密钥或敏感请求；切换代理后用新一次诊断反映状态。

## R8 / P2：模型 transport retry 预算可配置（#333）

- 现状：**模型网络重试已有实现，配置诉求未解决。** 与 automation task 的 retry 是不同层；不要据自动任务配置判定模型重试已可配。
- 证据：`app/src/main/kotlin/io/github/mangi/eta/agent/model/AgentModelRetry.kt:9-24` 构造参数只有计时/等待依赖，complete 未接收用户重试策略；`:79-98` 按固定上限调度；`:135-136` MAX_RETRIES=3、BASE_DELAY_MS=2000，即最多 4 次请求、2/4/8 秒等待。`AgentHttpClient.kt:21-22` 模型 300s read、OkHttp 自动连接重试关闭。`app/src/test/kotlin/io/github/mangi/eta/agent/model/AgentModelRetryTest.kt:23-40` 明确断言 4 次与 2/4/8s；`:44-54` 已覆盖退避取消。
- 建议：独立 ModelRetryPolicy（0=关闭、次数、退避上限、总时长预算、可选抖动），在 run 开始冻结；保留错误分类/取消检查/重试提示；设置 UI 明示「重试次数」与「总尝试次数」。不要与自动任务重新运行次数复用同一键。
- 验收：0/1/3/上限、失效迁移值、取消退避、预算耗尽、429/503 后恢复；400/401/403/422、insufficient_quota 不重试；模型 round 与 usage 只计成功 attempt 的语义保持；mock clock 无真实等待；公开文案与实际总次数相同。

## R9 / P1：保护现有重试与副作用隔离，补「工具完成后下一轮失败」回归（#333）

- 现状：**已证实有保护，优先回归而非重写整个 AgentLoop。** 本地工具执行在模型重试边界之外；provider hosted 工具启动后不重放；服务端已产生副作用但客户端尚未收到 started 事件的歧义仍属于待核对协议边界。
- 证据：`app/src/main/kotlin/io/github/mangi/eta/agent/model/AgentModelRetry.kt:44-58` 只包 provider.complete；`:51,75-77` hostedToolStarted 后抛不可重试失败；`:69-71` callback 失败/中断不重试；`AgentLoop.kt:147-184` 模型请求返回后，`:210-215` 提交 assistant，`:227-236` 才执行本地 tool batch、提交结果并进入下轮。`AgentModelRetryTest.kt:58-74` 已有 callback/hosted tool 不重放断言；`:98-118` 已有 usage 只归成功 attempt 断言。
- 建议：保留现有隔离设计，新增 loop 级副作用计数 fixture；对 hosted 工具不确定阶段考虑提供方幂等键/显式失败状态，不一律自动重试全 run。可配置 retry 只改变 transport budget。
- 验收：先成功执行一次计数型写工具，下一轮模型连接连续失败后成功，计数仍为 1、历史结果只一条；半个 tool_call 流中断前本地计数为 0；HostedToolStarted 后超时仅一次 provider 调用；checkpoint/event callback 失败不请求重放；用户主动重跑明确创建新 run。均用 fixture，无真实有副作用业务操作。

## 收尾说明

以上九项可合并进父代理总工单：R1/R2/R3/R5/R6/R9 优先作兼容性/数据语义/生命周期修复或回归；R4/R7/R8 作有明确基线与策略的后续增强。没有执行任何验收测试；源码证据不能替代 Mistral 端点 422、Android ANR、物理屏幕持锁的实际复现记录。
