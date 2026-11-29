"""One-shot local documentation migration. Idempotent; preserves the full original history."""
from pathlib import Path
from release_metadata import update_panel

ROOT = Path(__file__).resolve().parents[1]
BASE = "https://github.com/q3330576893/Eta-por-ultra"
COMMIT = "aea88cc1ea3efe6aaba2097e9f5596b22b1dd586"
SHA = "4a84752eb71c75fb2ca3e7668f9d4785fa614e5e010724e28bf81495eca14538"
PREFIX = """# Eta Ultra 发布说明

## 当前公开发布摘要 — v3.5.6.29

来源：2026-11-28 父侧转交的既有公开发布快照，Actions `46103784089`；本次未重新联网读取、下载或签名验证。完整字段供离线一致性检查，字符串相同不构成 APK 相同。

<!-- eta-release:3.5.6.29:start -->
### v3.5.6.29

- 发布来源提交：`aea88cc1ea3efe6aaba2097e9f5596b22b1dd586`；versionCode `2026112129`。
- Android 13+ / ARM64，稳定应用 ID `io.github.mangi.eta`；固定资产 `Eta-Ultra.apk`、`SHA256SUMS.txt`、`release-info.json`。
- MCP 发现目录提供国内／国外二级页、搜索及场景筛选，配置目录共 34 项。这里描述该版本公开快照；历史开发时点说明单独保留。
- English: Release v3.5.6.29 identifies source aea88cc1ea3efe6aaba2097e9f5596b22b1dd586 and versionCode 2026112129, with 34 connector configurations and separate China/overseas discovery pages. Verify the fixed APK and metadata together.
<!-- eta-release:3.5.6.29:end -->

## 未发布草稿 — ETA 2026-11-28

<!-- eta-unreleased:start -->
本区收集当前工作树的实现回执，不自动进入任何版本正文。发布前必须经人工审阅，把已验收内容移入精确 `eta-release:<version>` 标记；缺少条目时生成器直接失败。

- ETA-01：精确版本发布正文与历史／草稿隔离，离线核对 commit/tag/README/固定资产。
- ETA-11／10／22：安装包身份与发布核验、网络诊断、设备能力验收的实际状态见本轮回执；Python/JVM/设备/远端证据分别记录。
- ETA-24：仅显式路径的产物保留计划，默认 dry-run；活跃构建、源码、签名、用户数据与验收证据受保护。
- 本轮没有公开发布、安装或推送；设备及公网资源缺失的项目保持未测。
<!-- eta-unreleased:end -->

## 历史原文（按原日期保留，不代表当前发布状态或现有能力）

<!-- eta-history:start -->
"""


def main():
    path = ROOT / "RELEASE_NOTES.md"
    original = path.read_text(encoding="utf-8")
    if "<!-- eta-history:start -->" not in original:
        path.write_text(PREFIX + original + "\n<!-- eta-history:end -->\n", encoding="utf-8", newline="\n")
    for filename, english in [("README.md", False), ("README_EN.md", True)]:
        path = ROOT / filename
        original = path.read_text(encoding="utf-8")
        old = original[original.index("<!-- release-info:start -->") + len("<!-- release-info:start -->"):original.index("<!-- release-info:end -->")].strip()
        if "<!-- release-snapshot-history -->" not in original:
            original += "\n\n<!-- release-snapshot-history -->\n" + ("## Historical download snapshot (preserved 2026-11-28)\n\n" if english else "## 历史下载快照（2026-11-28 留存）\n\n") + old + "\n"
        original = original.replace("本轮尚未公开发布，正式下载版本以顶部元数据为准。", "下面的既有能力与新增工作树实现分开验收：当前公开基线为 v3.5.6.29，本轮 ETA 改动仍是未发布草稿，下载身份以顶部快照为准。")
        original = original.replace("This round has not been published; the download metadata above identifies the released build.", "The public baseline is v3.5.6.29. New ETA worktree changes remain an unpublished draft; the panel above is an attributed release snapshot.")
        path.write_text(original, encoding="utf-8", newline="\n")
        title = f"**Public release snapshot: [3.5.6.29]({BASE}/releases/tag/v3.5.6.29)**" if english else f"**公开正式版快照：[3.5.6.29]({BASE}/releases/tag/v3.5.6.29)**"
        caption = "Snapshot relayed on 2026-11-28 from Actions 46103784089; no live fetch or APK/signature verification in this change." if english else "2026-11-28 转交的既有公开快照（Actions 46103784089），本轮未重新联网、下载或核验 APK 签名。"
        panel = f"{title} · Android 13+ · ARM64\n\n[Eta-Ultra.apk]({BASE}/releases/latest/download/Eta-Ultra.apk) · [release-info.json]({BASE}/releases/latest/download/release-info.json) · [SHA256SUMS.txt]({BASE}/releases/latest/download/SHA256SUMS.txt) · [Releases]({BASE}/releases)\n\nSource: [`{COMMIT[:7]}`]({BASE}/commit/{COMMIT}) · versionCode `2026112129`\n\nSHA-256: `{SHA}` · 11,340,738 bytes\n\n{caption}"
        update_panel(path, panel)
    path = ROOT / "CHANGELOG.md"
    original = path.read_text(encoding="utf-8")
    marker = "## 发布维护／诊断交付 · 未发布草稿 · 2026-11-28"
    if marker not in original:
        path.write_text(original.replace("# 变更记录\n", "# 变更记录\n\n" + marker + "\n\n- 发布摘要、历史原文与未发布草稿分离；生成器只接收精确版本条目，拒绝草稿断言。新增离线 metadata/tag/commit/APK/hash/README 一致性契约。\n- 下载面板纠正为父侧转交的 v3.5.6.29 公开身份快照，并保留 v3.5.6.28 历史原文；本轮没有重新联网、下载或公开发布。\n- 安装身份、网络诊断与 Android 13+ 能力矩阵的实现和实际验证分别收据，未测设备／远端项目不得算通过。\n- 新增默认 dry-run 的限定产物保留计划；实际删除另需显式开关和路径校验。本轮只在临时 fixture 中测删除，项目原物保留。\n- English: Version-scoped release notes, captured-input verification and bounded dry-run retention are developed locally. Published baseline and new unshipped changes are recorded separately.\n"), encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
