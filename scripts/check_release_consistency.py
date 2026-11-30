#!/usr/bin/env python3
"""Check that the release entry, the build version and the published assets agree.

ETA-01: a release must not be described in three different places with three
different versions. Everything here is offline and read-only; it never signs,
publishes or downloads anything.

Checks
  1. app/build.gradle.kts           -> releaseBaseVersionName is x.y.z
  2. RELEASE_NOTES.md               -> exactly one explicit entry for that base
                                       version, non-empty and free of draft
                                       assertions such as "尚未发布"
  3. RELEASE_NOTES.md heading       -> the first "## ..." heading names that
                                       same version (current/history split)
  4. --dist DIR (optional)          -> release-info.json version/tag/commit are
                                       consistent and SHA256SUMS.txt agrees
  5. --dist DIR + --readme (opt.)   -> README panels quote the same version and
                                       SHA-256 as the packaged metadata

Exit codes: 0 = consistent, 1 = problems found, 2 = unusable inputs.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import sys

try:
    from scripts.release_contract import DRAFT, read_panel
except ModuleNotFoundError:  # direct invocation from scripts/
    from release_contract import DRAFT, read_panel

ROOT = Path(__file__).resolve().parents[1]
GRADLE = Path("app/build.gradle.kts")
NOTES = Path("RELEASE_NOTES.md")
VERSION = re.compile(r"\d+(?:\.\d+){2,3}")
HEADING = re.compile(r"^##\s+(.*)$", re.MULTILINE)
HEADING_VERSION = re.compile(r"v?(\d+(?:\.\d+){2,3})\s*$")
SHA256 = re.compile(r"[0-9a-f]{64}")


def base_version_from_gradle(text: str) -> str:
    match = re.search(r'releaseBaseVersionName\s*=\s*"([^"]+)"', text)
    if match is None:
        raise ValueError("releaseBaseVersionName is missing from app/build.gradle.kts")
    version = match.group(1).strip()
    if VERSION.fullmatch(version) is None:
        raise ValueError(f"releaseBaseVersionName is not numeric: {version!r}")
    return version


def entry_body(notes: str, version: str) -> str:
    start = f"<!-- eta-release:{version}:start -->"
    end = f"<!-- eta-release:{version}:end -->"
    if notes.count(start) != 1 or notes.count(end) != 1:
        raise ValueError(
            f"RELEASE_NOTES.md needs exactly one eta-release:{version} entry "
            f"(found {notes.count(start)} start / {notes.count(end)} end markers)"
        )
    left = notes.index(start) + len(start)
    right = notes.index(end)
    if right <= left:
        raise ValueError(f"eta-release:{version} markers are out of order")
    body = notes[left:right].strip()
    if not body:
        raise ValueError(f"eta-release:{version} entry is empty")
    if "<!-- eta-release:" in body:
        raise ValueError(f"eta-release:{version} entry contains a nested entry")
    return body


def heading_version(notes: str) -> str:
    for match in HEADING.finditer(notes):
        found = HEADING_VERSION.search(match.group(1).strip())
        visible = match.group(1).strip()
        # Sub-headings such as "### v3.5.7.1" are handled by the entry check.
        if found is not None and not visible.startswith("#"):
            return found.group(1)
    raise ValueError("RELEASE_NOTES.md has no '## ... v<version>' heading")


def check_notes(gradle_text: str, notes: str) -> list[str]:
    problems: list[str] = []
    try:
        version = base_version_from_gradle(gradle_text)
    except ValueError as error:
        return [str(error)]
    try:
        body = entry_body(notes, version)
    except ValueError as error:
        problems.append(str(error))
        body = ""
    if body:
        draft = DRAFT.search(body)
        if draft is not None:
            problems.append(
                f"eta-release:{version} still contains a development-only assertion: "
                f"{draft.group(0)!r}"
            )
        if not re.search(r"^\s*[-*]\s+\S", body, re.MULTILINE):
            problems.append(f"eta-release:{version} has no bullet describing the change")
    try:
        heading = heading_version(notes)
    except ValueError as error:
        problems.append(str(error))
    else:
        if heading != version:
            problems.append(
                f"RELEASE_NOTES.md headline announces v{heading} while the build is {version}; "
                "move the current entry so the headline and the shipped version agree"
            )
    return problems


def check_dist(dist: Path, *, repository: str | None) -> list[str]:
    problems: list[str] = []
    info_path = dist / "release-info.json"
    sums_path = dist / "SHA256SUMS.txt"
    if not info_path.is_file():
        return [f"missing {info_path}"]
    if not sums_path.is_file():
        return [f"missing {sums_path}"]
    info = json.loads(info_path.read_text(encoding="utf-8-sig"))
    version = str(info.get("version", ""))
    if VERSION.fullmatch(version) is None:
        problems.append(f"release-info.json version is not numeric: {version!r}")
        return problems
    if info.get("tag") != "v" + version:
        problems.append(f"release-info.json tag {info.get('tag')!r} does not match version {version}")
    commit = str(info.get("commit", ""))
    if re.fullmatch(r"[0-9a-f]{40}", commit) is None:
        problems.append("release-info.json commit is not a full 40-character SHA")
    sha = str(info.get("sha256", ""))
    if SHA256.fullmatch(sha) is None:
        problems.append("release-info.json sha256 is malformed")
    sums = sums_path.read_text(encoding="ascii").split()
    if not sums:
        problems.append("SHA256SUMS.txt is empty")
    elif sums[0] != sha:
        problems.append(f"SHA256SUMS.txt {sums[0]} disagrees with release-info.json {sha}")
    apk = dist / "Eta-Ultra.apk"
    if apk.is_file():
        size = info.get("size")
        if type(size) is not int or size != apk.stat().st_size:
            problems.append(
                f"release-info.json size {size!r} disagrees with Eta-Ultra.apk {apk.stat().st_size}"
            )
    elif info.get("size") is not None:
        problems.append("Eta-Ultra.apk is missing although release-info.json describes it")
    base = "https://github.com/" + repository if repository else None
    if base is not None:
        for name in ("releaseUrl", "downloadUrl", "latestDownloadUrl"):
            url = str(info.get(name, ""))
            if not url.startswith(base + "/"):
                problems.append(f"release-info.json {name} does not point at {base}")
        if info.get("releaseUrl") != f"{base}/releases/tag/v{version}":
            problems.append("release-info.json releaseUrl does not match the tag")
    return problems


def check_readme(text: str, *, version: str, sha: str, label: str) -> list[str]:
    try:
        panel = read_panel(text)
    except ValueError as error:
        return [f"{label}: {error}"]
    problems: list[str] = []
    if version not in panel:
        problems.append(f"{label}: release-info panel does not mention {version}")
    if sha and sha not in panel:
        problems.append(f"{label}: release-info panel does not quote SHA-256 {sha}")
    if "releases/tag/v" + version not in panel:
        problems.append(f"{label}: release-info panel does not link the v{version} tag")
    return problems


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", type=Path, default=ROOT, help="repository root (default: script parent)")
    parser.add_argument("--dist", type=Path, help="packaged release directory to cross-check")
    parser.add_argument("--readme", action="store_true", help="also check README/README_EN panels")
    parser.add_argument("--repository", default=None, help="owner/name used in release URLs")
    args = parser.parse_args(argv)

    root: Path = args.root
    gradle = root / GRADLE
    notes = root / NOTES
    if not gradle.is_file() or not notes.is_file():
        print(f"error: {gradle} or {notes} is missing", file=sys.stderr)
        return 2

    problems = check_notes(gradle.read_text(encoding="utf-8"), notes.read_text(encoding="utf-8"))
    version = ""
    if not problems:
        version = base_version_from_gradle(gradle.read_text(encoding="utf-8"))
    if args.dist is not None:
        dist = args.dist if args.dist.is_absolute() else root / args.dist
        problems += check_dist(dist, repository=args.repository)
        if args.readme and not problems:
            info = json.loads((dist / "release-info.json").read_text(encoding="utf-8-sig"))
            for name in ("README.md", "README_EN.md"):
                path = root / name
                if path.is_file():
                    problems += check_readme(
                        path.read_text(encoding="utf-8"),
                        version=str(info["version"]),
                        sha=str(info.get("sha256", "")),
                        label=name,
                    )

    if problems:
        for problem in problems:
            print(f"[problem] {problem}")
        print(f"RESULT: {len(problems)} release consistency problem(s)")
        return 1
    print(f"RESULT: release notes, build version and packaged assets agree on {version}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
