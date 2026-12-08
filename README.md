# Eta Ultra

面向 Android 的系统级 AI 智能体与语音助手：透明底部胶囊连接免费系统语音、屏幕理解、工具调用与多步任务。

[English](README_EN.md) · [最新版](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [全部版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [问题反馈](https://github.com/q3330576893/Eta-por-ultra/issues)

## 下载

<!-- release-info:start -->
**最新正式版：[3.5.34.77](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.34.77)** · Android 13+ · ARM64

[下载签名正式 APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [历史版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [本版更新说明](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.34.77)

来源提交：[`5c5f6e4`](https://github.com/q3330576893/Eta-por-ultra/commit/5c5f6e49291ab52c26f9c74fd6ddf4f8db6936f9) · versionCode `2026122377`

SHA-256：`b60ed026c885e3f9a595d0d67080e8d2bcc13b420a80fb7b2dfdd25c98ccca05`
<!-- release-info:end -->

下载后直接安装 `Eta-Ultra.apk`。正式版沿用应用 ID `io.github.mangi.eta`，覆盖升级取决于应用 ID、签名证书与递增的 `versionCode`。

要求：Android 13+ / ARM64。首次使用需在应用内配置模型服务，语音、无障碍、悬浮窗与 Root/LSPosed 按需开启。

## 主要能力

**3.5.35 系列**新增自定义提示词变量：基础系统提示、人格设定与追加指令中可写 `{{model}}`、`{{date}}`、`{{time}}`、`{{datetime}}`，生成前按当前模型与本地时间展开，未知占位符原样保留，编辑器内附变量说明与缓存影响提示。3.5.34 的生成期间屏幕常亮、3.5.33 的静态 Markdown 文档缓存统一、3.5.32 的会话摘要增量计算、3.5.31 的消息时间开关与聊天外部应用跳转、3.5.30 的第二轮死代码清理与重复逻辑合并、3.5.29 的快捷短语下线、3.5.28 的渲染性能与死代码清理、3.5.27 的消息点赞/点踩、3.5.26 的全库死代码清理、3.5.25 的会话归档、3.5.24 的新消息悬浮提示、3.5.23 的侧栏消息数、3.5.22 的每日 Token 预算与翻译语言记忆、3.5.21 的取消加载按钮下线、3.5.20 的模型用量台账、翻译多结构兼容、国内 MCP 目录、Linux 镜像优先级，3.5.19 的聊天翻译，3.5.18 的思考开关与搜索命中导航、3.5.17 的启动异步加载与原生参考链接继续保留。正式包身份与校验值由发布流水线更新到上方下载面板。

其他页面延续 3.5.10 恢复的 v3.5.8.35 界面，连接、鉴权和运行功能保持原有行为；使用递增版本号和原正式签名供覆盖升级。以下核心能力继续保留，逐项实施状态见 [24 张工单对照](docs/research/eta-improvement-20261128/README.md)。

- 聊天显式区分排队、补充本轮、停止后优先发送；补充消息展示收到／已加入上下文等回执，应用前可撤回，传输不确定时按同一 ID 查询。
- 大会话先读取最近 200 条，再向上补齐；checkpoint 在后台批量归约，保留恢复期间的新草稿与运行变化。
- 计划卡使用当前 run 的成功工具证据，提供真实消息定位、修订来源和只读历史；窗口外证据提示加载较旧消息。
- 模型目录可勾选新增、更新、下线差异并撤销；未知能力与明确不支持分开显示，支持能力筛选和显式最小测试。
- 模型网络重试按固定次数与总时长预算运行，工具副作用不随模型请求重放。
- 语音窗隐藏后继续原任务，停止独立操作；记忆预览与实际注入使用相同预算和裁剪口径。
- 首页最近工具失败可直达已知配置或权限入口；设置 → 关于提供安装包身份与诊断导航。

JVM／Robolectric、编译、打包和真机验收分别记录，命令与证据范围见 [本地实施验收记录](docs/research/eta-improvement-20261128/实施验收记录.md)。设备能力矩阵中的未测项目继续保留原状态，详见 [能力矩阵](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md)。
