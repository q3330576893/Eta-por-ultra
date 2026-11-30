#!/usr/bin/env python3
"""Retention for Eta build, test and package artifacts.

Dry-run is the default: the tool prints a ``path | files | bytes | reason`` table
and touches nothing. ``--apply`` deletes candidate files one ``unlink`` at a time
and prints a receipt per file. Only the fixed candidate areas below (plus explicit
``--include`` roots) are walked; ``.gradle``, ``.git`` and anything outside the
repository root are out of scope, and no directory is ever removed.

Protected regardless of age: git-tracked paths, ``.git``, ``*.keystore`` /
``*.p12`` / ``*.jks``, release metadata under ``dist`` or ``docs``, user
``*/diagnostics/*`` exports, the newest ``--keep-reports`` report directories and
the newest ``--keep-apks`` APK files. Files are revalidated by size, mtime and
classification immediately before deletion, and a file whose content or mtime
changed is skipped instead of deleted.
"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path, PurePosixPath
import shutil
import stat
import subprocess
import sys
import time
from dataclasses import dataclass, field
from typing import Sequence

TOOL = "prune_build_artifacts"
SCHEMA_VERSION = 1

DEFAULT_SCOPES: tuple[str, ...] = (
    "app/build/reports",
    "app/build/test-results",
    "app/build/outputs/apk",
    "build",
    "dist",
    "dist-preview",
    "build/reverse-validation",
)
REPORT_SCOPE_SUFFIXES = ("/reports", "/test-results")
OUT_OF_SCOPE_PARTS = frozenset({".gradle", ".git"})
PROTECTED_SUFFIXES = frozenset({".keystore", ".p12", ".jks"})
RELEASE_METADATA = frozenset({"release-info.json", "sha256sums.txt", "release-notes.md"})
RELEASE_METADATA_ROOTS = frozenset({"dist", "docs"})
KEEP_REASONS = frozenset({"keep-newest-report", "keep-newest-apk"})

DEFAULT_KEEP_REPORTS = 3
DEFAULT_KEEP_APKS = 3
DEFAULT_MIN_AGE_MINUTES = 10.0


class SkipDeletion(Exception):
    """A planned file stopped being a safe candidate before its unlink call."""


@dataclass(frozen=True)
class Options:
    keep_reports: int = DEFAULT_KEEP_REPORTS
    keep_apks: int = DEFAULT_KEEP_APKS
    min_age_minutes: float = DEFAULT_MIN_AGE_MINUTES
    includes: tuple[str, ...] = ()


@dataclass
class FileEntry:
    rel: str
    path: Path
    size: int
    mtime_ns: int


@dataclass
class Row:
    path: str
    kind: str
    status: str
    reason: str
    deletable: list[FileEntry] = field(default_factory=list)
    kept_files: int = 0
    kept_bytes: int = 0

    @property
    def files(self) -> int:
        return len(self.deletable) if self.deletable else self.kept_files

    @property
    def bytes(self) -> int:
        if self.deletable:
            return sum(entry.size for entry in self.deletable)
        return self.kept_bytes

    def to_dict(self) -> dict:
        again = {
            "path": self.path,
            "kind": self.kind,
            "status": self.status,
            "files": self.files,
            "bytes": self.bytes,
            "protectedFiles": self.kept_files,
            "reason": self.reason,
        }
        if self.deletable:
            again["deletable"] = [entry.rel for entry in self.deletable]
        return again


@dataclass
class Plan:
    root: Path
    options: Options
    scopes: list[str]
    rows: list[Row]
    cutoff_ns: int
    now_ns: int

    def candidates(self) -> list[Row]:
        return [row for row in self.rows if row.deletable]


@dataclass
class ApplyResult:
    receipts: list[dict]
    before_free: int
    after_free: int

    def count(self, status: str) -> int:
        return sum(1 for receipt in self.receipts if receipt["status"] == status)

    @property
    def reclaimed_bytes(self) -> int:
        return sum(receipt["bytes"] for receipt in self.receipts if receipt["status"] == "deleted")


def _configure_streams() -> None:
    for stream in (sys.stdout, sys.stderr):
        reconfigure = getattr(stream, "reconfigure", None)
        if callable(reconfigure):
            try:
                reconfigure(encoding="utf-8", errors="replace")
            except (OSError, ValueError):
                pass


def _linked(path: Path) -> bool:
    if path.is_symlink():
        return True
    is_junction = getattr(os.path, "isjunction", None)
    return bool(is_junction and is_junction(path))


def _relative(root: Path, path: Path) -> str:
    return path.relative_to(root).as_posix()


def _normalise_relative(value: str) -> str:
    text = value.strip().replace("\\", "/")
    if not text:
        raise ValueError("empty candidate path")
    if len(text) > 1 and text[1] == ":":
        raise ValueError(f"absolute candidate path is not allowed: {value}")
    parsed = PurePosixPath(text)
    if parsed.is_absolute():
        raise ValueError(f"absolute candidate path is not allowed: {value}")
    parts = [part for part in parsed.parts if part not in ("", ".")]
    if not parts:
        raise ValueError(f"empty candidate path: {value}")
    if ".." in parts:
        raise ValueError(f"parent traversal is not allowed: {value}")
    if OUT_OF_SCOPE_PARTS.intersection(parts):
        raise ValueError(f"out-of-scope directory (.gradle/.git) is not a candidate area: {value}")
    return "/".join(parts)


def _boundary(root: Path, relative: str) -> Path:
    current = root
    for part in relative.split("/"):
        current = current / part
        if _linked(current):
            raise ValueError(f"refusing linked path component: {_relative(root, current)}")
    resolved = current.resolve()
    if not resolved.is_relative_to(root):
        raise ValueError(f"path escapes repository root: {relative}")
    return current


def _resolve_root(value: Path) -> Path:
    root = value.expanduser().resolve(strict=True)
    if not root.is_dir():
        raise ValueError(f"root is not a directory: {root}")
    return root


def _tracked_paths(root: Path) -> frozenset[str]:
    try:
        completed = subprocess.run(
            ["git", "-C", str(root), "ls-files", "-z"],
            check=True,
            capture_output=True,
        )
    except FileNotFoundError as error:  # Fail closed: no Git means no tracked-file proof.
        raise ValueError("git executable not found; refusing to classify without tracked-file proof") from error
    except subprocess.CalledProcessError as error:
        message = error.stderr.decode("utf-8", errors="replace").strip()
        raise ValueError(f"git ls-files failed: {message or error.returncode}") from error
    return frozenset(
        item.decode("utf-8", errors="surrogateescape").replace("\\", "/")
        for item in completed.stdout.split(b"\0")
        if item
    )


def _resolve_scopes(root: Path, includes: Sequence[str]) -> list[str]:
    scopes: list[str] = []
    for value in DEFAULT_SCOPES + tuple(includes):
        relative = _normalise_relative(value)
        if any(relative == other or relative.startswith(other + "/") for other in scopes):
            continue
        scopes = [other for other in scopes if not other.startswith(relative + "/")]
        _boundary(root, relative)
        scopes.append(relative)
    return scopes


def _file_protection(rel: str, tracked: frozenset[str]) -> str | None:
    parts = rel.split("/")
    if ".git" in parts:
        return "git-directory"
    if rel.casefold() in tracked:
        return "git-tracked"
    if PurePosixPath(rel).suffix.casefold() in PROTECTED_SUFFIXES:
        return "signing-material"
    if "diagnostics" in parts[:-1]:
        return "user-diagnostics-export"
    if parts[0] in RELEASE_METADATA_ROOTS and parts[-1].casefold() in RELEASE_METADATA:
        return "release-metadata"
    return None


def _collect_scope(
    root: Path,
    scope_rel: str,
    drafts: dict[str, list[FileEntry]],
    kinds: dict[str, str],
    links: list[Row],
) -> list[str]:
    """Collect one scope. Returns the report directories found directly under it."""
    scope = root / scope_rel
    report_dirs: list[str] = []
    try:
        entries = list(os.scandir(scope))
    except OSError as error:
        links.append(Row(scope_rel, "dir", "protected", f"unreadable: {error}"))
        return report_dirs
    is_report_root = scope_rel.endswith(REPORT_SCOPE_SUFFIXES)
    for entry in entries:
        rel = f"{scope_rel}/{entry.name}"
        if _linked(Path(entry.path)):
            links.append(Row(rel, "link", "protected", "symlink-or-junction"))
            continue
        if entry.is_dir(follow_symlinks=False):
            drafts[rel] = []
            kinds[rel] = "dir"
            if is_report_root:
                report_dirs.append(rel)
        elif entry.is_file(follow_symlinks=False):
            drafts[rel] = []
            kinds[rel] = "file"

    for directory, dirnames, filenames in os.walk(scope, followlinks=False):
        base = Path(directory)
        for name in list(dirnames):
            child = base / name
            if name == ".git" or _linked(child):
                dirnames.remove(name)
                links.append(
                    Row(
                        _relative(root, child),
                        "link",
                        "protected",
                        "git-directory" if name == ".git" else "symlink-or-junction",
                    )
                )
        for name in filenames:
            child = base / name
            rel = _relative(root, child)
            if _linked(child):
                links.append(Row(rel, "link", "protected", "symlink-or-junction"))
                continue
            try:
                info = child.lstat()
            except OSError as error:
                links.append(Row(rel, "file", "protected", f"unreadable: {error}"))
                continue
            if not stat.S_ISREG(info.st_mode):
                links.append(Row(rel, "file", "protected", "not-a-regular-file"))
                continue
            first = child.relative_to(scope).parts[0]
            item = f"{scope_rel}/{first}"
            drafts.setdefault(item, [])
            kinds.setdefault(item, "dir" if first != name else "file")
            drafts[item].append(FileEntry(rel, child, info.st_size, info.st_mtime_ns))
    return report_dirs


def _classify(
    rel: str,
    kind: str,
    files: list[FileEntry],
    *,
    report_kept: bool,
    keep_apk: frozenset[str],
    tracked: frozenset[str],
    cutoff_ns: int,
    now_ns: int,
) -> Row | None:
    if not files and kind == "dir":
        return None
    fresh = [entry for entry in files if entry.mtime_ns > cutoff_ns]
    if fresh:
        newest = max(fresh, key=lambda entry: entry.mtime_ns)
        age = max(0.0, (now_ns - newest.mtime_ns) / 60_000_000_000)
        return Row(
            rel,
            kind,
            "active",
            f"active-build: {newest.rel} modified {age:.1f} min ago",
            kept_files=len(files),
            kept_bytes=sum(entry.size for entry in files),
        )
    if report_kept:
        return Row(
            rel,
            kind,
            "keep",
            "keep-newest-report",
            kept_files=len(files),
            kept_bytes=sum(entry.size for entry in files),
        )

    deletable: list[FileEntry] = []
    kept: list[str] = []
    kept_bytes = 0
    for entry in files:
        reason = _file_protection(entry.rel, tracked)
        if reason is None and entry.rel in keep_apk:
            reason = "keep-newest-apk"
        if reason is None:
            deletable.append(entry)
        else:
            kept.append(reason)
            kept_bytes += entry.size

    if deletable:
        reason = "stale-regenerable"
        if kept:
            unique = ", ".join(sorted(set(kept)))
            reason = f"{reason} (keeps {len(kept)} protected: {unique})"
        return Row(rel, kind, "candidate", reason, deletable=deletable, kept_files=len(kept),
                   kept_bytes=kept_bytes)

    unique = sorted(set(kept))
    status = "keep" if unique and set(unique).issubset(KEEP_REASONS) else "protected"
    return Row(rel, kind, status, ", ".join(unique) or "protected", kept_files=len(files),
               kept_bytes=sum(entry.size for entry in files))


def compute(root: Path, options: Options) -> Plan:
    root = root.resolve(strict=True)
    git_dir = root / ".git"
    if not git_dir.exists():
        raise ValueError("root is not a git repository root (no .git); tracked files cannot be protected")
    if _linked(git_dir):
        raise ValueError(".git is a link; refusing to guess tracked files")
    tracked = _tracked_paths(root)
    folded_tracked = frozenset(path.casefold() for path in tracked)
    scopes = _resolve_scopes(root, options.includes)

    drafts: dict[str, list[FileEntry]] = {}
    kinds: dict[str, str] = {}
    links: list[Row] = []
    report_dirs: list[str] = []
    for scope_rel in scopes:
        if not (root / scope_rel).is_dir():
            continue
        report_dirs.extend(_collect_scope(root, scope_rel, drafts, kinds, links))

    now_ns = time.time_ns()
    cutoff_ns = now_ns - int(options.min_age_minutes * 60 * 1_000_000_000)

    def newest(item: str) -> int:
        entries = drafts.get(item, [])
        if entries:
            return max(entry.mtime_ns for entry in entries)
        try:
            return (root / item).lstat().st_mtime_ns
        except OSError:
            return 0

    ranked_reports = sorted(report_dirs, key=lambda item: (-newest(item), item))
    kept_reports = frozenset(ranked_reports[: options.keep_reports])

    apks = sorted(
        (entry for entries in drafts.values() for entry in entries if entry.rel.casefold().endswith(".apk")),
        key=lambda entry: (-entry.mtime_ns, entry.rel),
    )
    kept_apks = frozenset(entry.rel for entry in apks[: options.keep_apks])

    rows: list[Row] = []
    for item in sorted(drafts):
        row = _classify(
            item,
            kinds.get(item, "dir"),
            drafts[item],
            report_kept=item in kept_reports,
            keep_apk=kept_apks,
            tracked=folded_tracked,
            cutoff_ns=cutoff_ns,
            now_ns=now_ns,
        )
        if row is not None:
            rows.append(row)
    rows.extend(links)
    rows.sort(key=lambda row: (not bool(row.deletable), row.path))
    return Plan(root=root, options=options, scopes=scopes, rows=rows, cutoff_ns=cutoff_ns, now_ns=now_ns)


def _format_bytes(size: int) -> str:
    value = float(size)
    for unit in ("B", "KiB", "MiB", "GiB", "TiB"):
        if value < 1024 or unit == "TiB":
            return f"{int(value)} B" if unit == "B" else f"{value:.1f} {unit}"
        value /= 1024
    return f"{size} B"


def _table(title: str, rows: list[Row]) -> None:
    print(title)
    print("path | files | bytes | reason")
    print("-" * 100)
    if not rows:
        print("(none)")
        return
    for row in rows:
        print(f"{row.path} | {row.files} | {_format_bytes(row.bytes)} | {row.reason}")


def _summary(plan: Plan) -> dict:
    candidates = plan.candidates()
    deletable = [entry for row in candidates for entry in row.deletable]
    return {
        "candidateItems": len(candidates),
        "candidateFiles": len(deletable),
        "candidateBytes": sum(entry.size for entry in deletable),
        "protectedItems": len(plan.rows) - len(candidates),
        "protectedFiles": sum(row.kept_files for row in plan.rows),
        "protectedBytes": sum(row.kept_bytes for row in plan.rows),
    }


def _plan_payload(plan: Plan, mode: str) -> dict:
    return {
        "schemaVersion": SCHEMA_VERSION,
        "tool": TOOL,
        "mode": mode,
        "root": str(plan.root),
        "generatedAt": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
        "options": {
            "keepReports": plan.options.keep_reports,
            "keepApks": plan.options.keep_apks,
            "minAgeMinutes": plan.options.min_age_minutes,
            "include": list(plan.options.includes),
        },
        "scopes": plan.scopes,
        "summary": _summary(plan),
        "items": [row.to_dict() for row in plan.rows],
    }


def render_plan(plan: Plan) -> None:
    print(f"{TOOL}: DRY-RUN (nothing is deleted) over {plan.root}")
    print(f"scopes: {', '.join(plan.scopes)}")
    print(
        f"policy: keep-reports={plan.options.keep_reports} "
        f"keep-apks={plan.options.keep_apks} min-age={plan.options.min_age_minutes:g} min"
    )
    print()
    _table("CANDIDATES (stale, regenerable, would be deleted file by file)", plan.candidates())
    protected = [row for row in plan.rows if not row.deletable]
    print()
    _table("PROTECTED / SKIPPED (never deleted)", protected)
    totals = _summary(plan)
    print()
    print(
        f"TOTAL candidates: {totals['candidateItems']} items | "
        f"{totals['candidateFiles']} files | {_format_bytes(totals['candidateBytes'])}"
    )
    print(
        f"TOTAL protected: {totals['protectedItems']} items | "
        f"{totals['protectedFiles']} files | {_format_bytes(totals['protectedBytes'])}"
    )
    print("DRY-RUN: 0 files deleted; re-run with --apply to delete the candidates above.")


def apply_plan(plan: Plan) -> ApplyResult:
    refreshed = compute(plan.root, plan.options)  # Revalidate the whole classification first.
    allowed = {
        entry.rel: (entry.size, entry.mtime_ns)
        for row in refreshed.rows
        for entry in row.deletable
    }
    before_free = shutil.disk_usage(plan.root).free
    receipts: list[dict] = []
    for row in sorted(plan.rows, key=lambda item: item.path):
        for entry in row.deletable:
            rel = entry.rel
            try:
                if rel not in allowed:
                    raise SkipDeletion("no longer a candidate after revalidation")
                if allowed[rel] != (entry.size, entry.mtime_ns):
                    raise SkipDeletion("size or mtime changed after planning")
                if _linked(entry.path):
                    raise SkipDeletion("became a symlink or junction")
                if not entry.path.resolve(strict=True).is_relative_to(plan.root):
                    raise SkipDeletion("resolves outside repository root")
                entry.path.unlink()
                receipts.append({"path": rel, "status": "deleted", "bytes": entry.size, "error": ""})
            except SkipDeletion as error:
                receipts.append({"path": rel, "status": "skipped", "bytes": 0, "error": str(error)})
            except OSError as error:
                receipts.append(
                    {
                        "path": rel,
                        "status": "failed",
                        "bytes": 0,
                        "error": f"{type(error).__name__}: {error}",
                    }
                )
    return ApplyResult(receipts=receipts, before_free=before_free, after_free=shutil.disk_usage(plan.root).free)


def render_apply(plan: Plan, result: ApplyResult) -> None:
    print(f"{TOOL}: APPLY over {plan.root}")
    for receipt in result.receipts:
        if receipt["status"] == "deleted":
            print(f"[deleted] {receipt['path']} ({_format_bytes(receipt['bytes'])})")
        elif receipt["status"] == "skipped":
            print(f"[skipped] {receipt['path']}: {receipt['error']}")
        else:
            print(f"[failed] {receipt['path']}: {receipt['error']}")
    deleted = result.count("deleted")
    skipped = result.count("skipped")
    failed = result.count("failed")
    print()
    print(
        f"reclaimed: {deleted} files | {_format_bytes(result.reclaimed_bytes)} "
        f"({result.reclaimed_bytes} bytes)"
    )
    print(f"skipped: {skipped} files; failed: {failed} files")
    delta = result.after_free - result.before_free
    print(
        f"free space: before {_format_bytes(result.before_free)}, "
        f"after {_format_bytes(result.after_free)}, delta {delta:+d} bytes "
        "(filesystem accounting may lag)"
    )
    if failed:
        print(f"RESULT: {failed} deletion(s) failed; exit code 1")
    else:
        print("RESULT: all planned files handled; exit code 0")


def _non_negative_int(value: str) -> int:
    try:
        number = int(value)
    except ValueError as error:
        raise argparse.ArgumentTypeError(f"expected an integer, got {value!r}") from error
    if number < 0:
        raise argparse.ArgumentTypeError("value must be >= 0")
    return number


def _non_negative_float(value: str) -> float:
    try:
        number = float(value)
    except ValueError as error:
        raise argparse.ArgumentTypeError(f"expected a number, got {value!r}") from error
    if number < 0:
        raise argparse.ArgumentTypeError("value must be >= 0")
    return number


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="prune_build_artifacts.py",
        description=(
            "Report (default) or delete stale build/test/package artifacts inside the fixed "
            "candidate areas. Dry-run is the default; only --apply deletes files."
        ),
    )
    parser.add_argument(
        "--root",
        type=Path,
        default=Path(__file__).resolve().parents[1],
        help="repository root (default: the repository containing this script)",
    )
    parser.add_argument("--dry-run", action="store_true", help="report only; this is the default behaviour")
    parser.add_argument("--apply", action="store_true", help="delete candidate files one by one")
    parser.add_argument("--keep-reports", type=_non_negative_int, default=DEFAULT_KEEP_REPORTS, metavar="N",
                        help=f"keep the N newest report directories (default {DEFAULT_KEEP_REPORTS})")
    parser.add_argument("--keep-apks", type=_non_negative_int, default=DEFAULT_KEEP_APKS, metavar="N",
                        help=f"keep the N newest *.apk files (default {DEFAULT_KEEP_APKS})")
    parser.add_argument("--min-age-minutes", type=_non_negative_float, default=DEFAULT_MIN_AGE_MINUTES,
                        metavar="MIN", help=f"skip a candidate touched this recently (default {DEFAULT_MIN_AGE_MINUTES:g})")
    parser.add_argument("--include", action="append", default=[], metavar="PATH",
                        help="extra candidate directory relative to --root; repeatable; .gradle/.git rejected")
    parser.add_argument("--json", action="store_true", help="emit one machine-readable JSON document")
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    _configure_streams()
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.dry_run and args.apply:
        parser.error("--dry-run and --apply are mutually exclusive")
    options = Options(
        keep_reports=args.keep_reports,
        keep_apks=args.keep_apks,
        min_age_minutes=args.min_age_minutes,
        includes=tuple(args.include),
    )
    try:
        root = _resolve_root(args.root)
        plan = compute(root, options)
        if args.apply:
            result = apply_plan(plan)
            if args.json:
                payload = _plan_payload(plan, "apply")
                payload["deletions"] = result.receipts
                payload["reclaimedBytes"] = result.reclaimed_bytes
                payload["deletedFiles"] = result.count("deleted")
                payload["skippedFiles"] = result.count("skipped")
                payload["failedFiles"] = result.count("failed")
                payload["freeBytesBefore"] = result.before_free
                payload["freeBytesAfter"] = result.after_free
                payload["freeBytesDelta"] = result.after_free - result.before_free
                print(json.dumps(payload, ensure_ascii=False, indent=2))
            else:
                render_apply(plan, result)
            return 1 if result.count("failed") else 0
        if args.json:
            print(json.dumps(_plan_payload(plan, "dry-run"), ensure_ascii=False, indent=2))
        else:
            render_plan(plan)
        return 0
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        if args.json:
            print(json.dumps({"status": "failed", "tool": TOOL, "error": str(error)}, ensure_ascii=False))
        else:
            print(f"error: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
