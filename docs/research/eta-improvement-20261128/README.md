# ETA 改进调研 → 落地对照（2026-11-28 调研 / 2026-11-29 核验）

本目录是外部项目调研与 24 张工单的原始产物，随源码一起发布，不再只留在本地工作区。

- `ETA-改进调研与详细工单-20261128.md`：调研主文档（外部 ETA 类项目能力对照 + 24 张工单细目）
- `workorders.json` / `workorders.csv`：结构化工单库（顶层键是 `tickets`）
- `sources.md`：信息来源与抓取时间
- `local-product-notes.md`、`local-reliability-notes.md`：基于本仓代码的现状与可靠性记录

调研撰写时 24 张工单都标为「建议待排期／尚未实施」，那是撰写当时的状态。下面是按当前源码重新核验后的对照表。**已核验落地**表示能在代码里指出实现位置；**待核验**表示本轮没有核验到实现，仍按原工单排期。

## 工单对照

| 工单 | 优先级 | 标题 | 状态 | 核验依据 |
| --- | --- | --- | --- | --- |
| ETA-01 | P1 | 发布说明与实际发布状态保持一致 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-02 | P1 | 同轮工具历史统一剔除空 reasoning_content | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-03 | P1 | 区分持久脱敏记录与模型可复用工具历史 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-04 | P1 | 统一最后灵屏会话结束时的 WakeLock 释放 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-05 | P1 | 语音窗隐藏和停止任务采用独立语义 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-06 | P1 | checkpoint 恢复批量归约并限制主线程发布 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-07 | P2 | 巨大会话尾页优先与错位修复分批 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-08 | P1 | 补齐模型重试与工具副作用隔离的 loop 回归 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-09 | P2 | 模型网络重试增加独立次数与总时长预算 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-10 | P2 | 网络诊断展示真实代理路径和失败阶段 | 已核验落地（v3.5.6 wire） | `agent/diagnostics/NetworkTransportProbe.kt`、`AndroidNetworkProbe.kt`：代理/PAC/VPN 路由证据与失败阶段 |
| ETA-11 | P1 | 本机安装包与公开版本建立可见身份核验 | 已核验落地 + 本版新增入口 | `agent/diagnostics/ReleaseIdentityReader.kt`、`ui/screens/diagnostics/DiagnosticsCenterScreen.kt`；本版新增关于页一行身份 `ui/settings/AboutVersionPanel.kt` |
| ETA-12 | P1 | MCP 接入增加分阶段健康记录与独立测试 | 已核验落地（v3.5.6 wire） | `agent/mcp/McpConnectionChecks.kt`、`McpConnectionHealth.kt`：`McpHealthJournal` 记录阶段与失败阶段 |
| ETA-13 | P2 | 设置搜索定位到条目并恢复返回状态 | 已核验落地（v3.5.6 wire） | `ui/SettingsScreen.kt` 的 `searchSettingsEntries` + `ui/settings/SettingsEntryResults.kt` + `focusedSettingId` 高亮 |
| ETA-14 | P2 | 悬浮入口按边侧和比例锚点适配 IME 与旋转 | 已核验落地（v3.5.6 wire） | 悬浮窗 side+fraction 锚点全链路（Settings 字段→DataStore→CaptureAt→FloatWindow） |
| ETA-15 | P1 | 灵屏输入回执、代际校验与失效恢复可见化 | 已核验落地（v3.5.6 wire） | 灵屏接管页三语键盘 + 三路 submit 接 Pump 回执 |
| ETA-16 | P2 | 图像能力传入运行配置并支持明确的视觉路由 | 已核验落地（更早轮次） | `agent/model/AgentVisionRouter.kt`：`projectImagesInPlace` 按 `capabilities.imageInput` 路由，缺能力回 `VISION_TARGET_UNAVAILABLE` |
| ETA-17 | P2 | 排队、补充本轮和停止后优先发送采用一致命名 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-18 | P2 | 把已有结构计划和工具证据投影成可导航进度 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-19 | P2 | 记忆预览按实际模型预算展示截断与固定段溢出 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-20 | P2 | 模型目录显示能力来源、差异与最小测试 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-21 | P2 | 从具体任务提供可选的配置与设备能力修复路径 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-22 | P2 | Android 13+ 能力矩阵与真实设备验收基线 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-23 | P2 | 选择性回迁上游模块拆分与生命周期订阅改造 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |
| ETA-24 | P1 | 给构建、测试与安装包产物设保留策略 | 待核验／待排期 | 本轮未核验到具体实现，仍按原工单排期 |

## v3.5.7 的用户可见入口

调研结论此前只体现在内部代码里，用户点不到，所以这一版把它们接到设置页：

| 入口 | 位置 | 说明 |
| --- | --- | --- |
| 设置 → 关于 → 本版更新 | `ui/settings/AboutVersionPanel.kt` 的 `VERSION_HIGHLIGHTS` | 逐条列出本版可见能力，点任意一条直达对应页面 |
| 设置 → 关于 → 本机版本身份 | `ui/settings/AboutVersionPanel.kt` 的 `AboutIdentityPreference` | 版本、versionCode、构建类型、源码提交、签名指纹一行可见，点击进入完整核验 |
| 设置搜索 `本版更新` / `版本身份` | `ui/settings/SettingsSearchIndex.kt` | 搜到后直接滚动并高亮到对应条目 |

身份行读的是本机安装包自身信息（`ui/screens/diagnostics/InstalledBuildIdentity.kt`），签名指纹是公开身份，不读取密钥库；源码树有未提交改动时提交号后带 `*`。
