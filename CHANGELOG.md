# 变更记录

## 3.10.29 · 2026-12-21

### 用量面板

- 缓存写入单独成行。Anthropic 系的响应里有 `cache_creation_input_tokens`：命中是「省了钱」，写入是「这次多花、后面几次才省」。过去这个数被并进上下文占用就丢了，现在贯通到每条回答的明细里单独显示，命中率的分母也把它算进去（写入那一次的命中率不会再虚高）。
- 贯通链路：`AgentTokenUsage` → 运行时 wire → `TokenUsageUi`；供应商不报这个字段时保持为空，界面不显示该行，OpenAI 系行为完全不变。
- 落库的历史消息仍只有命中数（加列要 Room 迁移），所以重启后老消息不显示写入行——新回答不受影响。

### 验证

- `UsageDetailRowsTest` 扩到 10 例（新增写入行与含写入的命中率断言，Anthropic 口径 1000 未缓存 + 4000 命中 + 2000 写入 → 57%）；`AnthropicMessagesProviderTest` 增加 `cacheWriteTokens` 断言；编译与定向测试通过。

## 3.10.28 · 2026-12-21

### 用量面板

- 用量明细新增「缓存命中率」：只看命中 token 的绝对数判断不了省了多少——长提示词里几万 token 命中可能只占一成，短提示词里两千就接近全命中。命中率的分母取 `max(输入, 缓存)`，OpenAI 口径（`input` 含命中）与 Anthropic 口径（只算未缓存）都能得到合理比例。
- 明细行只随用量变化重算。流式回答的徽标每来一段文本就重组一次，过去每次都重建一份明细列表；现在按用量缓存，重组不再分配。

### 验证

- `UsageDetailRowsTest` 扩到 9 例（新增命中率与行序断言）；`:app:compileDebugKotlin` 与定向测试通过；全量单测 4255 例 0 失败（72 跳过）。

## 3.10.27 · 2026-12-21

### 用量面板

- 点回答下方的用量小字，展开这条回答的完整明细：输入、缓存命中、输出、推理、上下文、生成速度、请求耗时、首 token、工具耗时、请求次数。小字只放得下「速度 · 耗时 · 输出」，而排查慢回答时真正要看的是缓存命中、首 token 延迟、工具耗时这些字段，之前藏在数据里看不到。
- 只列真正有数的字段：null 与 0 不占行，面板不会一半是「0」；输入与缓存分开列，OpenAI 口径（`input` 含缓存命中）与 Anthropic 口径（只算未缓存）并排放，能对上服务商账单。
- 流式期间服务商还没给用量时，输出行显示 `≈N tok` 估算值；回合结束拿到真实用量后自动换成精确值，估算行消失。

### 验证

- 新增 `UsageDetailRowsTest`（8 例：空用量不出行、0/null 字段跳过、行序、紧凑 token 写法、速度与耗时格式化、估算行只在缺输出时出现、估算行不覆盖真实输出）；取数规则抽成纯函数 `usageDetailRows(...)`，不依赖 Compose，可在纯 JVM 上验证。
- 三语字符串（简中/英/繁中）新增 `strings_usage_detail.xml`；`:app:compileDebugKotlin` 与定向测试通过。

## 3.10.26 · 2026-12-21

### 性能

- 顶栏内存胶囊只在界面前台刷新。它过去每秒问一次 `ActivityManager` 并把结果写进状态，用户切到别的应用、或被全屏页面压住时照样在跑，读数没人看、重组落在不可见界面上。现在统一走新的 `rememberIsForeground()`：注册一个生命周期观察者，只有状态到 `RESUMED` 才更新，回前台立刻补一次。
- 前台判据收在一处（`isForegroundState`），实时画面与内存胶囊共用同一口径；`STARTED`（被别的 Activity 盖住但仍可见）明确算后台——那时继续出帧、继续采样，用户一个像素都看不到。

### 验证

- 新增 `ForegroundStateTest`（5 例：`RESUMED` 是唯一前台档，`STARTED`/`CREATED`/`DESTROYED`/`INITIALIZED` 都算后台）；`:app:compileDebugKotlin` 与定向测试通过；编码与发版一致性门禁通过。

## 3.10.25 · 2026-12-21

### 用量面板

- 逐步骤用量可以展开看全：过去只列最近 8 步，剩下的折叠成「另有 N 步未显示」；长任务想核对前面每一步的输入/输出时看不到。现在默认仍只列最近 8 步（不占屏幕），末尾给一个「显示全部 N 步」按钮，展开后整段列表进入独立滚动区（最高 320dp），不会把面板撑到屏幕外、也不会把「压缩上下文」按钮挤出可视范围；再点「收起」回到最近 8 步。展开状态按步骤数记忆，步数变化（新一轮请求）自动收起。

### 实时画面

- 聊天的灵屏接管预览与浏览器实时画面只在界面前台取帧。过去面板留在组合里（用户切到别的应用、或被别的页面压住）时，两处仍分别按 700ms / 300ms 让灵屏进程出帧、WebView 重绘、主线程解码——用户在后台，代价全是白花的电和带宽。现在生命周期不是 `RESUMED` 时直接跳过取帧并保留上一张画面，回到前台自动继续，不闪空白。

### 验证

- `:app:compileDebugKotlin` 通过；三语字符串（简中/英/繁中）同步新增 `step_usage_show_all`、`step_usage_collapse` 并移除不再使用的 `step_usage_more`；`check_text_encoding.py`、`check_release_consistency.py` 通过；全量单测随本版 CI 实跑。

## 3.10.24 · 2026-12-21

### 持续集成

- 发布流水线去掉重复的测试门禁：`build-release` job 里的 37 个 `--tests` pattern 与 verify job 的 `:app:testDebugUnitTest` 完全重叠，而发布步骤本来就 `needs: [verify, build-release]`。删掉这一段后每次发版少跑一趟测试（数分钟），也少了一个已知的 Robolectric 抖动点——历史上两次「CI 假红」都出在这一步，rerun 即绿。测试门禁仍由 verify 的全量单测与 lint 负责。

### 验证

- `python -c yaml.safe_load` 解析工作流通过，`jobs` 仍为 verify / build-release / publish；`check_text_encoding.py`、`check_release_consistency.py` 通过，随本版 CI 实跑验证新流水线。

## 3.10.23 · 2026-12-21

### 优化

- 逐步骤用量表按 `usage` 引用缓存：流式回答每来一个 token 都会换一个新的消息列表，过去聊天页每次都重跑一遍「收集带用量的消息 → 建整张步骤表」，长对话下每个增量都要新建上百个对象；现在先做一次零分配比对，`usage` 没变就复用上一份结果，用量面板与输入栏的参数保持稳定，不再跟着增量重组。

### 验证

- 新增 `StepUsageRowsCacheTest`（空会话复用、同实例复用、追加重建、替换重建、无数字行不占步号）与既有 `SessionCacheEfficiencyTest`、`AgentChatRenderProjectionsTest` 一起通过；全量 `:app:testDebugUnitTest` 通过。

## 3.10.22 · 2026-12-21

### 优化

- 流式 token 估算按内容分口径：中日韩字符、全角标点与 emoji 一个字符约当一个 token，其余字符维持 4 字符/token。此前只按字符数除以 4，中文回答的 `≈N tok` 会被低估到四分之一，长回答长期停在个位数；现在回答下方小字与输入框旁的 chip 两处同步使用新口径，数值随生成逐字上行。

### 验证

- `ChatUsageEstimateTest` 新增纯 ASCII、中文、中英混排、emoji 代理对四组用例；`AgentChatRenderProjectionsTest` 的估算基准改为按内容计算，与 `SessionCacheEfficiencyTest` 及全量 `:app:testDebugUnitTest` 一起通过。

## 3.10.21 · 2026-12-21

### 新功能

- 上下文用量面板新增「缓存命中」一行：按本段会话所有步骤汇总提示缓存，显示命中率与「命中 / 输入」token 数。命中率只在有缓存命中时出现，没命中就不占版面。

### 优化

- 命中率的两种供应商口径都算对：OpenAI/DeepSeek 一类 `prompt_tokens` 已含缓存命中，Anthropic 一类 `input_tokens` 只算未缓存部分——按「输入是否大于等于缓存」判定口径，命中率不会出现超过 100% 或凭空翻倍的怪数。

### 验证

- 新增 `SessionCacheEfficiencyTest`（6 例：包含口径、不包含口径、多步先加总再算比值、缓存超报夹到 100%、空/零输入返回 null、无命中仍可展示），与 `SessionStepUsageTest`、全量 `:app:testDebugUnitTest` 一起通过。

## 3.10.20 · 2026-12-20

### 新功能

- 自动生成对话标题：新对话首轮回答完成后，用同一模型把首条提问与回复提炼成一句短标题（中文 4–16 字、英文 2–7 词），替换原来「首条消息截断」的自动标题。用户已手动改名的会话、非首轮、运行失败或用户关掉开关时都不会被覆盖；生成失败、超时（15 秒）、模型试图调用工具一律静默保留原标题，不打断对话。
- 标题请求单独走一条精简请求：剥掉系统提示、联网搜索、终端/浏览器/设备工具与采样覆盖，强制思考的模型不强关思考，其余模型关闭思考——既省时省费，也避免网关因为看到工具声明而回工具调用。

### 优化

- 聊天页上下文用量缓存键纠偏：`remember` 的键从 `messages` 改为 `displayedMessages`（切换「显示思考过程」时用量面板不再命中旧缓存显示陈旧数字），`visibleMessages` 同样改用实际渲染的列表；`AgentChatBody` 内其余 `remember(messages)` 逐处核对无误。

### 修复

- 标题清洗拒绝纯装饰串：模型只回 `**`、`##`、`---` 这类 Markdown 符号时判为「没生成」，不再把符号写成标题；截断按代理对边界进行，不会把 emoji 劈成半个字符。

### 验证

- 新增 `ConversationTitleGeneratorTest`（11 例：前缀/引号/标点清洗、纯装饰串与空值拒绝、只取首行、代理对安全截断、文件引用头剥离、空回合返回 null、正常生成、工具调用拒绝、配置缺失、供应商异常、超时归零），并与 `PrefsDefaultsTest` 及全量 `:app:testDebugUnitTest` 一起通过。

## 3.10.19 · 2026-12-19

### 修复

- 上下文压缩保留最近热尾：折叠边界优先停在一个完整批次上并留下最近约 15% 上下文窗口（上限 20k tokens、且不超过可折叠内容的 40%）的原文，刚读过的文件与刚跑完的命令输出不再被一次性压成一句摘要，模型下一轮不会「忘记自己刚看到什么」。
- 已答完的末轮用户消息不再悬空：旧逻辑无条件把最新用户消息挂在摘要之后，于是下一轮模型会以为那条请求还未处理；现在只有尚未答完的活跃请求才单独保留，已完成的轮次随摘要一起折叠并计入覆盖轮次。
- 摘要提示语区分两种边界：保留热尾时提示「此范围之后会原样保留，勿重复抄录」；保护活跃请求时提示「该请求将原样保留」——避免摘要里出现两份互相矛盾的「最新状态」。

### 验证

- `AgentContextCompactionTest` 新增热尾保留用例（开启时保留末轮原文、关闭时全部折叠）；既有前缀变更后丢弃 Anthropic 签名的用例改为显式关闭热尾以锁定不变式；`AgentContextCompactionTest`、`AgentCompactionProviderTest`、`AgentCompactionUiTest`、`CompactionHandoffTest`、`AgentContextSummarizerPromptTest` 与全量 `:app:testDebugUnitTest` 均通过。

### 说明

- 本轮只移植压缩的「边界选择与提示语」部分；上游同提交里持久化压缩成功/失败状态需要给会话表加列，仍未合入。

## 3.10.18 · 2026-12-19

### 修复

- 瞬时错误识别大幅补全：过载/容量不足/断流/网关超时等错误码不再因大小写或 `__` 前缀（如 `__overloaded_error`）被漏判；只给自然语言正文的网关（`upstream stream failed`、`model is at capacity`、`socket hang up` 等）也按可重试处理，不再一次抖动就判死整轮任务。
- 限流不再被误判为上下文超限：`rate limit exceeded`、`throttling`、`service unavailable` 等正文会先被排除，避免循环去压缩历史而真正原因只是限流。
- 额度类永久失败补齐：`GoUsageLimitError` / `FreeUsageLimitError` / `subscription_sharing_*` 与 `available balance` 一律判为不可重试，用户不会再被同一个「额度用尽」反复重试三轮。
- 侧滑返回不再取消后台运行：从流体云、通知等入口进入后退出只让观察者脱离（新增 `RunOutcome.Detached`），模块进程继续跑完并把结果放进结果邮箱，下次进入由 `attachRun` 补齐；显式停止仍走 `cancelRun`。
- 子智能体卡片在模型退避重试期间显示「还要等多久、第几次」，不再停在上一句「正在思考…」看起来像卡死。

### 验证

- 新增 `AgentModelTransientRetryClassificationTest`（12 例，覆盖过载码大小写/前缀、无码断流正文、限流与超限互斥、额度类永久失败）；`AgentModelRetryTest`、`AgentModelPermanentFailureClassificationTest`、`AgentRuntimeClientInterruptionTest`、`SubagentTest` 与全量 `:app:testDebugUnitTest` 均通过。

### 说明

- 上游 4.0.2 的「上下文压缩准确性重构」涉及 25 个文件与一处数据库列，本轮未合入；「贴边半隐态顶栏胶囊图标泄漏」修复依赖本仓库不存在的 `AgentOverlayDockModel`，不适用。

## 3.10.17 · 2026-12-19

### 新功能

- 上下文摘要改成固定骨架：压缩时要求模型按「已完成 / 待办 / 关键事实 / 下一步」四节输出，条目一律 `- ` 开头；模型若无视骨架只给散文，会被整段包进「摘要」一节，下游始终拿到同一种结构。
- 终端命令回传保留尾部：超长输出不再从头截断，而是按 32 KB 字节预算保留最后若干完整行，并在前面标注省略了多少行——报错几乎都在末尾，砍头等于丢掉现场。

### 内部基础

- 新增 `ModelOutputLimits`：输出上限的清洗与裁剪（1..200000，按上下文窗口收敛，区分用户覆盖 / 模型目录 / 服务商默认 / 未指定四种来源）。
- 新增 `TerminalLineAccumulator`：把分片输出拼成整行，CRLF 只算一次换行，单行超长立即切分不丢字符。
- 新增 `CompactionHandoff`：摘要骨架的渲染与解析，超预算按整条丢弃并标注剩余条数。
- 会话采样面板与 `SessionSamplingOverride.fromJson` 统一走 `ModelOutputLimits.sanitize`，历史超限值在注入前被归一。

### 修复

- 终端回传裁剪不再切断多字节字符（此前按 UTF-16 码元 `take` 会把中文与 emoji 切成半个代理项）。

### 验证

- 新增 `ModelOutputLimitsTest`（13 例）、`TerminalLineAccumulatorTest`（15 例）、`CompactionHandoffTest`（12 例）、`TerminalScrollbackWindowTest` 追加 5 例尾部裁剪用例；定向测试与全量 `:app:testDebugUnitTest` 均通过。

## 3.10.16 · 2026-12-18

### 新功能

- 浏览器实时画面接上真帧源：聊天里的浏览器工具卡片改用取帧泵 + 状态机 + 帧面板出画，帧来自共享 WebView 的离屏预览通道，浏览器在后台由模型驱动时也能看到页面，不需要把浏览器页开在前台。

### 调整

- 工具卡片的画面细节交给帧面板：等比居中、底部状态条（导航中 / 出帧中 / 执行动作 / 等待 / 失败），帧率由泵的滑动配额约束，不再由每个宿主各写一份轮询。
- 换地址会清掉上一页的帧，避免把旧页面挂在新的 URL 下面；还没抓到帧时仍显示图标占位。

### 验证

- `:app:compileDebugKotlin` 通过，全量 `:app:testDebugUnitTest` 无失败。

## 3.10.15 · 2026-12-18

### 新功能

- 浏览器实时画面取帧泵：把「要不要抓、抓到了怎么编码」从 WebView 里剥出来。调用方只需注入一个 `suspend () -> Bitmap?`，泵按最短间隔节流、编码成功后更新 `lastDataUrl` 并产出 `FrameCaptured`；抓帧失败与编码超预算分别产出 `CaptureFailed`（不会覆盖上一张成功帧）；暂停/恢复/重置各自独立，暂停期间不消耗配额。

### 调整

- 帧泵按「变化帧」档位保守放行：WebView 拿不到位图就无法判断画面是否变化，所以先按最短间隔走，静止画面的保活刷新仍由 `BrowserFrameThrottle` 的 idle 档位供上层组合。

### 验证

- 新增 `BrowserLiveFramePumpTest`（6 例，覆盖暂停、最小间隔拦截、抓帧失败占用窗口、编码失败保留上一帧、成功帧时间戳与字节数、reset 立即放行），全量 `:app:testDebugUnitTest` 无失败。

## 3.10.14 · 2026-12-18

### 新功能

- 聊天页实时画面真正出帧：接管面板不再只画占位卡片，而是走灵屏既有的 `observeForViewer` 帧通道，约 1.4 fps 拉取 JPEG、按需下采样到 720 宽后铺满面板；取帧失败（灵屏已停、权限丢失、坏帧）保持上一张成功画面，只有从未取到过帧才退回占位。
- 浏览器实时画面桥接层：新增 JPEG 编码器（默认 320 KB 预算，先降质量到 25，再等比缩放两次，仍超预算返回 null）、滑动 60 秒配额节流（变化帧 500 ms 间隔、静止帧 2 秒保活、每分钟 30 帧上限）与画面签名（16 像素步长抽样、2% 差异阈值、分批 `getPixels` 避免大图 OOM）。

### 调整

- 预览解码单独抽成 `LiveScreenFrameDecoder`：只认 `ok=true` 且带图片的信封，按最小 2 的幂下采样到预览宽度，空载荷与异常一律回落占位，不让坏帧抛进 Compose。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `LiveScreenFrameDecoderTest`（7 例）、`BrowserFrameBridgeTest`（10 例），全量 `:app:testDebugUnitTest` 无失败。

## 3.10.13 · 2026-12-18

### 新功能

- 模型协议请求体拆分完成第二半：新增 Gemini `generateContent` 方言（`…/models/{model}:streamGenerateContent?alt=sse`），与既有 `interactions` 方言并列。SSE 解析把 `thought:true` 片段落成思考块、`functionCall` 一次下发完整参数并就地闭合工具块、`usageMetadata` 映射成输入/输出/思考/缓存四路计数；`MAX_TOKENS` 与安全拦截分别报 `MODEL_OUTPUT_LIMIT` 与 `content_filter`，不把截断当成功回答。地址拼接对 `…/v1beta`、`…/v1/models`、自定义网关前缀都只补一次版本段与 `models` 段，模型名按路径段百分号编码。

### 调整

- 方言选择不新增设置项：`GeminiDialect` 先看显式值，再按地址判定——Google Developer API 与普通网关走 `generateContent`（第三方中转普遍只认这一个），显式 `…/interactions` 与 Vertex 端点保持交互式方言，空地址维持旧行为。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `GeminiGenerateContentStreamTest`（12 例）、`GeminiGenerateContentProviderTest`（URL 拼接 + 本地 HttpServer 传输契约）、`GeminiDialectTest`（8 例），全量 `:app:testDebugUnitTest` 无失败。

## 3.10.12 · 2026-12-18

### 新功能

- 上下文面板接入逐步骤用量：每条助手消息携带的服务商实测用量按出现顺序摊成「第 N 步 输入 / 缓存 / 输出」，末尾给合计与未展示步数。计数走 64 位并用饱和加法汇总，单步异常值不会把总量算成负数；面板最多列最近 8 步，历史再长也不会把弹层撑爆。

### 调整

- 编辑模型弹窗精简：删除「图片能力 / 能力与来源 / 最小能力实测 / 明确视觉模型 / 自动重试 / 自定义请求体」六个区块与其四个面板文件，只保留显示名、Model ID、上下文长度、思考档位与恢复/删除。服务商级「自定义请求头」与「自定义请求体」保持不动——重复的是模型级请求体，模型能力元数据（`CapabilityField`/`capabilityProvenance`）仍在，搜索语法 `vision:no`、`reasoning:yes` 照旧可用。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `SessionStepUsageTest`（6 例），`ProviderComponentsTest`、`ModelCatalogImportContentTest` 与全量 `:app:testDebugUnitTest` 无失败。

## 3.10.11 · 2026-12-18

### 内部基础

- 逐步骤用量台账 `StepUsageLedger`：按步记录输入、缓存命中与输出 token，计数统一用 64 位（旧口径的 2^31 上限不再适用），流式阶段先写估算值、真实用量到达后覆盖并清除估算标记；超过容量丢最旧一步，汇总走饱和加法，不会因为单步异常值把总量算成负数或溢出。目前只有逻辑层与用例，尚未接进运行时事件流。
- 终端 64 KB 滑窗 `TerminalScrollbackWindow`：按 UTF-8 字节数从头部整行裁剪输出，保留最新尾行，超长单行切为续行且不切断中文与 emoji；同时给出「是否仍贴底」「该不该弹回到底部按钮」的纯决策函数。渲染侧接线仍需处理半行缓存与 ANSI 归一化，本版只落逻辑层与用例。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `StepUsageLedgerTest`（20 例）与 `TerminalScrollbackWindowTest`（29 例），全量 `:app:testDebugUnitTest` 无失败。

## 3.10.10 · 2026-12-18

### 新功能

- 新增设备工具 `app_runtime_inspect`（运行时透视）：零注入读前台应用的视图树、窗口栈、可点击列表并按文字反查节点，不需要截图就能说出「第几行、什么控件、什么文案」；所有取值先过一层脱敏，密码框固定显示为圆点，`Bearer`/JWT/`sk-`/`ghp_`/`AKIA` 形态的串与 `cookie`/`set-cookie` 整行抹掉。工具按档位取动作：只读档给 `view_tree`/`windows`/`list`/`find`/`self_check`，`heap_instances` 属深度档，既要用户打开设置里的总闸，工具调用里还要显式带确认参数，两者缺一即拒绝。
- 设置「权限与设备」新增深度透视开关，默认关闭；关掉后模型工具表里连 `heap_instances` 这个动作都不出现，打开才进枚举。
- 聊天输入框上方的灵屏接管面板接入真实入口：灵屏会话进行中且本会话未被收起时，手机贴输入框浮出、平板右侧分栏，点「返回对话」只收起当前会话，会话结束后占位一起消失。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `ViewHierarchyParserTest`（17 例）与 `RuntimeInspectionEngineTest`（19 例），连同 `ToolCatalogUiTest`、`AgentLocalToolsPermissionTest`、`*AgentToolRequirements*` 等目录类用例定向复跑通过。

## 3.10.9 · 2026-12-18

### 新功能

- 聊天输入框上方真正挂出了灵屏接管面板：`AgentChatBody` 新增 `liveTakeoverAvailable` / `onRequestLiveTakeover` / `onReturnToChat` 三个入口参数，面板状态经 `LiveScreenTakeoverPolicy` 解析后由组合本地量下发到底部输入区，手机上作为贴输入框的横条、平板上作为右侧竖栏；用户点「返回对话」按会话收起，灵屏不可用时自动复位，下次有会话入口会重新出现。面板文案新增三语 `live_takeover_title` / `live_takeover_streaming_hint` / `live_takeover_idle_hint`。
- 浏览器实时画面补齐渲染层：新增 `BrowserLiveFrameSurface` 与等比居中几何函数 `fitBrowserFrame`，可直接把 `screenshot` 动作拿到的 `data:image/...;base64` 帧解码上屏，无帧时显示占位标题，底部叠一行 `BrowserLiveTelemetry.summarize` 状态条，失败态用错误色；超大编码串与损坏 base64 一律按「没有画面」处理，不会卡在主线程。
- Gemini 请求构造按上游 v4.0.2 分层：单体 `GeminiHistoryFormatter` 从 413 行降到 49 行只留委托入口，`contents` 投影统一收敛到 `VertexContentHistory`（只此一份实现），新增 `VertexGenerateContentRequest` 与 `GeminiGenerateContentRequest` 两个方言构造器，字段顺序、系统指令位置、`tools[0].functionDeclarations`、`thinkingConfig` 重写与压缩时的 `toolConfig.…mode="NONE"` 全部逐字保留；功能调用与响应的配对修复、`thought`/`thoughtSignature` 透传、thinking 预算表都各有用例锁定。本地缺少端点级原生回放与 provider 元数据，因此未搬「按 run-start 折叠非原生历史」与 `maxOutputTokens`/`supportsTemperature` 分支，Vertex 档位校验改为「模型声明优先、其次内置目录、都缺不拦」。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `BrowserLiveFrameGeometryTest`（17 例）与 `GeminiRequestSplitTest`（10 例），连同 `BrowserLiveSurfaceStateTest`（16 例）、`LiveScreenTakeoverHostTest`（12 例）与既有 `Gemini*` 用例定向复跑通过。

## 3.10.8 · 2026-12-18

### 新功能

- 聊天内实时接管有了宿主与排布策略：灵屏会话进行中时，手机在输入框上方浮出接管面板、平板（≥600dp）在右侧分栏并排显示对话；用户手动收起后本会话不再自动弹出，恢复入口仍在，会话结束后面板与占位一起消失，不占对话空间。策略是纯函数（可用性、会话活跃、用户收起、屏宽屏高、流式状态 → 可见/活跃/排布/提示四段），面板本身只负责渲染。
- 浏览器新增实时画面状态机：把导航、抓帧、动作开始/结束、抓帧失败、关闭这些事件归约成可显示的一层状态（阶段、标题、地址、最近动作、最近错误、帧计数、更新时间），`wait_for_selector` 单独落在「等待」阶段，动作进行中不会被抓帧降级，空帧（编码失败）不计帧数也不刷新时间戳，关闭即回到初始态；另配一行摘要文本供通知与调试复用。归约不读时钟、不抛异常，全部行为由纯函数用例锁定。
- 上下文使用量胶囊在流式输出期间显示增量估算：以上一轮请求的上下文水位加本轮已流出字符数（4 字符/token，与回答下方小字同口径）得出估算值，环进度随生成逐格增长，无障碍描述追加「≈N tok」标明估算成分；上游回传实测输出用量或回合结束后立即回落实测值，不会覆盖真实统计。
- MCP 服务器详情在启用工具超过 64 个时提示已进入目录检索模式：本次运行不再把全部工具塞进模型工具表，而是只发 `mcp_search_tools` 与 `mcp_call_tool`，由模型按需检索再调用，避免工具表过大挤占上下文。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `BrowserLiveSurfaceStateTest`（16 例）、`LiveScreenTakeoverHostTest`（12 例）与 `AgentChatRenderProjectionsTest` 的流式估算用例（8 例）；全量 `:app:testDebugUnitTest` 无失败。

## 3.10.7 · 2026-12-17

### 新功能

- MCP 工具调用也具备认证自愈：运行中的工具调用遇到 401 且服务器是 OAuth 授权类型时，先强制续期令牌、从仓库重新读取，再用新令牌把这次调用重试一次；续期失败、读不到新令牌或重试仍失败，都按最初那次失败上报，不会覆盖成第二种原因，也不会循环重试。刷新后缓存客户端随之重建，避免后续调用继续携带旧的 `Authorization` 头。
- 长对话上翻不再被流式输出拽回底部：聊天列表的自动跟随改由滚动决策纯函数统一裁决——用户把历史翻上去时只保留位置（并在触顶时按需加载更早），只有当视图本来就在底部才继续跟随新输出；进入会话、点「回到底部」、搜索跳转等显式动作仍然无条件跳最新。此前每帧都会贴底，边看旧消息边被弹回末尾。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `McpToolAuthRetryTest`（6 例）与 `HistoryScrollDemandTest`；全量 `:app:testDebugUnitTest` 无失败。

## 3.10.6 · 2026-12-17

### 新功能

- `browser_use` 支持直接按语义快照里的编号操作元素：`selector` 传 `@e12`（或 `e12` / `@E003`）即可点击、输入、取文本、查找、滚动与等待，不必自己拼 CSS。编号先用页面内探针确认（`data-eta-ref` 属性 → 快照登记的 Element → 主文档补写属性），确认后再交给原有脚本执行；编号失效返回「快照编号 e12 已失效，请重新调用 snapshot」，元素在 iframe 内返回独立错误，不会静默退化成整页操作。纯 CSS 选择器路径行为不变。
- 终端新增可读环境诊断：命令失败时先看启动阶段标记（挂载失败 / Linux 未就绪 / BusyBox 缺失 / PRoot 不可用），再看「退出码非 0 且环境未就绪 / 缺 root」，用一行提示说明该做什么，原始 stderr 与 ANSI 输出仍原样保留在下方。控制台在 PTY 无退出码可读时，回溯画面末 40 行寻找失败标记；根权限状态取自 `RootAccess.state.isGranted`，Linux 就绪状态取自终端页已有的 `linuxReady`。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `BrowserRefSelectorTest`（4 例）；全量 `:app:testDebugUnitTest` 无失败。

## 3.10.5 · 2026-12-17

### 新功能

- MCP OAuth 令牌过期不再让整次连接直接失败：当 MCP 服务器拒绝认证（HTTP 401/403/407）且该服务器用的是 OAuth 授权时，自动用 refresh_token 换一次新令牌并重试一次（仍以新令牌镜像回运行时凭据）；静态 Bearer 服务器、没有 refresh_token 或刷新失败时保持原有失败原因与「请检查 Bearer Token」提示，不会把两种原因混在一起。

### 修复

- CI 的 Robolectric 运行包下载重试从 3 次快速重试改为 6 次逐次退避（15/30/60/90/120 秒）：Maven Central 的 429 常持续数分钟，原来的 20 秒间隔会用完后仍然全灭，整条流水线因与代码无关的网络限流判失败。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `McpOAuthRefreshOnAuthFailureTest`（7 例）；全量 `:app:testDebugUnitTest` 无失败。

## 3.10.4 · 2026-12-17

### 新功能

- MCP 远程服务器支持 OAuth 2.1 授权登录：服务器返回 401 时按 RFC 9728/8414 自动发现授权服务器、动态注册客户端（RFC 7591）、以 PKCE（S256）发起授权码流程，回调由 App 内置的 `127.0.0.1` 回环接收器接住，令牌落盘在应用私有目录并可自动刷新。设置页服务器详情新增「OAuth 授权」区块（授权 / 重新授权 / 取消 / 撤销，含到期时间与错误提示），启用后无需再手工粘贴 Bearer 令牌，MCP 请求仍以标准 `Authorization: Bearer` 发送。

### 内部基础（本轮不改变界面行为）

- 长对话上翻滚动决策抽成纯函数：`LOAD_EARLIER` 优先于 `FOLLOW_LATEST`，流式输出期间用户翻到顶部不再被拽回底部；空列表既不加更早历史也不跟底。
- Gemini 原生 `generateContent` 历史投影（工具调用与结果配对、孤儿结果丢弃、缺失结果补错、`thoughtSignature` 透传）已就绪，当前 Interactions 协议路径不受影响。

### 修复

- MCP OAuth 凭据文件名改为文档约定的 `<8 位十六进制>_<安全化服务器 ID>.json`；此前截断的是摘要字节，文件名里出现 16 位哈希。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `McpOAuthFlowTest`（11 例）、`McpOAuthStoreTest`（20 例）、`McpOAuthLoopbackReceiverTest`（10 例）、`McpOAuthPkceTest`（26 例）、`McpOAuthRequestFactoryTest`（5 例）、`HistoryScrollDemandTest`（9 例）、`GeminiHistoryFormatterTest`（10 例）；全量 `:app:testDebugUnitTest` 无失败。

## 3.10.3 · 2026-12-17

### 新功能

- 流式回答下方新增实时用量估算：服务商还没回报 usage 时按已流出字符估算输出 token（`≈N tok`，4 字符 ≈ 1 token，向上取整），计数随输出逐步增长；回合结束拿到真实用量后直接换成精确值，估算行消失。

### 验证

- `:app:compileDebugKotlin` 通过；新增 `ChatUsageEstimateTest`（3 例）通过；全量 `:app:testDebugUnitTest` 无失败。

## 3.10.2 · 2026-12-17

### 修复

- 跨模型切换：运行开始时按目标来源清洗历史消息——Mistral 把 `tool_calls[].id` 与 `tool_call_id` 归一到 9 位字母数字并保持两侧一致，非推理端点丢弃 `reasoning_content` 等回放标记，非 Anthropic 目标丢弃 `thinking`/`signature` 块；Gemini 原生协议自己维护 `thoughtSignature`，不参与清洗。此前换模型后旧历史里的这些字段会原样发给新服务商，严格网关直接 400。

### 验证

- `:app:compileDebugKotlin` 通过；全量 `:app:testDebugUnitTest` 无失败。

## 3.10.1 · 2026-12-17

### 修复

- Mistral 等严格网关：按 `baseUrl` 识别 Mistral 端点后不再发送 `stream_options`，避免兼容网关在流式请求上直接 400；新增 `ProviderSourceTypes.MISTRAL` 常量供后续协议分支使用。

### 验证

- `:app:compileDebugKotlin` 通过；相关 `OpenAiChatCompletionsProviderTest` / `ProviderProtocolCompatTest` 用例通过。

## 3.10.0 · 2026-12-17

本版给浏览器加了语义快照动作，并修掉图片暂存写满磁盘、会话列表批量切换抖动、模型胶囊切换闪烁三处实际问题；同批还落了一批只做基础、暂不改现有行为的移植件。

### 新功能

- 浏览器语义快照：`browser_use` 新增 `snapshot` 动作，把当前页面压成 `[e1]…[eN]` 编号的元素清单，逐条给出角色、名称、文本、是否可见/可点、坐标与所属滚动容器；支持 `viewport`（默认）与 `document` 两种取景、按 `role` 或 `text` 过滤、`offset`/`limit` 分页（默认 120，上限 300）。编号会写回页面 `data-eta-ref` 并缓存在页面全局，后续 `click`/`type` 可直接按编号定位，模型不必猜 CSS selector。

### 修复

- 图片暂存：读取大图时先按分区安全水位算可用写入额度（默认保留 512 MB～1 GB 或分区容量 2%），写盘过程每 1 MB 复查一次，空间跌破水位就中断并报 `IMAGE_INSUFFICIENT_STORAGE`（「设备可用存储空间不足，无法暂存图片」），不再把磁盘写满或在空间充足时误报容量不足。
- 会话列表：纵向内边距从行容器移到文本列，批量模式的勾选框（26 dp）与「更多」按钮（28 dp）进出不再参与行高计算，切换批量模式时整列不再上下抖动。
- 模型胶囊：把「视觉可用态」与「点击门」拆成两个量，写入模型配置期间只忽略点击，不再整颗变成禁用配色，也不会出现弹层刚打开就被收起。
- 工具参数兼容：出网前把只写 `required` 的 `oneOf`/`anyOf` 分支展开成完整对象 schema，并把空串、非对象的工具参数规整为 `{}`；OpenAI 系与 Mistral 等严格网关不再因此直接 400。

### 内部基础

以下为上游 v4.0.2 能力的移植件，本版只落到可编译、有单测的纯逻辑层，尚未接入现有界面与运行链路：

- MCP OAuth 2.1 请求构造：PKCE S256、授权 URL、token/refresh 表单、RFC 7591 动态注册、token 解析与过期判断、终态错误判定。
- 运行中实时用量：token 累计器（含缓存输入、字符估算兜底）与流式历史窗口（锚点不漂移的分页取窗）。
- 终端环境诊断：busybox 缺失、PRoot 不可用、共享挂载失败、环境未就绪与缺 Root 的可读提示。
- 聊天实时观看/接管面板：手机贴输入框上方、≥600 dp 平板走右侧分栏的放置策略与占位/空态组件。

### 验证

- `:app:compileDebugKotlin` 通过；`:app:testDebugUnitTest` 3880 个用例，0 失败、0 错误、72 跳过。

## 3.9.0 · 2026-12-17

本版移植上游 Mangi-11/Eta v4.0.2 的请求体自定义、MCP 工具按需检索、GitHub 技能安装降级、终端跟随与执行通知精简。

### 新功能

- 自定义请求体：服务商详情页与模型编辑弹窗都能追加 JSON 请求体，合并时覆盖同名键；上限 16 KB，`messages`/`system`/`instructions`/`input` 等核心键受保护，开启思考时提示会被 `thinking` 类键覆盖；非法 JSON 实时报错且不覆盖数据库里的既有配置。
- MCP 工具按需检索：单次运行的工具超过 64 个时，模型侧只常驻 `mcp_search_tools` 与 `mcp_call_tool` 两个入口，先按关键词检索再按 `server/tool` 调用，避免一次塞入上百个 schema；工具较少时仍直接暴露原始工具。
- GitHub 技能安装限流降级：API 返回限流时自动回退 Smart HTTP（`info/refs`）解析 ref 与 commit，再直接走 codeload 下载；已经拿到的 commit SHA 不再重复查询 commits API；`ETag`/`tree` 与已下载压缩包做进程内缓存，重复浏览不再重复请求。
- 终端体验：Linux 控制台优先 `/bin/bash`，依次回退 `/usr/bin/bash` 与 `/bin/sh`；输出默认跟底，新增带显隐过渡的「回到底部」按钮，上翻历史时不会被新输出拽回；挂载失败、busybox 缺失、环境未就绪与 PRoot 不可用分别给出可读提示。
- 执行通知精简：通知标题只报当前模型与动作（并发多会话时只报任务数量），不再把本轮提问原文写进通知标题与锁屏可见文本。

### 调整

- 模型编辑器 SavedState 增加自定义请求体槽位，旧快照整体判为不可恢复，不会错位读字段；目录侧元数据（如 `ownedBy`）依旧不进入快照。

### 验证

- `:app:compileDebugKotlin` 通过；`:app:testDebugUnitTest` 3772 个用例，0 失败、0 错误、72 跳过。

## 3.8.0 · 2026-12-16

本版移植 Eta Flat v4.5.0 的文件活动、压缩摘要与工作目录能力（工具归并 76→10 已在上一提交落地）。

### 新功能

- 文件操作摘要卡：`read_file`/`write_file`/`edit_file`/`list_directory`/`glob_files`/`grep_files`/`stat_file` 折叠后直接显示量化徽标（`+N -M` 增删行、行数、命中数、条目数），内联给出文件头尾预览，不必展开工具过程就能判断这次改动是否合理。
- 全量 Diff 检视面板：摘要卡可一键打开底部抽屉查看完整 Diff（自动换行与横向滑动两种视图、可复制正文），纯色背景 / 自定义壁纸 / 透明气泡三种聊天底色都适配。
- 终端失败胶囊：命令非零退出时在工具行显示首条命令与红色「退出 N」，导出 Markdown 时一并输出 Diff 与摘要。
- 上下文压缩摘要抽屉：压缩记录不再只有最后一次，逐次压缩都能回看保留的摘要正文与覆盖轮数，杀进程重启后仍可复查。
- 项目工作目录：新增 Linux 与 Android 双向路径换算（`linuxPathOf` / `androidPathOf` / `isLinuxPrivatePath`），项目编辑器可点选工作区、Android 目录或 Linux 目录并即时预览另一侧的对应路径；项目内「打开终端」直接在新会话里定位到该项目工作目录。
- 后台终端任务通知：脱离界面的终端任务在前台通知里显示运行状态，结束即撤回。
- 虚拟屏任务移交主屏：`move_task_to_main` 把虚拟屏里的应用无重启动交回主屏，移交后的任务不再随虚拟屏销毁被清理。
- 顶部视觉位互斥：新增进程内仲裁器，语音悬浮窗、会话顶栏胶囊与系统流体云通知共用同一视觉位；悬浮窗出现时顶栏胶囊整枚收起、通知不再申请提升为胶囊，窗口 detach 带 token 校验，旧窗口的迟到回调不会误清新窗口占用。上游 v4.5.0 的七条件抑制策略（胶囊/结果卡/灵屏/GUI 控制权/静默任务/已走 GUI 浮层/收尾中）同步移植，锁屏期间一律不露出胶囊。

### 调整

- `explore` 只读子智能体收窄：可查询日程、便签与个人资料，写操作在目录与执行两端同时被拦截。
- 模型上下文窗口：用户显式配置的 `contextWindowOverride` 优先于目录默认窗口，运行时与聊天统计按同一结果计算。
- 执行通知标题带本轮提问摘要（并发多会话时只报数量，避免标题串台）。
- 共享文件夹在 Linux 环境内按 rootfs 内的 `workspace/mounts` 重新挂载，路径映射与终端看到的一致。
- 项目编辑入口并入侧栏项目筛选行：点「新建项目」创建，再次点已选中的项目即进入编辑。

### 修复

- 消息支持长按与菜单重新发送。
- Markdown 导出补齐文件 Diff 与工具摘要，导出件与界面看到的一致。

## 3.7.0 · 2026-12-14

### 新功能

- 项目分组：会话可归入项目并在侧栏按项目浏览；项目编辑器、项目内空状态引导、会话移动到其他项目；数据库 v40（`projects` 表、`conversations.project_id`）。
- 交互式提问 `ask_user_question`：模型运行中发起单选/多选/自由输入问题，聊天卡片作答后同轮继续；已登记核心工具索引。
- 应用图标：8 套图标随设置切换即时生效，另附独立启动图标别名，不影响桌面快捷方式。
- Token 用量台账页：按会话与模型查看输入、输出与缓存命中。
- 自愈医生：内置 `eta-ultra-doctor` 技能与设置入口，按排查矩阵检查权限、模型、工具与本地服务。
- 悬浮胶囊停靠策略：按可用区域自动选择停靠位，减少遮挡与跳变。
- 上下文压缩摘要可回看：点击压缩提示胶囊查看完整摘要。
- 参考来源：正文不再显示 `[[n]](链接)` 角标，改为底部「N 个参考来源」抽屉；复制只复制正文。
- 设备画像进系统提示：自动附带品牌、机型、Android 版本与 SoC。

### 调整

- 彻底移除模型预算与运行限额：删除四项软上限、80% 提醒、超限暂停弹窗、1200 轮绝对轮次上限及设置里的每日 Token 预算；聊天为无限预算，不再因轮次或用量中断。
- 发送回执静默化：已接收、已加入本轮、已转入新一轮、已撤回不再显示；仅保留投递失败与状态待确认的可操作回执，不再出现「移除提示」。
- 自动重试上限由 5 次提高到 8 次。

### 修复

- 补齐内置工具索引中的 `ask_user_question`，修复内置工具索引自检失败。
- 补齐数据库 39→40 迁移清单，修复升级测试的「缺少迁移」失败。

### 验证情况与已知限制

- 自动化与编译验证覆盖项目分组、图标切换、问答、压缩摘要、参考来源解析；桌面图标换装与各 ROM 快捷方式需真机复测。
- Windows 本机 5 例会话分页 Robolectric 测试因时序超时失败，同代码在 Linux CI 通过，属本机环境噪音。
- 参考来源只识别 `[[n]](<url>)` 形式，其他引用样式按正文显示。

## 3.6.1 · 2026-12-13

### 修复

- 本地 MCP 服务「启用服务」开关点了没反应：令牌读写改在独立线程并带 3 秒超时，不再占着设置的锁；打开页面与回前台改为后台恢复，不在主线程同步启动；开关下方显示「启动中 / 运行中（带地址）/ 启动失败（原因 + 重试）」，启动看门狗 8 秒，同一配置连点只启动一次，旧的前台服务回调不会停掉新服务。
- 同一页面的开关保存与服务启停改在应用级协程执行：关掉页面不丢改动；页面里别的协程出错不再连带取消本页其余协程（写测试时复现：可用工具分级计算抛异常会让整页开关失灵）。
- 系统密钥库不可用时给出可见失败与重试，并提供默认关闭、需用户主动开启的「令牌兼容模式」。
- 工具执行器改为首次工具调用时创建。
- 聊天背景「消息材质」现在作用到真实的用户与助手消息（含流式输出）；入口移出折叠的高级选项；选择渐变预设或壁纸不再覆盖材质；未主动选过材质的老用户观感不变。
- 页面拦截无障碍注入触摸时显示提示与次数。

### 新增

- 本地 MCP 服务「服务自检」：七步逐项显示结果与耗时。
- 诊断包新增 `mcp-host.txt`（不含令牌）。

### 验证情况与已知限制

- 无真机：开关在密钥库卡住/出错下的表现、启动超时与重启交错、自检判定、材质解析与真实气泡由自动化测试覆盖；手机上的实际表现、三种材质的实际观感、兼容模式需要复测。
- 真机上开关无反应的直接原因未获真机证实；密钥库变慢与页面协程被连带取消两种原因均已处理。
- 本页有意拦截无障碍注入的触摸，通过无障碍模拟点击的悬浮球、辅助触控工具在该页会点不动。

## 3.6.0 · 2026-12-12

### 新功能

- 本地 MCP 服务（默认关闭）：手机在局域网内开 MCP 服务，电脑上的外部 AI Agent 调用手机工具。配对令牌 32 字节随机、`eta_` 前缀、存 Keystore；空/错令牌一律 401，连续 10 次失败限速。默认只绑 127.0.0.1；打开「局域网」开关后按实际的局域网网卡地址逐个绑定，蜂窝数据与 VPN 网卡不监听，网络切换时自动重新绑定。8 级风险分级，个人数据、验证码/密码、系统改删、终端与文件写入这几类需要在手机通知里确认，30 秒不处理自动拒绝，通知权限没开就直接拒绝执行，确认时可选同一分级 10 分钟内不再确认；「屏幕观察与操作」一档默认关闭，打开后不逐次确认，但仍受应用内已有的高危操作确认保护。支持 2026-07-28 无状态版与 2025-03-26～2025-11-25 会话制两代协议；入口在 MCP 页面，三套语言 66 条文案。
- 主循环预算护栏：轮次 400、模型发起工具调用 300 次、单次运行 15 分钟、累计 30 万 token 四项上限；用到 80% 提醒一次；到上限不直接杀掉，暂停并弹「继续 / 停止」，继续后重新计数、可多次继续；界面显示「第 N 轮 · 模型发起工具调用 N 次」；整次运行另有 1200 轮的绝对上限。模型服务商不返回用量时，token 上限不生效。
- 工具渐进加载：新增「自动」档并设为默认，只常驻 13 个核心工具（ask_user、get_current_context、observe_screen、search_apps、launch_app、open_uri、web_search、fetch_url、read_file、list_directory、read_image、get_plan、update_plan），其余约 100 多个内置工具和 MCP 工具收进可检索目录（只收录本次运行有权使用的工具），模型用新增 `tool_search` 按中文关键词检索后再调用；翻译、总结、纯寒暄这类短句只给最少的只读工具；本地工具描述压成一行；保留 FULL 调试档和 CHAT 纯聊天档。schema 体积目前只有单测断言（≤60000 字节），真实体积待集成测试跑完后实测。
- 灵屏多开按内存分档：≤4GB 最多 1 屏、720×1600、30Hz；4–8GB 最多 3 屏、1080×2400、60Hz；>8GB 最多 6 屏、1440×3168、90Hz；横屏设备默认宽高对调；屏数到上限与可用内存不足分别返回不同的错误；空闲屏默认 5 分钟回收（有屏在用时每分钟检查一次），回收时保留画面尺寸等会话信息供下次开屏沿用，应用内的运行状态不恢复。

### 修复与优化

- 前台服务按启动序号（startId）停止，修复快速开关时 `startForeground` 超时崩溃（执行服务、朗读服务）。
- 运行时服务销毁时清除遗留的「暂停」状态，避免之后屏幕操作一直被挂住。
- 主界面切到后台时清除窗口常亮标志。
- `press_key` 先校验按键名，非法按键名直接报参数错误，不再误报成无障碍未连接。
- 灵屏 5 处资源泄漏修复：进程启动失败留下的孤儿进程、宿主面替换/移除时旧面不释放、SurfaceView 自建的宿主面不释放、TakeoverHostView 残留引用、图标采样位图在异常路径不回收。
- 闹钟工具：不再按厂商白名单丢弃五个闹钟工具；接口不可用时返回明确的不可用结果并回退到本地时钟数据读取；私有库读取不再把异常吞成空表。本仓不存在「删除闹钟误删全部」的问题。闹钟读写接口目前仍是 OPPO/ColorOS 的那一套，其他机型上尚不能实际设置或查询闹钟。
- 设置读取改走内存快照（AgentRuntimeService 里三处阻塞读取）。

### 内部重构

- 无障碍服务拆出节点树收集、滚动启发式、截图捕获三个文件（非空行 2334 → 1423）；会话状态文件拆出纯函数支撑文件（非空行 4281 → 4213，另有 126 行支撑文件，拆分有限）。
- Lint 基线从 655 条降到 213 条，没有达到 200 条以内的目标；PrivateApi、DiscouragedPrivateApi、ExportedContentProvider 三类清零，其中隐藏 API 是逐条语句定点抑制并写明理由，并非去掉了调用；正式包打开了 lint 检查。

### 已知限制 / 未做

- 灵屏多开没有真机压测；MCP 服务没有真机联调（逐网卡绑定、网络切换重绑、并发上限只有单测覆盖）；工具 schema 体积未实测。
- 闹钟没有整体移植 donglihu 的 MIUI AlarmProvider 直读直写通道，闹钟读写目前只在 OPPO/ColorOS 上可用。
- 用户决定不做：浏览器跨会话 Cookie 隔离、平板大屏适配、MCP OAuth 2.1 与连接器目录、OpenClaw 远程消息。
- 暂未做：项目分组与工作目录、子代理同构重构、能力胶囊、备份导入容错、备份体积闸门。

## Eta Flat 功能移植（v4.1.0 + v4.3.0）· 开发工作区 · 2026-12-11

参照征南 Eta Flat（`reference/eta-flat-src`，ZhengNan-dev/eta-flat）把其 v4.1.0 与 v4.3.0 的好功能移植进 Eta Ultra，全部通过本地测试；不代表公开发布或真机验收。

- 崩溃修复：`DiagnosticsPatrol`（诊断巡逻页）运行时被 `CrashReportStore.recordRoute` 记为 `uh0`，退后台时 `onSaveInstanceState` 对其做多态 Kotlinx 序列化崩溃（"Serializer for subclass 'uh0' is not found"）。给 `DiagnosticsPatrol` 加 `@Serializable`，并把路由序列化测试改写成编译期穷尽 `when` 守卫 + `allRoutes()` 全覆盖往返，新增路由漏登记会直接编译失败。
- 图表富块（v4.1.0）：新增 `MarkdownChart` 与 `eta-chart` 三张原生图（`ui/markdown/rich/EtaLineChart/EtaBarChart/EtaDonutChart.kt` + `ChartBlockModels.kt` + `ChartBlockParser.kt`，共约 58 KB）。
- 交互块（v4.1.0）：新增 `MarkdownTaskCard`/`MarkdownInteractiveUi`/`MarkdownDocumentCard` 三块，配 `TaskBlockModels/TaskBlockParser/EtaTaskStatusCard/EtaInteractiveUiCard/EtaDocumentCard/EtaDocumentEditorDialog.kt`（约 71 KB），支持 `eta-task`/`eta-ui`/`eta-doc`。
- Mermaid + 代码高亮（v4.1.0）：新增 `MarkdownMermaid` + `MermaidBlockModels/MermaidBlockParser/Eta…MermaidPreviewCard/MermaidFullscreenDialog.kt`、离线 `CodeSyntaxHighlighter.kt`、`assets/mermaid/mermaid.min.js`（3.5 MB 离线引擎）与 `mermaid_preview.html`。
- 完整视频播放卡（v4.3.0）：`EtaVideoCard.kt` 扩到 66 KB，支持播放控制、进度拖拽、倍速、画质与全屏。
- 插件管理（v4.1.0）：QuickJS-NG 插件底座之上补 UI 接线——新增 `ui/screens/plugins/AgentPluginsScreen/PluginDetailScreen/PluginPanelScreen`、`ui/components/plugin/PluginInstallConfirmCard/PluginViewRenderer`、`ui/state/AgentPluginsStore`、`agent/plugin/tool/PluginManagerToolRuntime`；`AppRoute` 加 `Plugins/PluginDetail/PluginPanel` 三路由，设置页与搜索索引加「插件」入口；运行时 `AgentLocalTools.appendPluginToolSchemas` + `AgentRuntimeRunExecutor` 把插件工具 schema 挂进工具目录、`plugin_*` 走 `PluginToolExecutor`。
- 液态玻璃 + 壁纸（v4.3.0）：接入 `ui/components/chat/shell/ChatBackgroundLayer/ChatBackgroundPresets/ChatBackgroundStorage/ChatShellStyle/FlatChatChrome` 与 `ChatBackgroundSettingsSection`，聊天背景可纯色/渐变/壁纸，`FLAT_MINIMAL` 与 `LIQUID_GLASS` 两种壳风格可切换。
- 划选引用追问：消息动作行加「引用追问」按钮（`Icons.Rounded.FormatQuote`），把该条消息裁成 `>` 块引用经 `AgentInputDrafts.inject` 灌进输入框，用户接着追问。
- 其余既有能力保留：界面缩放 75%–120%、消息时间戳、回车发送、静默更新红点、共存包名。
- 三语文案：新增 `strings_rich_chart/strings_rich_block/strings_mermaid/strings_video/strings_plugins/strings_chat_background` 及 `chat_action_quote_follow_up`，简中/英/繁同步。
- 验证：`:app:testDebugUnitTest` 3553 用例 0 失败（69 跳过为 Robolectric linux-aarch64 平台限制，非覆盖）；`:app:assembleRelease` 带 R8 与裁剪出可安装包。


- 发布摘要、历史原文与未发布草稿分离；生成器只接收精确版本条目，拒绝草稿断言。新增离线 metadata/tag/commit/APK/hash/README 一致性契约。
- 下载面板纠正为父侧转交的 v3.5.6.29 公开身份快照，并保留 v3.5.6.28 历史原文；本轮没有重新联网、下载或公开发布。
- 安装身份、网络诊断与 Android 13+ 能力矩阵的实现和实际验证分别收据，未测设备／远端项目不得算通过。
- 新增默认 dry-run 的限定产物保留计划；实际删除另需显式开关和路径校验。本轮只在临时 fixture 中测删除，项目原物保留。
- English: Version-scoped release notes, captured-input verification and bounded dry-run retention are developed locally. Published baseline and new unshipped changes are recorded separately.

## MCP 地区二级页与办公连接器 · 开发工作区 · 2026-11-28

- 主页将发现目录收为「国内连接器／国外连接器／自定义 MCP」三个入口，点击地区进入独立二级页；国外范围不再混入国内服务。
- 二级页按场景筛选、搜索名称或用途；筛选和搜索只影响当前地区，空结果可清除筛选，右上角自定义入口始终可达。
- 发现服务和已配置服务器均为独立列表项；二级页采用紧凑顶栏与页面已有的底部导航栏安全区，避免将整个目录挤在一个主页内。
- 新增 WPS 365 多维表格（用户 Bearer 令牌）、来也 ADP 文档解析（独立 key 密钥栏）和 PaddleOCR（用户部署的 HTTP 地址），目录合计 34 项。
- 飞书原条目更新为云文档专属 HTTP 地址，明确内测、重新授权与迁移提示；保留原 id，不改已有服务器配置。WPS 只描述多维表格，PaddleOCR 不虚构公共端点。
- 增加地区互斥、场景与搜索组合、一级入口触摸、空搜索自定义入口、小屏／大字号底部配置按钮回归；关键用例加入严格报告门禁。实际执行结果另记本轮验收文档，本节不代表公开发布或真实账号实连。

## 玻璃设置页与教程清理 · 开发工作区 · 2026-11-27

- 共用设置页骨架接入独立玻璃背景，统一卡片、分组、搜索和返回控件；材质只作用于设置页，聊天等共用组件在作用域外保持原行为。
- 模糊关闭或运行时着色器不可用时使用高对比降级表面；保留 Monet 主色，补齐开关无障碍角色、单次点击回调、禁用态及 200% 字号下的双向布局回归。
- 移除首次打开时的新手教程、设置页开关与重播入口、手势教练、锚点和专用偏好字段；旧备份中的教程字段被忽略，有效模型、外观、备份与记忆设置继续保留。
- 修复新增高德／百度连接在密钥框为空时丢失查询鉴权类型的问题；新增与详情修改共用鉴权规则，空查询密钥在联网前报错，URL 内联密钥不再替代独立输入，真实 HTTP／数据库回归覆盖后续换钥。
- 将本轮不完整的英文／繁体译文保留为待启用资源，生产包继续使用既有完整简体中文配置；保持 Lint 缺译检查和既有基线。
- 增加教程退休回归，并将玻璃控件、查询鉴权、刷新并发、连接器草稿和发现关键场景纳入严格报告门禁。酷安与公开分支研究见 `docs/COOLAPK_ETA_COMPARISON_2026-11-27.md`，本地验收见 `docs/MCP_ECOSYSTEM_2026-11-27.md`；均不代表公开发布或真机验收。

## 国内连接器发现与 MCP 一致性 · 开发工作区 · 2026-11-26—27

- MCP 主页增加「发现连接器」，默认国内常用，可搜索并切换全部服务；按搜索阅读、地图出行、沟通等场景展示用途、配置条件、品牌标识和官方指南，自定义入口常驻。
- 新增高德地图、百度地图、博查搜索、秘塔搜索、智谱联网搜索与网页读取、阿里百炼联网搜索和 MCP 广场，共 8 项国内配置。固定端点有官方资料依据，广场需复制具体服务的 HTTP 地址；GLM Coding Plan、API Key 与额度前提分别说明。
- 高德 key、百度 ak 使用单独的密钥栏和现有加密存储，运行时才注入查询参数，保存的地址不嵌密钥；同源跳转按当前鉴权重建，跨源跳转停止。
- QQ 机器人、微信公众号、企业微信、钉钉和飞书仍明确标注网关前提；此次未将未核实的生图、邮箱或网盘服务宣传为已接入。
- MCP 工具目录改为完整校验后应用：分页游标循环、超过 8 页或 128 个工具、重复工具名、无效条目或 schema 都明确报错，保留原有目录与勾选，避免把截断结果误当作工具移除。
- 分页游标按不透明字符串原样传递，支持空字符串游标与工具数量恰好到上限后返回的空末页；多页缓存采用最短 TTL。
- 刷新结果只提交目录元数据，原子合并最新工具勾选并保留服务器启停与配置；端点、协议或认证已变更时丢弃旧结果，延迟确认空目录同样验权。
- 切换到不同连接器模板时清空旧 Token 并采用新模板默认值；重选同一模板保留用户已编辑的名称、地址和凭据，成功添加后重置草稿。
- 新增目录完整性、刷新并发与模板草稿回归，关键用例纳入发布报告门禁。本节描述本地开发改动，公开下载版本仍以已发布元数据为准。

## 提示词入口统一 · 2026-11-26

- 移除「按模型请求提示词」（模型级 Hook）：该功能与全局「提示词与工具边界」都会写入 system 段，位置重叠、语义重复，且模型级靠后反而隐性盖过全局设置。现由全局设置成为唯一提示词入口，行为可预期。
- 数据库 schema 35 → 36：删除 `provider_models.request_hook_json` 列，旧数据直接丢弃；跨版本升级链已补齐并加测试。
- 全局「提示词与工具边界」增强：
  - 新增「当前生效范围」概览，把提示词 token 估算、追加/替换语义、工具白名单实际影响换算成可读说明。
  - 工具白名单为空时在工具选择区顶部直接告警（此前只在冲突列表里，容易漏看），并标红已选数量。
- 补齐工具边界可用性：白名单全选/清空当前列表、工具搜索过滤（含结果计数与空态）、已选 N/共 M 进度条、按功能/权限/字母三种分组。
- 同步清理三语言资源中已无引用的 13 个 `provider_model_hook_*` 字符串键。

## 上游拦截识别与生态加固 · 2026-11-25

- 修复「上游按内容策略拦截却显示为参数无效」：`request_filtered`、`content_filter`、`content_policy` 等标记现在单独归类为 `PROVIDER_CONTENT_FILTERED`，明确告知不是配置错误、重试无效，并给出精简消息、关闭请求 Hook、新建会话三条可操作建议。
- 400 错误的诊断回显加严：只有显式请求诊断且上游字段是短标识符形态时才展示，含 key/secret/token/password/credential/auth/bearer 等敏感词的取值一律不回显，避免把密钥原样带给用户。
- MCP 调用链路修复三处真实缺陷：缓存过期的服务器不再从工具目录整体消失（失败降级为已持久化配置）；`load()` 加互斥避免并发重复握手与状态覆盖；同一服务器的并发工具调用按 server 串行化，不再抛「正在执行其他请求」。
- MCP 工具参数不再能污染受保护请求头：authorization、mcp-session-id、mcp-method、content-type 等命中即跳过。
- 技能运行时修复索引一致性：缓存带目录与注册表指纹，跨进程/跨实例的安装与禁用立即可见；恢复日志改为两阶段解析，单个事务损坏只隔离争议技能，不再让整个技能系统不可用；内置技能重装不再覆盖用户的禁用选择。
- 技能资源读取新增 Windows 盘符前缀拦截与 NOFOLLOW_LINKS 打开，堵住符号链接 TOCTOU；新增扫描条目预算，避免宽目录扫盘放大。
- 连接器新增地址格式校验（https 强制、拒绝 userinfo 与 fragment、内网 http 放行但提示风险）与 23 个模板的凭据获取指引。
- 技能安装面板补齐进度指示、结果路径、冲突提示、候选过滤与上次仓库记忆。

## 技能入口打通、连接器扩充与隐私修复 · 2026-11-25

- 修复技能页「插件来源」是死 UI：此前点来源只复制一串仓库地址，用户无法真正安装。现在点任意来源直接打开安装面板，可「列出可用 Skill」（真实读取仓库 tree 并显示 commit）、勾选候选、一键安装（固定 commit 下载校验后写入），失败显示后端真实错误码；自定义仓库走同一入口。
- 修复自定义仓库输入无反应：新增仓库输入框与列出/安装/关闭按钮，状态与错误都有可见反馈。
- 连接器从 12 个扩到 23 个：新增即时通讯（QQ、微信、企业微信、钉钉、Telegram、Discord）与办公文档（Google Drive、OneDrive、Word、Excel、PDF）两类；全部如实标注前置条件，端点留空由用户自填。
- 连接器图标改为品牌色圆角方块 + 短标识，每个服务有独立品牌色，可一眼区分（GH/GL、PG/SB 等易混项也分得开）。
- 移除星驰相关全部内容：客户端兼容预设、补齐兼容配置入口、专用字符串资源、实现与测试、门禁用例、文档章节与元数据描述。
- 修复隐私泄漏：天气「更换常用地点」输入框占位符原为真实住址，改为通用提示「输入城市或区县名称」。

## 审查缺陷修复 · 2026-11-25

- 修复 MCP 的 JSON-RPC 协议错误被降级成「未知失败」：`classifyFailure` 补上 `McpJsonRpcException` 分支，`-32601` 等方法/协议错误现在正确归类为协议不兼容，工具层返回 `MCP_PROTOCOL_INCOMPATIBLE` 而不是笼统的 `MCP_CALL_FAILED`。
- 修复小写 `skill.md` 技能无法更新的问题：`SkillAuthoringService` 改用 `SkillFileNames.find` 统一大小写不敏感规则定位正文，嵌套技能判定也改用 `isSkillFileName`，不再硬编码 `SKILL.md`。
- 补两条回归：JSON-RPC 错误分类、小写技能正文更新。

## 生态连接加固 · 2026-11-25

- MCP 客户端：协议版本协商改为按服务端返回版本原样采用，未知旧版本不再被误判为现代协议；AUTO 模式在服务端返回不可解析载荷时回退 legacy，且仅限兼容性失败，资源超限仍原样上报。
- SSE 解析改为完整状态机：支持 keep-alive 注释行、event/id/retry 字段、多行 data、跨 chunk 与 UTF-8 切断重组、网关丢失 Content-Type 时按正文嗅探。
- 新增传输失败分类（网络不可达/超时/TLS/认证/端点不存在/限流/协议不兼容/不安全重定向/服务端错误/响应畸形），工具执行返回对应错误码，设置页与模型都能得到准确提示。
- 新增 120 秒整体调用超时，修复纯 keep-alive 流可永久阻塞的问题；重定向只跟随同源 307/308，跨源拒绝以免 Bearer Token 被转发。
- 技能识别统一为大小写不敏感的 `SKILL.md` 规则，安装、GitHub 发现、索引、加载四处一致；同一目录多写法只算一个候选，BOM 与 `----` 误判修复，符号链接拒绝更严。
- 技能安装错误提示可操作化：区分文件/目录冲突、仅大小写或 Unicode 差异的重复条目、GitHub 限流与仓库/ref 不存在。
- 连接器界面按分类分组并加徽标，空端点模板明确提示需自填实例地址；插件来源可点击复制仓库地址，不再是死 UI。
- 门禁扩到 57 个必过套件、78 个关键用例，新增 MCP 传输、连接器目录、插件目录与技能链路回归。

## 插件生态扩展 · 2026-11-24

- 内置技能从 3 个扩到 5 个：新增「连接器配置」（安全接入第三方服务）与「Android 自动化」（设备 UI 操作规范）；修正技能安装器条目的乱码描述。
- 技能页新增「插件来源」区块：OpenAI Skills 官方目录、Anthropic Skills、Eta 内置技能、自定义 GitHub 仓库，安装仍走既有「检查 → 固定 commit → 下载 → 校验」流程。
- 新增插件目录与内置清单一致性回归，校验每个技能都有实际 SKILL.md。

## 品牌焕新与生态连接器 · 2026-11-24

- 启动图标换成几何蓝环标记（外环收拢 + 内环反向 + 中心点），与开屏动画同源；底色改深色，蓝色线条对比更清晰。
- 系统启动画面图标同步替换为新标记的收拢动画，去掉旧图标；深浅主题统一品牌底色 `#0E1116`，启动不再闪白。
- MCP 新增「生态连接器」目录：Notion、Linear、GitHub、GitLab、Sentry、PostgreSQL、Supabase、Slack、飞书、Zapier、n8n 与自定义 MCP，共 12 个模板，按分类展示。
- 新增连接时点选模板即自动填入名称与端点，并显示该服务的可用条件说明；密钥仍由用户自行填写，不内置任何凭据。

## 开屏动画 · 2026-11-24

- 冷启动新增简约品牌开屏：细环收拢、中心点淡入、`ETA ULTRA` 字距收紧、细线生长，随后整体淡出，全程约 1 秒。
- 只在冷启动播放一次；主题切换等重建不重复。跟随主题取色，深色模式不闪白；不阻塞任何初始化。

## 诊断包自动导出可靠性 · 2026-11-23

- 修复固定共享目录不可写时自动导出反复失败：现在优先写「诊断包备份/自动」，不可写回退到应用私有 `files/diagnostics-auto`，自检页显示实际目录。
- 修复失败后按一分钟不断重试的问题：成功按周推进，失败按周退避；行为核查把成功与失败分开统计，避免误读为「每周导出失败很多次」。

## 按模型请求提示词 Hook · 开发版 · 2026-11-21

- 模型编辑器增加默认关闭、按模型独立保存的请求 Hook：System、User 或双通道，可编辑正文和套用原创研究模板；远端目录同步保留用户策略，数据库升级保留既有模型和会话。
- 四种 HTTP 协议在请求侧副本上注入，保留多模态内容与原生工具签名，不写回聊天历史；技术错误重试复用同一份投影，已知窗口与历史裁剪计入 Hook 开销。
- 普通聊天、工具续轮和模型对比使用对应模型策略；摘要、语音转写修正、角色回复改写及自动复盘保留专用请求。借用小布仅支持 User 通道。
- 请求快照展示通道、配置哈希与估计开销，Hook 正文不进入快照复制或导出；是否完成任务按实际模型回复与工具结果判断。
- 本轮另修复三项边界：多服务商配置同名 API 模型时授权按本地条目精确绑定，不再按服务商排序误取；模型编辑弹窗的未保存草稿在 Activity 重建后完整恢复并按条目隔离；子代理显式选中的模型在配置重读时失效不再静默回落主模型。数据库测试与 EtaApp 后台启动的 eta.db 访问完成生命周期隔离，技能恢复八例原断言全部保留。
- 本地验收：2,517 项测试，0 失败、0 错误、71 项宿主平台跳过（2,446 项实际通过）；47 个必过套件与 72 个关键场景无跳过通过，Lint、Debug 与原证书签名 Release 预览构建通过。预览版本 `3.5.6.15+model-hook`；已核对天气、功能移除、Hook 打包、ARM64 与非调试标记。真机交互和远端模型开关对照尚待实测。
- English: Opt-in per-model request hooks support System/User/Both across all four HTTP protocols, preserve canonical history and multimodal/tool state, and expose request configuration evidence separately from model outcomes.

## 实验逆向分析模块 · 2026-11-21

- APK 分析档案 revision 2 新增结构化 eta-reverse 命令和可手动导入的 Skill，复用已校验的官方 JADX 1.5.6 与 JDK25，无 Python/Node 新依赖，也不把引擎 JAR 打进 APK。
- 固定 CLI/headless 类入口，独立输入快照、工作区、进程/输出预算、工具配置缓存和原子报告；记录输入、引擎、退出码和工件身份，失败不报成功。
- 安装验证后发布标记；取消或验证失败恢复旧工具与标记，兼容旧 revision 1 和已知历史链接，保留第三方自定义命令。
- 可选 Skill 不新增默认启用的全局角色或权限。天气与已移除五项功能的边界保持。
- 宿主 11 项合成契约及真实自建 APK/JADX 反编译均过；Android ARM64 真机执行仍按实际设备报告。
- English: Optional structured APK inspection/decompilation workflow with real evidence, explicit engine entry, bounded owned execution and rollback-aware installation; existing weather/permission behavior remains.

## 功能精简、天气保留 · 2026-11-21

- 完整移除本地备忘、通知栏快捷指令、文档知识库、NFC 任务及自动化规则试跑的入口、专属执行器、系统组件和资源。
- 天气预报、定位解析、常用地点、天气设置、缓存刷新与桌面组件继续保留；组件拥有独立设置入口。普通聊天分享、附件、长期记忆、复盘及非 NFC 自动任务保留。
- 升级／恢复清理精确 NFC 旧任务和排队记录，阻断旧备忘／磁贴偏好及文档库快照回流；不批量释放与普通附件共享的 SAF 权限、不删除外部原文。
- 以移除后行为、天气保留、旧任务清理、三阶段全量备份过滤及历史敏感工具脱敏回归替换已移除功能的正向用例；屏幕观察合约六项保留并迁到明确的测试类。
- English: Remove local memos, command tiles, the document library, NFC tasks and dry runs. Preserve all weather features through a dedicated widget-settings Activity, plus ordinary attachments, memory and non-NFC scheduling. Legacy feature snapshots cannot revive removed features through full restore; old tool history remains redacted.

## 星驰多客户端兼容预设 · 2026-11-21

- 精确星驰 HTTPS/API Key 连接新增 OpenCode、WorkBuddy、Codex、DeepSeek Harness 手动预设；按已保存请求头识别与恢复，旧 OpenCode 和未知自定义值继续支持，无数据库结构变更。
- 显式切换仅替换并去重 User-Agent，保留凭据、其他请求头及协议选择；原“补齐”继续设置根路径 /v1 与 Responses，并保护非空自定义标识，其他服务商默认不变。
- 四个精确 ETA 兼容串于 2026-11-20 12:14–12:26（UTC+8）通过真实文本/SSE、固定函数与结果回放；默认 Eta 和三个无版本候选被拒，一次 WorkBuddy 上游流失败单独保留，单次复测后成功。
- 新增四预设选择/切换/去重/实体 JSON 往返/主机隔离和参数化线协议回归。WorkBuddy/DSH 版本是实测兼容候选，不声明原生客户端等价或官方当前版本。
- 2026-11-21 00:23–00:25（UTC+8）四项交付复验全部完成目录、流式文本、函数与工具结果闭环；全量重新执行 2,450 项，0 失败、70 项平台跳过，Lint 和 Debug 构建通过。新增真实 Repository 保存／数据库重开／同主机不同连接隔离回归，并纳入发布必过用例。
- English: Manual per-connection presets for OpenCode, WorkBuddy, Codex and DeepSeek Harness; explicit switches deduplicate only User-Agent, while initial completion preserves custom identities. Four exact ETA HTTP configurations passed live SSE/function/replay checks; a WorkBuddy stream failure remains recorded. All four passed another live delivery round trip on November 21. The fresh local 2,450-test run had zero failures and 70 platform skips; Lint and Debug assembly passed. Native-client binaries and Android device lifecycle checks remain outside this evidence.

## 星驰兼容补丁 · 2026-11-20

- 新增精确主机/API Key 范围内、由用户显式应用的兼容模板；保持自定义标识和凭据，其他连接不变。
- 分离客户端标识拒绝与 Key 未分组错误，目录/对话/流内一致处理，不自动轮换标识或重试权限拒绝。
- 新增目录 HTTP、首增量流式、函数调用结果回放和拒绝分类回归，覆盖完整模板落库/请求头链路。
- 发布时旧测试 Key 未分组；2026-11-20 复测新 Key 后，已验证真实流式回答和函数调用/结果回传均成功，默认客户端标识的拒绝可由现有兼容模板解决；详见专项说明。

## 3.5.6 · 2026-11-19

- **自己的消息也能复制**：回复生成中仍可复制用户气泡正文；编辑、删除、分支继续遵守运行期限制。复制使用气泡实际显示的文字，跳过内部注入块。
- **复盘卡可保存、可跳过**：候选绑定原会话和唯一 token，批准在本地原子写入，重试避免重复；丢弃或跳过直接终结，不启动模型或续跑旧任务。返回前台会清理过期内容。
- **通知栏原地反馈**：在「工具与扩展 → 通知栏快捷指令」配置 1–4 条单一指令与顺序；展开面板时主标签显示结果，副标题显示下一条，结果短时保留。支持在系统组件选择器添加缓存天气与待办备忘组件。
- **本地备忘收件箱**：分享纯文字或链接先预览，可存本机或放入聊天草稿；支持完成、恢复、删除和桌面勾选。原备忘自动迁移，最多保留最近 50 条、每条 8000 字，超长明确提示。
- **同会话模型对比与采样**：会话选项可选至多三个模型并排查看，独立显示流式结果与失败，支持取消、复制和采纳；对比关闭工具执行。采样按会话保存、重置并传入请求，供应商不支持的参数明确展示。额外模型会增加供应商调用费用。
- **持久文档知识库**：管理页可建库、导入 UTF-8 文件或文字、绑定当前会话、固定来源和删除；模型仅检索本会话已选资料。回答引用包含真实版本与行号，点击后重新验权打开原文。采用本地关键词检索，未声称向量语义检索。
- **真实 NFC 与规则试跑**：NFC 通过前台主动读卡绑定精确标签，系统分发只打开提示页；未承诺锁屏后台自动触发。规则编辑页逐条件解释 true/false/unknown，试跑只读取状态；保存和执行分开。
- **定位与运行证据一致**：屏幕定位匹配最新 UI 节点文字与描述，缺树明确报告；未集成视觉 OCR/OmniParser。节点变化只表示观察证据，不能直接等同任务成功。已用灵屏的运行在撤权后停止，不将旧坐标投到主屏。
- 保持旧版设置渐变主标、图标与分类；保留默认不截屏，Token 统计、运行详情、本地大模型中心、捐赠继续移除；本轮未增加日落提醒。界面沿用现有简体中文配置。



## 3.5.5 · 2026-11-19

- **设置页视觉恢复**：按反馈把设置页恢复为上一版品牌造型——顶部大渐变 Eta Ultra 主标、渐变分组竖条、图标渐变底与原配色；只保留用户满意的「设置分类」导航。紫色主题层已移除，其余功能不变。
- **第二批开源调研与基础接口**（原记录曾把部分骨架记为完整能力；本轮接线及验收见 3.5.6）：参考 UI-TARS/OmniParser、Mem0/Graphiti/Cognee、Home Assistant/openHAB/SUSI/Mycroft、Cherry Studio/ChatterUI/AnythingLLM 等 16 个项目，新增——
  - GUI Agent：动作后目标级进度 `goal_progress`、a11y 空树视觉提示 `visual_hint` + `locate_on_screen`、GUI 轨迹回归基准、观察/执行 Provider 接口化。
  - 记忆：多信号打分检索（分词＋词频＋标题/实体加权）、事实有效期与过期提示、会话经验蒸馏（走审批且排除敏感输出）、记忆召回可检视面板。
  - 系统入口：通知栏快捷 tile 直触发本地意图（严格匹配＋危险动作白名单）、NFC 触碰触发任务规则（tagId 精确匹配）、Skill 评分反馈闭环（本地 Room）、配置分层覆盖基础设施。
  - 模型与知识：同会话多模型并排对比（≤3 路）、会话级采样参数覆盖、文档知识库 KB（轻量倒排索引，复用附件权限并纳入敏感工具策略）。
- 调研清单与逐条边界见 [第二批调研](docs/GITHUB_RESEARCH_ROUND2_2026-11-18.md)；所有新工具原始参数/结果均按既有敏感策略排除出持久会话。

## 3.5.4 · 2026-11-19

- **天气提速**：新增 UAPI 国内天气源，一次请求同时返回行政区与多日预报；国内地名直达区县，常用路径实测约 0.1–0.3 秒返回，不再依赖境外接口的首字节延迟。同一行政区 10 分钟内复用内存缓存，重复追问不再联网。
- **播报直取要害**：天气结果不再罗列字段，改成「今天/明天＋地点＋天气＋气温」一句话，末尾只在有依据时补一句建议（带伞、保暖、防暑、温差）。未知天气词不会被说成晴天或雨天，缺温度就省略，不编造降水概率。
- **位置保持真实**：UAPI 不传经纬度（官方无此参数，实测会被忽略并回退 IP 城市）。当前位置仍取真实定位，再用系统地名服务解析行政区；坐标永远来自设备观测，未知就保持未知，不写 `0,0` 冒充定位结果。地名解析失败时按坐标走 Open-Meteo，不会用出口 IP 猜城市。
- **缺数据明确失败**：预报缺失返回「暂未提供每日预报」而不是拼出当天天气；行政区不匹配、超时、限流、拒绝访问分别给出可读文案。
- **默认不截屏**：普通唤醒不再向系统申请应用内容与截图（`showFlags = 0`，并持续压制系统默认采集）。只有用户在胶囊里点「看屏幕」才发起一次显式采集，采集许可一次性、5 秒内有效，迟到的系统截图会被回收；关闭开关会立即关闭编码器并撤销待处理许可。发往模型前再校验一次开关与采集归属。
- **附件修复**：文件夹改为按授权树导入应用私有工作区（最多 256 个文件、合计 128 MiB、深度 8 层，拒绝路径穿越/重复标识/同名覆盖，失败整目录清理）；图片、文件、压缩包在回调时立即申请持久读权限；任务运行中带附件发送不再走纯文本插话通道，避免附件被静默丢弃。
- **删除 Token 用量统计**：设置入口、聊天输入栏入口、用量面板、记录器、导出器、自检与备份统计、数据库实体与 DAO 全部移除；数据库升级 32 → 33 显式 `DROP TABLE token_usage_records`，会话、消息、上下文压缩所需数据不受影响。
- **删除聊天「运行详情」**：移除弹层、入口行、胶囊运行卡、500 ms 计时与投影状态机；保留工具过程行、审批、任务计划工具与会话恢复。
- **设置页紫色改版**：葡萄紫/薰衣草调色仅在设置家族生效（其它页面继续跟随主题与纯黑），全部设置图标改为线条风格并统一 36 dp 底座，行高 68 dp、分隔线缩进对齐、分组标题带序号与说明；新增横向分组导航（全部/九组），搜索始终跨组命中，分类只改变可见范围。

## 3.5.3 · 2026-11-18

- 天气按需主动定位：不再只读系统历史缓存，改为单次有界请求（20 秒上限，融合/网络/GPS 择优，结束即取消），走到哪问到哪就按当前位置出预报；过期或越界坐标一律拒绝。
- 区县乡镇可查：细粒度地名改用 OpenStreetMap 数据源补充，市级以上仍走 Open-Meteo；严格校验省市区县镇各级父级，避免同名乡镇错配；仍找不到就明说，不用上级行政中心顶替。
- 天气错误可区分：超时、DNS、TLS、连接失败、限流（带重试秒数）、访问被拒、响应异常各有文案，不再一律显示「联网失败」。
- 设置页选点与聊天查天气合并为同一份常用地点，升级自动迁移；新增手动经纬度入口；「手动刷新」改为先取当前位置再请求预报。
- 小米 HyperOS 快捷动作在会话启动失败时补一次有界后台默认助理修复（20 秒内最多一次），改善重启后长按电源键无响应；仍不启动 Activity、不改前台应用、不动用户其他无障碍服务、不禁用厂商助手。
- 新增天气解析与定位请求回归测试；集中回归与 Lint 无错误。外部工单的评审与修正见 [天气与助理修复说明](docs/WEATHER_AND_ASSISTANT_FIX_2026-11-18.md)。

## 3.5.2 · 2026-11-17

- 全量 UI 品牌化大改：新增 EtaDesign 品牌视觉（靛蓝→紫→品红电光渐变、发光、玻璃层），设置页品牌 Hero 横幅、渐变图标底与分组竖条、顶栏品牌星核与渐变分隔线；聊天空状态换成立体品牌星核英雄区、用户气泡渐变水洗、头像渐变环、建议卡渐变描边与按压动效；语音胶囊改为电光流动渐变描边、品牌渐变波形与发光 sparkle，强调色与拖拽把手统一品牌化。
- 修复语音胶囊聚焦时背景透明导致文字看不清的问题：内容区与输入栏恢复全不透明高对比底色，仅装饰元素跟随主题主色。
- 保留全部交互与状态逻辑不变，所有新动效统一走 EtaDesign.Motion。
- 参考 GitHub agent/ai 项目（agent-zero、langgraph、crewAI、lobehub、google-ai-edge/gallery 等）完成新功能调研；结构化记忆、断点续跑、定时自动化等底层能力已在现有 Memory/Runtime/Scheduler 中实现，本版不做重复造轮子。

## 3.5.1 · 2026-11-17

- 中文 Vosk 模型改为按需下载，APK 启用 DEX 压缩；系统识别、Vosk 后备、连续语音及全部 3.5 胶囊、工具、任务能力继续保留。
- 系统识别直接使用；Vosk、后备与连续语音首次联网下载约 44 MB 中文模型，准备后离线复用，已有私有就绪模型直接复用。
- 固定官方 HTTPS 模型源，下载进度与取消、私有暂存、完整大小／SHA-256 校验、文件白名单解压与原子发布；失败或取消清理本次暂存，保留既有音频取消和页面范围。
- 基础版本／versionCode 为 `3.5.1`／`2026111706`，CI 使用 `3.5.1.<run_number>` 和 `2026111706 + run_number`。3.5.0.4 APK 基线为 59,536,691 字节；3.5.1 本地同证书签名 APK 实测 11,184,675 字节（约 10.7 MB），缩小约 81%，模型展开后仍占约 68 MB 私有存储，运行内存另行实测。
- 设置页新增「天气预报」独立入口：常用地点精确到区县乡镇坐标、可开启「询问天气使用当前位置」、展示坐标与更新时间；地点搜索按省市区县乡镇层级过滤，不猜地名。
- 新增生活便利本地快捷指令：手电筒、音量调节、响铃模式、打开 App、导航、电量与存储；第二批补充播放控制、勿扰、系统面板、闹钟查询、记事备忘与计算历史。均为严格整句匹配、零模型调用，危险动作只拉起系统界面由用户确认。
- 移除应用经验卡功能及其工具、界面与持久化；「设置闹钟」缺时间时改为本地追问补全，不再进入模型思考。
- 全量 UI 改版：建立 EtaDesign 统一设计 token（圆角／间距／动效／尺寸），卡片、偏好项、设置搜索栏、语音胶囊、空状态与建议卡统一接入；语音胶囊强调色跟随系统主题主色，动效与圆角收敛到统一梯度；设置页搜索索引拆分为独立模块。
- 更新中文说明与语音资源文案；模型来源和校验值见 [语音配置](docs/VOICE.md)，本轮详情见 [发布说明](RELEASE_NOTES.md)。

## 3.5.0 · 2026-11-17

- 透明底部胶囊替换全屏渐变；系统助理会话直接唤醒，移除 Eta 的 Activity 中转与回退。
- 免费 AUTO／系统识别与内置中文 Vosk 回退，系统离线音色优先，显式连续对话、AEC／耳机约束插话、实际字幕与语音时间线。
- 时间／日期／计算／今日日程／天气结果卡与系统闹钟／计时器确认交接，聊天及胶囊均支持确定性本地分流。
- 有界运行详情、每次请求尝试与已观测耗时、步骤计划、应用版本经验卡、持久化恢复与原会话单次审批投递。
- 屏幕快照来源／预览／刷新；LLM服务商置顶、低内存呈现与启动配置；本地大模型中心及 LiteRT 移除，捐赠页面保持删除。
- 更新中文说明、第三方声明与验证记录。完整说明见 [RELEASE_NOTES](RELEASE_NOTES.md)，执行结果见 [验证记录](docs/ASSISTANT_VALIDATION_2026-11-17.md)。
- 3.5.1：Vosk 中文模型改为按需下载、DEX 压缩；同证书签名包从 59.5 MB 降至 10.7 MB，应用经验卡功能移除，新增天气设置与更多生活快捷指令。

## 3.4.1.2 · 2026-11-16

删除支持与捐赠页面、专用支付入口和资源；发布本仓库持续证书签名的正式 APK 并同步下载说明。
