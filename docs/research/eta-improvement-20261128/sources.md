# Eta 改进调研 · 来源登记

采样日期：2026-11-28，Asia/Shanghai。本文登记已读取的公开资料，不等同于外部实现的真机验收。

## 阅读口径

- GitHub Issue：用户报告或建议；仅作为需求线索。
- GitHub PR：区分 open/unmerged 与 merged；作者描述的测试不作为本次测试结果。
- 提交和源码：确认实现形态；性能、兼容性仍需本地复现和真机测量。
- README：项目自述；与技术说明或提交有冲突时降低置信度。
- 本地基线：Eta Ultra v3.5.6.29，源码 aea88cc1ea3efe6aaba2097e9f5596b22b1dd586；本次研究仅写报告。

## 上游与派生改造

| 编号 | 来源 | 已核实的信息 | 本次用途 |
|---|---|---|---|
| S01 | [Eta 上游](https://github.com/Mangi-11/Eta) | main 为 26e98351cefaf1151b7cca649b2b04f0c860ec27，准备 4.0.0 | 比较改进方向，不以版本号代替兼容性评估 |
| S02 | [Oo0520/Eta-por 提交](https://github.com/Oo0520/Eta-por/commit/58a1faec3cdc1a43bac55f2617729710429bd15f) | 2026-11-09 主线合并审批卡、Breeno 语音、上下文面板 | Ultra 的继承背景，避免当成全新功能 |
| S03 | [PR #341](https://github.com/Mangi-11/Eta/pull/341) | 待合并；补丁同时处理历史和出网消息的空 reasoning_content | 协议兼容与回归设计 |
| S04 | [PR #335](https://github.com/Mangi-11/Eta/pull/335) | WjyGod/Eta Android 13 适配；待合并，补丁涉及 API guard、显示配置、截图、系统 Hook | 兼容性能力矩阵；Ultra 已是 minSdk 33 |
| S05 | [PR #342](https://github.com/Mangi-11/Eta/pull/342) | TakeKazeX/Eta 登录和 Provider 配置重整；待合并；最终提交 CI、workspace 切换尚待作者完成 | Provider 绑定与新手配置流程；成熟度受限 |
| S06 | [PR #327](https://github.com/Mangi-11/Eta/pull/327) | YuKongA/Eta 弹窗、间距、闪烁修复，2026-11-24 已合并 | 逐页体验改进；不整包替换主题库 |
| S07 | [PR #322](https://github.com/Mangi-11/Eta/pull/322) | 免费 Provider 预设提案，开放中；可用性和客户端限制需逐家确认 | 候选，不作为默认生产依赖 |
| S08 | [Nova README](https://github.com/Zhanfg/nova-agent/blob/main/README.md) | 声明基于 Eta 改造，视觉路由、任务队列、工具优先、流式显示 | 借鉴设计；部分为自述 |
| S09 | [Nova TECHNICAL](https://github.com/Zhanfg/nova-agent/blob/main/docs/TECHNICAL.md) | 技术说明与 README 的小爱/技能运行时描述存在差异 | 下调实现成熟度，要求小样验证 |
| S10 | [Nova 最新所读提交](https://github.com/Zhanfg/nova-agent/commit/00d9a7105e7414669c3ad5eb9cc0a51800d8f2d7) | Binder 调用者校验与逐次调用确认 | 确认仍在调整运行时，避免直接整仓搬运 |
| S11 | [上游拆分摘要与附件](https://github.com/Mangi-11/Eta/commit/3f1cba2aa44d9ba04707efd440bbf7f2560d4ff3) | 新建 ConversationSummaryProjector、AgentAttachmentController | 架构拆分；拆分类本身不证明消除全量排序 |
| S12 | [上游拆分浮层](https://github.com/Mangi-11/Eta/commit/bfc6e6a8bc6db2f8dc7e09c5cc9990cc044696ed) | AgentRuntimeOverlayHost | 降低生命周期耦合 |
| S13 | [生命周期感知收集](https://github.com/Mangi-11/Eta/commit/0796314e53a80d41f9c3d3c88b9bf45151457573) | 提交描述 29 入口、59 处 Flow 收集改造 | 对照后台订阅和电量，收益需实测 |
| S14 | [上游 KEEP_SCREEN_ON 修复](https://github.com/Mangi-11/Eta/commit/b176b42c0362e49c8782cbd8b1a2cf8760d48062) | 窗口生命周期修复 | 亮屏资源释放回归 |
| S15 | [上游设置重组](https://github.com/Mangi-11/Eta/commit/c88bbad13b483f01c5f3e1e594fce67427418853) | 设置分组、减少副标题 | 与 Ultra 现有搜索/分组比较 |

## 用户报告

| 编号 | 来源 | 线索与证据范围 |
|---|---|---|
| S16 | [#334](https://github.com/Mangi-11/Eta/issues/334) | 严格端点对空 reasoning_content 返回 422 的报告 |
| S17 | [#323](https://github.com/Mangi-11/Eta/issues/323) | 脱敏参数作为合法 JSON 回放、被模型重复模仿的报告 |
| S18 | [#280](https://github.com/Mangi-11/Eta/issues/280) | 大历史冷启动 ANR；报告约 1,100 会话、18,500 事件、960MB 数据库；非本次实测 |
| S19 | [#329](https://github.com/Mangi-11/Eta/issues/329) | 关闭语音浮层取消任务的报告 |
| S20 | [#330](https://github.com/Mangi-11/Eta/issues/330) | WakeLock 已释放但 Activity KEEP_SCREEN_ON 残留的报告 |
| S21 | [#318](https://github.com/Mangi-11/Eta/issues/318) | 系统代理异常时只显示 EOF、反复重试的报告 |
| S22 | [#333](https://github.com/Mangi-11/Eta/issues/333) | 希望可调整重试次数，正文为空；评论未提供实现证据 |
| S23 | [#340](https://github.com/Mangi-11/Eta/issues/340) | 按问题决定屏幕截图的建议；作者明确未确认当前是否每次上传 |
| S24 | [#319](https://github.com/Mangi-11/Eta/issues/319) | 虚拟屏横屏和坐标问题的报告 |
| S25 | [#320](https://github.com/Mangi-11/Eta/issues/320) | 无障碍树缺失、输入法焦点循环的报告 |
| S26 | [#324](https://github.com/Mangi-11/Eta/issues/324) | 借鉴 Mika 胶囊避让交互的建议 |
| S27 | [#343](https://github.com/Mangi-11/Eta/issues/343) | Android 12 安装需求；不证明只改 minSdk 即可适配 |

## 独立竞品，仅借鉴交互

Mika 是独立 Android Agent，不列入 Eta Fork 统计。

| 编号 | 来源 | 核实情况 |
|---|---|---|
| S28 | [Mika](https://github.com/wangzan101/Mika) | README 列出引导、能力检查、队列和后台任务能力，为项目自述 |
| S29 | [CapsuleDock 源码](https://github.com/wangzan101/Mika/blob/4815c99eedc80f6107b81163e9444d23a17c56eb/app/src/main/java/com/wangzan101/mika/capsule/CapsuleDock.kt) | 已读实际源码：side + fraction、屏幕 inset、IME 可用区、比例位置、最高 IME 防抖、卡片最大高度 |
| S30 | [CapsuleLayout 源码](https://github.com/wangzan101/Mika/blob/4815c99eedc80f6107b81163e9444d23a17c56eb/app/src/main/java/com/wangzan101/mika/capsule/CapsuleLayout.kt) | 已读实际源码：胶囊/卡片分开定位、IME 避让、旋转比例定位、读屏换边 |

## 全网补充：项目公开自述

- S33：[Linux.do：Eta v3.1.0 界面与性能更新](https://linux.do/t/topic/2976339)，发表于 2026-10-02，已读正文及回帖。原帖说明流式/历史解析缓存、可折叠工具时间线和压缩控制；回帖有模型上下文窗口元数据及系统版本适配的疑问。项目介绍是发帖者自述，历史评论不等同于当前 Ultra 缺陷。
- S34：[Linux.do：Eta v2.6.4 MCP 支持与历史反馈](https://linux.do/t/topic/2804791)，发表于 2026-08-24，已读正文与回帖。8月30日有 Pixel 9 Pro XL 执行时卡死的个人报告，无日志和当前版本复现；仅用于兼容性验收线索，不写成当前普遍故障。

## 发布基线

- S31：[Ultra v3.5.6.29](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.6.29)。已有国内/国外/自定义 MCP 分层。
- S32：[发布工作流运行](https://github.com/q3330576893/Eta-por-ultra/actions/runs/46103784089)。前序会话已验证成功；这次研究未重新运行构建或真机测试。

## 搜索覆盖缺口

- 酷安公开搜索页和包页面返回 404，公开搜索 API 返回 403。本次未取得可核实的酷安帖子正文，不写成酷安用户的共识，也不推断酷安没有讨论。
- 通用搜索工具返回 `DeepSeek returned no web_search_tool_result blocks; the request may not have triggered native web search`。Bing 返回的 Eta 旅游签证等同名结果被剔除；Google、DuckDuckGo 部分请求网络失败。
- 本次结论主要依赖可访问的 GitHub 原始 Issue、PR 补丁、提交、源码，以及当前本地仓库；不是全网穷尽调查。
- GitHub 列表有分页和截断，仅对实际读取的条目下结论。开放 PR 的状态与 main 位置以此次采样为准。
