# Eta Ultra

面向 Android 的系统级 AI 智能体与语音助手：透明底部胶囊连接免费系统语音、屏幕理解、工具调用与多步任务。

[English](README_EN.md) · [最新版](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [全部版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [问题反馈](https://github.com/q3330576893/Eta-por-ultra/issues)

## 下载

<!-- release-info:start -->
**最新正式版：[3.5.18.56](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.18.56)** · Android 13+ · ARM64

[下载签名正式 APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [历史版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [本版更新说明](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.18.56)

来源提交：[`72fd546`](https://github.com/q3330576893/Eta-por-ultra/commit/72fd5469135a1a537e3559482c47bbcb3b689718) · versionCode `2026120756`

SHA-256：`c5c5617012a6f49b33acf542adea578ec2c5f5c12d13845d8a93a12985a3afbe`
<!-- release-info:end -->

下载后直接安装 `Eta-Ultra.apk`。正式版沿用应用 ID `io.github.mangi.eta`，覆盖升级取决于应用 ID、签名证书与递增的 `versionCode`。

要求：Android 13+ / ARM64。首次使用需在应用内配置模型服务，语音、无障碍、悬浮窗与 Root/LSPosed 按需开启。

## 主要能力

**3.5.18 系列**精简界面并提升聊天易用性：设置「外观与数据」新增「显示思考过程」开关，关闭后聊天不再渲染模型的思考过程；侧栏搜索过滤出多条会话时，搜索框下方显示「当前命中/总数」与上/下箭头，可逐条切换并自动滚动到对应条目；关于页移除「本版更新」区块只保留应用身份信息；聊天页移除「继续修复会话索引」按钮，索引失配的会话改为启动后自动后台修复，失败仅记日志。3.5.17 的启动异步加载、WorkManager 周期维护与原生参考链接，3.5.16 的基线配置与 ProfileInstaller、后台图片解码与位图缓存、重组范围收紧，以及 3.5.15 的启动预热、分块批量读写、分组索引、头像缓存与压缩打包继续保留。正式包身份与校验值由发布流水线更新到上方下载面板。

其他页面延续 3.5.10 恢复的 v3.5.8.35 界面，连接、鉴权和运行功能保持原有行为；使用递增版本号和原正式签名供覆盖升级。以下核心能力继续保留，逐项实施状态见 [24 张工单对照](docs/research/eta-improvement-20261128/README.md)。

- 聊天显式区分排队、补充本轮、停止后优先发送；补充消息展示收到／已加入上下文等回执，应用前可撤回，传输不确定时按同一 ID 查询。
- 大会话先读取最近 200 条，再向上补齐；checkpoint 在后台批量归约，保留恢复期间的新草稿与运行变化。
- 计划卡使用当前 run 的成功工具证据，提供真实消息定位、修订来源和只读历史；窗口外证据提示加载较旧消息。
- 模型目录可勾选新增、更新、下线差异并撤销；未知能力与明确不支持分开显示，支持能力筛选和显式最小测试。
- 模型网络重试按固定次数与总时长预算运行，工具副作用不随模型请求重放。
- 语音窗隐藏后继续原任务，停止独立操作；记忆预览与实际注入使用相同预算和裁剪口径。
- 首页最近工具失败可直达已知配置或权限入口；设置 → 关于提供安装包身份与诊断导航。

JVM／Robolectric、编译、打包和真机验收分别记录，命令与证据范围见 [本地实施验收记录](docs/research/eta-improvement-20261128/实施验收记录.md)。设备能力矩阵中的未测项目继续保留原状态，详见 [能力矩阵](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md)。
