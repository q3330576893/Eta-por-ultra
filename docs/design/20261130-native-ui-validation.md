# Eta 3.5.9 原生 UI 验收记录

核验日期：2026-11-30（Asia/Shanghai）。本轮针对已有 Android Compose／Miuix 应用，按 [原生设计方案](20261130-native-ui.md) 统一公共视觉基础，并重点调整 MCP、模型管理和聊天。正式版本、来源提交和公开安装包以对应 GitHub Release 为准。

## 实施范围

- 公共组件：中性主题表面、较轻描边与阴影、20／24dp 卡片和弹层圆角、16／14sp 设置文字、48dp 主要按钮与开关触控布局；保留 RTL、系统字体缩放、界面缩放、Monet／手动强调色、纯黑与模糊回退。
- MCP：已有连接优先；发现、配置、认证、健康检查、工具授权与高级配置按任务组织；区分历史目录与实时状态，保留凭据更新、工具写权限和删除确认。
- 提供商／模型：身份信息、连接字段、能力与操作分组；窄屏／大字体时操作下排，能力标签换行，目录差异旧值／新值分行。
- 聊天：主题色替代多色光效；消息操作和输入工具触控区统一，逐条回执采用清楚的状态／正文／操作层级。
- 设置 → 关于：新增本轮 MCP、模型和统一原生界面的更新入口；三套源翻译同步维护。

## 自动化结果

2026-11-30 15:14:47—15:43:42（Asia/Shanghai）的直接全量执行已通过，退出码 0。命令先清除上次测试结果，再无筛选运行 `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug`，使用单 worker 和 2 GiB Gradle 堆。

- JUnit：482 个测试套件、3331 项；3262 项执行通过，69 项跳过，0 失败、0 错误。跳过不计为执行通过。
- Lint：按仓库既有 baseline 的门禁通过；当前 XML 报告有 538 条 Warning、6 条 Hint，无未被 baseline 过滤的 Error／Fatal。命令同时报告 baseline 过滤了 55 项既有错误，本轮未借此声称工程没有历史问题。
- 发布脚本测试 40 项、产物保留脚本测试 12 项通过；3.5.9 源码发布一致性、tracked／untracked 文本编码、`git diff --check` 均通过。源码一致性检查未传 `--dist`，不替代正式资产验收。
- 构建输入 1724 个文件前后摘要一致：`c468af0650469e5f8e18d3eb773b6b4d805a6c22256c28f3d7acb148936bee59`；当次报告均在本次清理后的全量运行中产生。
- 新本地 Debug APK：`3.5.9-debug`，versionCode `2026112400`，39,627,849 字节；SHA-256 `2ac470479040af5802c863de65cec965fcb1db65ce95b00c300f8c28979829b0`。生成时间位于本次运行内，正式签名包另行核验。

首次包装运行在测试报告写出前意外终止，没有计为通过；失败收据保留为 `interrupted-run-receipt.json`。最终证据为 `final-run-receipt.json`、`gradle-direct-receipt.json`、`gradle-direct-final.log` 和 `auxiliary-checks.json`。

证据目录：`build/eta-ui-20261130/`（本地构建输出，不加入源码版本控制）。定向测试覆盖：

- `EtaSettingsGlassTest`：真实模糊分支、旧系统回退、嵌套作用域、主题强调色及原生像素文字对比度。
- `EtaPreferenceRenderingTest`：保留 leading／trailing 布局指标及标题、摘要可见性。
- `EtaNativeTasteRenderingTest`：320dp／200% 字体的实际文字布局、48dp 动作与真实点击；纯黑和用户强调色；非均匀原生位图。
- `McpTasteUiTest` 与既有 MCP 回归：排序、历史状态措辞、摘要换行、健康主次操作、busy 禁用、字段顺序与密码语义；保留发现、凭据更新和工具权限测试。
- `ProviderNativeTasteUiTest` 与既有目录／探针回归：窄屏及宽屏身份／动作几何、真实回调、未知与不支持差异、预览不自动应用。
- `AgentSendDeliveryBarTest`、`AgentChatSendModeTest`：回执布局与真实操作、三种发送方式、编辑与活动子智能体优先级。

独立审查已完成一次有界只读源码／差异审查，未发现有充分证据的新阻断项；该结论不是测试或设备视觉通过证明。

## 视觉证据与保留项

- 使用真实 Compose 组件和 Robolectric Native Graphics 输出。已人工检查设置／大字体与 MCP 摘要等原生组件画面；它们是组件测试夹具，不冒充整机截图。只选用文字和表面完整、可辨识的输出作为视觉证据；全黑输出、透明页面底色导致的黑底以及滚动裁切的表单截图均不作为整页视觉通过依据。
- 网页专用 HTML／DOM gate 不适用于原生 Android，未以网页替身声称通过 Taste 网页 gate。
- APK 维持仓库完整简中打包策略；英文／繁中源翻译和源资源布局检查不等于安装包支持三语切换。
- 当前没有可用的已连接真机或模拟器。真实设备触控、IME、系统栏、旋转、语音后台和 Android 13—17 兼容性继续按原能力矩阵保留未测。
- 本轮不改变连接协议、鉴权、工具权限或运行器语义；此前 API 37 MCP 本地网络权限接入缺口仍保留。
- 本地 Debug、源码测试和正式签名 Release 的证据分别记录，公开发布后核对来源提交、版本、官方签名及固定资产。
