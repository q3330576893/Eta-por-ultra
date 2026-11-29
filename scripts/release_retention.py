#!/usr/bin/env python3
"""Bounded ETA build-artifact retention. Default is a JSON dry-run; no global caches.

Only app/build/intermediates, app/build/tmp and app/build/reports are inventoried.
Never removes directories, APKs, PNGs, source, tracked files or evidence. Reports
require an explicit in-repository summary before becoming candidates. --apply also
requires --build-idle; this is an operator assertion, not a process-id heuristic.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import stat
import subprocess
from typing import Iterable

SCOPES = ("app/build/intermediates", "app/build/tmp", "app/build/reports")
SUFFIXES = frozenset({".class", ".dex", ".bin", ".tmp", ".log", ".xml", ".html", ".json", ".txt"})
SOURCE_SUFFIXES = frozenset({".kt", ".kts", ".java", ".py", ".c", ".cpp", ".h", ".gradle", ".toml", ".md", ".jks", ".keystore", ".pem", ".key", ".apk", ".aab", ".png"})
PROTECTED_WORDS = ("release29", "release-29", "3.5.6.29", "2026112129", "native", "diagnostic", "acceptance", "receipt", "evidence", "credential", "signing", "secret", "user", "验收", "回执", "用户", "签名")


def digest(path: Path) -> str:
    result = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            result.update(block)
    return result.hexdigest()


def _linked(path: Path) -> bool:
    return path.is_symlink() or bool(getattr(path, "is_junction", lambda: False)())


def boundary(root: Path, relative: str) -> Path:
    rel = Path(relative)
    if rel.is_absolute() or ".." in rel.parts or not rel.parts:
        raise ValueError("relative path without parent traversal is required")
    current = root
    for part in rel.parts:
        current = current / part
        if _linked(current):
            raise ValueError("symlink or junction boundary")
    resolved = current.resolve()
    if not resolved.is_relative_to(root):
        raise ValueError("resolved path escapes repository")
    return resolved


def tracked_paths(root: Path) -> frozenset[str]:
    result = subprocess.run(["git", "-C", str(root), "ls-files", "-z"], check=True, capture_output=True)
    return frozenset(item.decode("utf-8", errors="strict").replace("\\", "/") for item in result.stdout.split(b"\0") if item)


def summary_proof(root: Path, relative: str | None) -> tuple[str, str] | None:
    if not relative:
        return None
    path = boundary(root, relative)
    if not path.is_file() or path.stat().st_size == 0 or any(path.is_relative_to(root / scope) for scope in SCOPES):
        raise ValueError("summary must be a nonempty regular file outside cleanup scopes")
    return path.relative_to(root).as_posix(), digest(path)


def inventory(root: Path) -> Iterable[tuple[str, bool]]:
    for scope in SCOPES:
        try:
            start = boundary(root, scope)
        except ValueError:
            yield scope, True
            continue
        if not start.is_dir():
            continue
        for directory, folders, files in os.walk(start, followlinks=False):
            parent = Path(directory)
            for folder in list(folders):
                if _linked(parent / folder):
                    folders.remove(folder)
                    yield (parent / folder).relative_to(root).as_posix(), True
            for name in files:
                path = parent / name
                yield path.relative_to(root).as_posix(), _linked(path)


def classify(root: Path, relative: str, tracked: frozenset[str], *, build_idle: bool,
             active_targets: tuple[str, ...], summary: tuple[str, str] | None) -> dict:
    item = {"path": relative, "bytes": 0, "status": "protected", "reason": ""}
    try:
        path = boundary(root, relative)
    except ValueError as error:
        return item | {"reason": str(error)}
    item["bytes"] = path.lstat().st_size if path.exists() else 0
    if not any(path.is_relative_to(root / scope) for scope in SCOPES):
        return item | {"reason": "outside-owned-artifact-scopes"}
    if relative in tracked or any(name.startswith(relative.rstrip("/") + "/") for name in tracked):
        return item | {"reason": "git-tracked"}
    if not path.is_file() or not stat.S_ISREG(path.lstat().st_mode):
        return item | {"reason": "not-a-regular-file"}
    if path.lstat().st_nlink > 1:
        return item | {"reason": "hardlink"}
    lower = relative.casefold()
    if any(word in lower for word in PROTECTED_WORDS) or ".git" in Path(relative).parts:
        return item | {"reason": "protected-artifact-or-evidence"}
    if path.suffix.lower() in SOURCE_SUFFIXES or path.suffix.lower() not in SUFFIXES:
        return item | {"reason": "protected-source-package-image-or-unknown-type"}
    if not build_idle or (root / ".eta-build-active").exists():
        return item | {"reason": "active-build-or-idle-unconfirmed"}
    if any(path.is_relative_to(boundary(root, active)) for active in active_targets):
        return item | {"reason": "explicit-active-target"}
    if path.is_relative_to(root / "app/build/reports") and not summary:
        return item | {"reason": "raw-report-without-archived-summary"}
    info = path.stat()
    return item | {"status": "candidate", "reason": "regenerable-owned-build-artifact", "sha256": digest(path),
                   "identity": [info.st_dev, info.st_ino, info.st_size, info.st_mtime_ns],
                   "summary": summary if path.is_relative_to(root / "app/build/reports") else None}


def plan(root: Path, *, build_idle: bool = False, active_targets: tuple[str, ...] = (), summary_path: str | None = None) -> dict:
    root = root.resolve(strict=True)
    if not (root / ".git").exists() or _linked(root / ".git"):
        raise ValueError("explicit repository root with .git is required")
    tracked = tracked_paths(root)  # Fail closed when Git fails.
    summary = summary_proof(root, summary_path)
    for active in active_targets:
        boundary(root, active)
    entries = [classify(root, relative, tracked, build_idle=build_idle,
                        active_targets=active_targets, summary=summary) for relative, _ in inventory(root)]
    return {"schemaVersion": 1, "root": str(root), "mode": "dry-run", "scopes": SCOPES,
            "buildIdleAsserted": build_idle, "summary": summary, "entries": sorted(entries, key=lambda row: row["path"]),
            "candidateBytes": sum(row["bytes"] for row in entries if row["status"] == "candidate"),
            "deletedBytes": 0, "freeBytesDelta": 0}


def apply(root: Path, report: dict, *, build_idle: bool, active_targets: tuple[str, ...] = ()) -> dict:
    if not build_idle or report.get("root") != str(root.resolve(strict=True)):
        raise ValueError("apply requires exact root and explicit --build-idle")
    import shutil
    before = shutil.disk_usage(root).free
    report["mode"] = "apply"
    for row in report["entries"]:
        if row["status"] != "candidate":
            continue
        try:
            proof = report.get("summary")
            if proof and summary_proof(root, proof[0]) != tuple(proof):
                raise ValueError("archived summary changed")
            fresh = classify(root, row["path"], tracked_paths(root), build_idle=build_idle,
                             active_targets=active_targets, summary=tuple(proof) if proof else None)
            if fresh.get("status") != "candidate" or fresh.get("identity") != row.get("identity") or fresh.get("sha256") != row.get("sha256"):
                raise ValueError("candidate changed or became protected")
            path = boundary(root, row["path"])
            path.unlink()  # File only. No recursive tree removal; every file is revalidated.
            row["status"] = "deleted"
            report["deletedBytes"] += row["bytes"]
        except (OSError, ValueError, subprocess.SubprocessError) as error:
            row.update(status="skipped", reason=str(error))
    report["freeBytesDelta"] = shutil.disk_usage(root).free - before
    return report


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--build-idle", action="store_true", help="explicit assertion that builds using candidate outputs are stopped")
    parser.add_argument("--active-target", action="append", default=[], help="relative subtree to protect; repeatable")
    parser.add_argument("--archived-summary", help="nonempty repository-relative summary of raw reports")
    parser.add_argument("--apply", action="store_true", help="delete only revalidated candidate files; otherwise dry-run")
    args = parser.parse_args()
    try:
        root = args.root.resolve(strict=True)
        report = plan(root, build_idle=args.build_idle, active_targets=tuple(args.active_target), summary_path=args.archived_summary)
        if args.apply:
            report = apply(root, report, build_idle=args.build_idle, active_targets=tuple(args.active_target))
        print(json.dumps(report, ensure_ascii=False, indent=2))
        return 0
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        print(json.dumps({"status": "failed", "error": str(error), "deletedBytes": 0}, ensure_ascii=False))
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
