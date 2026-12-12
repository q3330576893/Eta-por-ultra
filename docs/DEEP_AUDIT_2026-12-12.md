# 源码深审整改记录（2026-12-12）

对应工单：`Eta-Ultra-Source-Deep-Audit-Tickets-20261212.csv`（ETA2-001 ~ 025）。
本文件只记录**已经落到代码里**的改动，以及**明确决定不改**的项和原因，方便下次接手时不用重读一遍 diff。

## 一、数据安全

### ETA2-001 数据库不再静默清库

以前 `EtaDatabase` 挂了 `fallbackToDestructiveMigration(dropAllTables = true)`：只要出现缺迁移、降级安装、或恢复了更高版本的备份，Room 会**直接把所有表删掉重建**，用户会话、记忆、角色卡全没了，而且没有任何提示。

现在的处理：

- 去掉破坏性回退，改为在打开数据库时主动触发一次迁移检查；
- 捕获到版本不兼容后，把 `eta.db`、`-wal`、`-shm`、`-journal` **改名**成 `*.broken-<时间戳>` 保留在原目录（改名失败就退化为“复制后删除原文件”，仍然不丢数据）；
- 再重建一个新库，并记一条 `DbRecovery` + `EtaTrace`，自检页和诊断包能看到“曾经保留过一份旧库”。

同时打开了 `exportSchema = true`，schema 快照落在 `app/schemas/`，以后漏登记迁移在 review 阶段就能看见。

### ETA2-002 / ETA2-023 备份一致性解压上限

- 导出全量包前先执行 `PRAGMA wal_checkpoint(TRUNCATE)`：否则包里的 `eta.db` 可能落后于 `-wal`，还原后像是“少了最后几条会话”。
- 还原时加了四道闸：包体积 ≤ 512MB、条目数 ≤ 2 万、单文件 ≤ 256MB、解压总量 ≤ 2GB。恶意或损坏的 zip 不会再把缓存盘写满。
- 单独取 `eta-backup.json` 时按 64MB 截断，不再整条解压。

### ETA2-005 Provider API Key：本轮**不改**，原因如下

审计报告里建议“加密存储”，实际读代码后发现两条硬约束：

1. `RuntimeConfigRepository` 会把含 Key 的运行时配置写进 **LSPosed 远程配置**（`Prefs.GROUP = "eta_prefs"`），供宿主进程（小布/小爱/Vivo 助手）直接发请求。Android Keystore 的密钥**跨不了进程**，一加密宿主就读不到，语音链路直接废。
2. 如果只加密 Room 里的 `api_key`，换机还原时新设备解不开旧密文，用户会**静默丢 Key**，比明文存储更糟。

所以本轮的结论是：不做字段级加密，改为在文档里写清“备份文件包含 API Key，不要外传”。如果确实要脱敏，正确做法是产品层面加一个“导出备份时剔除密钥”的开关（需要三语字符串和 UI），留待后续。

## 二、权限边界

### ETA2-003 Runtime 服务 start 令牌

`AgentRuntimeService` 必须保持 `exported=true`（跨进程绑定要走 Messenger）。但不能让外部应用随随便便 `startService` 来停止/注入/刷新会话，所以：

- 所有带 action 的 start 必须携带**进程内随机令牌**（`EXTRA_START_TOKEN`）；
- 系统重启的 null intent 与 `ACTION_KEEP_ALIVE` 没有副作用，照旧放行；
- 通知栏的 PendingIntent 由本应用自己创建，令牌随 Intent 封存，不受影响。

### ETA2-004 文件/终端边界

- `LocalFileToolBackend` 新增 `protectedRoots`，命中即抛 `PROTECTED_PATH`；
- 生产环境把应用自己的 `shared_prefs` 和 `databases` 传进去——那里有 API Key 和全部会话数据，模型应该走脱敏后的专用工具，而不是直接读文件。

终端的 root 边界本轮没有再收紧：现有实现已经按 `identity`（user/root）和环境（android/linux）分开校验，再改会影响正常用法。

### ETA2-012 WebView 加固

- `browser_use` 的 `navigate` 只放行 `http/https`，`file://`、`content://`、`intent://`、`javascript:` 一律拒绝，并把 scheme 回给模型；
- 关闭本地文件访问、content 访问、混合内容降级、第三方 Cookie、页面自动弹窗；开启 Safe Browsing。

### ETA2-013 fetch_url 防内网访问（SSRF）

- 默认拒绝回环、内网、链路本地、组播、运营商 NAT 段；
- 字面量 IP 在入口校验，域名在 **DNS 解析处**校验（防 rebinding），每一跳重定向重新判断；
- 只有用户授予“本地网络”权限后才放行；被拒时返回 `WEB_PRIVATE_NETWORK_BLOCKED` 并附带 `local_network_access` 状态；
- 用户在设置页填的自建接口（可能是内网地址）按“已授权”校验，真正发请求时仍按当时权限再拦一次。

## 三、稳定性与性能

### ETA2-010 重任务闸门单次释放

`HeavyCommandGate` 改用“持有令牌 + CAS”：残留自检和原线程 `finally` 只会有一个真正 `release()`，不会再把 `Semaphore(1)` 放成 permits=2。

### ETA2-011 主循环兜底

主循环原本没有任何轮次上限，模型反复调用同一个工具只能靠用户手动停止。现在超过 400 轮会自动停止并给出明确提示；正常任务远达不到这个数。

### ETA2-014 观察图片预算

一次工具观察的图片总字节超过 10MB 时，丢弃最早的图、保留最新的，并在消息里告诉模型“裁掉了几张”，避免整轮被 413 打断。

### ETA2-007 / 008 设置读取

- 主线程不再 `runBlocking` 读 DataStore；拿不到快照时用安全默认值；
- 设置读取合并成带写入序号的内存快照，所有写入走统一出口并在写后作废快照，所以“改设置 → 下一次读取”立刻是新值。

### ETA2-009 会话列表

- 会话索引直接按最新消息关联首块预览，不再先对全库所有消息的首块各截一次；
- 保存对账只读定长列，不再整列读 `roleplay` / `revisions` 这类大字段。

## 四、确认“已经做过”、本轮不再动

| 工单 | 现状 |
| --- | --- |
| ETA2-006 工具闸门分类 | `AgentToolGate` 已按只读/独占分类，只读工具直接放行 |
| ETA2-016 Lint 基线 | 现有 lint 已在 CI 阻断，未额外加严，避免误伤 |
| ETA2-019 FileProvider / 明文网络 | FileProvider 已 `exported=false`；`cleartextTrafficPermitted=true` 是**有意保留**（自建模型多为 http），不改 |
| ETA2-021 无障碍降频 | 滚动事件已由 `ScrollEventObservationGate` 限定在“Eta 自己滚动后的验证窗口”内，其余事件只做计数 |
| ETA2-022 灵屏内存 | 虚拟屏会话结束时已回收，本轮未再改 |

## 五、验证方式

本机没有 JDK 25 / SDK 37，所以先在本地补齐环境（JDK 25 + Android SDK 37），再按 CI 同样的三条命令跑：

```
./gradlew --no-daemon --continue :app:lintDebug :app:testDebugUnitTest :app:assembleDebug
```

过程中发现并修复了一个真实回归：`AgentWebTools` 与可配置后端各自调用 `validateUrl` 的默认参数（默认拒绝内网），导致已授权本地网络的用户仍被拦在校验这一步，`AgentWebToolsTest` 有 6 个用例失败。修复后统一从 transport 读取授权状态。

## 六、后续建议（按性价比）

1. 备份导出增加“是否包含 API Key”开关（产品决策 + 三语字符串）。
2. 终端 root 命令增加“工作区 jail + 敏感路径每次确认”，需要 UI 配合。
3. `AgentLoop` 的工具 schema 渐进加载（ETA2-015），能省不少 token，但要小心兼容现有工具调用协议。
4. 巨石文件拆分（`AgentAccessibilityService` 10 万字符级）建议单独开一轮，配合单测保护。
