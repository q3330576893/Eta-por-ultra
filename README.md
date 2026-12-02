# Eta Ultra

面向 Android 的系统级 AI 智能体与语音助手：透明底部胶囊连接免费系统语音、屏幕理解、工具调用与多步任务。

[English](README_EN.md) · [最新版](https://github.com/q3330576893/Eta-por-ultra/releases/latest) · [全部版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [问题反馈](https://github.com/q3330576893/Eta-por-ultra/issues)

## 下载

<!-- release-info:start -->
**最新正式版：[3.5.16.53](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.16.53)** · Android 13+ · ARM64

[下载签名正式 APK](https://github.com/q3330576893/Eta-por-ultra/releases/latest/download/Eta-Ultra.apk) · [历史版本](https://github.com/q3330576893/Eta-por-ultra/releases) · [本版更新说明](https://github.com/q3330576893/Eta-por-ultra/releases/tag/v3.5.16.53)

来源提交：[`005b69d`](https://github.com/q3330576893/Eta-por-ultra/commit/005b69d468a2b2471528dad13cfd81eca131386e) · versionCode `2026120553`

SHA-256：`5bef8d106c359032b39a5443289f30e5ae2311c8ea1c961fec81b67c64289588`
<!-- release-info:end -->

下载后直接安装 `Eta-Ultra.apk`。正式版沿用应用 ID `io.github.mangi.eta`，覆盖升级取决于应用 ID、签名证书与递增的 `versionCode`。

要求：Android 13+ / ARM64。首次使用需在应用内配置模型服务，语音、无障碍、悬浮窗与 Root/LSPosed 按需开启。

## 主要能力

**3.5.16 系列**优化流畅度与启动：随包下发基线配置文件并接入 ProfileInstaller，侧载安装也会在后台完成一次按真实热点的 AOT 编译；聊天图片改为后台线程解码并共享 24MB 位图缓存，缩略图先占位再绘制，解码完成不再顶动布局。重组范围同步收紧——应用根节点不再读取首页角色状态，流式回答期间的高频更新不再带动整棵界面树；输入框「能否发送」与占位文字改为派生状态，聚焦光晕只在绘制层动画，消息时间戳按创建时间记忆化，朗读高亮收敛为按消息的派生值，工具与子代理秒表移入独立组件，侧栏最近打开改用索引查表并记忆化，技能列表过滤排序在数据未变时复用。3.5.15 的启动预热、分块批量读写、分组索引、头像缓存、压缩打包与多语言资源继续保留。正式包身份与校验值由发布流水线更新到上方下载面板。

其他页面延续 3.5.10 恢复的 v3.5.8.35 界面，连接、鉴权和运行功能保持原有行为；使用递增版本号和原正式签名供覆盖升级。以下核心能力继续保留，逐项实施状态见 [24 张工单对照](docs/research/eta-improvement-20261128/README.md)。

- 聊天显式区分排队、补充本轮、停止后优先发送；补充消息展示收到／已加入上下文等回执，应用前可撤回，传输不确定时按同一 ID 查询。
- 大会话先读取最近 200 条，再向上补齐；checkpoint 在后台批量归约，保留恢复期间的新草稿与运行变化。
- 计划卡使用当前 run 的成功工具证据，提供真实消息定位、修订来源和只读历史；窗口外证据提示加载较旧消息。
- 模型目录可勾选新增、更新、下线差异并撤销；未知能力与明确不支持分开显示，支持能力筛选和显式最小测试。
- 模型网络重试按固定次数与总时长预算运行，工具副作用不随模型请求重放。
- 语音窗隐藏后继续原任务，停止独立操作；记忆预览与实际注入使用相同预算和裁剪口径。
- 首页最近工具失败可直达已知配置或权限入口；设置 → 关于提供安装包身份与诊断导航。

JVM／Robolectric、编译、打包和真机验收分别记录，命令与证据范围见 [本地实施验收记录](docs/research/eta-improvement-20261128/实施验收记录.md)。设备能力矩阵中的未测项目继续保留原状态，详见 [能力矩阵](docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md)。
