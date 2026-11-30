# Eta Ultra

面向 Android 的系统级 AI 智能体与语音助手：透明底部胶囊连接免费系统语音、屏幕理解、工具调用与多步任务。

[English](README_EN.md) · [最新版](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [全部版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [问题反馈](https://github.com/q3330576893/Eta-por-ultra/issues)

## 下载

<!-- release-info:start -->
**最新正式版：[3.5.9.36](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.9.36)** · Android 13+ · ARM64

[下载签名正式 APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [历史版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [本版更新说明](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.9.36)

来源提交：[`5f299c5`](https://github.com/q3330576893/Eta-por-ultra/commit/5f299c5adee7330907c4e9000f505396f443066c) · versionCode `2026112436`

SHA-256：`793fd53b7ea1e00e6d9f679afb99f0a7014c13602ee1042b9a4c97b0c12101e3`
<!-- release-info:end -->

下载后直接安装 `Eta-Ultra.apk`。正式版沿用应用 ID `io.github.mangi.eta`，覆盖升级取决于应用 ID、签名证书与递增的 `versionCode`。

要求：Android 13+ / ARM64。首次使用需在应用内配置模型服务，语音、无障碍、悬浮窗与 Root/LSPosed 按需开启。

## 主要能力

**3.5.9 系列**统一原生界面，重点整理 MCP、模型管理、聊天与设置。正式包版本、来源提交与校验值由发布流水线更新到上方下载面板。

- 中性表面与单一主题强调色统一卡片、按钮和文字层级，保留动态取色、深色、纯黑与模糊偏好。
- MCP 先展示已有连接；添加、认证、连接检查与工具授权按操作顺序组织，历史目录与实时状态分开表述。
- 模型名称、ID 和能力标签自然换行；窄屏或大字体时操作下排，导入差异按旧值／新值分行。
- 聊天与设置的主要操作统一触控尺寸，回执分清原消息、状态和操作。

原生设计与验证范围见 [设计方案](docs/design/20261130-native-ui.md) 与 [UI 验收记录](docs/design/20261130-native-ui-validation.md)。以下保留 3.5.8 的核心能力，逐项实施状态见 [24 张工单对照](docs/research/eta-improvement-20261128/README.md)。

- 聊天显式区分排队、补充本轮、停止后优先发送；补充消息展示收到／已加入上下文等回执，应用前可撤回，传输不确定时按同一 ID 查询。
- 大会话先读取最近 200 条，再向上补齐；checkpoint 在后台批量归约，保留恢复期间的新草稿与运行变化。
- 计划卡使用当前 run 的成功工具证据，提供真实消息定位、修订来源和只读历史；窗口外证据提示加载较旧消息。
- 模型目录可勾选新增、更新、下线差异并撤销；未知能力与明确不支持分开显示，支持能力筛选和显式最小测试。
- 模型网络重试按固定次数与总时长预算运行，工具副作用不随模型请求重放。
- 语音窗隐藏后继续原任务，停止独立操作；记忆预览与实际注入使用相同预算和裁剪口径。
- 首页最近工具失败可直达已知配置或权限入口；设置 → 关于提供安装包身份与诊断导航。

JVM／Robolectric、编译、打包和真机验收分别记录，命令与证据范围见 [本地实施验收记录](docs/research/eta-improvement-20261128/实施验收记录.md)。设备能力矩阵中的未测项目继续保留原状态，详见 [能力矩阵](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md)。
