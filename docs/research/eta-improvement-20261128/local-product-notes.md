# Eta Ultra 本地产品核对与后续工单（只读研究）

- 核对日期：2026-11-28；仓库 `C:\Users\Administrator\Desktop\Eta-por-main\Eta-por-main`，分支 `main`，HEAD `aea88cc`，研究开始时 `git status --short` 为空。
- 本文只研究当前工作树；产品代码、提交、推送、凭据均未操作。已读 [AGENTS.md](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/AGENTS.md>) 与 [FORK_STATE.md](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/docs/FORK_STATE.md>)。技能目录以安全测试为主；普通源码产品核对使用 `read/glob/grep`，未开展安全测试或二进制分析。
- 外部 GitHub、酷安、竞品来源由父会话汇总。下列是本地源代码证据与建议，不把上游 issue 当成本地复现。未执行构建、测试或真机操作；既有 320×568 / 字体 200% Robolectric 与 MotionEvent 结果沿用任务输入，不扩写为真机结论。
- 已有基线：设置搜索与分组、国内/国外/自定义 MCP 模板、保存前发现、失败保留旧工具、虚拟屏及全屏接管、IME 桥、队列与运行中 steering、按会话进度通知、长期记忆预算与召回、模型选择性导入、功能自检和诊断包。工单均在这些能力上细化。

## 01　设置搜索细化到条目落点与返回恢复　P1

**证据/现状：** [SettingsSearchIndex.kt:9](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/settings/SettingsSearchIndex.kt:9>) 明确按 section 建索引；[SettingsScreen.kt:280](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/SettingsScreen.kt:280>) 已有搜索、分类和动态模型名称词条，查询用 `remember`，分类用 `rememberSaveable`；[SettingsSections.kt:20](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/SettingsSections.kt:20>) 以整段 query 的 `contains` 过滤分组，[SettingsSections.kt:44](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/SettingsSections.kt:44>) 渲染整个命中分组。

**建议：** 增加设置条目 ID、别名、路径与具体导航落点；多词匹配；从子页返回恢复查询、分类及位置。保留现有分组作为浏览入口。

**验收：**
1. 搜索“键盘 灵屏”“MCP token”“上下文 预算”能给出具体设置条目及所在路径。
2. 点击结果直接到对应子页或定位条目；返回后查询与滚动位置恢复。
3. 旋转与 Activity 重建后搜索状态恢复；无结果时提供清空查询操作。
4. 中/英/繁体名称与用户模型名称参与检索；320×568、字体 200% 下结果和返回动作可达。

## 02　MCP 分阶段连接测试与带时间的健康记录　P1

**证据/现状：** [McpServersScreen.kt:455](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/screens/mcp/McpServersScreen.kt:455>) 已先 `discover` 成功再保存，零工具也有明确提示；[McpServersScreen.kt:660](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/screens/mcp/McpServersScreen.kt:660>) 的刷新说明为页面 `remember` 状态，失败保留原目录与启用选择；[McpServersScreen.kt:740](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/screens/mcp/McpServersScreen.kt:740>) 展示实际协议和旧 SSE 回退。已有配置向导与端点提示，见 [McpServersScreen.kt:312](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/screens/mcp/McpServersScreen.kt:312>)。

**建议：** 将现有发现流程拆出可观察测试阶段：端点、认证、initialize、tools/list；记录最后成功/失败时间、耗时、错误阶段和目录是否过期；提供独立“测试连接”动作，测试本身保留目录。

**验收：**
1. 401/403、超时、协议不匹配、成功零工具分别给出阶段与可操作提示。
2. 测试展示开始/取消/结束和耗时；退出再进仍见最近结果与时间。
3. 失败保留旧工具与开关；修改连接后旧健康结果标为过期；显式刷新才替换目录。
4. 诊断展示去除 token/认证头；可复制脱敏摘要；320×568、字体 200% 下动作可达。

## 03　浮窗位置改为可用区域内的边侧/比例锚点　P1

**证据/现状：** 当前普通小窗支持拖动、双击换档、长按接管；[VirtualScreenFloatWindow.kt:640](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:640>) 表明普通态双指直接消费，只有 `takeoverFull` 进入触控注入。类头及多段旧注释提到缩放，判断以当前分支为准。[VirtualScreenFloatWindow.kt:716](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:716>) 保存绝对像素位置；[VirtualScreenFloatWindow.kt:1734](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:1734>) 贴边容差是 1px；[VirtualScreenFloatWindow.kt:1786](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:1786>) 边界直接来自 displayMetrics；[VirtualScreenFloatWindow.kt:455](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:455>) 读取 IME 可见性。

**建议：** 统一计算状态栏、导航栏、挖孔、IME 后的可用区域，以 side+fraction 保存位置，旋转时按比例恢复；贴边强度由设计验收后决定。这里是可用性候选，尚无真机遮挡复现。

**验收：**
1. 横竖旋转、导航模式切换和折叠/展开后保持边侧及相对高度，控制入口在可用区域内。
2. IME 展开/收起与高度变化时位置稳定，收起后恢复原锚点。
3. 观察态拖动始终只搬窗；接管态才注入；双击、长按、取消事件相互区分。
4. 提供可发现的换边/重置位置动作与 TalkBack 描述；至少完成一台真机旋转和 IME 验收。

## 04　虚拟屏方向与 IME 输入的回执、会话失效恢复　P1

**证据/现状：** [VirtualScreenFloatWindow.kt:995](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:995>) 按虚拟屏内容重算比例；[VirtualScreenFloatWindow.kt:894](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:894>) 已停用手机倾斜跟随；IME 桥已有清状态、焦点、restartInput 与 toggle 重试，见 [VirtualScreenFloatWindow.kt:1110](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:1110>)。触控泵 [VirtualScreenFloatWindow.kt:583](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:583>) 主要记录 down 结果；文字/删除/回车转发在 [VirtualScreenFloatWindow.kt:1218](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:1218>) 以 `runCatching` 调用，未消费结果做可见反馈。

**建议：** 展示内容方向与控制状态；为输入请求绑定 session/generation 并消费成功/失败回执；会话失效、超时或输入桥异常时提供恢复动作。已存在自动重试，应补反馈与恢复协议。

**验收：**
1. 内容方向切换后画面比例、触点映射一致，手机旋转策略可理解且状态可见。
2. 中文候选只在提交时发送；删除、回车、连续输入保持顺序，重试有去重语义。
3. 输入中关闭/重建虚拟屏，旧 session 的延迟事件被丢弃，新 session 的首条输入正常。
4. 注入失败/超时有可见提示及重试或重新接管入口；真机完成至少两种输入法的开合与恢复验收。

## 05　视觉任务按模型条目能力预检与显式路由　P1

**证据/现状：** [Model.kt:44](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/data/model/Model.kt:44>) 已有 `supportsVision`；[RuntimeConfigRepository.kt:203](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/data/repository/RuntimeConfigRepository.kt:203>) 构造运行配置时未携带该字段；[AgentModelClient.kt:372](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/model/AgentModelClient.kt:372>) 的 ModelConfig 也没有图像能力与独立视觉路由配置。[AgentImageTools.kt:16](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/tool/AgentImageTools.kt:16>) 已支持读取图片给当前模型；provider 级图像支持属于协议能力，不等于具体模型实测。

**建议：** 将条目级“支持/不支持/未知”传入运行配置；在附件、read_image 与截图路径统一预检，提供用户选择的视觉模型路由，并展示本次使用模型。此项是能力闭环增强，尚无特定供应商失败复现。

**验收：**
1. 支持、未知、明确不支持的模型分别有一致处理；未知状态可测试后继续。
2. 附件、read_image、屏幕截图使用同一规则；文字任务沿用当前模型。
3. 用户选择视觉模型后可见实际 provider/model，视觉结果回到原任务且上下文、图片生命周期正确。
4. 视觉模型停用、认证失败或切换时保留原输入并说明恢复动作；日志隐藏凭据与图像内容。

## 06　队列、插话与中断发送的模式提示和投递回执　P2

**证据/现状：** [AgentAppState.kt:2264](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/app/AgentAppState.kt:2264>) 长按发送可排队；[AgentAppState.kt:2270](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/app/AgentAppState.kt:2270>) 队列“立即插话”实为置首并停止当前 run；[AgentAppState.kt:2458](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/app/AgentAppState.kt:2458>) 普通运行中纯文本走真正的下回合 steering；有附件排队，见 [AgentAppState.kt:2438](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/app/AgentAppState.kt:2438>)。runtime 已按会话精确投递并发出 received 事件，见 [AgentRuntimeService.kt:1125](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/runtime/AgentRuntimeService.kt:1125>)；已有撤回编辑 [AgentAppState.kt:2281](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/app/AgentAppState.kt:2281>)。

**建议：** 明确“等本轮完成 / 下一回合补充 / 停止当前并优先发送”三种语义；received、已应用、转新一轮、失败四类回执可见，支持未应用前撤回。

**验收：**
1. 用户操作前看到是否停止当前工具批次；队列名称与真实行为一致。
2. 纯文本下一回合注入；带附件保持完整并告知等待原因。
3. 恰逢 run 结束、停止、切会话时，每条消息获得一个最终投递结果并支持恢复草稿。
4. 多会话并发、撤回编辑、队列顺序、暂停后恢复均有行为验收，且已有草稿/附件完整保留。

## 07　将已有结构计划和证据投影为可导航任务进度　P2

**证据/现状：** [AgentTaskPlanStore.kt:17](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/planning/AgentTaskPlanStore.kt:17>) 已存步骤状态、completionNote 与 evidenceToolCallIds；[AgentTaskPlanStore.kt:60](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/planning/AgentTaskPlanStore.kt:60>) 有 revision、当前/历史计划及单据语义。[RunProgressNotifier.kt:181](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/runtime/RunProgressNotifier.kt:181>) 当前通知主要映射工具执行、输出、压缩、重试四阶段；按会话卡与暂停/停止已实现，见 [RunProgressNotifier.kt:125](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/runtime/RunProgressNotifier.kt:125>)。

**建议：** 在聊天内增加计划步骤投影，并把当前步骤/已完成数接入进度卡；从步骤跳转相关工具单据。模型报告完成与验收完成分开显示。

**验收：**
1. 计划存在时展示当前步骤及完成数，无计划时保留现有阶段文案。
2. blocked、failed、cancelled 显示原因；点步骤定位相关工具证据。
3. 重试/续跑保留历史来源并显示新 run 状态，旧单据不误计为新任务成功。
4. 两个会话并发时卡片、点击落点、暂停/停止准确对应会话；避免虚构百分比与剩余时间。

## 08　长期记忆显示实际模型预算、截断与固定段溢出　P1

**证据/现状：** [AgentMemoryContext.kt:78](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/memory/AgentMemoryContext.kt:78>) 已抽取固定标题与核心段，合并后 `core.take(coreBudget)`；[AgentMemoryContext.kt:114](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/agent/memory/AgentMemoryContext.kt:114>) 预算为 context/16 并夹在 4,000～32,000 字符，未知窗口用 128,000；标题索引上限 6,000。[AgentMemoryScreen.kt:215](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/screens/memory/AgentMemoryScreen.kt:215>) 已显示注入统计，但用 `build(snapshot, null)`，属于默认预算估计。

**建议：** 用所选模型的实际预算预览注入段、固定段、标题索引与截断；明确字符/字节/token 区别。固定段超预算和核心段内包含固定段时，增加去重与溢出说明。算法边界是源码推导，尚未执行测试。

**验收：**
1. 切换小/大/未知上下文模型时，预览与实际运行注入一致，单位明确。
2. 固定段超预算、位于核心段内、没有核心标题、中文/emoji 均有边界样例，固定段重复或截断可解释。
3. 显示实际注入内容和截断范围；调整预算有上下限与预览，不静默改写原记忆。
4. 用户关闭记忆后注入预览与实际请求一致；既有召回与并发 revision 检查继续通过。

## 09　模型导入展示能力来源、差异和可选最小实测　P2

**证据/现状：** [ProviderModelsTab.kt:408](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/pages/providers/ProviderModelsTab.kt:408>) 已拉目录、同步元数据与处理下线模型；[RemoteModelImportSheet.kt:46](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/pages/providers/RemoteModelImportSheet.kt:46>) 已保留连接身份、默认零选中、搜索及仅选择可见结果。编辑器已支持上下文与 reasoning 覆盖，见 [ProviderModelsTab.kt:127](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/pages/providers/ProviderModelsTab.kt:127>)；现有能力标签显示上下文与思考，见 [ProviderModelsTab.kt:1274](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/pages/providers/ProviderModelsTab.kt:1274>)。

**建议：** 导入预览新增/更新/下线差异、能力来源（官方目录/服务端/推断/手动/实测）、图像/工具/思考筛选；为用户选中模型提供小成本可取消测试。现有选择性导入流程继续复用。

**验收：**
1. 目录刷新前展示变化摘要，保留手动覆盖、选择与连接身份；迟到响应不会应用到另一连接。
2. 缺失元数据标“未知”，与明确 false 分开；手动覆盖可还原。
3. 实测分别验证文本、图像、工具调用，展示时间/协议/耗时/结果与预计调用数，支持取消。
4. 超时、429、401、目录变更的测试结果不覆盖当前有效配置；导入面板搜索/选择在重建后恢复。

## 10　发布身份核验接入关于页、更新入口与诊断包　P1

**证据/现状：** [SettingsScreen.kt:912](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/SettingsScreen.kt:912>) 目前打开仓库 `/releases/latest`；[AppUpdateChecker.kt:9](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/data/update/AppUpdateChecker.kt:9>) 的 helper 只返回 version/url，[AppUpdateChecker.kt:24](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/data/update/AppUpdateChecker.kt:24>) 读取 tag_name/html_url；本轮生产源码搜索只命中其定义，未见 UI 调用。[DiagnosticsBundle.kt:32](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/core/DiagnosticsBundle.kt:32>) 已打包状态、日志、行为核查、崩溃与 build 信息；[DiagnosticsBundle.kt:55](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/core/DiagnosticsBundle.kt:55>) 的 APK 身份当前为包名、版本、大小、安装时间。[FeatureSelfCheckScreen.kt:65](<C:/Users/Administrator/Desktop/Eta-por-main/Eta-por-main/app/src/main/kotlin/io/github/mangi/eta/ui/screens/selfcheck/FeatureSelfCheckScreen.kt:65>) 已区分就绪、未实测、平台无读数与待处理状态。

**建议：** 关于页与诊断包增加构建 commit、channel、versionCode、签名摘要；手动检查公开 `release-info.json` 与固定 APK/SHA256 资产的一致性，给出“本机/公开版/尚未核验”对照。沿用现有自检分类、诊断导出与浏览器下载入口。

**验收：**
1. 关于页和诊断包能一致说明本机包名、版本、code、commit、签名与构建类型。
2. 发布 tag、metadata、APK/SHA256 缺失或彼此矛盾时明确指出，保留上次成功核验时间。
3. 网络失败、限流、未核验与“已有新版/当前最新”分开，数字版本排序兼容现有四段版本。
4. 诊断包新增发布与能力摘要并脱敏；包身份核验无设置副作用，真机安装升级结论按实际验证填写。

## 建议排序与复用边界

先做 01/02/04/08/10（查找、接入、输入、预算、版本可解释性），再做 03/05（真机布局与模型路由验证），最后 06/07/09（交互和能力可观察性）。P1 是投入优先级，不表示已证实本地运行故障。

已具备而应复用：设置分类/搜索、34 个分层 MCP 模板及保存前握手、失败保留目录、虚拟屏内容跟随/接管/IME 自动重试、队列/撤回编辑/steering、多会话通知、结构计划与单据、长期记忆预算、模型选择性导入/搜索/手动上下文、功能自检/诊断导出。持续知识库、NFC、备忘录等历史移除项按现有维护决定处理，本文未将其列为缺陷。
