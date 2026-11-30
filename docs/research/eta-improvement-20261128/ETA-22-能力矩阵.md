# ETA-22 Android 13+ 能力矩阵与真实设备验收基线

本文件是工单 ETA-22（`Android 13+ 能力矩阵与真实设备验收基线`）的交付物。它只做一件事：把「哪个能力在 33/34/35/36/37 上成立」这件事按当前源码逐格标清，并把没有实机证据的格子明确留成「未测」。

- 依据：本仓当前源码（`minSdk 33 / compileSdk 37 / targetSdk 37`）。
- 本轮**没有可用实机**：不存在任何设备运行记录，也没有把模拟器结果当设备证据使用，因此「通过 / 失败」两值为 0。
- 每一格都带脚注，脚注写的是**代码事实**（`file:line`），不是设备事实。设备事实只能由下一轮实机跑出来。
- 路径约定：下文 `file:line` 全部是相对仓库根的完整路径，可直接 `rg` / 打开定位。

## 1. 基线

| 项 | 值 | 位置 |
| --- | --- | --- |
| `minSdk` | 33 | `app/build.gradle.kts:68` |
| `compileSdk` | 37 | `app/build.gradle.kts:63` |
| `targetSdk` | 37 | `app/build.gradle.kts:69` |
| `namespace` | `io.github.mangi.eta` | `app/build.gradle.kts:62` |
| 前台服务类型 | `specialUse`（执行）/ `microphone\|mediaPlayback`（语音胶囊） | `app/src/main/AndroidManifest.xml:186-193`、`:171-174` |
| 安装权限 | **未声明** `REQUEST_INSTALL_PACKAGES`，全仓无 `PackageInstaller` 用法 | 见脚注 [^c9] |
| 明文流量 | `cleartextTrafficPermitted="true"` | `app/src/main/res/xml/network_security_config.xml:3` |

与矩阵直接相关的清单权限：`INTERNET`(`app/src/main/AndroidManifest.xml:5`)、`ACCESS_LOCAL_NETWORK`(`:6`)、`POST_NOTIFICATIONS`(`:12`)、`WAKE_LOCK`(`:13`)、`MANAGE_EXTERNAL_STORAGE`(`:18`)、`RECORD_AUDIO`(`:28`)、`ACCESS_BACKGROUND_LOCATION`(`:35`)、`PACKAGE_USAGE_STATS`(`:36`)、`SYSTEM_ALERT_WINDOW`(`:38`)、`QUERY_ALL_PACKAGES`(`:40-42`)、`RECEIVE_BOOT_COMPLETED`(`:44`)。

## 2. 取值定义

| 值 | 含义 | 是否允许用代码推断 |
| --- | --- | --- |
| 通过 | 实机跑通，且记录了机型/ROM/API/权限/证据/时间 | 不允许 |
| 失败 | 实机跑不通，记录了失败点与日志 | 不允许 |
| 未测 | 代码路径存在（或按设计应存在），但没有设备记录 | 允许，必须带脚注 |
| 不支持 | 代码里明确挡住／根本不存在该能力，任何设备都不会通过 | 允许，必须带脚注 |
| 未评估 | 既无代码证据也无设备记录，本轮没做判断 | 允许，必须带脚注 |

本轮「未评估」为 0：11 个能力域都已逐条读码，不存在「没看过」的格子。也就是说，矩阵里的「未测」专指**有代码路径但缺设备记录**，不是「没分析过」。这两件事在验收记录里必须分开写，否则下一轮会把「没读码」当成「没设备」一起拖过去。

## 3. 能力矩阵（行=能力域，列=Android API）

| 能力域 | API 33 | API 34 | API 35 | API 36 | API 37 |
| --- | --- | --- | --- | --- | --- |
| 文字聊天 | 未测[^c1] | 未测[^c1] | 未测[^c1] | 未测[^c1] | 未测[^c1] |
| 工具调用 | 未测[^c2] | 未测[^c2] | 未测[^c2] | 未测[^c2] | 未测[^c2] |
| 屏幕截图/观察 | 未测[^c3] | 未测[^c3] | 未测[^c3] | 未测[^c3] | 未测[^c3] |
| 虚拟屏（灵屏） | 不支持[^c4] | 未测[^c4] | 未测[^c4] | 未测[^c4] | 未测[^c4] |
| IME 输入注入 | 未测[^c5] | 未测[^c5] | 未测[^c5] | 未测[^c5] | 未测[^c5] |
| 悬浮窗 | 未测[^c6] | 未测[^c6] | 未测[^c6] | 未测[^c6] | 未测[^c6] |
| WakeLock 保活 | 未测[^c7] | 未测[^c7] | 未测[^c7] | 未测[^c7] | 未测[^c7] |
| 后台恢复 | 未测[^c8] | 未测[^c8] | 未测[^c8] | 未测[^c8] | 未测[^c8] |
| 应用内升级（install） | 不支持[^c9] | 不支持[^c9] | 不支持[^c9] | 不支持[^c9] | 不支持[^c9] |
| MCP 连接 | 未测[^c10] | 未测[^c10] | 未测[^c10] | 未测[^c10] | 未测[^c10] |
| 语音窗 | 未测[^c11] | 未测[^c11] | 未测[^c11] | 未测[^c11] | 未测[^c11] |

统计：11 行 × 5 列 = 55 个数据格。通过 0、失败 0、未测 49、不支持 6、未评估 0。6 个「不支持」= 虚拟屏 API 33（1 格）+ 应用内升级五列（5 格）。

## 4. 逐格依据

[^c1]: **文字聊天**：全部走 HTTPS + SSE，代码里没有按 API 版本分支的路径——`app/src/main/kotlin/io/github/mangi/eta/agent/model/OpenAiChatCompletionsProvider.kt:46`（`Accept: text/event-stream`）、`:112`（`stream = true`）、`:284-285`（分帧不完整即报错）；同层还有 `app/src/main/kotlin/io/github/mangi/eta/agent/model/AnthropicMessagesProvider.kt:41`、`app/src/main/kotlin/io/github/mangi/eta/agent/model/OpenAiResponsesProvider.kt:42`、`app/src/main/kotlin/io/github/mangi/eta/agent/model/GeminiInteractionsProvider.kt:34`，分帧读取在 `app/src/main/kotlin/io/github/mangi/eta/agent/model/ProviderSseReader.kt:8`。明文端点在 `app/src/main/res/xml/network_security_config.xml:3` 放行。五列只能记「未测」：没有任何实机记录证明长连接在系统回收、切换网络、锁屏后仍能续上。

[^c2]: **工具调用**：唯一准入闸在 `app/src/main/kotlin/io/github/mangi/eta/agent/model/AgentModelClient.kt:286-304`——`toolPolicy.allows` 不通过回 `TOOL_NOT_ALLOWED_BY_POLICY`，`AgentToolRequirements.find` 命中回对应 `unavailableCode`；接口定义在 `:470-472`（`fun interface ToolExecutor`），结果类型 `:481`（`ToolResult`）。该闸不读 `SDK_INT`，所以五列同值；验收时要逐工具记录 available/unavailable 原因串，而不是只记「调通了」。

[^c3]: **屏幕截图/观察**：两条路。(1) API≥34 走逐窗口截图 `app/src/main/kotlin/io/github/mangi/eta/agent/device/RootShellDeviceController.kt:720-726`，不支持时 `:792-801` 返回 `WINDOW_SCREENSHOT_UNSUPPORTED`；(2) API 33 上无障碍截图在 `app/src/main/kotlin/io/github/mangi/eta/agent/accessibility/AgentAccessibilityService.kt:1008` 直接 `return ScreenshotCaptureResult.unavailable()`，只剩 root 的 `screencap -p` 兜底 `app/src/main/kotlin/io/github/mangi/eta/agent/device/RootShellDeviceController.kt:807`。API 33 记「未测」而非「不支持」：root 兜底存在，只是拍不到系统弹窗，无 root 设备必然走不到。

[^c4]: **虚拟屏（灵屏）**：API 33 = **不支持**，因为 `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenSession.kt:577` 的 `require(android.os.Build.VERSION.SDK_INT >= 34) { "DEVICE_UNSUPPORTED" }` 会直接抛；同函数 `:579-590` 还有 `virtualScreenEnabled` / `RootAccess.isGranted` / `AgentInjectionGate` 三道 require。能力位在 `app/src/main/kotlin/io/github/mangi/eta/agent/tool/AgentToolCapabilities.kt:146`（`virtualDisplayAvailable = SDK_INT >= 34`）。API 34+ 记「未测」：创建路径确实在（`app/src/main/kotlin/io/github/mangi/eta/agent/display/RootDisplayCommandMain.kt:29` 标 `@RequiresApi(34)`，`:363` `createVirtualDisplay`），但必须真机 + root 才能验证显示、触摸、截图三条链路。

[^c5]: **IME 输入注入**：真机路径是 `app/src/main/kotlin/io/github/mangi/eta/agent/accessibility/AgentAccessibilityService.kt:1263-1292` 的 `setNodeText`——`:1271` 发 `ACTION_SET_TEXT`，`:1279-1281` 读回校验（不一致即 `outcomeUnknown`，不谎报成功），`:1283-1286` 恢复光标。灵屏路径是 `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenUiTools.kt:641-676`：先 `ACTION_SET_TEXT`，失败才让 `VirtualScreenSession` 走 action=text，最后 `setTextNode`；无无障碍时走 root `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenRootTextInput.kt:16-36`。API 33 一列只覆盖真机 `setNodeText`（33 上不存在灵屏），五列全「未测」——把真机键盘提交回灌进灵屏（`app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:1873-1906` 的 `ImeSinkView`）只有实机输入法才成立。

[^c6]: **悬浮窗**：`app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:551-552`（≥O 用 `TYPE_APPLICATION_OVERLAY`，否则退 `TYPE_PHONE`），权限判定 `:1861-1869`（`Settings.canDrawOverlays` + `ACTION_MANAGE_OVERLAY_PERMISSION`）；语音胶囊同类窗口 `app/src/main/kotlin/io/github/mangi/eta/agent/voice/EtaAssistantOverlayService.kt:675`，`:332` 先判权限。这些判断与 API 版本无关，所以五列同值「未测」：厂商 ROM 对 OVERLAY 的额外拦截只能实机看。

[^c7]: **WakeLock 保活**：`app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenWakeLock.kt:46-67` 取 `SCREEN_DIM_WAKE_LOCK or ON_AFTER_RELEASE`，tag `eta:lingscreen:keepon`，`acquire(4h)` 封顶，失败只写 VscrDiag 不抛；释放 `:69-74` 同样 `runCatching`；权限 `app/src/main/AndroidManifest.xml:13`。真实耗电与被省电策略打断必须实机测 → 五列「未测」。

[^c8]: **后台恢复**：进程被杀后**不重放**任务——`app/src/main/kotlin/io/github/mangi/eta/agent/runtime/AgentExecutionService.kt:23` 注释明写，`:67` 返回 `START_NOT_STICKY`；能恢复的部分靠 `app/src/main/kotlin/io/github/mangi/eta/agent/automation/AgentTaskScheduler.kt:172-177` 的 `setPersisted(true)`，加上 `app/src/main/AndroidManifest.xml:202-209` 的 `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` / `TIME_SET` 重建调度。API≥34 的分支：前台服务用 specialUse 类型 `app/src/main/kotlin/io/github/mangi/eta/agent/runtime/AgentExecutionService.kt:47-51`，自动化通知改用 `setNotification` `app/src/main/kotlin/io/github/mangi/eta/agent/automation/AgentTaskJobService.kt:118-125`。这些分支的差别只有真机（尤其厂商杀死策略）能体现 → 五列「未测」。

[^c9]: **应用内升级（install）= 不支持**：本仓没有 `REQUEST_INSTALL_PACKAGES`，也没有 `PackageInstaller` / `canRequestPackageInstalls` / `ACTION_INSTALL_PACKAGE` 的任何调用。唯一的版本检查 `app/src/main/kotlin/io/github/mangi/eta/data/update/AppUpdateChecker.kt:24-42` 只 GET GitHub 的 `releases/latest` 取 `tag_name`/`html_url`（比较逻辑 `:45-62`），而且全仓只命中该文件自身，没有 UI 引用它。用户拿到的更新入口是 `app/src/main/kotlin/io/github/mangi/eta/ui/SettingsScreen.kt:1014` 的 `openUrl("$PROJECT_REPO_URL/releases/latest")`——跳浏览器，不是应用内安装。结论按代码记「不支持」（没有代码路径），并注明这是当前实现的边界，不是平台限制：33–37 都能申请 `REQUEST_INSTALL_PACKAGES`。

[^c10]: **MCP 连接**：客户端 `app/src/main/kotlin/io/github/mangi/eta/agent/mcp/McpHttpClient.kt:24`，端点校验 `:53-54`（`validateMcpEndpoint` 后再拼 query 凭据），复用宿主连接池但 `:61-65` 关掉 `followRedirects` / `followSslRedirects`，避免凭据被带到别的源。API 37 一列有已知缺口：`app/src/main/kotlin/io/github/mangi/eta/agent/device/LocalNetworkPermission.kt:16-17` 的 `ACCESS_LOCAL_NETWORK` 判定只被 `app/src/main/kotlin/io/github/mangi/eta/agent/tool/AgentLocalTools.kt:150` 传给 Web 工具，MCP 客户端没接这道判断——局域网 MCP server 在 Android 17 上可能被系统挡掉。缺口记录不等于设备结论，37 列仍只能记「未测」，且必须优先在实机上验证这一项。

[^c11]: **语音窗**：胶囊/展开结果由 overlay 承载 `app/src/main/kotlin/io/github/mangi/eta/agent/voice/EtaAssistantOverlayService.kt:675`，按版本挑 activity options——`:1319-1326`（≥35 走 `VANILLA_ICE_CREAM`，≥36 加 `..._ALLOW_IF_VISIBLE`）、`:1336-1343`（≥34、≥36 两级），`:1345` `runCatching { pendingIntent.send(...) }` 失败不崩；系统侧 `app/src/main/kotlin/io/github/mangi/eta/agent/voice/EtaVoiceInteractionService.kt:28` 在 `SDK_INT >= 37` 才 `setInvocationEffectEnabled(true)`；识别分支 `app/src/main/kotlin/io/github/mangi/eta/agent/voice/EtaRecognitionService.kt:124`、`app/src/main/kotlin/io/github/mangi/eta/agent/voice/EtaSpeechInput.kt:211`。代码已按版本分支，但「能不能被系统助手唤起」只有实机说了算 → 五列「未测」。

## 5. 验收前置条件（每一格都必须记）

实机运行时，每个「未测」格要落成一条记录，字段缺一不可：

| 字段 | 取法 | 说明 |
| --- | --- | --- |
| 机型 | `adb shell getprop ro.product.manufacturer` + `ro.product.model` | 厂商 ROM 的差异比 API 版本更能决定成败 |
| ROM 版本 | `adb shell getprop ro.build.display.id`、`ro.build.version.incremental` | 同一 API 的 ROM 行为可能完全不同 |
| Android API | `adb shell getprop ro.build.version.sdk` | 必须与列头一致，禁止跨列归并 |
| 系统字号/字体缩放 | `adb shell settings get system font_scale`、`ro.sf.lcd_density` | 与「320×568@200% 合成渲染」分列记录，后者不算设备证据 |
| 权限授予状态 | `adb shell dumpsys package io.github.mangi.eta \| grep -E "granted\|op="`，另记无障碍是否开启、是否 root、`SYSTEM_ALERT_WINDOW` 是否 allow | 权限被撤回后能否恢复要单独再记一次 |
| 证据 | 截图 PNG + `dumpsys` 文本 + `logcat` 片段，存 `docs/research/eta-improvement-20261128/evidence/<YYYYMMDD>/<device>/<能力域>/` | 只留结论不留证据的记录视为未测 |
| 时间 | ISO 8601 + 时区（如 `2026-11-30T14:05+08:00`） | 与构建 sha 一起写，便于复现 |
| 被测版本 | `git rev-parse --short HEAD` + APK 的 sha256（`app/src/main/kotlin/io/github/mangi/eta/agent/diagnostics/ReleaseIdentityReader.kt:38-52` 已能算） | 换构建就必须重测，不能沿用旧结论 |

工单特别要求分开表述的两件事：**320×568 / 200% 下的原生渲染 + 合成 MotionEvent** 属于渲染回归，可用脚本复现；**真机系统字号 / 物理触摸**属于设备事实，只能用上表字段记录。二者不得互相顶替。

## 6. 未测与阻塞

| 阻塞项 | 为什么现在过不去 | 最小解锁清单 |
| --- | --- | --- |
| API 33 整列 | 无 arm64 Android 13 真机 | 1 台 API 33 arm64 机型（不必 root；灵屏在该列本就不支持），授予无障碍 + 悬浮窗 + 通知，跑 11 域 |
| API 34 整列 | 无 Android 14 真机；灵屏需要 root（`app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenSession.kt:585`） | 1 台 API 34 + root，另备 1 台无 root 作对照，验证 `DEVICE_UNSUPPORTED` / `ROOT_REQUIRED` 的实际提示 |
| API 35 / 36 整列 | 无对应版本真机 | 各 1 台；36 列额外验 `app/src/main/kotlin/io/github/mangi/eta/agent/tool/AgentToolCapabilities.kt:152` 的热点能力位与语音 options 的 `ALLOW_IF_VISIBLE` 分支 |
| API 37 整列 | 无 Android 17 真机；且 `ACCESS_LOCAL_NETWORK` 未接入 MCP | 1 台 API 37；跑 `app/src/main/kotlin/io/github/mangi/eta/agent/device/LocalNetworkPermission.kt:16-17` 的授权流程，重点测局域网 MCP server 与 `setInvocationEffectEnabled` 的实际效果 |
| 语音窗（全列） | 需要把 ETA 设为系统默认助理，普通安装做不到 | 一台允许设置默认助理的 ROM，或 `adb shell settings put secure voice_interaction_service <component>`；否则该行永远只能「未测」 |
| 应用内升级（全列） | 不是硬件问题：仓库里没有安装代码 | 无需设备。要支持就另开工单补 `PackageInstaller` + `REQUEST_INSTALL_PACKAGES`，再把 5 格从「不支持」改判 |

优先级建议：先拿下 API 33 + 一台较新 API（34 或 35），可把 55 格里约 40 格从「未测」变成有据可依的「通过/失败」；37 列单独排期，因为它同时挂着 MCP 的权限缺口。

## 7. 代码侧已完成的兜底

以下兜底都已存在，验收时不要重复造，只需验证它们在真机上的表现：

| 兜底 | 位置 | 语义 |
| --- | --- | --- |
| 虚拟屏硬门槛 | `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenSession.kt:577` | `SDK_INT < 34` 直接抛 `DEVICE_UNSUPPORTED`，不做半启动 |
| 虚拟屏三道前置 | `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenSession.kt:579-590` | 开关关 / 无 root / 被注入闸拦，各自独立错误码 |
| 灵屏创建 API 标注 | `app/src/main/kotlin/io/github/mangi/eta/agent/display/RootDisplayCommandMain.kt:29`、`:363` | `@RequiresApi(34)` + `createVirtualDisplay` |
| 截图能力位 | `app/src/main/kotlin/io/github/mangi/eta/agent/device/RootShellDeviceController.kt:720-726`、`:792-801` | API<34 明确回 `WINDOW_SCREENSHOT_UNSUPPORTED`，不冒充成功 |
| 截图 root 兜底 | `app/src/main/kotlin/io/github/mangi/eta/agent/device/RootShellDeviceController.kt:807` | `screencap -p`，8 秒超时 |
| 无障碍截图降级 | `app/src/main/kotlin/io/github/mangi/eta/agent/accessibility/AgentAccessibilityService.kt:1008` | API<34 回 `unavailable()`，上层改走别的路径 |
| 节点文本写入 + 读回校验 | `app/src/main/kotlin/io/github/mangi/eta/agent/accessibility/AgentAccessibilityService.kt:1263-1292` | `ACTION_SET_TEXT` 失败即 `ACTION_FAILED`；读回不一致回 `outcomeUnknown` |
| 灵屏文本三级降级 | `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenUiTools.kt:641-676` | 无障碍 `ACTION_SET_TEXT` → 会话 action=text → root 注入 |
| 灵屏 root 文本注入 | `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenRootTextInput.kt:16-36`、`:38-62` | `su 2000 app_process`，超长拒绝；剪贴板 + `KEYCODE_PASTE` 结果标 `verified=false` |
| 悬浮窗权限与类型降级 | `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindow.kt:551-552`、`:1861-1869` | OVERLAY 优先、`TYPE_PHONE` 兜底、缺权限时发跳转 Intent |
| insets 监听降级 | `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenFloatWindowEnvironment.kt:21-45` | API<R 退化全屏；`runCatching` 包住 `currentWindowMetrics` / `getInsets` |
| WakeLock 双重 runCatching | `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenWakeLock.kt:46-74` | 取/放失败只记 VscrDiag，不打断会话 |
| 前台服务类型降级 | `app/src/main/kotlin/io/github/mangi/eta/agent/runtime/AgentExecutionService.kt:47-57` | ≥34 用 specialUse 三参 `startForeground`，否则两参；捕获 `RuntimeException` 记 `startRejected` |
| 通知 API 降级 | `app/src/main/kotlin/io/github/mangi/eta/agent/automation/AgentTaskJobService.kt:118-125`、`:221` | ≥34 `setNotification(params,...)`，否则 `manager.notify`；低版本走取消分支 |
| 持久任务 | `app/src/main/kotlin/io/github/mangi/eta/agent/automation/AgentTaskScheduler.kt:172-177` | `setPersisted(true)`，重启后由 `BOOT_COMPLETED` 重建 |
| 语音窗口按版本选 options | `app/src/main/kotlin/io/github/mangi/eta/agent/voice/EtaAssistantOverlayService.kt:1319-1345` | ≥35/≥36 两处 options 分支 + `runCatching` 发 pendingIntent |
| 语音交互效果开关 | `app/src/main/kotlin/io/github/mangi/eta/agent/voice/EtaVoiceInteractionService.kt:28` | 仅 `SDK_INT >= 37` 调 `setInvocationEffectEnabled` |
| 本地网络权限判定 | `app/src/main/kotlin/io/github/mangi/eta/agent/device/LocalNetworkPermission.kt:16-17` | `< 37` 回 `NOT_REQUIRED`；`≥ 37` 查 `ACCESS_LOCAL_NETWORK`（当前只喂 Web 工具，见 [^c10]） |
| 通知权限判定 | `app/src/main/kotlin/io/github/mangi/eta/agent/display/VirtualScreenNotification.kt:20-21`、`:63-67` | ≥33 才查 `POST_NOTIFICATIONS`，未授予时静默跳过 |
| 签名/包信息读取兜底 | `app/src/main/kotlin/io/github/mangi/eta/ui/settings/AboutVersionPanel.kt:141`、`app/src/main/kotlin/io/github/mangi/eta/ui/screens/diagnostics/InstalledBuildIdentity.kt:34-38` | `runCatching` 读 `getPackageInfo` / `signingInfo`，失败不崩 |
| APK 身份读取兜底 | `app/src/main/kotlin/io/github/mangi/eta/agent/diagnostics/ReleaseIdentityReader.kt:38-52` | SHA-256 计算失败留 `null`，UI 显示「未核验」而不是编一个值 |
| 自检四态 | `app/src/main/kotlin/io/github/mangi/eta/ui/screens/selfcheck/FeatureSelfCheckScreen.kt:65-76` | `OK` / `UNKNOWN`(未实测) / `PLATFORM`(系统不提供读数) / `MISSING`，本身就是「不许把未测写成通过」的约束 |

## 8. 复现与校验

```bash
# 本轮定位门控用过的检索（逐条都跑过）
rg -n "SDK_INT|Build.VERSION_CODES|@RequiresApi" app/src/main/kotlin
rg -n "REQUEST_INSTALL_PACKAGES|PackageInstaller|canRequestPackageInstalls" app/src/main
rg -n "TYPE_APPLICATION_OVERLAY|canDrawOverlays" app/src/main/kotlin
rg -n "ACCESS_LOCAL_NETWORK" app/src/main/kotlin

# 文本编码校验（本文件必须通过）
python scripts/check_text_encoding.py docs/research/eta-improvement-20261128/ETA-22-能力矩阵.md
```

## 9. 与工单验收条目的对应

| 工单验收条目 | 本文件对应 |
| --- | --- |
| 每格填通过/失败/未测/不支持及机型、ROM、时间、证据 | §3 矩阵 + §5 字段表（设备记录栏目留待实机填写，不预填） |
| 至少一台 API33 与一台较新 API 设备 | §6 最小解锁清单；本轮如实记「无设备」，未用模拟器顶替 |
| 320×568/200% 原生渲染+合成 MotionEvent 与真机字号/物理触摸分开表述 | §5 末尾明确分离，合成结果不计入设备证据 |
| APK 身份、签名升级及权限被撤回后恢复均有记录 | §5「被测版本」行 + §7 的 `ReleaseIdentityReader` / `InstalledBuildIdentity` 兜底；升级一项见 §6 |
| 降 minSdk 另立可行性结论 | 本文件不涉及；`minSdk` 仍为 33（`app/build.gradle.kts:68`），Android 12 属独立研究项 |
