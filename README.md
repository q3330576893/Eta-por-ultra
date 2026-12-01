# Eta Ultra

面向 Android 的系统级 AI 智能体与语音助手：透明底部胶囊连接免费系统语音、屏幕理解、工具调用与多步任务。

[English](README_EN.md) · [最新版](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [全部版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [问题反馈](https://github.com/q3330576893/Eta-por-ultra/issues)

## 下载

<!-- release-info:start -->
**最新正式版：[3.5.13.44](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.13.44)** · Android 13+ · ARM64

[下载签名正式 APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [历史版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [本版更新说明](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.13.44)

来源提交：[`facbce0`](https://github.com/q3330576893/Eta-por-ultra/commit/facbce09122015464c0b39d2ff500a159c9172e7) · versionCode `2026120244`

SHA-256：`e5a1b8b4111dd1845c5ffcf4be098a83da0249c17f0f55fc25dec74d34605082`
<!-- release-info:end -->

下载后直接安装 `Eta-Ultra.apk`。正式版沿用应用 ID `io.github.mangi.eta`，覆盖升级取决于应用 ID、签名证书与递增的 `versionCode`。

要求：Android 13+ / ARM64。首次使用需在应用内配置模型服务，语音、无障碍、悬浮窗与 Root/LSPosed 按需开启。

## 主要能力

**3.5.13 系列**精修 MCP 页：紧凑标题与统一分段导航减少首屏占用，搜索输入与清除按钮各有空间，分类改用中性描边选择；连接前说明默认折叠。已添加连接分层显示名称、主机、启用状态与工具摘要，目录卡片区分用途、准备条件和配置／指引操作。固定控件进一步压缩，搜索使用独立占位提示，空态带搜索图标；320×568、200% 字体下首张服务卡保留足够可见区域。搜索、匹配数、三分区独立状态及固定入口继续保留；沿用现有主题和强调色，正式包身份与校验值由发布流水线更新到上方下载面板。

其他页面延续 3.5.10 恢复的 v3.5.8.35 界面，连接、鉴权和运行功能保持原有行为；使用递增版本号和原正式签名供覆盖升级。以下核心能力继续保留，逐项实施状态见 [24 张工单对照](docs/research/eta-improvement-20261128/README.md)。

- 聊天显式区分排队、补充本轮、停止后优先发送；补充消息展示收到／已加入上下文等回执，应用前可撤回，传输不确定时按同一 ID 查询。
- 大会话先读取最近 200 条，再向上补齐；checkpoint 在后台批量归约，保留恢复期间的新草稿与运行变化。
- 计划卡使用当前 run 的成功工具证据，提供真实消息定位、修订来源和只读历史；窗口外证据提示加载较旧消息。
- 模型目录可勾选新增、更新、下线差异并撤销；未知能力与明确不支持分开显示，支持能力筛选和显式最小测试。
- 模型网络重试按固定次数与总时长预算运行，工具副作用不随模型请求重放。
- 语音窗隐藏后继续原任务，停止独立操作；记忆预览与实际注入使用相同预算和裁剪口径。
- 首页最近工具失败可直达已知配置或权限入口；设置 → 关于提供安装包身份与诊断导航。

JVM／Robolectric、编译、打包和真机验收分别记录，命令与证据范围见 [本地实施验收记录](docs/research/eta-improvement-20261128/实施验收记录.md)。设备能力矩阵中的未测项目继续保留原状态，详见 [能力矩阵](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md)。
