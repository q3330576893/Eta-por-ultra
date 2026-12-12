# 源码深审整改记录（2026-12-12）

对应工单：`Eta-Ultra-Source-Deep-Audit-Tickets-20261212.csv`（ETA2-001 ~ 025）。
本文件记录哪些工单**已经落到代码里**、哪些**看过之后决定不改**（以及原因）、哪些**还没做**，方便下次接手时不用重读一遍 diff。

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

所以本轮的结论是：不做字段级加密。如果确实要脱敏，正确做法是产品层面加一个“导出备份时剔除密钥”的开关（需要三语字符串和 UI），留待后续决定。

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

### ETA2-012 浏览器加固

- `browser_use` 的 `navigate` 只放行 `http/https`，`file://`、`content://`、`intent://`、`javascript:` 一律拒绝，并把 scheme 回给模型；
- 关闭本地文件访问、content 访问、混合内容降级、第三方 Cookie、页面自动弹窗；开启 Safe Browsing。

**没做的部分：跨会话 Cookie 隔离。** Android 的 `CookieManager` 是全应用单例，做不到“每个会话一套 Cookie”；可行的做法是“切换会话归属时清空 Cookie 和 WebStorage”，代价是用户在网页里登录的状态会丢。这属于产品取舍，需要你拍板后再做。

### ETA2-013 fetch_url 防内网访问（SSRF）

- 默认拒绝回环、内网、链路本地、组播、运营商 NAT 段；
- 字面量 IP 在入口校验，域名在 **DNS 解析处**校验（防 rebinding），每一跳重定向重新判断；
- 只有用户授予“本地网络”权限后才放行；被拒时返回 `WEB_PRIVATE_NETWORK_BLOCKED` 并附带 `local_network_access` 状态；
- 用户在设置页填的自建接口（可能是内网地址）按“已授权”校验，真正发请求时仍按当时权限再拦一次。

### ETA2-018 FileProvider / 明文网络：本轮**不改**

`eta_file_paths.xml` 里的 `files-path "."`、`root-path /data/local/tmp/eta/`、`external-path "."` 看着很宽，但都有实际用途（工作区产物直接分享、SD 卡上的 MD 交给外部编辑器）。FileProvider 本身 `exported=false`，别的应用拿不到授权就打不开这些路径。收窄路径会直接让分享/外置编辑功能失效，收益不明显，所以保持现状。`cleartextTrafficPermitted=true` 也是有意保留（自建模型多为 http）。

## 三、稳定性与性能

### ETA2-010 重任务闸门单次释放

`HeavyCommandGate` 改用“持有令牌 + CAS”：残留自检和原线程 `finally` 只会有一个真正 `release()`，不会再把 `Semaphore(1)` 放成 permits=2。

### ETA2-011 主循环兜底

主循环原本没有任何轮次上限，模型反复调用同一个工具只能靠用户手动停止。现在超过 400 轮会自动停止并给出明确提示；正常任务远达不到这个数。工单里还提到“达到上限后让用户选继续/停止”和“单次运行的 token/时长预算”，这两项没做。

### ETA2-014 请求体超限（413）

分两层处理：

1. **发送前**：一次工具观察的图片总字节超过 10MB 时，丢弃最早的图、保留最新的，并在消息里告诉模型“裁掉了几张”。
2. **被拒后**：接口回 HTTP 413 且请求里带图时，去掉图片**立刻重发一次**（不等待、不改会话历史），并留一句说明让模型知道“这次没看到图”。重发成功后，本次运行的图片预算**减半**（最低 512KB），后面几轮就不会反复“发大包 → 被拒 → 丢图”。

两个例外：用户关了自动重试（每次运行只请求 1 次），或者托管工具已经开始执行（重放会重复副作用），这两种情况不重发，直接失败并给出“请求体过大，请减少截图数量或换接口”的提示——以前这里显示的是“请检查接口地址与账户状态”，会把人带偏。

### ETA2-007 / 008 设置读取

- 主线程不再 `runBlocking` 读 DataStore；拿不到快照时用安全默认值；
- 设置读取合并成带写入序号的内存快照，所有写入走统一出口并在写后作废快照，所以“改设置 → 下一次读取”立刻是新值。

### ETA2-009 / 019 会话列表

- 会话索引直接按最新消息关联首块预览，不再先对全库所有消息的首块各截一次；
- 保存对账只读定长列，不再整列读 `roleplay` / `revisions` 这类大字段。

工单里建议的 `(pinned, updated_at)` 索引没有加：会话表通常只有几百到几千行，排序不是瓶颈，而加索引要再升一次数据库版本，不值得为它多一次迁移。

### ETA2-020 请求快照瘦身

请求快照（提示词工作室里“对比生效提示词”用的）以前每份都把 system 全文和全部工具描述复制一遍，约 200KB 一份、默认留 20 份。现在：

- 大段正文按“配置指纹”只存一份共用文件，快照本身只留指纹、计数和每条消息的长度（几百字节）；
- 读取时自动把正文合并回去，详情页、对比页、`PromptIntegrityGuard` 的护栏检查看到的形状和以前完全一样；共用文件丢失时退化为“只有计数”，不会整份打不开；
- 统计消息长度时不再把带截图的消息整段 base64 拼成字符串。

默认保留份数没有改成 0：`PromptIntegrityGuard` 的“护栏句子缺失”和“越狱特征”两项检查依赖最新一份快照的 system 全文，默认关掉等于悄悄关掉这两项检查。

## 四、确认“已经做过”、本轮不再动

| 工单 | 现状 |
| --- | --- |
| ETA2-006 工具闸门分类 | `AgentToolGate` 已按只读/独占分类，只读工具直接放行 |
| ETA2-017 Lint 基线 | 现有 lint 已在 CI 阻断错误；基线清理是独立的一轮体力活，没动 |
| ETA2-021 无障碍降频 | 滚动事件已由 `ScrollEventObservationGate` 限定在“Eta 自己滚动后的验证窗口”内，其余事件只做计数 |

## 五、本轮没做的工单

| 工单 | 原因 |
| --- | --- |
| ETA2-012 Cookie 隔离 | 需要产品决定是否接受“切会话就掉登录” |
| ETA2-011 的 token/时长预算与“继续”选项 | 需要新的事件和 UI，留到下一轮 |
| ETA2-015 工具 schema 渐进加载 | 5–8 人日量级，要动工具调用协议，必须单独一轮并配齐测试 |
| ETA2-016 巨石文件拆分 | 10–15 人日量级，同样需要单独一轮 |
| ETA2-022 灵屏多开内存压测 | 需要真机压测，代码侧没有明确的小改动可做 |
| ETA2-025 外部能力移植 | 属于预研，按能力簇单独立工单 |

## 六、验证方式

本机没有 JDK 25 / SDK 37，所以先在本地补齐环境（JDK 25 + Android SDK 37），再按 CI 同样的三条命令跑：

```
./gradlew --no-daemon --continue :app:lintDebug :app:testDebugUnitTest :app:assembleDebug
```

过程中发现并修复了一个真实回归：`AgentWebTools` 与可配置后端各自调用 `validateUrl` 的默认参数（默认拒绝内网），导致已授权本地网络的用户仍被拦在校验这一步，`AgentWebToolsTest` 有 6 个用例失败。修复后统一从 transport 读取授权状态。

## 七、后续建议（按性价比）

1. 浏览器“切会话清 Cookie”是否可接受，拍板后半天能做完。
2. 备份导出增加“是否包含 API Key”开关（产品决策 + 三语字符串）。
3. 主循环达到上限时给“继续 / 停止”的选择，并补单次运行的 token 预算提示。
4. 终端 root 命令增加“工作区 jail + 敏感路径每次确认”，需要 UI 配合。
5. `AgentLoop` 的工具 schema 渐进加载（ETA2-015），能省不少 token，但要小心兼容现有工具调用协议。
6. 巨石文件拆分（`AgentAppState` 4281 行、`AgentAccessibilityService` 2334 行）建议单独开一轮，配合单测保护。
