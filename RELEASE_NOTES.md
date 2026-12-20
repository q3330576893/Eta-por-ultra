# Eta Ultra 发布说明

## 本次发布摘要 — v3.10.29

本版把「缓存写入」从 Anthropic 系响应里接出来，单独显示在用量明细中。命中是省钱，写入是这次多花、后面几次才省——过去它只被并进上下文占用，看不到。现在每条回答的明细里有独立的「缓存写入」行，命中率的分母也把它算进去，避免写入那一次命中率虚高。供应商不报这个字段时保持为空，OpenAI 系行为不变；落库历史消息仍只有命中数（加列需数据库迁移），新回答不受影响。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.29:start -->
### v3.10.29

#### 用量面板

- 缓存写入（Anthropic `cache_creation_input_tokens`）贯通到每条回答的用量明细，命中率分母计入写入。

#### 验证

- `UsageDetailRowsTest` 10 例、`AnthropicMessagesProviderTest` 新增写入断言；编译与定向测试通过。

<!-- eta-release:3.10.29:end -->

## 历史摘要 — v3.10.28

本版给用量明细补上「缓存命中率」。只看命中 token 的绝对数判断不了省了多少：长提示词里几万 token 命中可能只占一成，短提示词里两千就接近全命中。命中率的分母会自动适配两种供应商口径——OpenAI 的 `input` 已含命中数，Anthropic 的 `input` 只算未缓存部分，所以 `input` 覆盖不了 `cached` 时把两者相加。另外明细行改为按用量缓存，流式回答的徽标每来一段文本重组一次时不再重建列表。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.28:start -->
### v3.10.28

#### 用量面板

- 用量明细新增缓存命中率，分母自动适配 OpenAI / Anthropic 两种口径；明细行按用量缓存，流式重组不再重复分配。

#### 验证

- `UsageDetailRowsTest` 扩到 9 例；编译、定向测试与全量单测通过。

<!-- eta-release:3.10.28:end -->

## 历史摘要 — v3.10.27

本版把每条回答的用量做成可展开明细：回答下方的小字只放得下「速度 · 耗时 · 输出」，而排查慢回答时真正要看的是缓存命中、首 token 延迟、工具耗时——现在点一下就弹出这条回答的完整数字，包括输入、缓存命中、输出、推理、上下文、生成速度、请求耗时、首 token、工具耗时与请求次数。只列真正有数的字段，0 与 null 不占行；输入与缓存分开列，OpenAI 与 Anthropic 两种口径并排放，能直接对上服务商账单；流式期间还没有服务商用量时输出行先显示 `≈N tok`，回合结束换成精确值。取数规则抽成纯函数，可脱离界面单测。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.27:start -->
### v3.10.27

#### 用量面板

- 点回答下方用量小字展开完整明细（输入/缓存命中/输出/推理/上下文/速度/耗时/首 token/工具耗时/请求次数），只列有数项，流式期显示 `≈N tok` 估算。

#### 验证

- 新增 `UsageDetailRowsTest`（8 例）与三语 `strings_usage_detail.xml`；编译与定向测试通过。

<!-- eta-release:3.10.27:end -->

## 历史摘要 — v3.10.26

本版把「界面是否在前台」收成一个共享判据，并让顶栏内存胶囊按它工作：胶囊过去每秒问一次 `ActivityManager` 并写状态，用户切到别的应用、或被全屏页面压住时照跑，读数没人看、重组落在不可见界面上；现在只有生命周期到 `RESUMED` 才刷新，回前台立刻补一次。判据明确把 `STARTED`（被别的 Activity 盖住但仍可见）算作后台——那时继续出帧或采样，用户一个像素都看不到。实时画面与内存胶囊从此共用同一口径。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.26:start -->
### v3.10.26

#### 性能

- 统一前台判据；顶栏内存胶囊仅在 `RESUMED` 时刷新，后台不再每秒采样与重组。

#### 验证

- 新增 `ForegroundStateTest`（5 例），编译、定向测试与编码/一致性门禁通过。

<!-- eta-release:3.10.26:end -->

## 历史摘要 — v3.10.25

本版两件事。一是把逐步骤用量做成可展开：面板默认仍只列最近 8 步（不占屏幕），末尾给一个「显示全部 N 步」按钮，展开后整段列表进入独立滚动区（最高 320dp），长任务也能逐步核对输入/输出，同时不会把面板撑到屏幕外、不会把「压缩上下文」塞出可视范围；再点「收起」回到最近 8 步，展开状态按步骤数记忆，步数变化（新一轮请求）自动收起。二是实时画面只在界面前台取帧：灵屏接管预览与浏览器实时画面过去在用户切走、或被别的页面压住时仍按 700ms / 300ms 出帧、重绘、解码，纯属烧电和抢带宽；现在生命周期不是 `RESUMED` 就跳过取帧并保留上一张画面，回前台自动继续，不闪空白。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.25:start -->
### v3.10.25

#### 用量面板

- 逐步骤用量支持「显示全部 N 步 / 收起」，展开后独立滚动，默认视图不变。

#### 实时画面

- 灵屏接管预览与浏览器实时画面只在界面前台取帧，后台不再白耗电与带宽。

#### 验证

- 编译通过，三语字符串同步，编码与发版一致性门禁通过。

<!-- eta-release:3.10.25:end -->

## 历史摘要 — v3.10.24

本版优化发布流水线：`build-release` job 里那 37 个测试 pattern 与 verify job 的全量单测完全重叠，而发布步骤本来就依赖两者同时成功，等于每次发版把同一批测试跑两遍。删掉重复的一段后，每次发版少跑一趟测试（数分钟），也少了一个已知的 Robolectric 抖动点——历史上两次「CI 假红」都出在这一步，rerun 即绿。测试门禁仍由 verify job 的全量单测与 lint 负责，发布资产与校验方式不变。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.24:start -->
### v3.10.24

#### 持续集成

- 发布流水线移除与全量单测重复的测试门禁，发版更快、更少假红。

#### 验证

- 工作流 YAML 解析通过，编码与发版一致性门禁通过，由本版 CI 实跑验证。

<!-- eta-release:3.10.24:end -->

## 历史摘要 — v3.10.23

本版是纯性能优化：聊天页的逐步骤用量表改成按 `usage` 引用缓存。流式回答每来一个 token 都会换一个新的消息列表，过去这一步每个增量都要重跑「收集带用量的消息 → 建整张步骤表」，长对话下等于每帧新建上百个对象；现在先做一次零分配比对，`usage` 没变就复用上一份结果，用量面板和输入栏的参数保持稳定，不再跟着增量重组。数值与交互完全不变。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.23:start -->
### v3.10.23

#### 优化

- 逐步骤用量表按 `usage` 引用缓存，流式期间零分配比对并复用结果。

#### 验证

- 新增 `StepUsageRowsCacheTest`，与用量、投影相关测试及全量测试一起通过。

<!-- eta-release:3.10.23:end -->

## 历史摘要 — v3.10.22

本版修中文回答的流式 token 估算：过去只按「字符数 ÷ 4」算，中文答案的文字密度高，`≈N tok` 会被低估到四分之一，长回答的数字长期停在个位数。现在按内容分口径——中日韩字符、全角标点与 emoji 一个字符约当一个 token，其余字符仍是 4 字符/token——回答下方的小字与输入框旁的用量 chip 同步生效，生成过程中数字逐字上行，回合结束再换成服务商实测值。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.22:start -->
### v3.10.22

#### 优化

- 中文/日文/韩文与 emoji 按「一字一 token」估算，其余字符维持 4 字符/token；两处界面同口径。

#### 验证

- `ChatUsageEstimateTest` 覆盖 ASCII、中文、混排、emoji；`AgentChatRenderProjectionsTest` 基准改为按内容计算，全量测试通过。

<!-- eta-release:3.10.22:end -->

## 历史摘要 — v3.10.21

本版给上下文用量面板补上「缓存命中」一行：按本段会话的所有步骤汇总提示缓存，显示命中率与「命中 / 输入」token 数，让你一眼看出这轮对话有多少输入是命中缓存（便宜）的。两种主流口径都算对——OpenAI/DeepSeek 一类 `prompt_tokens` 已含缓存命中，Anthropic 一类 `input_tokens` 只算未缓存部分，按「输入是否大于等于缓存」判定口径，命中率不会出现超过 100% 或凭空翻倍的怪数；没有缓存命中时不显示这一行，不占版面。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.21:start -->
### v3.10.21

#### 新功能

- 用量面板新增「缓存命中 xx% · 命中 a · 输入 b」：按步骤汇总提示缓存，只在有命中时显示。

#### 优化

- 两种供应商口径都归一：包含口径直接取输入，不包含口径取「输入 + 缓存」，缓存超报夹到 100%。

#### 验证

- 新增 `SessionCacheEfficiencyTest`（6 例），与 `SessionStepUsageTest`、全量 `:app:testDebugUnitTest` 一起通过。

<!-- eta-release:3.10.21:end -->

## 历史摘要 — v3.10.20

本版给新对话加了一步「自动命名」：首轮回答完成后，用同一个模型把提问与回复提炼成一句短标题，替换原来那条截断出来的长句；已经手动改名的会话、非首轮、失败或关掉开关时都不会被覆盖，生成失败、超时或模型试图调工具时一律静默保留原标题，不打断对话。标题请求单独走精简通道，剥掉系统提示、联网与所有工具声明，既省时省费也避开「看到工具就回工具调用」的网关。此外修正聊天页上下文用量面板的缓存键，切换「显示思考过程」后不再显示上一次的旧数字。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.20:start -->
### v3.10.20

#### 新功能

- 自动生成对话标题：首轮完成后提炼 4–16 字（英文 2–7 词）的短标题；已改名、非首轮、失败或开关关闭时保持不变。
- 标题请求走精简通道：无系统提示、无联网、无工具、无采样覆盖；强制思考的模型保留思考，其余关闭。

#### 优化

- 上下文用量面板的 `remember` 键改用实际渲染列表，切换「显示思考过程」不再显示旧的用量数字。

#### 修复

- 标题清洗拒绝 `**`、`##` 这类纯装饰串；截断按代理对边界进行，emoji 不会被劈成乱码。

#### 验证

- 新增 `ConversationTitleGeneratorTest`（11 例），与 `PrefsDefaultsTest`、全量 `:app:testDebugUnitTest` 一起通过。

<!-- eta-release:3.10.20:end -->

## 历史摘要 — v3.10.19

本版修上下文压缩的「压过头」与「末轮悬空」两件事：折叠边界现在会留下最近一段完整热尾（约 15% 上下文窗口，上限 20k tokens，且不超过可折叠内容的 40%），刚读过的文件、刚跑完的命令输出不再被一刀压成一句摘要；只有尚未答完的活跃用户请求才单独保留，已完成的末轮消息随摘要一起折叠，下一轮模型不会再以为那条请求还没处理。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.19:start -->
### v3.10.19

#### 修复

- 压缩保留最近热尾（15% 窗口 / ≤20k tokens / ≤40% 可折叠内容），避免刚获取的上下文瞬间失忆。
- 已答完的末轮用户消息不再悬空挂在摘要之后，而是并入摘要并计入覆盖轮次。
- 摘要提示语按「保留热尾 / 保护活跃请求」分别说明，避免摘要与原文出现两份「最新状态」。

#### 验证

- `AgentContextCompactionTest` 新增热尾保留用例；压缩与摘要相关定向用例、全量 `:app:testDebugUnitTest` 均无失败。

<!-- eta-release:3.10.19:end -->

## 历史摘要 — v3.10.18

本版集中修模型请求的「失败判定」与「观察者脱离」两件事：过载、断流、网关超时等瞬时错误不再因大小写或前缀漏判，只给自然语言正文的网关也能正确重试；限流正文不会再被误判成上下文超限而去做无用压缩；额度用尽类错误一律终止，不再反复重试。侧滑返回只让观察者脱离，模块进程继续把任务跑完，下次进入自动补齐结果。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.18:start -->
### v3.10.18

#### 修复

- 瞬时错误识别补全：过载/容量不足/断流/网关超时等错误码大小写与前缀（`__overloaded_error`）无关一律可重试；只有正文的网关按短语识别。
- 限流不再被当成上下文超限：`rate limit` / `throttling` / `service unavailable` 先排除，避免无谓压缩历史。
- 额度类永久失败补齐 `GoUsageLimitError`、`FreeUsageLimitError`、`subscription_sharing_*` 与 `available balance`。
- 侧滑返回不再取消后台运行（`RunOutcome.Detached`），显式停止仍走 `cancelRun`。
- 子智能体卡片显示模型重试的倒计时与次数。

#### 验证

- 新增 `AgentModelTransientRetryClassificationTest`（12 例）；定向用例与全量 `:app:testDebugUnitTest` 均无失败。

<!-- eta-release:3.10.18:end -->

## 历史摘要 — v3.10.17

本版把上下文压缩与终端回传两处「信息在末尾、却被从头砍掉」的问题一起修了：压缩摘要改成固定骨架，继续任务时目标、待办、关键事实、下一步各归各位；模型若只给散文会被整段包成「摘要」一节，结构不会丢。终端命令输出改按 32 KB 字节预算保留尾部完整行，报错现场不再被截断，也不会切坏中文与 emoji。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。

<!-- eta-release:3.10.17:start -->
### v3.10.17

#### 新功能

- 上下文摘要固定骨架：压缩时按「已完成 / 待办 / 关键事实 / 下一步」四节输出，条目一律 `- ` 开头；模型无视骨架时整段包进「摘要」一节。
- 终端回传保留尾部：超长输出按 32 KB 字节预算保留最后若干完整行，并在前面标注省略行数。

#### 内部基础

- 新增 `ModelOutputLimits`（输出上限清洗与裁剪）、`TerminalLineAccumulator`（分片拼行）、`CompactionHandoff`（骨架渲染与解析）。
- 会话采样的最大输出 token 统一走同一套区间收敛，历史超限值在注入请求前被归一。

#### 修复

- 终端回传裁剪不再切断多字节字符，中文与 emoji 不会被切成半个代理项。

#### 验证

- `:app:compileDebugKotlin` 通过，定向用例与全量 `:app:testDebugUnitTest` 均无失败。

<!-- eta-release:3.10.17:end -->

## 历史摘要 — v3.10.16

本版把浏览器实时画面接上真帧源：聊天里的浏览器工具卡片改用取帧泵 + 状态机 + 帧面板出画，帧来自共享 WebView 的离屏预览通道，所以浏览器在后台由模型驱动时也能看到页面；等比居中、底部状态条与滑动配额统一由这套组件负责，换地址会立刻清掉上一页的帧。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确<!-- eta-release:3.10.16:start -->
### v3.10.16

#### 新功能

- 浏览器工具卡片真出帧：取帧泵从共享 WebView 的离屏预览通道抓帧，状态机给出导航中 / 出帧中 / 执行动作 / 等待 / 失败，帧面板等比居中并压一行状态条。

#### 调整

- 每个宿主不再各写一份轮询：帧率由泵的滑动配额统一约束，聊天页关掉即停止抓帧。
- 换地址清空上一页的帧，尚未抓到帧时保持图标占位。

#### 验证

- `:app:compileDebugKotlin` 通过，全量 `:app:testDebugUnitTest` 无失败。

<!-- eta-release:3.10.16:end -->
<!-- eta-release:3.10.15:start -->
### v3.10.15

#### 新功能

- 浏览器实时画面取帧泵：注入抓帧函数即可获得节流、编码、`FrameCaptured` / `CaptureFailed` 事件与可渲染的 `lastDataUrl`；失败不覆盖上一张成功帧。

#### 调整

- 帧泵按变化帧档位保守放行，静止画面的保活刷新由 `BrowserFrameThrottle` 的 idle 档位供上层组合。

#### 验证

- 新增 `BrowserLiveFramePumpTest`（6 例），全量 `:app:testDebugUnitTest` 无失败。

<!-- eta-release:3.10.15:end -->
版本标记选取；历史条目保留在下方，不参与本次发布。
<!-- eta-release:3.10.11:start -->
### v3.10.11

#### 内部基础

- `StepUsageLedger`：逐步骤 64 位用量台账（输入/缓存/输出），估算值可被真实值覆盖，容量与饱和加法都定死。
- `TerminalScrollbackWindow`：64 KB 按字节整行裁剪、中文与 emoji 不截断、续行标记与跟底决策函数。

#### 验证

- `:app:compileDebugKotlin` 通过；新增 20 + 29 例纯 JVM 用例，全量测试无失败。

<!-- eta-release:3.10.11:end -->

## 本次发布摘要 — v3.10.10

本版补上「看得见界面，就不必靠截图猜」这一步。新增设备工具 `app_runtime_inspect`：零注入读取前台应用的视图树、窗口栈、可点击列表，还能按文字反查节点（第几行、什么控件、什么文案），不截屏、不模拟点击就能说清界面结构。所有文本先过一层脱敏：密码框固定显示圆点，`Bearer`/JWT/`sk-`/`ghp_`/`AKIA` 形态的串与 `cookie`/`set-cookie` 整行抹掉。动作分两档：只读档给视图树、窗口栈、列表、查找与环境自检；堆内省属深度档，既要用户在「权限与设备」里打开总闸，调用时还要显式带确认参数，缺一即拒绝，关掉时该动作连枚举都不出现。同时把上一版做好的灵屏接管面板接到真实入口：会话进行中手机贴输入框、平板右侧分栏，点「返回对话」只收起当前会话。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.10.10:start -->
### v3.10.10

#### 新功能

- 运行时透视工具 `app_runtime_inspect`：零注入读视图树 / 窗口栈 / 可点击列表 / 按文字查节点，密码框与鉴权字段自动脱敏，列表模式给出可直接点击的行。
- 深度档堆内省需双重确认：设置开关默认关闭，且调用显式带确认参数；关闭时该动作不进模型工具表。
- 设置「权限与设备」新增深度透视开关，并在设置检索里可搜到。
- 灵屏接管面板接入真实入口：会话进行中手机贴输入框、平板分栏，按会话收起。

#### 验证

- `:app:compileDebugKotlin` 通过；新增 `ViewHierarchyParserTest`（17 例）与 `RuntimeInspectionEngineTest`（19 例），连同工具目录与权限类用例定向复跑通过。

<!-- eta-release:3.10.10:end -->

## 本次发布摘要 — v3.10.9

本版把上一版搭好的两层骨架接到界面上。聊天输入框上方真正挂出了灵屏接管面板：`AgentChatBody` 新增可用性与两个回调入口，面板状态经策略解析后用组合本地量下发到底部输入区，手机是贴输入框的横条、平板是右侧竖栏；点「返回对话」按会话收起，灵屏不可用时自动复位，下次有会话时入口会重新出现，面板文案三语齐备。浏览器实时画面补齐渲染层：新表面可直接把 `screenshot` 拿到的 `data:image/...;base64` 帧等比居中上屏，无帧显示占位标题，底部叠一行状态摘要，失败态用错误色，超大编码串与损坏 base64 一律按「没有画面」处理。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.10.9:start -->
### v3.10.9

#### 新功能

- 聊天内灵屏接管面板接线：输入框上方横条 / 平板侧栏，按会话收起并在灵屏消失后复位，文案三语。
- 浏览器实时画面渲染层：`BrowserLiveFrameSurface` 等比居中上屏、无帧占位、状态摘要与失败着色，超大/损坏帧安全降级。
- Gemini 请求构造分层：单体格式器降到 49 行只留委托，`contents` 投影收敛到一处，新增 Vertex 与 Gemini 两个方言构造器，字段顺序、系统指令、工具声明、thinking 配置与压缩模式逐字保留。

#### 验证

- `:app:compileDebugKotlin` 通过；新增 `BrowserLiveFrameGeometryTest`（17 例）与 `GeminiRequestSplitTest`（10 例），连同较前的实时画面与接管用例定向复跑通过。

<!-- eta-release:3.10.9:end -->

## 本次发布摘要 — v3.10.8

本版把「边跑边看」补齐到三处。聊天内实时接管有了宿主与排布策略：灵屏会话进行中，手机在输入框上方浮出接管面板、平板在右侧分栏并排显示对话，用户收起后本会话不再自动弹出，会话结束面板随之消失且不留空位。浏览器新增实时画面状态机，把导航、抓帧、动作开始/结束、抓帧失败、关闭归约成可直接显示的一层状态，等待选择器单独成阶段、空帧不计帧、关闭即回初始态。上下文使用量胶囊在流式期间显示估算增量（与回答下方小字同口径），上游回传实测用量或回合结束后立即回落，不覆盖真实统计。MCP 服务器详情在启用工具超过 64 个时提示已进入目录检索模式（只发 `mcp_search_tools` / `mcp_call_tool`）。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.10.8:start -->
### v3.10.8

#### 新功能

- 聊天内实时接管宿主：手机浮于输入框上方、平板右侧分栏；用户收起后本会话不再自动弹出，会话结束不留空位。
- 浏览器实时画面状态机：导航 / 抓帧 / 动作 / 失败 / 关闭归约为阶段、标题、地址、最近动作与错误、帧计数，等待选择器独立成阶段，空帧不计帧。
- 上下文使用量胶囊在流式期间显示 `≈N tok` 估算，实测用量或回合结束后回落，不覆盖真实统计。
- MCP 服务器详情提示目录检索模式：启用工具超过 64 个时只发 `mcp_search_tools` / `mcp_call_tool`。

#### 验证

- `:app:compileDebugKotlin` 通过；新增 `BrowserLiveSurfaceStateTest`（16 例）、`LiveScreenTakeoverHostTest`（12 例）与流式估算用例（8 例），全量 `:app:testDebugUnitTest` 通过。

<!-- eta-release:3.10.8:end -->

## 本次发布摘要 — v3.10.7

本版修掉「边看历史边被弹回底部」：聊天列表的自动跟随交给滚动决策统一裁决，用户翻上去后只保留位置、触顶时按需加载更早消息，只有视图本就在底部才继续跟随流式输出；进入会话、点「回到底部」、搜索跳转仍然无条件跳最新。同时把 MCP 的认证自愈补到工具调用路径：OAuth 服务器 401 时续期一次再用新令牌重试，刷新失败仍按最初原因上报。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.10.7:start -->
### v3.10.7

#### 新功能

- 长对话滚动跟随：上翻历史时不被流式输出拽回底部，触顶按需加载更早，显式跳转不受影响。
- MCP 工具调用认证自愈：OAuth 服务器返回 401 时强制续期令牌、重读并重试一次；失败仍保留最初原因，刷新后缓存客户端同步重建。

#### 验证

- `:app:compileDebugKotlin` 通过；`McpToolAuthRetryTest`（6 例）、`HistoryScrollDemandTest` 与全量 `:app:testDebugUnitTest` 通过。

<!-- eta-release:3.10.7:end -->

## 本次发布摘要 — v3.10.6

本版把两处「模型看得见、用户也看得见」的体验补齐：`browser_use` 可以直接按语义快照里的 `@e12` 编号点击、输入、取文本、查找、滚动与等待，编号失效或元素在 iframe 内会给出明确错误而不是整页乱操作；终端失败时给出一行可照做的环境诊断（挂载失败 / Linux 未就绪 / 缺 BusyBox / PRoot 不可用 / 需要 root），原始 stderr 仍完整保留。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.10.6:start -->
### v3.10.6

#### 新功能

- `browser_use` 支持快照编号：`selector = "@e12"` 即可操作快照里标注过的元素（click / type / get_text / find_elements / scroll / wait_for_selector），失效与 iframe 有独立错误。
- 终端可读诊断：命令失败时先看启动阶段标记，再看「退出码非 0 + 环境未就绪」，一行提示说明下一步，原始输出不丢。

#### 验证

- `:app:compileDebugKotlin` 通过；`BrowserRefSelectorTest`（4 例）与全量 `:app:testDebugUnitTest` 通过。

<!-- eta-release:3.10.6:end -->

## 本次发布摘要 — v3.10.5

本版让 MCP OAuth 令牌过期不再中断连接：服务器拒绝认证且该连接使用 OAuth 授权时，自动用 refresh_token 换新令牌并重试一次；静态 Bearer 或刷新失败仍保持原有失败提示。同时把 CI 的 Robolectric 运行包下载重试改为 6 次逐次退避，避免 Maven Central 限流被当成代码问题。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.10.5:start -->
### v3.10.5

#### 新功能

- MCP OAuth 认证失败自动续期：HTTP 401/403/407 且服务器为 OAUTH 授权时刷新令牌并重试一次，新令牌同步镜像回运行时。

#### 修复

- CI Robolectric 运行包下载重试改为 6 次退避（15/30/60/90/120 秒），Maven Central 429 不再直接判失败。

#### 验证

- `:app:compileDebugKotlin` 通过；`McpOAuthRefreshOnAuthFailureTest`（7 例）与全量 `:app:testDebugUnitTest` 通过。

<!-- eta-release:3.10.5:end -->

## 本次发布摘要 — v3.10.4

本版给 MCP 远程服务器加上 OAuth 2.1 授权登录：服务器要求授权时自动完成元数据发现、动态客户端注册与 PKCE 授权码流程，回调由应用内 `127.0.0.1` 回环接收器接住，令牌保存在应用私有目录并支持过期自动刷新。设置页服务器详情新增「OAuth 授权」区块，启用后不必再手工粘贴 Bearer 令牌。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.10.4:start -->
### v3.10.4

#### 新功能

- MCP OAuth 2.1 授权登录：RFC 9728/8414 元数据发现、RFC 7591 动态注册、PKCE（S256）授权码流程、回环回调、令牌加密存储与自动刷新。
- 服务器详情页新增「OAuth 授权」区块：授权 / 重新授权 / 取消 / 撤销，展示到期时间与失败原因；启用后 MCP 请求照常用 `Authorization: Bearer`。

#### 内部基础

- 长对话上翻滚动决策（`LOAD_EARLIER` 优先于 `FOLLOW_LATEST`，流式期间不会被拽回底部）。
- Gemini 原生 `generateContent` 历史投影（工具调用配对、孤儿结果丢弃、`thoughtSignature` 透传），Interactions 路径不变。

#### 修复

- OAuth 凭据文件名改为约定的 `<8 位十六进制>_<安全化 ID>.json`。

#### 验证

- `:app:compileDebugKotlin` 通过；MCP OAuth 相关 72 例、滚动决策 9 例、Gemini 历史 10 例与全量 `:app:testDebugUnitTest` 通过。

<!-- eta-release:3.10.4:end -->

## 本次发布摘要 — v3.10.3

本版给流式回答加实时用量估算：服务商还没回报 usage 时，回答下方按已流出字符估算输出 token（`≈N tok`，4 字符 ≈ 1 token，向上取整）并随输出增长；回合结束拿到真实用量后直接换成精确值。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.10.3:start -->
### v3.10.3

#### 新功能

- 流式回答下方实时用量估算：`≈N tok` 随输出增长，回合结束后替换为服务商真实用量（tok/s、耗时、输出 token）。

#### 验证

- `:app:compileDebugKotlin` 通过；`ChatUsageEstimateTest`（3 例）与全量 `:app:testDebugUnitTest` 通过。

<!-- eta-release:3.10.3:end -->

## 本次发布摘要 — v3.10.2

本版补齐跨模型切换的历史清洗：运行开始时按目标来源改写过期回放状态——Mistral 的工具调用 id 归一为 9 位字母数字并保持两侧一致，非推理端点丢弃 `reasoning_content` 等字段，非 Anthropic 目标丢弃 `thinking`/`signature` 块，Gemini 原生协议自己维护 `thoughtSignature` 不参与清洗。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.10.2:start -->
### v3.10.2

#### 修复

- 跨模型切换按目标来源清洗历史消息：Mistral 归一 `tool_calls[].id`/`tool_call_id`（9 位字母数字、两侧一致、全局不重复）；非推理端点丢弃 `reasoning_content`/`reasoning`/`reasoning_details`；非 Anthropic 目标丢弃 `thinking`/`signature`/`redacted_thinking`。Gemini 原生协议不参与清洗。

#### 验证

- `:app:compileDebugKotlin` 通过；全量 `:app:testDebugUnitTest` 无失败。

<!-- eta-release:3.10.2:end -->

## 本次发布摘要 — v3.10.1

本版修掉 Mistral 等严格网关在流式请求上的 400：请求构建按 `baseUrl` 识别 Mistral 端点后不再发送 `stream_options`，并新增 `ProviderSourceTypes.MISTRAL` 常量。实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.10.1:start -->
### v3.10.1

#### 修复

- Mistral 等严格网关：按 `baseUrl` 识别 Mistral 端点后不再发送 `stream_options`，避免兼容网关在流式请求上直接 400。
- 新增 `ProviderSourceTypes.MISTRAL` 常量，供后续按来源分流协议细节。

#### 验证

- `:app:compileDebugKotlin` 通过；`OpenAiChatCompletionsProviderTest`、`ProviderProtocolCompatTest` 全部通过。

<!-- eta-release:3.10.1:end -->

<!-- eta-release:3.10.0:start -->
### v3.10.0

#### 新增

- 浏览器语义快照：`browser_use` 新增 `snapshot` 动作，输出 `[e1]…[eN]` 编号元素清单，逐条给出角色、名称、文本、是否可见/可点、坐标与滚动容器；支持 `viewport`（默认）/`document` 取景、按 `role` 或 `text` 过滤、`offset`/`limit` 分页（默认 120、上限 300）。编号写回 `data-eta-ref` 并缓存在页面全局，后续 `click`/`type` 可按编号定位，不必猜 CSS selector。

#### 修复

- 图片暂存：按分区安全水位算可用写入额度（默认保留 512 MB～1 GB 或容量 2%），每 1 MB 复查一次，空间跌破水位即中断并提示「设备可用存储空间不足，无法暂存图片」，不再写满磁盘或在空间充足时误报。
- 会话列表：纵向内边距移到文本列，批量勾选框与「更多」按钮进出不再改变行高，切换批量模式时整列不再抖动。
- 模型胶囊：写入模型配置期间只忽略点击，不再整颗变成禁用配色闪烁。
- 工具参数兼容：出网前把只写 `required` 的 `oneOf`/`anyOf` 分支展开成完整对象 schema，空串或非对象的工具参数规整为 `{}`，OpenAI 系与 Mistral 等严格网关不再因此直接 400。

#### 内部基础

- MCP OAuth 2.1 请求构造（PKCE S256、授权/换 token/刷新/动态注册、token 解析与过期判断）。
- 实时 token 用量累计与流式历史窗口（锚点不漂移的分页取窗）。
- 终端环境诊断（busybox 缺失、PRoot 不可用、共享挂载失败、未就绪、缺 Root）。
- 聊天实时观看/接管面板（手机贴输入框上方、≥600 dp 平板右侧分栏）。以上四项尚未接入现有界面与运行链路。

#### 验证

- `:app:compileDebugKotlin` 通过；`:app:testDebugUnitTest` 3880 个用例，0 失败、0 错误、72 跳过。

<!-- eta-release:3.10.0:end -->

<!-- eta-release:3.9.0:start -->
### v3.9.0

#### 新增

- 自定义请求体：服务商详情页与模型编辑弹窗都能追加 JSON 请求体，模型级在服务商级之后合并、同名键覆盖；上限 16 KB，`messages`/`system`/`instructions`/`input` 等核心键受保护，开启思考时提示会被 `thinking` 类键覆盖；非法 JSON 实时提示且保存时保留数据库里的原配置。
- MCP 工具按需检索：单次运行工具超过 64 个时，模型侧只常驻 `mcp_search_tools` 与 `mcp_call_tool` 两个入口，先按关键词检索再按 `server/tool` 调用；工具较少时仍直接暴露原始工具。
- GitHub 技能安装限流降级：API 限流时自动回退 Smart HTTP 解析 ref 与 commit，再直接走 codeload 下载；已解析的 commit SHA 不再重复查询 commits API；`ETag`、技能根目录与压缩包做进程内缓存。
- 终端体验：Linux 控制台优先 `/bin/bash`，依次回退 `/usr/bin/bash`、`/bin/sh`；输出默认跟底，新增带显隐过渡的「回到底部」按钮，上翻历史不会被新输出拽回；挂载失败、busybox 缺失、环境未就绪与 PRoot 不可用分别给出可读提示。
- 执行通知精简：通知标题只报当前模型与动作（并发多会话时只报任务数量），锁屏可见文本同样不含提问原文。

#### 调整

- 模型编辑器 SavedState 增加自定义请求体槽位；旧快照整体判为不可恢复，不会错位读字段，目录侧元数据（如 `ownedBy`）仍不进入快照。

#### 验证

- `:app:compileDebugKotlin` 通过；`:app:testDebugUnitTest` 3772 个用例，0 失败、0 错误、72 跳过。

<!-- eta-release:3.9.0:end -->

<!-- eta-release:3.8.0:start -->
### v3.8.0

#### 新增

- 文件操作摘要卡：读取、写入、编辑、列目录、通配符、检索、stat 七类文件工具折叠后直接给出量化徽标（`+N -M` 增删行、行数、命中数、条目数）与文件头尾内联预览，不展开工具过程也能判断这次改动。
- 全量 Diff 检视面板：摘要卡一键打开底部抽屉查看完整 Diff，支持自动换行与横向滑动两种视图并可复制正文；纯色背景、自定义壁纸、透明气泡三种聊天底色都适配。
- 终端失败胶囊：命令非零退出时显示首条命令与红色「退出 N」；导出 Markdown 时同步输出 Diff 与摘要。
- 上下文压缩摘要抽屉：每一次压缩都能回看保留的摘要正文与覆盖轮数，杀进程重启后仍可复查。
- 项目工作目录：Linux 与 Android 双向路径换算成为唯一来源，项目编辑器可点选工作区、Android 目录或 Linux 目录并即时预览另一侧路径；项目内「打开终端」直接定位到该项目工作目录。
- 后台终端任务通知：脱离界面的终端任务在前台通知里显示运行状态，任务结束即撤回。
- 虚拟屏任务移交主屏：`move_task_to_main` 把虚拟屏里的应用无重启动交回主屏，移交后的任务不再随虚拟屏销毁被清理。
- 顶部视觉位互斥：语音悬浮窗、会话顶栏胶囊与系统流体云通知共用同一视觉位；悬浮窗出现时顶栏胶囊收起、通知不申请提升，旧窗口迟到的 detach 回调不会误清新窗口占用。上游七条件抑制策略同步移植，锁屏期间不露出胶囊。

#### 调整

- `explore` 只读子智能体收窄：可查询日程、便签与个人资料，写操作在目录与执行两端同时拦截。
- 用户显式配置的 `contextWindowOverride` 优先于目录默认窗口，运行时与聊天统计按同一结果计算。
- 执行通知标题带本轮提问摘要；并发多会话时只报数量，避免标题串台。
- 共享文件夹在 Linux 环境内按 rootfs 的 `workspace/mounts` 重新挂载，与路径映射看到的一致。
- 项目编辑入口并入侧栏项目筛选行：「新建项目」创建，再次点已选中的项目进入编辑。

#### 修复

- 消息支持长按与菜单重新发送。
- Markdown 导出补齐文件 Diff 与工具摘要，导出件与界面看到的一致。

<!-- eta-release:3.8.0:end -->

<!-- eta-release:3.7.0:start -->
### v3.7.0

#### 新增

- 项目分组：会话可归入项目，侧栏按项目分组浏览；新增项目编辑器、项目内新建会话的空状态引导、把已有会话移动到其他项目；数据库迁移到 v40（`projects` 表 + `conversations.project_id`），升级不丢会话。
- 交互式提问 `ask_user_question`：模型在运行中可以发起单选/多选/自由输入的问题，聊天里出现问答卡片，用户作答后同一轮继续执行；该工具进入核心工具索引，默认档位即可见。
- 应用图标：设置里可切换 8 套图标（含配套启动图标别名），改动即时生效，桌面快捷方式不受影响。
- Token 用量台账：设置里新增用量页，按会话与模型查看输入/输出/缓存命中，数据来自本地台账表。
- 自愈医生：内置 `eta-ultra-doctor` 技能与设置入口，按排查矩阵逐项检查权限、模型、工具与本地服务，给出可执行的修复建议。
- 悬浮胶囊停靠策略：胶囊在贴边、展开与返回时按可用区域自动选择停靠位，减少遮挡与跳变。
- 上下文压缩摘要可回看：压缩提示胶囊点开后显示本次压缩保留的完整摘要正文。
- 参考来源：回答正文不再出现 `[[n]](链接)` 角标，改为底部「N 个参考来源」胶囊，点开列出标题、链接并可跳转；复制与选择复制都只复制正文。
- 设备画像进系统提示：系统提示词自动带上当前设备品牌、机型、Android 版本与 SoC，回答与工具选择更贴合本机。

#### 调整

- 彻底移除模型预算与运行限额：删除轮次/工具调用次数/运行时长/累计 token 四项软上限、80% 提醒、超限暂停弹窗与「继续/停止」交互，同时去掉 1200 轮绝对轮次上限与设置里的每日 Token 预算。聊天为无限预算，不再因轮次或用量的提示打断。
- 发送回执静默化：已接收、已加入本轮上下文、已转入新一轮、已撤回这些状态不再占用聊天界面；只保留投递失败与状态待确认两类需要处理的可操作回执，「移除提示」按钮随之消失。
- 自动重试上限由 5 次提高到 8 次（首次之外最多 8 次），弱网与限流场景更耐受。

#### 修复

- 内置工具索引补齐 `ask_user_question`，修复「每个内置工具都必须被索引」的自检失败。
- 数据库迁移测试补齐 39→40 迁移清单，修复升级测试的「缺少迁移」报错。

#### 验证情况与已知限制

- 无真机：项目分组、图标切换、问答复用、压缩摘要回看、参考来源抽屉由自动化测试与编译验证覆盖；桌面图标的实际换装效果、各 ROM 的快捷方式行为需真机复测。
- Windows 本机 Robolectric 有 5 例会话分页测试因时序超时失败，同代码在 CI（Linux）通过，判定为本机环境噪音。
- 参考来源抽取只识别 `[[n]](<url>)` 形式，模型输出其他引用样式时按正文显示，不做二次解析。

<!-- eta-release:3.7.0:end -->

<!-- eta-release:3.6.1:start -->
### v3.6.1

#### 修复

- 本地 MCP 服务「启用服务」开关点了没反应：
  - 访问令牌的读写不再占着设置的锁：系统密钥库的读写改在独立线程执行并带 3 秒超时；开关一点就先保存设置，不会排在密钥库后面。
  - 打开页面和回到前台不再在主线程里同步启动服务，改为后台恢复。
  - 开关下方按状态显示：启动中 → 运行中（带地址），或启动失败（写明原因并附「重试」）。启动有 8 秒看门狗，超时判为失败，迟到的结果直接丢弃；同一份配置连点只启动一次；旧的前台服务回调不会停掉刚启动的新服务。
  - 页面里各开关的保存与服务启停改在应用级协程里执行：关掉页面不会丢掉刚点下的改动，页面里别的步骤出错也不再连带让开关失灵。后一种情况是写测试时复现出来的：页面进入后计算「可用工具分级」的那一步一旦抛异常，本页其余协程会被一并取消，所有开关都没有反应。
  - 系统密钥库不可用时给出明确失败和「重试」，并提供由用户主动开启的「令牌兼容模式」（令牌明文存放在应用私有目录，安全性较低；默认关闭，不会自动降级）。
  - 工具执行器改为第一次工具调用时才创建，启动服务时不再提前初始化。
- 聊天背景「消息材质」对真实消息不生效：现在「无底板 / 纯色卡片 / 轻透明底板」三种材质会作用到真实的用户消息与助手消息（包括正在输出的一条），流式输出过程中保持一致；材质入口不再藏在折叠的高级选项里；选择渐变预设或自定义壁纸不再悄悄改掉材质。老用户升级后观感不变：只有主动选过材质才按所选显示，没选过时默认背景仍是无底板、自定义壁纸仍是轻透明底板。不做实时背景模糊。
- 本页拦截到无障碍注入的触摸时，会显示一行提示并写明拦截次数。

#### 新增

- 本地 MCP 服务「服务自检」：逐步检查读取设置、访问令牌、监听地址、本机端口连通、前台服务、通知权限、页面触摸七项，每项显示结果与耗时。
- 诊断包新增 `mcp-host.txt`：服务状态、失败原因与最近事件，不含令牌。

#### 验证情况与已知限制

- 没有真机，以下靠自动化测试保证：密钥库卡住时开关立即翻开并显示启动中；密钥库出错时显示失败原因与重试入口；启动超时与迟到结果丢弃；停止后立即重启的交错时序；服务自检七项判定；材质解析的组合与真实消息气泡的界面断言。
- 需要真机复测：手机上点「启用服务」的实际表现（开关翻面、显示运行地址或失败原因）；三种材质在纯色、渐变、壁纸三种背景下的实际观感；兼容模式与重新生成令牌。
- 真机上「点开关没反应」的直接原因没有得到真机证实，最吻合的怀疑是系统密钥库变慢；它和上面「页面里一步出错连带让开关失灵」都会表现为同一个现象，已一并处理。
- 本页整页拦截无障碍注入的触摸是有意为之（否则外部 Agent 可以自己点开更高权限的分级并关掉确认）。通过无障碍模拟点击的悬浮球、辅助触控类工具在这个页面会点不动，遇到时请暂时关闭这类工具。

- English: This patch fixes the local MCP server's "Enable service" switch doing nothing when tapped. Token reads and writes no longer hold the settings lock (they run on a dedicated thread with a 3-second timeout, so the switch saves the setting first instead of waiting behind the system Keystore); opening the page or returning to the foreground no longer starts the service synchronously on the main thread; and the row under the switch now shows Starting → Running (with the address) or a failure with its reason and a Retry button, backed by an 8-second start watchdog that discards late results, a single start per configuration, and stale foreground-service callbacks that cannot stop a newer service. Settings changes now run on an application-level coroutine, so leaving the page no longer drops a tap and an exception elsewhere on the page no longer disables every switch (this second failure was reproduced while writing the tests). An unavailable Keystore produces a visible failure with Retry and an opt-in token compatibility mode (plaintext in app-private storage, off by default, never enabled automatically). The chat background "message surface" setting now applies to real user and assistant messages, including the streaming one; the three surfaces remain visually unchanged for users who never picked one. New: a seven-step MCP service self-check (settings, token, listen address, local port, foreground service, notification permission, page touches) and an `mcp-host.txt` entry in the diagnostic bundle without the token. No real device was available: the switch behaviour under a hung or failing Keystore, the start-timeout and restart interleavings, the self-check verdicts and the message-surface rendering are covered by automated tests only and still need a check on a phone. Accessibility-injected taps remain blocked on this page by design, so floating-ball or assistive-touch tools that tap through accessibility will not work here.
<!-- eta-release:3.6.1:end -->

## 本次发布摘要 — v3.6.0

本区记录本地 MCP 服务、主循环预算护栏、工具渐进加载、灵屏内存分档与一批稳定性修复；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.6.0:start -->
### v3.6.0

#### 新功能

- 本地 MCP 服务（默认关闭）：手机在局域网内开一个 MCP 服务，让电脑上的外部 AI Agent 调用手机工具。配对令牌为 32 字节随机值、`eta_` 前缀、存 Keystore；空令牌或错令牌一律返回 401，连续 10 次失败会限速。默认只绑 127.0.0.1；打开「局域网」开关后按实际的局域网网卡地址逐个绑定，蜂窝数据与 VPN 网卡不监听，网络切换时自动重新绑定。工具按 8 级风险分级；个人数据、验证码/密码、系统改删、终端与文件写入这几类需要在手机通知里确认，30 秒不处理自动拒绝，通知权限没开就直接拒绝执行，确认时可选同一分级 10 分钟内不再确认。「屏幕观察与操作」一档默认关闭，打开后点击、输入、按键不再逐次确认，但仍受应用内已有的高危操作确认保护，无障碍不可用时直接返回不可用。支持两代 MCP 协议：2026-07-28 无状态版与 2025-03-26～2025-11-25 会话制。入口在 MCP 页面，三套语言共 66 条文案。
- 主循环预算护栏：四项上限分别为轮次 400、模型发起工具调用 300 次、单次运行 15 分钟、累计 30 万 token；用到 80% 提醒一次。到达上限不直接杀掉，而是暂停并弹出「继续 / 停止」，点继续后重新计数、可多次继续；界面显示「第 N 轮 · 模型发起工具调用 N 次」。整次运行另有 1200 轮的绝对上限。模型服务商不返回用量时，token 上限不生效，其余三项照常生效。
- 工具渐进加载：新增「自动」档并设为默认，只常驻 13 个核心工具（ask_user、get_current_context、observe_screen、search_apps、launch_app、open_uri、web_search、fetch_url、read_file、list_directory、read_image、get_plan、update_plan），其余约 100 多个内置工具和 MCP 工具收进可检索目录，模型用新增的 `tool_search` 按中文关键词检索后再调用；可检索目录只收录本次运行有权使用的工具；翻译、总结、纯寒暄这类短句只给最少的只读工具；本地工具描述压成一行。保留 FULL（全部工具）调试档和 CHAT（纯聊天）档。工具 schema 体积目前只有单测断言（≤60000 字节），真实体积以集成测试跑完后的实测为准。
- 灵屏多开按内存分档：总内存 ≤4GB 最多 1 屏、默认 720×1600、30Hz；4–8GB 最多 3 屏、1080×2400、60Hz；>8GB 最多 6 屏、1440×3168、90Hz；横屏设备默认宽高对调；屏数到上限与可用内存不足分别返回不同的错误。空闲屏默认 5 分钟回收（有屏在用时每分钟检查一次），回收时保留画面尺寸等会话信息，下次开屏沿用；应用内的运行状态不恢复。

#### 修复与优化

- 前台服务按启动序号（startId）停止，修复快速开关时 `startForeground` 超时崩溃（执行服务、朗读服务）。
- 运行时服务销毁时清除遗留的「暂停」状态，避免之后屏幕操作一直被挂住。
- 主界面切到后台时清除窗口常亮标志。
- `press_key` 先校验按键名，非法按键名直接报参数错误，不再误报成无障碍未连接。
- 灵屏 5 处资源泄漏修复：进程启动失败留下的孤儿进程、宿主面替换/移除时旧面不释放、SurfaceView 自建的宿主面不释放、TakeoverHostView 残留引用、图标采样位图在异常路径不回收。
- 闹钟工具：不再按厂商白名单丢弃五个闹钟工具；接口不可用时返回明确的不可用结果，并回退到本地时钟数据读取；私有库读取不再把异常吞成空表。本仓不存在「删除闹钟误删全部」的问题。注意：闹钟的读写接口目前仍是 OPPO/ColorOS 的那一套，在其他机型上会得到明确的不可用结果，尚不能实际设置或查询闹钟。
- 设置读取改走内存快照（AgentRuntimeService 里三处阻塞读取）。

#### 内部重构

- 无障碍服务拆出节点树收集、滚动启发式、截图捕获三个文件（非空行 2334 → 1423）；会话状态文件拆出纯函数支撑文件（非空行 4281 → 4213，另有 126 行支撑文件，拆分有限）。
- Lint 基线从 655 条降到 213 条，没有达到 200 条以内的目标；PrivateApi、DiscouragedPrivateApi、ExportedContentProvider 三类清零。其中隐藏 API 是逐条语句定点抑制并写明理由，不是去掉了这些调用；正式包打开了 lint 检查。

#### 已知限制

- 灵屏多开没有真机压测；MCP 服务没有真机联调（逐网卡绑定、网络切换重绑、并发上限都只有单测覆盖）；工具 schema 体积未实测。
- 闹钟没有整体移植 donglihu 的 MIUI AlarmProvider 直读直写通道，闹钟读写目前只在 OPPO/ColorOS 上可用。
- 用户决定不做：浏览器跨会话 Cookie 隔离、平板大屏适配、MCP OAuth 2.1 与连接器目录、OpenClaw 远程消息。
- 暂未做：项目分组与工作目录、子代理同构重构、能力胶囊、备份导入容错、备份体积闸门。

- English: This release adds an opt-in local MCP server (off by default, pairing token stored in Keystore, 401 on empty/wrong token, rate limiting after 10 failures, loopback bind by default, and per-NIC binding on LAN interfaces with cellular and VPN interfaces left unlistened and automatic rebinding on network changes when LAN access is on; 8-level risk grading, with personal-data / credential / system-change / terminal-and-file-write calls confirmed via a phone notification with a 30-second auto-deny and an optional 10-minute same-tier grant, while the screen-operation tier is off by default and not confirmed per call; both 2026-07-28 stateless and 2025-03-26～2025-11-25 sessioned protocol generations supported). The main loop gains a budget guard (400 turns, 300 model-initiated tool calls, 15 minutes per run, 300k cumulative tokens with a 1200-turn absolute cap per run; an 80% reminder; at the cap it pauses with Continue/Stop instead of being killed, and Continue resets the counters, repeatable; the token cap does not apply when the provider reports no usage). Tools load progressively: the new AUTO default keeps 13 core tools resident, the rest go into a searchable directory limited to the tools the current run may use, retrieved through the new `tool_search` by Chinese keywords; FULL and CHAT profiles remain. Virtual-screen multi-opening is tiered by memory, with idle-screen reclaim every minute once screens are active. Fixes: foreground services stop by startId (fixing startForeground timeout crashes), stale pause state cleared on service destroy, the screen-on flag cleared when the main UI goes to background, press_key validates the key name first, five virtual-screen resource leaks fixed, alarm tools no longer dropped by the vendor whitelist and now reporting clearly when unsupported, and settings reads go through an in-memory snapshot. Accessibility and session-state files were split up, and the Lint baseline was reduced from 655 to 213 entries (target of 200 not met). Known limits: multi-screen has not been stress-tested on a real device, the MCP server has not been integration-tested on a device, the schema size is not measured yet, and alarm access still works only on OPPO/ColorOS; browser cross-session Cookie isolation, tablet large-screen adaptation, MCP OAuth 2.1 and connector catalog, and OpenClaw remote messaging were intentionally not done.
<!-- eta-release:3.6.0:end -->

## 本次发布摘要 — v3.5.37

本区记录崩溃自救页、搜图画廊与更新检查；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.37:start -->
### v3.5.37

- 崩溃自救：闪退时先落盘一份报告，再在独立进程里拉起崩溃页与通知。崩溃页能复制堆栈、分享诊断包、一键重启；系统级被杀（内存不足、ANR、native 崩溃）也会在下次打开时补一份未读记录，并在回到前台时提示。崩溃路径全程有超时与兜底，不会因为记录本身再崩一次。
- 富媒体卡片：Markdown 里的图片组会渲染成画廊——单图自适应、多图 2×2 网格、带标题时切换成可左右滑动的扇形卡片，点开可全屏缩放；视频链接会渲染成带封面的视频卡，直链就地播放，其余交给系统打开。图片加载带防盗链来源与登录态，失败可点击重试。
- 更新检查：设置页「检查更新」会先看缓存，再走镜像与 GitHub 两条链路；发现新版本时弹出下载面板，可复制网盘提取码或直接去 GitHub。启动后也会静默检查一次（12 小时冷却），有更新时在侧栏点红点提醒。
- 外观：界面缩放范围放宽到 75%–120%，新增「回车键发送消息」开关（关闭时回车换行，Shift+回车始终换行）。
- 浏览器：新增桌面版网站切换，一键把 UA 与视口切成 PC 版，小红书、微博、知乎这类站点排版不再被压成移动版。
- English: crashes now leave a report behind and open a dedicated crash page in a separate process — copy the stack, share a diagnostic bundle, or restart in one tap — while system-level kills (low memory, ANR, native crash) are picked up as an unread record on the next launch. Markdown image groups render as a gallery (single image, 2×2 grid, or a swipeable fan card with a title), and video links render as poster cards that play in place when the source is a direct link. The update check consults its cache first, then mirrors and GitHub, and a background check runs once after launch with a 12-hour cooldown. Interface scale now spans 75%–120%, enter-to-send is a new toggle, and the browser can switch to desktop sites with a PC user agent and wide viewport.
<!-- eta-release:3.5.37:end -->

## 本次发布摘要 — v3.5.36

本区记录单条消息换模型重答；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.36:start -->
### v3.5.36

- 换模型重答：回答下方多出一个切换模型按钮，点开是带搜索与服务商筛选的模型面板；选中后这条回答会用你挑的模型重新生成，其余对话保持原样。会话本身绑定的模型不会被改掉——只想让某一条换个模型试试时，不必先切换全局模型再切回来。
- 与重答共用同一套确认：会覆盖后续对话的重答仍然先弹出确认，写明将被影响的轮数；模型选择不会绕过这道确认。中途取消模型面板、或当前正在流式生成时，入口保持禁用，不会留下半截状态。
- English: each assistant reply now offers a switch-model button that opens the same searchable, provider-filtered model sheet used by the input bar; picking a model regenerates that single reply with it while the conversation keeps its own bound model, so trying another model on one answer no longer means switching globally and switching back. It reuses the existing regenerate confirmation, including the warning that later turns will be dropped, and the entry stays disabled while streaming or when the sheet is dismissed.
<!-- eta-release:3.5.36:end -->

## 本次发布摘要 — v3.5.35

本区记录自定义提示词的变量替换；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.35:start -->
### v3.5.35

- 提示词变量：自定义提示词（基础系统提示、人格名称与语气、追加指令）里可以写 `{{model}}`、`{{date}}`、`{{time}}`、`{{datetime}}`，每轮生成前按当前模型与本地时间展开；未知的 `{{...}}` 原样保留，不会误伤自己写的模板语法。编辑器在系统提示词下方给出变量说明。
- 前缀缓存提示：`{{model}}` 与 `{{date}}` 在同一天内保持稳定；写了 `{{time}}` 或 `{{datetime}}` 的提示词每轮都会产生新的系统提示前缀，服务商的提示词缓存命中率会下降，说明里已注明。
- English: custom prompts (base system prompt, persona name and style, appended instructions) support `{{model}}`, `{{date}}`, `{{time}}` and `{{datetime}}`, expanded from the current model and local time before each run; unknown `{{...}}` placeholders stay untouched so hand-written template syntax is preserved, and the editor shows the variable list under the system-prompt field. `{{model}}` and `{{date}}` stay stable within a day, while `{{time}}`/`{{datetime}}` change the system-prompt prefix every turn and therefore lower provider prompt-cache hit rates, as the hint states.
<!-- eta-release:3.5.35:end -->

## 本次发布摘要 — v3.5.34

本区记录生成期间屏幕常亮；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.34:start -->
### v3.5.34

- 生成期间屏幕常亮：AI 流式回答或上下文压缩进行时，聊天页保持屏幕常亮，长回答不会因为系统息屏而中断；生成结束、离开聊天页或切到别的会话都会立刻恢复系统默认行为，不与灵屏的唤醒锁叠加。外观设置新增开关（默认开启），可随时关闭。
- 回归覆盖：设置层新增开关默认值、写入与数据流一致性断言，保证偏好读写路径在改动后仍按预期工作。
- English: The chat screen now keeps the display awake while a reply is streaming or the context is being compacted, so long answers are not cut off by system sleep; the flag is released as soon as generation ends, the page is left or another conversation opens, and it never stacks with the virtual-screen wake lock. A new appearance toggle (on by default) controls it. Regression coverage asserts the toggle default, the write path and flow consistency so the preference plumbing stays verifiable after future changes.
<!-- eta-release:3.5.34:end -->

## 本次发布摘要 — v3.5.33

本区记录静态 Markdown 文档缓存统一；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.33:start -->
### v3.5.33

- 静态 Markdown 缓存统一：聊天历史消息与流式回答结束后的文档现在共用同一个有界缓存，避免两套缓存分别保存相同解析结果；滚动回看和流式交接可直接复用同一份 `MarkdownDocument` 实例。
- 缓存边界保持一致：UTF-16 源码字符预算、最少条目权重与超长文档不准入规则由单一实现负责；新增回归测试确认相同内容和行内样式的重复解析复用同一文档实例。
- English: Static Markdown caching is unified: historical chat messages and completed streaming handoffs now share one bounded cache instead of retaining duplicate parsed documents, so scrolling back and streaming handoff can reuse the same `MarkdownDocument` instance. The UTF-16 source budget, minimum entry weight and oversized-document admission rule remain defined in one implementation, with a regression test for repeated content/style reuse.
<!-- eta-release:3.5.33:end -->

## 本次发布摘要 — v3.5.32

本区记录会话列表摘要投影缓存；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.32:start -->
### v3.5.32

- 会话列表摘要缓存：侧栏预览与时间标签改为按输入变化增量计算。流式回答期间摘要刷新约每 80 毫秒一次，此前每次都要把每个会话的最后一条消息重新做结构化解析、并重建时间格式化器；现在只有消息本身变化时才重新解析，时间标签只在时间戳、流式状态、当天日期、12/24 小时制或系统语言变化时重算。会话多、回答长时侧栏的滚动与输入明显更稳。
- 缓存边界与正确性：占位会话的预览不进入缓存，快照载入后立刻反映新文案；会话被删除后对应条目同步清理，缓存不会随使用时间增长；跨过零点、切换小时制或系统语言时时间标签自动失效，不会把昨天的时间显示成今天、也不会停在旧格式。
- English: Sidebar conversation previews and time labels are now computed incrementally. Summary refresh runs roughly every 80 ms while streaming, and previously re-parsed every conversation's last message and rebuilt its time formatter each time; now parsing happens only when the message instance changes, and labels are recomputed only when the timestamp, streaming state, day, 12/24-hour setting or system locale changes. Placeholder previews bypass the cache so snapshot reloads appear immediately, deleted conversations drop their entries, and a day rollover or clock-format/locale change invalidates labels instead of showing stale wording.
<!-- eta-release:3.5.32:end -->

## 本次发布摘要 — v3.5.31

本区记录消息时间显示开关与聊天外部应用跳转；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.31:start -->
### v3.5.31

- 消息时间开关：外观设置新增「显示消息时间」（默认关闭）。开启后用户消息与助手消息气泡都显示发送时间，当天显示时分、跨天显示月日，合成系统提示与工作过程消息同步遵循；关闭时完全不渲染时间标签，长会话不额外计算。
- 聊天外部应用跳转：消息里的 `pinduoduo://` 一类应用协议链接现在可点击。点击只弹出确认卡片，列出可处理该链接的应用与「每次询问／24 小时免提醒／不再提示」三档记忆；记忆按协议＋应用＋链接站点三元组隔离，24 小时档到期自动失效，时钟回拨会作废全部记忆，打开失败不会写入记忆。`javascript:`、`data:`、`file:`、`content:`、`intent:` 与 `eta-*` 等内部协议一律不进入该流程，普通 http/https/mailto 链接行为不变。
- 设置页可随时「清除所有外部应用跳转记忆」，无需等下一次点击。
- English: Message-time toggle (off by default) shows send times on every bubble, with same-day HH:mm and older month/day labels; chat links with app schemes (e.g. `pinduoduo://`) now open through a confirmation card offering ask / 24-hour / always memory scoped to scheme + app + link host, expiring automatically, invalidated by clock rollback, never written on failure, and blocked for internal or executable schemes; a settings entry clears every remembered grant.
<!-- eta-release:3.5.31:end -->

## 本次发布摘要 — v3.5.30

本区记录第二轮死代码清理与重复代码合并；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.30:start -->
### v3.5.30

- 死代码清理（第二轮）：删除虚拟屏浮窗 20 个无人引用的成员（保存尺寸、拖拽起点、长按回调等）、6 个死设计令牌、4 组 UI 状态类死属性（缓存命中率、首 token 均值、召回自检态等）、会话窗口 5 个死成员（已装载数、尾部锚点、占位行查询、尾部跟随规则）与巡检模块死预设/死查询。
- 重复代码合并：LIKE 模式转义三处相同实现合并为统一内部工具 `escapeLikePattern`；诊断包/崩溃报告/行为审计四处相同的时间格式化合并为 `formatLocalTimestamp`。
- English: Second dead-code sweep: 20 unreferenced float-window members, 6 dead design tokens, 9 dead UI-state properties, 5 dead conversation-window members and dead patrol presets removed; the three identical LIKE-escape copies and four identical timestamp-format copies are merged into shared helpers.
<!-- eta-release:3.5.30:end -->

## 本次发布摘要 — v3.5.29

本区记录下线快捷短语功能；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.29:start -->
### v3.5.29

- 下线快捷短语：移除设置「提示词与记忆」里的短语管理、输入框上方的短语芯片与光标插入逻辑，相关设置字段、持久化键与三语文案一并删除；聊天输入区回归纯文本输入。
- English: The quick-phrases feature is removed — phrase management in Settings, the phrase chips above the input bar and cursor-insertion logic are gone along with the setting field, persistence key and all three locales' strings; the chat input bar is plain text again.
<!-- eta-release:3.5.29:end -->

## 本次发布摘要 — v3.5.28

本区记录全库性能与死代码清理；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.28:start -->
### v3.5.28

- 聊天渲染性能：可见消息过滤、合成 SystemNotice、消息高亮注解与回调 lambda 全部记忆化，长会话滚动时跳过重复计算；首页约四十个回调 lambda 提升至组合顶层记忆，消除每帧重建。
- 启动与图片解码：dataUrl 图片统一 2048px 两段式降采样，不再全尺寸解码；解码位图缓存键改用 SHA-256 前缀，消除哈希碰撞。
- 死代码清理：删除 ConversationDao/ChunkedTextDao/SkillDao 共 13 条无人引用的 DAO 查询、AgentRuntimeService 9 个死成员、PromptPreset 2 个死函数；编译与全量测试保持全绿。
- English: Rendering perf: visible-message filtering, synthetic notices, highlight builders and ~44 home callback lambdas are now remembered across recompositions; dataUrl images downsample to 2048px two-pass; bitmap cache keys use SHA-256 prefixes; 13 dead DAO queries and 11 dead members removed; compile and full tests stay green.
<!-- eta-release:3.5.28:end -->

## 本次发布摘要 — v3.5.27

本区记录消息点赞/点踩；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.27:start -->
### v3.5.27

- 消息反馈：助手回复下方新增点赞/点踩按钮，选中态高亮（点赞主色、点踩错误色），同一消息再次点击同方向即取消；反馈持久化到 DataStore，重启仍在。
- English: Assistant replies gain like/dislike buttons below the message — selected state is highlighted (primary for like, error for dislike), tapping the same direction again cancels; ratings persist to DataStore and survive restarts.
<!-- eta-release:3.5.27:end -->

## 本次发布摘要 — v3.5.26

本区记录全库死代码清理；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.26:start -->
### v3.5.26

- 代码清理：全库扫描未使用 import，删除 10 个文件中的 23 条死 import（ProviderModelsTab 6 条提示词/工具策略相关、ProviderConnectionFields、EtaVoicePanel 7 条等），编译与全量测试保持全绿。
- English: Dead-code sweep across the codebase: 23 unused imports removed from 10 files; compile and the full unit-test suite stay green.
<!-- eta-release:3.5.26:end -->

## 本次发布摘要 — v3.5.25

本区记录会话归档；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.25:start -->
### v3.5.25

- 会话归档：侧栏三点菜单新增「归档」，归档后从活跃列表隐藏（置顶、分类、批量选择都不再包含），数据完整保留；在列表底部「已归档」分组可随时点开恢复，也可在归档后取消归档。
- English: The conversation three-dot menu gains "Archive": archived conversations leave the active list (pinned, category and batch selection no longer include them) while all data is retained; open them again from the "Archived" group at the bottom of the list, or unarchive from the menu.
<!-- eta-release:3.5.25:end -->

## 本次发布摘要 — v3.5.24

本区记录新消息悬浮提示；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.24:start -->
### v3.5.24

- 新消息悬浮提示：聊天历史较长时向上翻看，期间收到新消息会在右下角弹出「N 条新消息」胶囊，点击直接跳回最新一条；滚回底部后自动消失，不打断正在查看的历史。
- English: While browsing older messages in a long chat, new arrivals now raise a floating "N new messages" pill at the bottom-right; tap it to jump back to the latest message. It clears automatically once you scroll back to the bottom.
<!-- eta-release:3.5.24:end -->

## 本次发布摘要 — v3.5.23

本区记录会话行消息数；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.23:start -->
### v3.5.23

- 会话列表消息数：侧栏每条会话标题下方显示「N 条消息」，消息数取自当前已加载的消息列表，随会话打开与消息追加实时刷新；空会话不显示。
- English: Each conversation row in the sidebar now shows a "N messages" count under the title, taken from the currently loaded messages and refreshed as the conversation grows; empty conversations show nothing.
<!-- eta-release:3.5.23:end -->

## 本次发布摘要 — v3.5.22

本区记录每日 Token 预算与翻译语言记忆；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.22:start -->
### v3.5.22

- 每日 Token 预算：设置「数据占用」的模型用量面板新增「今日用量 / 预算」进度条（输入+输出+思考 Token 对比每日额度，百分比实时显示），超出预算时给出超出量提示；点「预算设置」可开关预算并填写每日 Token 上限，保存即生效。
- 翻译语言记忆：AI 翻译成功后自动记住上次选择的目标语言，下次打开翻译面板默认选中该语言（不再每次都要重新选）。
- English: The model usage panel in Settings → Data usage gains a daily budget progress row (today's input+output+reasoning tokens against your daily allowance, live percentage, plus an over-budget hint) and a budget settings dialog to toggle it and set the daily token cap. Chat translation now remembers the last target language and preselects it the next time the dialog opens.
<!-- eta-release:3.5.22:end -->

## 本次发布摘要 — v3.5.21

本区记录取消加载按钮下线与调研落地；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.21:start -->
### v3.5.21

- 聊天页移除「取消加载」按钮：历史过长时只保留「加载更早」入口；加载任务在加载完成后自动结束，取消入口不再有实际价值，代码一并清理。
- English: The chat page drops the cancel-loading button — the load-earlier entry remains, and cancel never had practical value, so its code is removed too.
<!-- eta-release:3.5.21:end -->

## 本次发布摘要 — v3.5.20

本区记录模型用量台账、翻译兼容性修复、国内 MCP 扩展与 Linux 环境镜像优化；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.20:start -->
### v3.5.20

- 模型用量台账：每次请求的上下文/输入/输出/思考/缓存 Token 与耗时写入本地数据库（Room 39 迁移），设置「数据占用」新增「模型用量（近 7 天）」面板，展示请求数、Token 分类合计与各模型占比，并可一键清除用量记录；台账由后台维护任务每 90 天自动清理。
- 修复聊天翻译无效果：一次性文本补全现在兼容 OpenAI/Gemini/Anthropic 等多种返回结构（content / output / text 数组），自动剥离代码围栏，provider 失败记录日志后给出重试提示。
- MCP 连接器目录新增国内服务：ModelScope MCP 广场（HTTP + API Key）、阿里云 OSS 与腾讯云 COS（REST 平台需自建网关转发，均附获取指引与安全提示）。
- Linux 环境镜像优先级确认：Alpine rootfs 下载优先阿里云镜像（官方源兜底），Debian 以清华 TUNA 优先（含 security 仓），Node 二进制优先 npmmirror 镜像。
- English: A local token usage ledger records context/input/output/reasoning/cached tokens and duration per request via a Room 39 migration, exposed as a "Model usage (7 days)" panel in Settings → Data usage with per-model shares and a clear-records action, pruned automatically every 90 days. Chat translation now works across OpenAI/Gemini/Anthropic response shapes (content / output / text arrays) and strips code fences, logging provider failures for retry. The MCP catalog adds ModelScope MCP Plaza plus Alibaba Cloud OSS and Tencent Cloud COS (gateway templates with security guidance). Linux environment mirror priorities confirmed: Alpine rootfs downloads prefer the Aliyun mirror, Debian prefers TUNA, Node prefers npmmirror, official sources as fallback.
<!-- eta-release:3.5.20:end -->

## 本次发布摘要 — v3.5.19

本区记录聊天翻译能力的引入；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.19:start -->
### v3.5.19

- 聊天消息新增「翻译」按钮：一键把助手回复（或任意消息）交给当前模型翻译成指定语言，目标语言可选跟随系统/中文/English/日本語，译文弹窗内可直接复制；翻译走无工具、无 AgentLoop 的一次性文本补全（REPLY_REWRITE 用途），失败仅提示重试，不打断当前对话。
- English: A translate button on chat messages sends the text through the current model with a translate-only prompt (no tools, no agent loop) and shows the result in a dialog where you pick the target language (system / Chinese / English / Japanese) and copy the translation; failures only show a retry hint and never interrupt the conversation.
<!-- eta-release:3.5.19:end -->

## 本次发布摘要 — v3.5.18

本区记录界面精简与聊天易用性改进；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.18:start -->
### v3.5.18

- 设置「外观与数据」新增「显示思考过程」开关：关闭后聊天不再渲染模型的思考过程，界面更干净；开启时保持原有展开/折叠行为。
- 侧栏搜索命中导航：过滤出多条会话时，搜索框下方显示「当前命中/总数」与上/下箭头，逐条切换会话并自动滚动到对应条目。
- 关于页移除「本版更新」区块，只保留应用身份信息；旧版本更新说明仍可从发布说明与设置页搜索历史入口查看。
- 聊天页移除「继续修复会话索引」按钮；索引失配的会话在启动加载后自动在后台修复，修复失败仅记日志，不再打断对话。
- English: Appearance & data gains a "Show reasoning process" switch that hides the model's thinking process in chat when disabled. The sidebar search bar now shows the current match index with up/down navigation so you can cycle through filtered conversations and scroll to each one. The About page drops the per-version highlights block and keeps only app identity; conversation index repair is no longer a chat button — mismatched conversations are repaired automatically in the background after startup, with failures only logged.
<!-- eta-release:3.5.18:end -->

## 本次发布摘要 — v3.5.17

本区记录启动路径、后台维护任务与回答参考来源的优化；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.17:start -->
### v3.5.17

- 启动不再在主线程同步读取会话数据库：状态层先取预热快照，未命中时在后台加载并在完成后一次性应用，首帧先出界面骨架；「最近打开」同样改为后台读取，不再在构造期阻塞。
- 新增 WorkManager 周期维护任务（每 6 小时，电量不低时执行）：自动备份、诊断导出与语音上传重试不再依赖进程存活，单步失败只记日志并按退避重试，最多 3 次。
- 回答中的搜索建议不再用内嵌 WebView 渲染，改为原生 Compose 链接列表，点击交给系统浏览器；去掉在毛玻璃离屏层下触发系统 WebView Vulkan 崩溃的渲染路径，HTML 解析、协议白名单、按地址去重与数量上限保持不变。
- English: Startup no longer reads the conversation database synchronously on the main thread. The state layer takes the preloaded snapshot when available, otherwise loads in the background and applies the result in one pass, so the first frame renders a shell immediately; the recently-opened list loads off the main thread too. A WorkManager maintenance job now runs every six hours while the battery is not low, so automatic backup, diagnostics export and speech upload retries survive process death, with per-step failure logging and backoff up to three attempts. Search suggestions in answers are rendered as a native Compose link list opened through the system browser instead of an embedded WebView, removing the rendering path that crashed the system WebView with a Vulkan SIGTRAP under the frosted-glass offscreen layer while keeping the HTML parsing, scheme allow-list, URL de-duplication and item cap unchanged.
<!-- eta-release:3.5.17:end -->

## 本次发布摘要 — v3.5.16

本区记录界面流畅度与启动性能优化；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.16:start -->
### v3.5.16

- 随包下发基线配置文件并接入 ProfileInstaller：通过安装包侧载（非应用商店）的设备也能在后台完成一次 AOT 编译，冷启动、首屏与滚动路径按真实热点预编译。
- 聊天图片改为后台线程解码，并按「尺寸 + 内容摘要」共享 24MB 位图缓存；缩略图先占位再绘制，解码完成不再顶动消息布局，重复出现或放大预览直接命中缓存。
- 重组范围收紧：应用根节点不再读取首页角色状态，流式回答期间每秒数十次的状态更新不再带动整棵界面树；输入框的「能否发送」与占位文字改为派生状态，逐字输入只更新必要的分组；聚焦光晕只在绘制层动画。
- 消息时间戳按创建时间记忆化，朗读高亮收敛为「本条是否在朗读」的派生值，工具与子代理的秒表移入独立文字组件；侧栏「最近打开」改为索引查表并记忆化，拖动条目不再让整行跟随位移状态重组；技能列表的过滤排序在数据未变时复用结果。
- 胶囊切换指示器改用图形层位移，动画帧只更新一层而不触发测量与布局；GitHub 账号状态的读取移出冷启动主路径。
- English: The APK now ships a baseline profile with ProfileInstaller so sideloaded installs also get a background AOT pass over cold start, first frame and scrolling hot paths. Chat images decode off the main thread and share a 24 MB bitmap cache keyed by size and content digest, with the thumbnail slot reserved up front so decoding never shifts the message layout and previews reuse cached pixels. Recomposition is scoped tighter: the app root no longer reads the home character state, so streaming updates dozens of times per second stop invalidating the whole tree; the input bar derives "can send" and its placeholder, the focus glow animates purely in the draw layer, message timestamps are memoized per creation time, speech highlighting collapses into a per-message derived flag, tool and subagent timers live in their own text composable, the sidebar's recently-opened list uses an id index and is remembered, dragging a row no longer recomposes the row on every pointer move, and the skills list reuses its filtered order while data is unchanged. The capsule indicator animates through a graphics layer instead of layout offset, and GitHub account state is no longer read on the cold-start path.
<!-- eta-release:3.5.16:end -->

## 本次发布摘要 — v3.5.15

本区记录整体性能优化；实际签名版本、来源提交与资产校验值以对应 GitHub Release 为准。正文按精确版本标记选取；历史条目保留在下方，不参与本次发布。

<!-- eta-release:3.5.15:start -->
### v3.5.15

- 启动期预热后台完成会话快照读取；快照带会话表指纹校验，任何写入（含绕过 UI 层的直写）都会使过期缓存自动重读，避免读到旧数据。
- 长文本分块改为单事务批量写入、一次查询整读；会话列表索引由逐行相关子查询改为分组连接，会话元数据分块按批读取，冷启动数据库往返显著减少。
- 已添加页面目录预览只读取最近消息的首块；头像按路径与修改时间做 LRU 缓存，避免每次访问重复读图。
- 远端目录下载去掉响应体的二次拷贝；备份清理单次遍历目录；记忆检索先用单遍正则预筛再计分；任务结果清理改为按保留集合精确删除并限频。
- 安装包 DEX 与原生库采用压缩存储以缩小下载体积，同时分发简体中文、英文与繁体资源；英文界面不再回退到简体中文文案。
- English: Startup preloads the conversation snapshot off the main thread with a table fingerprint guard so any write invalidates a stale cache. Chunked text is written in one batch transaction and read in a single query, and the conversation list index uses grouped joins instead of per-row correlated subqueries. Catalog previews read only the first chunk of the latest message, avatars are LRU-cached by path and modification time, model downloads avoid a duplicate body copy, backup pruning lists directories once, memory search prefilters with a single-pass regex, and task-result cleanup deletes only unretained runs on a throttle. APKs no longer use legacy dex/jni packaging and ship Simplified Chinese, English and Traditional Chinese resources together.
<!-- eta-release:3.5.15:end -->

<!-- eta-release:3.5.14:start -->
### v3.5.14

- 目录结果按分类一次性分组，避免每次界面重组重复过滤；搜索与列表复位仅在确实需要时触发，减少无谓协程与滚动抖动。
- 目录搜索新增按配置方式匹配（网关／API 密钥／服务地址等），可按准备条件快速找到服务；已添加连接搜索仍只按名称与地址匹配，保持原顺序与对象。
- 沿用 3.5.13 的紧凑顶部栏、分段导航、中性分类选择、可折叠说明与卡片层级；连接、鉴权、草稿与详情流程不变。
- English: Catalog results are grouped once per filter change instead of re-filtered on every recomposition, and search/scroll resets fire only when needed. Catalog search also matches setup method (gateway / API key / service address) so services can be found by preparation requirements; saved-server search still matches only name and address. The 3.5.13 compact header, section navigation, neutral category selector, collapsible notes and card hierarchy carry over; connection, authentication, draft and detail flows are unchanged.
<!-- eta-release:3.5.14:end -->

<!-- eta-release:3.5.13:start -->
### v3.5.13

- MCP 页使用紧凑顶部栏与统一分段导航，减少首屏重复标题与边框；标签保留完整文字、选中语义和大字体自然换行。
- 搜索输入改用占位提示，输入文字与清除按钮独立布局；聚焦描边和 48dp 清除触点让编辑状态更清楚。搜索、分类与匹配数仍固定在结果列表上方。
- 分类选择采用中性描边和下拉箭头；连接前说明默认折叠，可按国内／国外分别展开和保留状态。目录卡片区分名称、用途、准备条件、配置主操作和接入指引。
- 已添加卡片分层显示名称、无凭据主机名、实际启用设置和工具摘要；空列表、无匹配及清除操作继续使用原有流程，状态标签带搜索图标并明确表达查找条件。状态标签代表配置开关，不宣称实时连通。
- 进一步压缩导航、搜索、分类与匹配数的固定占位；搜索框使用独立占位提示，320×568、200% 字体下首张服务卡保留足够可见区域。
- 沿用当前主题、强调色与玻璃卡片；保留三分区独立查找位置、自定义添加、模板配置、连接鉴权、草稿、详情和帮助回调。同步简体、繁体及英文界面文案。
- English: MCP gets a compact header, unified section navigation, a search field without a floating-label overlap, neutral category controls and collapsible connection notes. Saved and catalog cards give names, settings, requirements and actions distinct emphasis. Fixed controls reserve less vertical space, search uses a dedicated placeholder, and the first service card remains substantially visible at 320×568 with 200% text scaling. Existing theme, glass surfaces, independent section state and connection/setup flows are retained.
<!-- eta-release:3.5.13:end -->

## 历史发布

<!-- eta-release:3.5.12:start -->
### v3.5.12

- MCP 页继续保留顶部「已添加／国内／国外」切换；搜索与紧凑分类选择固定在结果列表上方，浏览到底部也可直接更换查找条件。
- 已添加服务器支持按名称、地址搜索，并显示实际匹配数；无匹配时可清除搜索恢复列表，服务器详情仍按原连接打开。
- 国内与国外目录以紧凑类别选择替代多行场景标签，结果区域独立滚动；各分区分别保留搜索、分类与浏览位置，修改条件后回到结果开头。
- 沿用当前主题、颜色和控件样式；保留自定义添加、目录配置、帮助指引、连接检查、鉴权与草稿流程。
- English: MCP search and a compact category selector remain above the scrolling results. Saved servers can be searched by name or address, with actual match counts and a clear-search action. Each section retains its own conditions and position. Existing theme, controls, setup, connection and authentication behavior are preserved.
<!-- eta-release:3.5.12:end -->

<!-- eta-release:3.5.11:start -->
### v3.5.11

- MCP 服务器页改为顶部固定的「已添加／国内／国外」三栏，滚动到列表底部也可直接点击切换，不必回到入口或滑过整段目录。
- 默认先显示已添加服务器；国内与国外目录分别保留搜索、场景筛选和滚动位置，切换后可继续浏览。
- 右上角「＋」继续添加自定义 MCP；服务器详情、目录配置、帮助指引、草稿和连接鉴权流程保持原有行为。
- 只调整 MCP 页的信息分区与导航，沿用当前颜色、主题、卡片和控件样式，其他页面保持原样。
- English: MCP servers now has fixed Saved / Domestic / Overseas sections that remain directly tappable while scrolling. Each catalog retains its search, category and scroll position. Existing colors, theme, controls, custom setup, connection and authentication behavior are preserved; other screens are unchanged.
<!-- eta-release:3.5.11:end -->

<!-- eta-release:3.5.10:start -->
### v3.5.10

- 撤回 3.5.9 引入的全部 Taste UI 调整，MCP 连接器、模型与提供商、聊天、设置和关于页恢复为 v3.5.8.35 的界面。
- 共用主题表面、玻璃效果、配色、卡片、按钮、间距、文字层级及相关界面文案一并恢复；移除本轮新增的 Taste 专用组件与资源。
- 保留 v3.5.8.35 已有功能、运行逻辑、认证和权限配置；应用源码与资源目录逐文件恢复到该正式版对应提交。
- 使用递增的版本号与 versionCode，并沿用原应用 ID 和正式签名，供已安装 3.5.9 的用户覆盖升级。
- 模型序列化回归测试使用固定时间戳，分页取消回归测试使用显式锁同步，消除测试对时钟和 IO 速度的依赖；原断言完整保留，应用实现保持上版不变。
- English: Revert all Taste UI changes from 3.5.9 and restore the MCP, model/provider, chat, settings and About interfaces from v3.5.8.35, including shared surfaces, controls and copy. Existing features and runtime behavior are preserved. A higher version code and the existing application ID and release certificate support in-place upgrades.
<!-- eta-release:3.5.10:end -->

<!-- eta-release:3.5.9:start -->
### v3.5.9

- 全应用采用统一的原生视觉基础：中性表面、单一主题强调色、清楚的文字层级和一致的卡片间距；保留动态取色、手动强调色、深色、纯黑、模糊开关与系统字体缩放。
- MCP 首页先展示已有连接，再提供地区发现与自定义入口；连接摘要区分启用状态、工具授权数量与历史目录记录，不把历史握手当作实时在线状态。
- MCP 添加与详情按服务地址、认证、连接检查、工具授权和高级配置组织。健康面板区分当前主操作与复制等次要操作，批量工具按钮可换行，保留凭据更新、写权限确认及删除确认。
- 提供商和模型页面重排身份信息与操作；窄屏或大字体时操作另起一行，完整显示名称与模型 ID，能力标签自然换行。
- 模型能力继续区分未知、支持与不支持，并单独展示来源；目录差异采用旧值／新值分行，保留显式勾选、真实探针、取消和撤销。
- 聊天消息操作、输入工具及逐条回执统一触控尺寸；回执正文自然换行，状态、原消息和操作分层，三种发送模式与子智能体定向语义保持一致。
- English: 3.5.9 refines the native interface across settings, MCP, model management and chat with neutral surfaces, the chosen accent, clearer hierarchy, larger touch targets and layouts that adapt to narrow screens and larger fonts. Existing connection, permission, import, receipt and runtime semantics are retained.
<!-- eta-release:3.5.9:end -->

<!-- eta-release:3.5.8:start -->
### v3.5.8

- 聊天新增三种发送方式与逐条回执，模型管理新增导入差异预览与撤销，计划卡可跳转证据，记忆页可查看真实注入预算；设置 → 关于保留「本版更新」与「本机版本身份」入口。自动化与设备验收分别记录。
- 灵屏不息屏开关现在会真正保存；关掉时当前会话立刻释放 WakeLock，接管页也不再单方面常亮。
- 语音窗把「隐藏（继续后台）」与「停止」拆成两个动作，隐藏后可按 runId 接回同一轮对话。
- 模型重试改成可配置预算（次数 / 退避上限 / 总时长），一次 run 内不再漂移；429、503 重试，400/401/403/422 不重试。
- 计划进度显示当前步、完成数与阻塞原因，历史可折叠，不再出现虚构百分比。
- 巨大会话先读尾页再向上补齐；记忆中段按真实预算截断并标注范围。
- 模型目录标注能力来源（官方 / 服务端 / 推断 / 手动 / 实测），导入时给出新增、更新、下线 diff。
- 首页最近一次工具失败提供可关闭的配置／权限修复入口；MCP 仅定位实际匹配的已保存连接，导航和关闭提示保留草稿，不自动重跑任务。
- 会话恢复改成后台归约 + 一次交换；发送语义显式分为「等本轮完成」「下一回合补充」「停止当前并优先发送」。补充消息区分收到与加入上下文，支持应用前撤回；传输不确定保留同一消息 ID 查询，不自动转成新任务。选中活动子智能体时定向发送，避免默认排队模式误投父队列；回执状态与动作按整行宽度排版，支持大字体换行。
- 灵屏会话的资源释放统一收口，页面进入后台后不再保留 UI 专属订阅。
- 新增 `scripts/check_release_consistency.py`、构建产物保留策略与文本编码守卫，发布说明与安装包身份可离线核对。
- English: 3.5.8 makes the screen-awake toggle persist, splits voice-window hide from stop, adds a configurable retry budget, shows non-fabricated plan progress, pages large conversations from the tail, labels catalog capability sources, adds in-place repair paths, and gates every release on notes/version/asset consistency.
<!-- eta-release:3.5.8:end -->

<!-- eta-release:3.5.6.29:start -->
### v3.5.6.29

- 发布来源提交：`aea88cc1ea3efe6aaba2097e9f5596b22b1dd586`；versionCode `2026112129`。
- Android 13+ / ARM64，稳定应用 ID `io.github.mangi.eta`；固定资产 `Eta-Ultra.apk`、`SHA256SUMS.txt`、`release-info.json`。
- MCP 发现目录提供国内／国外二级页、搜索及场景筛选，配置目录共 34 项。这里描述该版本公开快照；历史开发时点说明单独保留。
- English: Release v3.5.6.29 identifies source aea88cc1ea3efe6aaba2097e9f5596b22b1dd586 and versionCode 2026112129, with 34 connector configurations and separate China/overseas discovery pages. Verify the fixed APK and metadata together.
<!-- eta-release:3.5.6.29:end -->

<!-- eta-release:3.5.7:start -->
### v3.5.7.1

- 设置 → 关于新增「本版更新」：逐条列出这一版能点到的变化，每条都可直达对应页面。
- 新增「本机版本身份」一行：版本、versionCode、构建类型、源码提交与签名指纹一屏可见；源码树有未提交改动时提交号后带 `*`。
- 灵屏接管输入失败或超时会给出回执与原因，不再「点了没反应」；悬浮窗按屏幕边与比例记住位置，键盘弹出或旋转后不再跑位。
- MCP 服务器卡片显示最近一次连接阶段、失败阶段与耗时；网络诊断给出代理、PAC、VPN 的真实路由与失败阶段。
- 设置搜索可直接跳到具体条目并高亮；图片按模型视觉能力路由，纯文字任务不再多传图片。
- 2026-11-28 的调研与 24 张工单随源码发布：`docs/research/eta-improvement-20261128/`，含工单库与逐条落地对照表。
- English: Settings → About now ships a "What's new" list with direct entries plus an installed-build identity line (version, versionCode, build type, source commit, signer fingerprint). Lingscreen takeover failures are reported with a reason, the floating window keeps its edge/fraction anchor, MCP cards show connection stages, diagnostics show the real proxy/PAC/VPN route, settings search jumps to the matched control, and images are routed by model vision capability. The 2026-11-28 research and its 24 work orders ship under `docs/research/eta-improvement-20261128/`.
<!-- eta-release:3.5.7:end -->

## 未发布草稿 — ETA 2026-11-28

<!-- eta-unreleased:start -->
本区收集当前工作树的实现回执，不自动进入任何版本正文。发布前必须经人工审阅，把已验收内容移入精确 `eta-release:<version>` 标记；缺少条目时生成器直接失败。

- ETA-01：精确版本发布正文与历史／草稿隔离，离线核对 commit/tag/README/固定资产。
- ETA-11／10／22：安装包身份与发布核验、网络诊断、设备能力验收的实际状态见本轮回执；Python/JVM/设备/远端证据分别记录。
- ETA-24：仅显式路径的产物保留计划，默认 dry-run；活跃构建、源码、签名、用户数据与验收证据受保护。
- 本轮没有公开发布、安装或推送；设备及公网资源缺失的项目保持未测。
<!-- eta-unreleased:end -->

## 历史原文（按原日期保留，不代表当前发布状态或现有能力）

<!-- eta-history:start -->
## Eta Ultra · MCP 二级菜单与国内办公（本地开发，2026-11-28）

- 发现目录拆为国内／国外二级页，主页保留两个地区入口及自定义 MCP；子页内支持场景筛选和搜索。
- 地区列表互斥，清除筛选不会切换地区；右上角保持自定义入口，列表末端沿用导航栏安全区。
- 新增 WPS 365 多维表格、来也 ADP 文档解析和 PaddleOCR；修正飞书云文档专属地址指引。模板有明确的权限、额度、部署或迁移条件，目录共 34 项。
- 此处是本地开发说明；未推送或公开发布，未连接用户第三方账号。
- English: Split connector discovery into China and overseas subpages with search, task filters and a persistent custom action. Add WPS 365 tables, Laiye ADP parsing and PaddleOCR setup, and correct Feishu hosted-document guidance. Local development only.

## Eta Ultra · 玻璃设置与教程清理（本地开发，2026-11-27）

- 设置首页与共用二级页骨架统一玻璃材质；关闭模糊或缺少着色器时保留清晰可读的表面，保留 Monet 主色与大字号布局。
- 开关具备明确可访问角色、状态和禁用行为，点击整行或控件均只触发一次。
- 移除首次启动新手教程、设置页教程与重播入口、手势教练和专用偏好字段；旧设置恢复继续保留当前有效配置。
- 修复新增高德／百度连接时空密钥框错误降级为匿名鉴权、继而保存 URL 旧密钥和换钥失效的路径，补充从模板草稿到实际 HTTP／数据库换钥的回归。
- 本轮译文作为待启用资源保存，应用继续采用原有简体中文配置。自动化、产物和设备验收边界见[验收记录](docs/MCP_ECOSYSTEM_2026-11-27.md)；公开下载元数据保持原已发布版本。
- English: Unify scoped glass settings surfaces and accessible controls, retain a readable fallback, remove first-launch tutorials, and preserve query-authentication types through empty-key validation and credential rotation. Local verification and remaining device checks are recorded separately; this is not a public release.

## Eta Ultra · 国内连接器与 MCP 生态（本地开发，2026-11-26—27）

- 主页新增「发现连接器」：默认国内常用，按场景浏览、搜索服务、查看配置条件和打开官方指南，自定义连接入口常驻。
- 新增高德、百度地图、博查、秘塔、智谱联网搜索和网页读取、百炼联网搜索与 MCP 广场 8 项配置；合计 31 项，保留全部服务视图。
- 地图服务的 Key / AK 单独填写并加密保存，请求时按服务要求注入 key / ak 参数；模板切换隔离凭据。
- 网关、套餐与额度要求分别说明。服务文档已核对，供应商账号实连仍取决于用户自己的凭据、权限和配额。
- 工具目录先完整校验再保存：分页截断、循环游标、重复名称与畸形条目都有明确提示，原有工具与勾选继续保留。
- 网络刷新完成后合并最新设置，保留期间发生的停用与取消勾选；连接身份已改变的旧结果作废，空目录确认采用同样规则。
- 切换不同连接器模板自动清空旧令牌；重选当前模板继续保留已编辑草稿。
- 新增真实 HTTP、数据库并发与草稿状态回归；本轮本地验证结果见[验收记录](docs/MCP_ECOSYSTEM_2026-11-27.md)。本节不代表公开发布。
- English: Validate complete MCP catalogs before persistence, preserve concurrent configuration and selection changes, discard discovery from obsolete connections, and isolate credentials when switching templates.

## Eta Ultra · 提示词入口统一（2026-11-26）

- 提示词只有一个入口：全局「提示词与工具边界」。模型级「请求提示词」已下线，不再出现「两个地方都能写、谁盖过谁说不清」的情况。
- 全局页新增「当前生效范围」概览：直接告诉你这段提示词值多少 token、是追加还是替换、白名单实际开放了几个工具。
- 工具白名单为空会在选择区顶部标红告警，避免「配置看起来正常但模型没有工具可用」的静默失效。
- 工具选择补齐全选/清空、搜索过滤、已选进度与三种分组方式。
- 数据库迁移 35 → 36 自动删除废弃列，无需手动处理。

## Eta Ultra · 上游拦截识别与生态加固（2026-11-25）

- 上游内容策略拦截不再误报为「参数无效」：会明确说明是被内容策略拦下、重试无效，并给出可操作建议。
- 400 诊断回显加严，含密钥类词汇的上游字段一律不显示。
- MCP：缓存过期不再丢失服务器工具、并发调用不再互相打断、工具参数不能污染受保护请求头。
- 技能：安装/禁用立即可见、恢复日志损坏只隔离争议技能、内置技能重装不覆盖禁用选择。
- 连接器：地址格式校验 + 23 个模板的凭据获取指引。
- 完整回归 2,594 项、0 失败；强制门禁 54 套件/76 用例无跳过通过。

## Eta Ultra · 技能入口打通、连接器扩充与隐私修复（2026-11-25）

- 技能页插件来源现在能真正安装：点来源 → 列出仓库 Skill → 勾选 → 固定 commit 下载校验安装，失败有明确提示。
- 连接器扩到 23 个，新增 QQ、微信、企业微信、钉钉、Telegram、Discord 与 Google Drive、OneDrive、Word、Excel、PDF；图标改为品牌色方块，可一眼区分。
- 移除星驰全部相关内容。
- 修复天气设置页占位符泄漏真实住址的隐私问题。
- 完整回归 2,544 项、0 失败；强制门禁 53 套件/76 用例无跳过通过。

## Eta Ultra · 审查缺陷修复（2026-11-25）

- MCP 协议错误（如方法不存在）不再显示为「请求失败」，而是明确的协议不兼容提示。
- 小写 `skill.md` 技能可以正常更新，不再误报文件缺失。
- 完整回归 2,573 项、0 失败；强制门禁 57 套件/78 用例无跳过通过。

## Eta Ultra · 生态连接加固（2026-11-25）

- MCP：协议版本协商更宽容，SSE 解析支持 keep-alive/event/id/retry/跨 chunk，新增失败分类与 120 秒调用超时，跨源重定向一律拒绝。
- 技能：`SKILL.md` 识别大小写不敏感并四处统一，多写法目录只算一个候选，安装错误提示可直接照做。
- 界面：连接器按分类分组带徽标，空端点明确要求自填；插件来源可复制仓库地址。
- 完整回归 2,571 项、0 失败；强制门禁 57 套件/78 用例无跳过通过。

## Eta Ultra · 插件生态扩展（2026-11-24）

- 内置技能扩到 5 个：新增连接器配置、Android 自动化；技能安装器描述修正。
- 技能页新增插件来源区块，可直接发现 OpenAI / Anthropic 官方技能目录与自定义仓库。
- 完整回归 2,533 项、0 失败；强制门禁 48 套件/75 用例无跳过通过。

## Eta Ultra · 品牌焕新与生态连接器（2026-11-24）

- 启动图标改为几何蓝环标记，与开屏动画同源；深色底 + 蓝色线条，去掉旧图标。
- 系统启动画面图标同步替换，深浅主题统一品牌底色，启动不闪白。
- MCP 新增 12 个生态连接器模板（Notion、Linear、GitHub、GitLab、Sentry、PostgreSQL、Supabase、Slack、飞书、Zapier、n8n、自定义），点选即填端点并显示可用条件。
- 完整回归 2,529 项、0 失败；强制门禁 48 套件/75 用例无跳过通过。

## Eta Ultra · 开屏动画（2026-11-24）

- 冷启动新增简约品牌开屏：细环收拢、中心点淡入、`ETA ULTRA` 字距收紧、细线生长，随后整体淡出，约 1 秒。
- 仅冷启动播放一次，主题切换等重建不重复；跟随主题取色，深色模式不闪白；不阻塞初始化。

## Eta Ultra · 诊断包自动导出可靠性（2026-11-23）

- 自动导出目标目录不可写时回退到应用私有目录，并在自检页显示真实路径。
- 失败后按周退避，不再因找不到成功文件而每分钟重试；行为核查分别统计成功与失败。

## Eta Ultra · 按模型请求提示词 Hook（开发版，2026-11-21）

- 在服务商的模型编辑页独立配置请求提示词，显式启用后选择 System、User 或双通道。可使用原创研究模板再自行编辑，默认关闭。
- OpenAI Chat、Responses、Anthropic Messages 和 Gemini Interactions 在最终请求前统一投影，图片和工具调用链保留，注入文本不写回聊天记录；已启用策略的消息字段在自定义请求体合并后保留。
- 主模型、指定子模型与模型对比分别使用对应模型的设置。摘要、语音修正、回复改写和自动复盘不叠加普通聊天 Hook；小布文本通道使用 User 模式。
- 既有请求快照增加通道、短哈希和估计 token，省略 Hook 正文；重复请求保持同一投影，取消和技术错误重试继续沿用现有运行控制。
- 同轮修复多服务商同名模型的授权串用、编辑弹窗重建丢未保存草稿、子代理显式模型失效静默回落主模型三项问题，均为真实回归覆盖；子代理授权绑定服务商/本地模型条目，编辑草稿随 Compose saveable 状态恢复并按条目隔离，失效显式选择报 `SUBAGENT_CONFIG_ERROR` 不回落。
- 天气与先前功能精简保留。完整本地验收 2,517 项，0 失败、0 错误、71 项宿主平台跳过（2,446 项实际通过）；47 个必过套件与 72 个关键场景无跳过通过，Lint 与 Debug 构建通过。原证书签名的 ARM64 非调试预览 `3.5.6.15+model-hook` 已通过 APK 内容、身份和签名核验。此为本地预览，顶部公开下载元数据继续标识已发布版本；真机交互及远端模型开关对照待实测。

### English

This development change adds explicit per-model System/User/Both request hooks, independently persisted model settings and a user-editable research template. The four HTTP providers share a request-only projection that preserves multimodal and signed tool history, while dedicated summary/transcription/rewrite/review requests retain their own instructions. Snapshots expose channel/hash/cost metadata without retaining hook text. The same round fixed same-API-name grant misbinding across providers, editor draft loss on recreation, and silent primary-model fallback when an explicitly selected subagent model becomes unavailable, each with real regressions. Local validation discovered 2,517 tests with zero failures/errors and 71 host-platform skips (2,446 actually passed); 47 required suites and 72 mandatory cases passed without skips, as did Lint and Debug assembly. The original-certificate ARM64 nondebug Release preview is `3.5.6.15+model-hook`; signature, identity and packaged-content checks passed. Device interaction and remote-model on/off experiments remain unverified. Public download metadata continues to identify the release actually published.

## Eta Ultra · 实验逆向分析工具与可选技能（2026-11-21）

- 可选 APK 工具档案更新为 revision 2，新增 eta-reverse 的版本探测、静态概览和 JADX Java 反编译；继续复用已固定 SHA 校验的外部引擎与 JDK25，不增加 Python/Node 运行依赖。
- 按样本工作区创建输入快照、真实进程及有界工件，固定 headless CLI；输出 SHA、退出码和报告，部分／超时／空源码／超限保持不完整或失败。
- 可选 Skill ZIP 随本版发布，用户在 Skills 页面导入。客户端和 APK 分析档案都需更新；不添加默认启用的角色、不更改模型或终端权限。
- 继续保留完整天气、普通任务、长期记忆；之前移除的五功能保持删除。手机 ARM64 的实际安装／交互尚未验收，现有 apktool build 限制保留。
- 本轮验收：客户端完整回归 2,429 项、0 失败、0 错误、69 项宿主平台跳过；严格必过用例、Lint 与 Debug 构建通过。另有 11 项后端契约和真实 JADX 自建 APK 烟测通过；Android ARM64 实机执行尚未进行。正式包、Skill 和 CI 样本证据按发布附件核验。

### English

Experimental, optional APK analysis adds structured probe/inspection/JADX decompilation, source fingerprints, real process outcomes and owned reports. Its Skill is an explicit user import; the optional profile uses existing pinned engines and JDK25, with rollback-aware marker publication. Weather and existing permission boundaries remain. Host contracts and a real self-built-APK smoke passed; Android ARM64 device installation/execution is still unverified. Final release evidence is recorded after execution.

## 以下为此前版本历史记录

## Eta Ultra · 功能精简，天气完整保留（2026-11-21）

- 移除本地备忘、通知栏快捷指令、文档知识库、NFC 任务和自动化规则试跑，清理相关入口、工具、组件及资源。
- 天气全部保留：预报、定位、常用地点、设置、缓存刷新与桌面组件；天气组件使用独立设置入口。纯文字分享直接进入聊天草稿。
- 长期记忆、普通附件、会话复盘、定时与非 NFC 事件任务继续保留。
- 旧 NFC 任务及排队记录在调度前退休；旧备忘／磁贴偏好与文档库快照在导出、解压暂存、应用旧暂存三条路径均排除。外部原文件和普通附件授权保持原状；旧知识库工具历史仍按敏感内容脱敏。
- 验证：完整本地回归 2,422 项发现、0 失败、0 错误、69 项宿主平台跳过；严格必过用例、Lint 与 Debug 构建通过。正式包与公开附件另按对应源码、版本、签名和哈希验收。

### English

Local memos, command tiles, the document library, NFC-triggered tasks and rule dry runs are removed. Forecasts, current-location resolution, saved places, weather settings, cache/refresh and the weather widget remain; the widget has a dedicated settings Activity. Ordinary attachments, memory, reviews, non-NFC scheduling and the four Xingchi presets remain. Legacy task queues and full-backup paths cannot reactivate retired features. External originals and shared attachment grants are preserved. Validation results are recorded separately after execution.

## 以下为此前版本的历史记录（不表示当前仍提供已移除功能）

## Eta Ultra · 星驰多客户端兼容预设（2026-11-21）

- 当前源码为精确星驰 HTTPS/API Key 连接新增 OpenCode、WorkBuddy、Codex、DeepSeek Harness 手动选择器，按连接保存并从请求头恢复，不新增全局开关或数据库字段。
- 切换仅替换并去重 User-Agent，URL/协议保持独立；原“补齐”继续补齐 /v1、Responses 和缺失标识，保留已有非空自定义值、密钥及其他字段。
- 2026-11-20 12:14–12:26（UTC+8）四个最终串均真实完成文本/SSE、固定函数调用和结果回放；默认 Eta 与三个无版本候选被拒。一次 WorkBuddy 请求虽收到 OK，仍以 response.failed 失败；该失败保留，单次受控复测后成功。
- 这些是带 EtaUltra 归属的 HTTP 兼容预设；WorkBuddy/DSH 的 1.0.0 是兼容候选串，不是官方当前版本声明，也没有验证四种原生客户端的完整等价性。
- 2026-11-21 00:23–00:25（UTC+8）交付复验四项全部成功：目录、流式文本、固定函数和结果回放均完成。全量重新执行 2,450 项测试，0 失败、0 错误、70 项平台跳过；Lint 与 Debug 构建通过。两个同主机连接经 Repository 保存、数据库重开与自定义值持久化的回归已加入发布门禁。真机界面生命周期测试未执行，正式 APK 的版本、签名和校验值以随包元数据及发布结果为准。

### English — manual client presets

- Exact Xingchi HTTPS/API-key connections gain manual OpenCode, WorkBuddy, Codex and DeepSeek Harness presets, saved per connection and inferred from headers without a database migration.
- An explicit switch replaces and deduplicates only User-Agent. URL/protocol remain independently editable; initial completion still fills /v1 and Responses while preserving a nonblank custom identity and unrelated fields.
- All four exact ETA HTTP configurations passed live text/SSE and fixed-function/result replay on November 20, 2026, 12:14–12:26 UTC+8. Default Eta and three versionless candidates were rejected. One WorkBuddy attempt ended with response.failed despite receiving OK; the failure remains recorded and one bounded repeat passed.
- WorkBuddy/DSH 1.0.0 are compatibility candidates, not official current-version claims. All four completed another live catalog/text/SSE/function/replay check on November 21, 2026, 00:23–00:25 UTC+8. A fresh local run discovered 2,450 tests: zero failures/errors, 70 platform skips; Lint and Debug assembly passed. Same-host connection isolation and database-reopen regressions are release gates. Native-client binaries and Android device lifecycle checks were not executed; shipped version/signature/checksum are recorded by release metadata.

## Eta Ultra · 星驰兼容配置与分组诊断（此前记录）

本补丁在 3.5.6.11 已公开发布后独立实现，保留该版全部功能。

## 星驰 API 兼容配置与 403 诊断

- 在星驰 HTTPS API Key 连接中，可手动点「补齐星驰兼容配置」，补齐 `/v1`、Responses 与可编辑的客户端标识；保留已有标识、密钥和其他自定义字段，其他服务商默认不变。
- 模型目录和聊天共用请求头；Responses 完整回放上下文与工具结果，不使用服务端存储链。
- 明确区分 `client_not_allowed` 和「Key 未分配分组」，两类错误均不盲目重试。
- **2026-11-20 新 Key 实测：模型目录返回 200；推理默认 Eta 标识返回 403 `client_not_allowed`，应用兼容标识后，真实流式回答及函数调用/结果回传均返回 200。旧 Key 的未分组错误是独立权限问题。**

[实测、配置步骤与开源来源](docs/XINGCHI_COMPATIBILITY_2026-11-20.md)

### English

## Xingchi compatibility and precise access diagnostics

- The exact Xingchi HTTPS/API-key connection exposes an explicit compatibility action: fill `/v1`, select Responses and add an editable client header when absent. Existing client selection, credentials and other fields remain; unrelated providers keep their defaults.
- Catalog and inference requests share provider headers. Responses replays context and tool results without a stored server-side chain.
- Client rejection and an unassigned key group are distinct, non-retrying failures.
- **Live retest on November 20, 2026 with the new key: the model catalog returns 200; inference with the default Eta identity returns 403 `client_not_allowed`, while the compatibility identity succeeds with real streamed text and a function-call/result round trip. The old key had a separate unassigned-group denial.**

[Captured behavior, configuration and source research](docs/XINGCHI_COMPATIBILITY_2026-11-20.md)

## Eta Ultra 3.5.6 · 复制、审批与功能接线

## 3.5.6：聊天复制、复盘审批与可用入口

本轮源码接线与修复如下；已发布版本、提交和校验值以顶部正式下载区为准。

- **自己的消息也能复制**：回复生成中仍可复制用户气泡正文；编辑、删除、分支继续遵守运行期限制。复制使用气泡实际显示的文字，跳过内部注入块。
- **复盘卡可保存、可跳过**：候选绑定原会话和唯一 token，批准在本地原子写入，重试避免重复；丢弃或跳过直接终结，不启动模型或续跑旧任务。返回前台会清理过期内容。
- **通知栏原地反馈**：在「工具与扩展 → 通知栏快捷指令」配置 1–4 条单一指令与顺序；展开面板时主标签显示结果，副标题显示下一条，结果短时保留。支持在系统组件选择器添加缓存天气与待办备忘组件。
- **本地备忘收件箱**：分享纯文字或链接先预览，可存本机或放入聊天草稿；支持完成、恢复、删除和桌面勾选。原备忘自动迁移，最多保留最近 50 条、每条 8000 字，超长明确提示。
- **同会话模型对比与采样**：会话选项可选至多三个模型并排查看，独立显示流式结果与失败，支持取消、复制和采纳；对比关闭工具执行。采样按会话保存、重置并传入请求，供应商不支持的参数明确展示。额外模型会增加供应商调用费用。
- **持久文档知识库**：管理页可建库、导入 UTF-8 文件或文字、绑定当前会话、固定来源和删除；模型仅检索本会话已选资料。回答引用包含真实版本与行号，点击后重新验权打开原文。采用本地关键词检索，未声称向量语义检索。
- **真实 NFC 与规则试跑**：NFC 通过前台主动读卡绑定精确标签，系统分发只打开提示页；未承诺锁屏后台自动触发。规则编辑页逐条件解释 true/false/unknown，试跑只读取状态；保存和执行分开。
- **定位与运行证据一致**：屏幕定位匹配最新 UI 节点文字与描述，缺树明确报告；未集成视觉 OCR/OmniParser。节点变化只表示观察证据，不能直接等同任务成功。已用灵屏的运行在撤权后停止，不将旧坐标投到主屏。
- 保持旧版设置渐变主标、图标与分类；保留默认不截屏，Token 统计、运行详情、本地大模型中心、捐赠继续移除；本轮未增加日落提醒。界面沿用现有简体中文配置。

[本轮验证记录](docs/VALIDATION_2026-11-19.md) · [更新记录](CHANGELOG.md)

### English

## 3.5.6: copy, review approvals and connected features

The implementation below is in this source revision. The download panel above identifies the version actually published.

- User-message copy remains available during generation; editing, deleting and branching retain their running-state restrictions. Only the visible user-authored text is copied.
- Memory-review candidates keep their original conversation and one-shot token. Local approval commits data with an idempotent receipt; discard/skip does not start another model turn or resume the old task. Expired cards are pruned on return.
- Quick Settings configuration accepts 1–4 strict commands. Results appear on the expanded tile itself, with the next command underneath. Cached-weather and pending-note home-screen widgets are available.
- Text/link sharing opens a local preview with save or chat-draft actions. Notes support completion, restore, deletion and widget completion; legacy data migrates. Storage keeps the latest 50 notes, up to 8,000 characters each.
- Conversation options connect sampling persistence and up to three side-by-side model answers, with independent streams/errors, cancellation, full-text copy and adoption. Comparison has no tool executor. Unsupported sampling fields are visible; extra providers incur their own usage charges.
- The persistent UTF-8 document library supports imports, conversation attachment, source pins, removal and keyword retrieval. Version/line-bound citations open the revalidated source. This is keyword search rather than claimed embedding search.
- NFC uses explicit foreground Reader Mode and exact tag bindings. Rule dry runs explain true/false/unknown conditions without scheduling or executing a task.
- Screen location matches the latest UI-tree text/descriptions, with explicit unsupported results for missing trees. There is no visual OCR/OmniParser integration. Node changes are evidence, not proof of goal completion. Revoking an established virtual route never redirects old coordinates to the main display.
- The restored settings design, default-off screen capture and removed token-statistics/run-details/local-LLM/donation features remain unchanged. Sunset reminders are excluded. App resources retain the existing Simplified Chinese policy.

[Validation record](docs/VALIDATION_2026-11-19.md) · [Changelog](CHANGELOG.md)

## Eta Ultra 3.5.5 · 历史说明

该轮恢复了设置页旧视觉，并加入第二批调研对应的声明、类型与基础接口。后续验收发现模型对比、KB、NFC 等部分入口未贯通；本轮 3.5.6 补齐实际执行与持久化，并收窄了此前对视觉解析、语义检索和目标进度的表述。历史资料不充当本轮完成证据。

## Eta Ultra 3.5.4 · 天气秒回与清爽设置

### 中文

- 天气换成国内数据源：地名与预报一次请求拿全，国内常用查询实测 0.1–0.3 秒返回；同一地区 10 分钟内复用缓存，连续追问不再联网。
- 播报改成一句话：「今天大余县小雨，气温12到24度。出门建议带伞。」多日查询按天并列；缺数据就省略或明确说明，不编造降水概率。
- 当前位置保持真实：不再把 IP 所在城市当成你的位置；坐标只来自设备定位，解析不出行政区就按坐标预报。
- 默认不再截屏：普通语音唤醒不申请应用内容与截图，只有你点「看屏幕」才采集一次；关闭开关会立即释放并撤销许可。
- 附件可发：文件夹按授权树导入私有工作区，图片/文件/压缩包保留读权限，运行中带附件发送会排队而不是丢弃。
- 设置更清爽：Token 用量统计与聊天「运行详情」整体移除；设置页改为紫色调、线条图标、分组导航，搜索仍跨全部设置项。

### 验证与范围

- 本地定向回归（天气、附件、语音会话、设置、路由）与全量 JVM 单元测试、Android Lint 均通过。
- 真机麦克风、AEC、厂商唤醒、系统截图授权行为仍需设备实测；本机无连接设备，未做真机验证。
- 外部天气工单的评审与取舍见 [天气与助理修复说明](docs/WEATHER_AND_ASSISTANT_FIX_2026-11-18.md)，UAPI 接入细节见 [天气数据源](docs/WEATHER_SOURCES.md)。

## Eta Ultra 3.5.1 · 模型按需下载与安装包压缩

- 中文 Vosk 模型改为首次使用时按需下载，APK 启用 DEX 压缩，缩小安装包体积。免费系统识别、Vosk 后备、连续语音与全部 3.5 胶囊、工具、任务能力继续保留。
- 系统识别可直接使用，无需下载 Vosk 模型；首次选择 Vosk、触发后备或开启连续语音时联网下载约 44 MB 中文模型，完成后离线识别。已有私有就绪模型直接复用。
- 模型固定从官方 HTTPS 地址下载到应用私有暂存目录，提供进度与取消；完整校验大小和 SHA-256，按文件白名单解压并校验后原子发布就绪目录。失败或取消清理本次暂存，保留原有音频任务取消与所属页面范围。
- 基础版本／versionCode 更新为 `3.5.1`／`2026111706`，CI 继续使用 `3.5.1.<run_number>` 与 `2026111706 + run_number`；最终发布身份由 CI 元数据生成。

体积基线为 3.5.0.4 签名 APK 的 59,536,691 字节（约 59.5 MB），其中模型 ZIP 条目压缩后为 43,540,544 字节，DEX 合计 9,506,388 字节且以 stored 方式存放。3.5.1 本地同证书签名 APK 实测为 11,184,675 字节（约 10.7 MB），缩小约 81%；最终 CI 产物体积以发布元数据为准。按需模型首次使用时约 44 MB，展开后仍占约 68 MB 私有存储；这是存储和下载体积，并非运行内存，运行内存需另行实测。模型固定来源、大小及 SHA-256 见 [语音配置](docs/VOICE.md)。

### 3.5.1 生活便利与界面
- 设置页新增「天气预报」入口：保存精确到区县乡镇的坐标、开启「询问天气使用当前位置」后直接问天气即按定位预报；地点搜索按行政层级过滤，同名地点显示所属区县供核对，不自动用市级地点冒充乡镇。
- 新增生活快捷指令（严格整句匹配、零模型）：时间／日期／计算／日程／天气／闹钟／倒计时之外，补齐手电筒、音量、响铃、打开 App、导航、电量与存储，以及播放控制、勿扰、系统面板、闹钟查询、记事备忘与计算历史。拨号、短信、日历等动作只拉起系统界面由用户最终确认，不自动发送或写入。
- 「设置闹钟」缺少时间时进入本地追问补全（如「明天早上 7 点」），不再触发模型思考；应用经验卡功能整体移除。
- 全量 UI 改版：新增 EtaDesign 设计 token，卡片／偏好项／设置搜索栏／语音胶囊／聊天空状态统一接入；语音胶囊强调色跟随主题主色，圆角与动效收敛到统一梯度；设置页搜索索引独立成模块。

### 3.5.1 验证
- 本地集中回归 362 项测试全部通过（0 失败、1 跳过），其中生活快捷 25 项、快捷路由 16 项、模型下载 6 项；编译与 Android Lint 均无错误。真机麦克风、AEC、厂商唤醒与触摸穿透仍需设备实测。

## Eta Ultra 3.5 · 胶囊助手与免费语音

### 中文

- 系统助理唤醒改为直接展示透明底部胶囊，移除中转 Activity、全屏渐变与遮罩；Eta 的系统按键入口只使用助理会话与有界后台修复，避免 Activity fallback 拉走当前应用。
- 默认免费系统识别，启动失败一次回退内置中文 Vosk；系统 TTS 优先已安装离线音色，本机语音路径跳过云密钥读取。
- 增加可见窗口内连续语音、RMS VAD／文字后缀端点提示，以及实际 AEC／耳机路由共同约束的插话。键盘、熄屏、关闭窗口释放采集；单句和空闲时长有界。
- 接入实际 Vosk 逐词时间、系统 TTS range／实际 PCM 播放进度、准确续读位置和有界语音时间线；缺少时间信息时保持未知。
- 聊天和胶囊增加无需模型的时间、日期、十进制计算、今日日程和天气结果；天气使用明确城市与有时效标签的缓存，闹钟／计时器交系统确认并标为待核对交接。
- 运行详情展示真实工具／MCP／Skill／子智能体摘要、请求尝试、首响应头、首非空增量、HTTP 状态、重试、上下文变化与已观测用量。
- 任务计划保存六种步骤状态与本轮工具证据；经验卡按应用版本筛选并显式选择，实际任务记录可保存待核验草稿。恢复记录跨重启保留，用户显式继续，历史证据与本轮分离。
- 审批绑定原会话／run／单次 token，事务发件箱与精确 ACK 避免重复投递；人工接管完成要求重新读屏。
- 截图来源、采集时间、预览、重新采集和上下文开关接入胶囊。键盘与小屏布局有高度约束，透明留白从触摸区域排除。
- LLM 服务商置顶；按用户要求移除本地大模型中心与 LiteRT，保留 Vosk 语音识别及 HTTP／Ollama；捐赠页面保持删除。
- 提供启动 Baseline Profile 规则、低内存波形限频与 Canvas 回退。已有 Markdown 文件卡与工作区的预览／打开／分享／长按复制继续复用。

### 验证与范围

详细执行结果见 [本轮验证记录](docs/ASSISTANT_VALIDATION_2026-11-17.md)。持续语音使用 STT → 当前模型 → TTS；RMS／文字规则属于本地端点提示。当前环境的 JVM／Robolectric 与主机 Vosk 测试不代替 Android 麦克风、AEC、厂商唤醒、触摸穿透与耗电实测。Startup Profile 是配置规则，性能收益待设备测量。实际发布资产与证书以 Release 元数据为准。

完整变更与参考项目见 [实现对照](docs/VOICE_ASSISTANT_GEMINI_RESEARCH.md)。原有上下文压缩、分支／回溯、MCP、Skills、虚拟屏、终端与自动任务继续复用。

<!-- eta-history:end -->
