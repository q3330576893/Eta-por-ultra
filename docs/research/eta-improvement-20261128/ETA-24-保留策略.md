# ETA-24 构建、测试与安装包产物保留策略

工单：ETA-24「给构建、测试与安装包产物设保留策略」。
交付物：`scripts/prune_build_artifacts.py`（工具）与 `scripts/test_prune_build_artifacts.py`（夹具测试），本文件为策略与实测记录。
本工单没有改动 `build.gradle.kts`、没有改动任何已跟踪文件、没有提交也没有推送。

## 1. 结论先说

- 工具默认就是 **dry-run**：只打印 `path | files | bytes | reason` 表格与合计，一个文件都不删；只有显式 `--apply` 才逐文件 `unlink()`。
- 只在固定的候选区内工作，且永远不会越过仓库根；`.gradle/`、`.git/`、符号链接/联接点（junction）一律不在范围内。
- 永不删除、也不列为可删的对象：git 已跟踪文件、`.git/`、`*.keystore`/`*.p12`/`*.jks`、`dist/` 或 `docs/` 下的发布元数据（`release-info.json`、`SHA256SUMS.txt`、`release-notes.md`）、`*/diagnostics/*` 用户导出目录、以及按 mtime 最新的 N 个报告目录与 N 个 `*.apk`。
- 疑似正在构建的候选（内部有文件在 `--min-age-minutes` 内被改过，默认 10 分钟）整项跳过，并在 `reason` 里写清是哪个文件、多少分钟前被动过。
- 失败语义：任一文件删除失败 → 退出码 1，并打印 `[failed] 路径: 错误文本`；配置错误（根不是 git 仓库、`--include` 越界）→ 退出码 2；其余情况 0。
- 幂等：同一棵树上第二次运行报告 `TOTAL candidates: 0 items | 0 files`，退出码 0。

## 2. 用法

```text
python scripts/prune_build_artifacts.py                     # 默认 dry-run，等价 --dry-run
python scripts/prune_build_artifacts.py --json              # 机器可读的计划
python scripts/prune_build_artifacts.py --keep-reports 5 --keep-apks 2
python scripts/prune_build_artifacts.py --include custom-cache --include build/tmp
python scripts/prune_build_artifacts.py --apply             # 唯一会删文件的开关
```

| 参数 | 默认 | 含义 |
| --- | --- | --- |
| `--root PATH` | 脚本所在仓库根 | 目标仓库根，必须是 git 仓库根（否则退出码 2） |
| `--dry-run` | 默认行为 | 只报告；与 `--apply` 互斥（同时给出走 argparse 的用法错误，退出码 2） |
| `--apply` | 关 | 逐文件删除候选，打印逐条回执 |
| `--keep-reports N` | 3 | 按 mtime 保留最新 N 个报告目录（`*/reports`、`*/test-results` 的直接子目录） |
| `--keep-apks N` | 3 | 按 mtime 保留最新 N 个 `*.apk` |
| `--min-age-minutes M` | 10 | 最近 M 分钟内被改过的候选视为"正在构建"并跳过，M 可为小数 |
| `--include PATH` | 空，可重复 | 追加候选目录（相对根）；`..`、绝对路径、`.gradle`/`.git` 会被拒绝 |
| `--json` | 关 | 输出单份 JSON（`schemaVersion`、`mode`、`scopes`、`options`、`summary`、`items`；`--apply` 时另有 `deletions`、`reclaimedBytes`、`freeBytesBefore/After/Delta`） |

退出码：`0` 成功（含 dry-run 与幂等的第二次运行）、`1` 有删除失败、`2` 配置/参数错误。

## 3. 候选区：可重建 vs 受保护

候选区（只有这些，外加 `--include`）：

| 区域 | 归类 | 说明 |
| --- | --- | --- |
| `app/build/reports/` | 可重建 | Android Lint/测试报告，`--keep-reports` 保护的目录除外 |
| `app/build/test-results/` | 可重建 | JUnit XML，`--keep-reports` 保护的目录除外 |
| `app/build/outputs/apk/` | 可重建 | 旧 APK 与 `output-metadata.json`；最新 N 个 `*.apk` 受保护 |
| `build/` | 可重建 | Gradle 根项目构建输出、`build/reports`、工具夹具等 |
| `dist/`、`dist-preview/` | 部分可重建 | 只有三个元数据文件名受保护，其余按陈旧度处理（见 §6 取舍） |
| `build/reverse-validation/` | 可重建 | 已被 `build/` 覆盖（作用域去重），实际按 `build/` 的一部分处理 |
| `.gradle/` | 不在范围 | 明确排除：它是 Gradle 的共享缓存/守护进程状态，不属于"可重建产物"语义 |

受保护清单（`reason` 字符串即 JSON/表格里的取值）：

| 判据 | reason | 备注 |
| --- | --- | --- |
| `git ls-files -z` 命中的路径（大小写不敏感比较） | `git-tracked` | 逐文件判定，整个候选只要还有可删文件就仍是 candidate |
| 路径含 `.git` 分量 | `git-directory` | 同时 `os.walk` 不下钻 |
| 后缀 `.keystore`/`.p12`/`.jks` | `signing-material` | AGENTS.md 要求签名材料不入库，误删不可恢复 |
| `dist/`、`docs/` 首层下的 `release-info.json`/`SHA256SUMS.txt`/`release-notes.md` | `release-metadata` | 严格按文件名匹配 |
| 路径中间出现 `diagnostics` 目录 | `user-diagnostics-export` | 用户导出的诊断包 |
| 全局最新 N 个报告目录 | `keep-newest-report` | 报告目录 = `*/reports`、`*/test-results` 的直接子目录 |
| 全局最新 N 个 `*.apk` | `keep-newest-apk` | 与所在目录无关 |
| 符号链接/联接点、非普通文件、无法读取 | `symlink-or-junction`/`not-a-regular-file`/`unreadable: …` | 只报告，不进入删除 |
| 有文件在 `--min-age-minutes` 内改动 | `active-build: <相对路径> modified X.X min ago` | 整项 `status=active` |

判定顺序（`_classify`）：空目录 → 不出现；有"新鲜"文件 → `active`；命中报告保留 → `keep-newest-report`；否则逐文件套用上面四条内容判据 + APK 保留，全受保护 → `protected`/`keep`，否则 `candidate`（`deletable` 列出将删文件，`kept` 计入 `protectedFiles/Bytes`）。

"最新"的排序键是**目录内文件的最大 mtime**（`keep-newest-report`）与**文件自身 mtime**（`keep-newest-apk`），平手时按路径字典序，避免同一 mtime 下结果抖动。之所以不用目录 mtime：Gradle 的后台 GC 会刷新目录时间戳但不写内容，用目录 mtime 会把"其实很旧"的报告误判成最新。

## 4. 删除协议

1. `--apply` 先用同一份 `Options` 重新 `compute()` 一次，得到"此刻"的分类表；只有同时满足下列条件的文件才会被删：
   - 仍在重新计算出的 `deletable` 集合里（分类没变）；
   - `(size, mtime_ns)` 与规划时一致；
   - 仍不是符号链接/联接点；
   - `resolve(strict=True)` 之后仍在仓库根内。
2. 每个文件一次 `Path.unlink()`；不删目录、不递归 `rmtree`，所以空目录会留下（第二次运行因此报告 0 候选）。
3. 回执三态：`[deleted] 路径 (大小)`、`[skipped] 路径: 原因`（重新校验发现过期）、`[failed] 路径: 异常类型: 错误文本`。
4. 汇总打印 `reclaimed:`（按计划删掉的文件字节和）、`skipped`/`failed` 计数，以及 `shutil.disk_usage` 的前后可用空间与差值；后者只是参考，文件系统记账可能滞后，**逻辑回收量与物理可用空间增量不是一回事**。
5. 任一 `failed` → 退出码 1。

## 5. 本机实测（都是真的跑过的）

环境：Windows，PowerShell 5.1，`python` 3.14.4，git 2.54.0；仓库 `C:\Users\Administrator\Desktop\Eta-por-main\Eta-por-main`。

### 5.1 单元测试

```text
> python scripts/test_prune_build_artifacts.py
............
----------------------------------------------------------------------
Ran 12 tests in 4.512s

OK          # 退出码 0
```

12 个用例覆盖：默认 dry-run 不删任何东西、显式 `--dry-run` 同样不删、`--apply` 只删陈旧候选、git 跟踪 + `release-info.json`/`SHA256SUMS.txt` + `x.keystore` + `*/diagnostics/*` 全部存活、`build/reports` 内 1 分钟前的新文件使整项 `active` 并保留同目录旧文件、报告与 APK 各保留最新 2 个、删完后第二次运行 0 候选、只读文件删除失败退出 1、`--json` 结构与字节数、`--include` 可重复且拒绝 `..`/`.gradle`/绝对路径/越界路径、根不是 git 仓库时失败、`--dry-run --apply` 互斥。
其中只读文件用例在本机**没有被 skip**：`os.chmod(path, stat.S_IREAD)` 之后 `unlink()` 抛 `PermissionError`，工具打印 `[failed] ...`、`RESULT: 1 deletion(s) failed`、退出码 1，证明失败路径可达。

### 5.2 真实仓库 dry-run（只读）

```text
> python scripts/prune_build_artifacts.py --dry-run     # 退出码 0，未删任何文件
CANDIDATES 摘录：
app/build/outputs/apk/debug | 1 | 425 B | stale-regenerable (keeps 1 protected: keep-newest-apk)
app/build/outputs/apk/release | 3 | 31.2 KiB | stale-regenerable (keeps 1 protected: keep-newest-apk)
app/build/reports/lint-results-debug.sarif | 1 | 1.3 MiB | stale-regenerable
build/linux-tools-host-fixture | 22 | 91.0 KiB | stale-regenerable
dist/local-3.5.0 | 1 | 1.1 KiB | stale-regenerable (keeps 3 protected: release-metadata)
dist/release-signature.txt | 1 | 2.1 KiB | stale-regenerable
dist/v3.5.0.4 | 2 | 2.3 KiB | stale-regenerable (keeps 2 protected: release-metadata)
PROTECTED 摘录（第二次运行，恰逢另一个 Gradle 测试任务在写报告）：
app/build/reports/resources_config_map_file | 1 | 3.4 KiB | keep-newest-report
app/build/reports/tests | 8 | 34.0 KiB | active-build: app/build/reports/tests/testDebugUnitTest/…/index.html modified 0.5 min ago
app/build/test-results/testDebugUnitTest | 6 | 9.2 KiB | active-build: app/build/test-results/testDebugUnitTest/TEST-…ReasoningTest.xml modified 0.5 min ago
build/reports | 48 | 10.8 MiB | active-build: build/reports/problems/problems-report.html modified 0.5 min ago
dist/release-info.json | 1 | 718 B | release-metadata
dist/SHA256SUMS.txt | 1 | 81 B | release-metadata
TOTAL candidates: 12 items | 36 files | 2.8 MiB
TOTAL protected: 7 items | 73 files | 61.8 MiB
DRY-RUN: 0 files deleted; re-run with --apply to delete the candidates above.
```

第一次运行（同一仓库、构建空闲时）是 `TOTAL candidates: 13 items | 84 files | 13.6 MiB`、`TOTAL protected: 6 items | 1011 files | 55.3 MiB`，其中 `app/build/reports/tests` 有 546 个文件、`test-results` 有 454 个，都属于 `keep-newest-report`。两次数字不同不是工具不稳定，而是这中间另一个工单的 `:app:testDebugUnitTest` 真的在跑：它把两个报告目录重写成 8 个/6 个文件，并刷新了 `build/reports/problems`，于是这三项被 `active-build` 规则整体拦下（`build/reports` 里那 47 个 configuration-cache 文件也因此没被列入可删）。这正好验证了"正在构建的目录绝不删"这一条。

这也说明：**dry-run 的数字是快照**，构建一跑就变；任何批量清理前都应以当下这一次 dry-run 的表为准，而不是引用文档里的旧数字。

### 5.3 `--apply` 的唯一一次实跑：临时夹具（`tempfile.mkdtemp`），不是真实仓库

夹具含：陈旧报告、陈旧 `test-results`、两个 APK（旧/较新）、`dist/preview.zip`、`release-info.json`、`SHA256SUMS.txt`、`build/x.keystore`、`build/diagnostics/export.zip`、1 分钟前写入的 `build/active/session.bin`，并 `git init` + `git add -f app/build/reports/old/report.html`。

```text
> python scripts/prune_build_artifacts.py --root <temp fixture> --apply --keep-reports 0 --keep-apks 1
[deleted] app/build/outputs/apk/release/Eta-old.apk (400.0 KiB)
[deleted] app/build/test-results/testDebugUnitTest/result.bin (300.0 KiB)
[deleted] dist/preview.zip (64.0 KiB)

reclaimed: 3 files | 764.0 KiB (782336 bytes)
skipped: 0 files; failed: 0 files
free space: before 8.4 GiB, after 8.4 GiB, delta +782336 bytes (filesystem accounting may lag)
RESULT: all planned files handled; exit code 0
```

同一夹具紧接着再跑一次（dry-run）：`TOTAL candidates: 0 items | 0 files | 0 B`、退出码 0；受保护项为 `git-tracked`（报告）、`signing-material`（keystore）、`keep-newest-apk`（较新 APK）、`active-build: build/active/session.bin modified 1.1 min ago`、`user-diagnostics-export`、`release-metadata`。
关于可用空间：只有这一次临时夹具上的 `--apply` 真正测过前后可用空间，增量与逻辑回收字节一致（`+782336`）；真实仓库从未执行 `--apply`，因此本节没有真实仓库的可用空间前后对比。

## 6. 明确没做 / 取舍

- **没有**在真实仓库跑过 `--apply`；真实仓库只做过 dry-run。
- **没有**把整个 `dist/` 或整个版本目录当"发布包"保护：按工单只保护三个元数据文件名。后果是 `dist/release-signature.txt`、`dist/Eta-Reverse-Analysis-info.json`、`dist/Eta-Reverse-Analysis.skill.zip`、`dist/local-3.5.0/release-signature.txt`、`dist/v3.5.0.4/public-verification.json` 会被判为陈旧候选；如果某个 `dist/<version>` 目录必须整体保全，应先看 dry-run 表，再决定是否把 `release-signature.txt` 等加入 `RELEASE_METADATA` 或改用新的 bundle 规则。这是有意的保守边界：不擅自扩大"受保护"集合去改变删除语义。
- **没有**删除目录，也不清理空目录（幂等靠这一点，且避免误删挂载点/被占用目录）。
- **没有**按总容量或时间窗（如"只删 30 天前"）设预算；保留量只由"最新 N 个"与"陈旧 + 非活跃"决定。
- **没有**触碰 `.gradle/`、`**/build/intermediates`、`~/.gradle`、`.git/`，也没有做定时任务/CI 钩子（改 `build.gradle.kts` 超出本工单范围）。
- **没有**跟踪"曾经发布过"的 APK 台账：除 mtime 最新 N 个外，其余 APK 都属于可删；如果发布流程需要长期留档，应把它们移到 `dist/` 之外的受保护位置。
- 保留策略依赖 mtime，不读版本号或 Git 标签：`touch` 会改变判定。

## 7. 复现与回滚

```text
python scripts/test_prune_build_artifacts.py                 # 夹具测试，随便跑
python scripts/prune_build_artifacts.py                      # 真实仓库 dry-run，先看表
python scripts/prune_build_artifacts.py --json | more        # 需要核对逐文件清单时
# 确认无误后才对真实仓库执行（本工单未执行）：
# python scripts/prune_build_artifacts.py --apply
```

`--apply` 是不可逆的 `unlink()`；这些产物都在 `.gitignore` 覆盖范围内，git 无法恢复，所以默认 dry-run、并且删前逐文件重新校验 `(size, mtime_ns)`。回滚只能靠重新构建：`./gradlew :app:testDebugUnitTest`、重新打包 APK，或从 `dist/` 的发布元数据与远端制品重新取回。
