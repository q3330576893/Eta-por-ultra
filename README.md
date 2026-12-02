# Eta Ultra

面向 Android 的系统级 AI 智能体与语音助手：透明底部胶囊连接免费系统语音、屏幕理解、工具调用与多步任务。

[English](README_EN.md) · [最新版](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [全部版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [问题反馈](https://github.com/q3330576893/Eta-por-ultra/issues)

## 下载

<!-- release-info:start -->
**最新正式版：[3.5.17.54](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.17.54)** · Android 13+ · ARM64

[下载签名正式 APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [历史版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [本版更新说明](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.17.54)

来源提交：[`3b48a11`](https://github.com/q3330576893/Eta-por-ultra/commit/3b48a111d830ee9b1e08ce87e3c6f28a2e8132ae) · versionCode `2026120654`

SHA-256：`67eecc3166e66b0b72f341638011ceb37dbb18509c4b3b3595e9efe5f88a66c3`
<!-- release-info:end -->

下载后直接安装 `Eta-Ultra.apk`。正式版沿用应用 ID `io.github.mangi.eta`，覆盖升级取决于应用 ID、签名证书与递增的 `versionCode`。

要求：Android 13+ / ARM64。首次使用需在应用内配置模型服务，语音、无障碍、悬浮窗与 Root/LSPosed 按需开启。

## 主要能力

**3.5.17 系列**优化启动与后台可靠性：会话数据库不再在主线程同步读取，状态层先取预热快照，未命中时后台加载后一次性应用，首帧立即出界面骨架，「最近打开」也改为后台读取。新增 WorkManager 周期维护任务（每 6 小时、电量不低时执行），自动备份、诊断导出与语音上传重试不再依赖进程存活，单步失败记日志并按退避重试最多 3 次。回答中的搜索建议改为原生 Compose 链接列表、点击交给系统浏览器，去掉了在毛玻璃离屏层下触发系统 WebView Vulkan 崩溃的渲染路径，解析、协议白名单、去重与数量上限保持原样。3.5.16 的基线配置与 ProfileInstaller、后台图片解码与位图缓存、重组范围收紧，以及 3.5.15 的启动预热、分块批量读写、分组索引、头像缓存与压缩打包继续保留。正式包身份与校验值由发布流水线更新到上方下载面板。

其他页面延续 3.5.10 恢复的 v3.5.8.35 界面，连接、鉴权和运行功能保持原有行为；使用递增版本号和原正式签名供覆盖升级。以下核心能力继续保留，逐项实施状态见 [24 张工单对照](docs/research/eta-improvement-20261128/README.md)。

- 聊天显式区分排队、补充本轮、停止后优先发送；补充消息展示收到／已加入上下文等回执，应用前可撤回，传输不确定时按同一 ID 查询。
- 大会话先读取最近 200 条，再向上补齐；checkpoint 在后台批量归约，保留恢复期间的新草稿与运行变化。
- 计划卡使用当前 run 的成功工具证据，提供真实消息定位、修订来源和只读历史；窗口外证据提示加载较旧消息。
- 模型目录可勾选新增、更新、下线差异并撤销；未知能力与明确不支持分开显示，支持能力筛选和显式最小测试。
- 模型网络重试按固定次数与总时长预算运行，工具副作用不随模型请求重放。
- 语音窗隐藏后继续原任务，停止独立操作；记忆预览与实际注入使用相同预算和裁剪口径。
- 首页最近工具失败可直达已知配置或权限入口；设置 → 关于提供安装包身份与诊断导航。

JVM／Robolectric、编译、打包和真机验收分别记录，命令与证据范围见 [本地实施验收记录](docs/research/eta-improvement-20261128/实施验收记录.md)。设备能力矩阵中的未测项目继续保留原状态，详见 [能力矩阵](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md)。
