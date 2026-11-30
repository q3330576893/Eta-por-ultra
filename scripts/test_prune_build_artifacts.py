"""Fixture-only tests for scripts/prune_build_artifacts.py.

Every test builds a throwaway git repository under tempfile.mkdtemp(); the real
repository is never a target, and --apply runs only inside those fixtures.
"""
from __future__ import annotations

import contextlib
import io
import json
import os
from pathlib import Path
import shutil
import stat
import subprocess
import sys
import tempfile
import time
import unittest

REPO_ROOT = Path(__file__).resolve().parents[1]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

from scripts.prune_build_artifacts import main as prune_main  # noqa: E402

DEFAULT_SCOPES = [
    "app/build/reports",
    "app/build/test-results",
    "app/build/outputs/apk",
    "build",
    "dist",
    "dist-preview",
]

STALE_MINUTES = 180.0
FRESH_MINUTES = 1.0


class PruneBuildArtifactsTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp(prefix="eta-prune-fixture-")).resolve()
        self.addCleanup(self._remove_fixture)
        subprocess.run(["git", "init", "--quiet", str(self.root)], check=True, capture_output=True)
        self.clock = time.time()

    def _remove_fixture(self):
        for path in sorted(self.root.rglob("*"), reverse=True):
            try:
                os.chmod(path, 0o700 if path.is_dir() else 0o600)
            except OSError:
                pass
        shutil.rmtree(self.root, ignore_errors=True)

    def write(self, relative: str, data: bytes = b"fixture", *, age_minutes: float = STALE_MINUTES) -> Path:
        path = self.root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
        stamp = self.clock - age_minutes * 60
        os.utime(path, (stamp, stamp))
        return path

    def git_add(self, relative: str) -> None:
        subprocess.run(
            ["git", "-C", str(self.root), "add", "-f", relative],
            check=True,
            capture_output=True,
        )

    def run_tool(self, *args: str) -> tuple[int, str, str]:
        stdout, stderr = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
            code = prune_main(["--root", str(self.root), *args])
        return code, stdout.getvalue(), stderr.getvalue()

    def report(self, *args: str) -> dict:
        code, stdout, stderr = self.run_tool("--json", *args)
        self.assertEqual(0, code, msg=stderr)
        return json.loads(stdout)

    def rows(self, *args: str) -> dict[str, dict]:
        return {row["path"]: row for row in self.report(*args)["items"]}

    def test_default_mode_is_dry_run_and_deletes_nothing(self):
        stale = self.write("app/build/reports/old/report.html", b"x" * 100)
        code, stdout, stderr = self.run_tool("--keep-reports", "0")
        self.assertEqual(0, code, msg=stderr)
        self.assertTrue(stale.exists())
        self.assertIn("DRY-RUN", stdout)
        self.assertIn("path | files | bytes | reason", stdout)
        self.assertIn("app/build/reports/old", stdout)
        self.assertIn("stale-regenerable", stdout)
        self.assertIn("0 files deleted", stdout)

    def test_explicit_flag_dry_run_is_also_a_no_op(self):
        stale = self.write("build/scratch/data.bin", b"y" * 32)
        code, stdout, _ = self.run_tool("--dry-run")
        self.assertEqual(0, code)
        self.assertTrue(stale.exists())
        self.assertIn("DRY-RUN", stdout)
        self.assertNotIn("[deleted]", stdout)

    def test_apply_deletes_only_stale_candidates(self):
        stale = self.write("app/build/reports/old/report.html", b"a" * 10)
        keystore = self.write("app/build/reports/old/keep.keystore", b"k")
        active = self.write("app/build/reports/current/report.html", b"b" * 20, age_minutes=FRESH_MINUTES)
        code, stdout, stderr = self.run_tool("--apply", "--keep-reports", "0", "--min-age-minutes", "10")
        self.assertEqual(0, code, msg=stderr)
        self.assertFalse(stale.exists())
        self.assertTrue(keystore.exists())
        self.assertTrue(active.exists())
        self.assertIn("[deleted] app/build/reports/old/report.html", stdout)
        self.assertIn("reclaimed:", stdout)
        self.assertIn("free space: before", stdout)

    def test_tracked_and_named_protected_files_survive(self):
        tracked = self.write("app/build/reports/tracked/report.xml", b"tracked")
        self.git_add("app/build/reports/tracked/report.xml")
        metadata = self.write("dist/release-info.json", b"{}")
        sums = self.write("dist/SHA256SUMS.txt", b"deadbeef")
        keystore = self.write("build/x.keystore", b"k")
        diagnostics = self.write("build/diagnostics/export.zip", b"d")
        deletable_zip = self.write("dist/preview.zip", b"z" * 5)
        apk = self.write("app/build/outputs/apk/release/Eta-old.apk", b"apk")

        rows = self.rows("--keep-reports", "0", "--keep-apks", "0")
        self.assertEqual("protected", rows["app/build/reports/tracked"]["status"])
        self.assertIn("git-tracked", rows["app/build/reports/tracked"]["reason"])
        self.assertIn("release-metadata", rows["dist/release-info.json"]["reason"])
        self.assertIn("release-metadata", rows["dist/SHA256SUMS.txt"]["reason"])
        self.assertIn("signing-material", rows["build/x.keystore"]["reason"])
        self.assertEqual("protected", rows["build/diagnostics"]["status"])
        self.assertIn("user-diagnostics-export", rows["build/diagnostics"]["reason"])

        code, _, stderr = self.run_tool(
            "--apply", "--keep-reports", "0", "--keep-apks", "0", "--min-age-minutes", "10"
        )
        self.assertEqual(0, code, msg=stderr)
        for path in (tracked, metadata, sums, keystore, diagnostics):
            self.assertTrue(path.exists(), msg=f"protected file was deleted: {path}")
        self.assertFalse(deletable_zip.exists())
        self.assertFalse(apk.exists())

    def test_active_build_candidate_is_skipped_with_reason(self):
        fresh = self.write("build/reports/configuration-cache/latest.bin", b"f" * 8, age_minutes=FRESH_MINUTES)
        stale = self.write("build/reports/configuration-cache/older.bin", b"o" * 8)
        rows = self.rows("--keep-reports", "0")
        row = rows["build/reports"]
        self.assertEqual("active", row["status"])
        self.assertIn("active-build", row["reason"])
        self.assertIn("min ago", row["reason"])
        code, _, stderr = self.run_tool("--apply", "--keep-reports", "0")
        self.assertEqual(0, code, msg=stderr)
        self.assertTrue(fresh.exists())
        self.assertTrue(stale.exists())

    def test_keep_newest_reports_and_apks(self):
        reports = [
            self.write(f"app/build/reports/r{index}/report.html", b"r" * (index + 1), age_minutes=minutes)
            for index, minutes in enumerate((30.0, 60.0, 90.0, 120.0))
        ]
        apks = [
            self.write(f"app/build/outputs/apk/release/Eta-{index}.apk", b"a" * (index + 1), age_minutes=minutes)
            for index, minutes in enumerate((30.0, 60.0, 90.0, 120.0))
        ]
        report = self.report("--keep-reports", "2", "--keep-apks", "2")
        rows = {row["path"]: row for row in report["items"]}
        self.assertEqual("keep", rows["app/build/reports/r0"]["status"])
        self.assertEqual("keep", rows["app/build/reports/r1"]["status"])
        self.assertEqual("candidate", rows["app/build/reports/r2"]["status"])
        self.assertEqual("candidate", rows["app/build/reports/r3"]["status"])
        code, _, stderr = self.run_tool("--apply", "--keep-reports", "2", "--keep-apks", "2")
        self.assertEqual(0, code, msg=stderr)
        for index, path in enumerate(reports):
            self.assertEqual(index < 2, path.exists(), msg=f"report retention wrong: {path}")
        for index, path in enumerate(apks):
            self.assertEqual(index < 2, path.exists(), msg=f"apk retention wrong: {path}")

    def test_second_run_is_idempotent(self):
        self.write("app/build/reports/old/a.html", b"a")
        self.write("app/build/outputs/apk/release/Eta-old.apk", b"b")
        code, _, stderr = self.run_tool("--apply", "--keep-reports", "0", "--keep-apks", "0")
        self.assertEqual(0, code, msg=stderr)
        second = self.report("--keep-reports", "0", "--keep-apks", "0")
        self.assertEqual(0, second["summary"]["candidateItems"])
        self.assertEqual(0, second["summary"]["candidateFiles"])
        code, stdout, _ = self.run_tool("--keep-reports", "0", "--keep-apks", "0")
        self.assertEqual(0, code)
        self.assertIn("TOTAL candidates: 0 items | 0 files", stdout)

    def test_failed_deletion_returns_exit_one(self):
        target = self.write("app/build/reports/old/locked.html", b"locked")
        os.chmod(target, stat.S_IREAD)
        code, stdout, _ = self.run_tool("--apply", "--keep-reports", "0")
        if not target.exists():
            self.skipTest("host allowed unlinking a read-only file; failure path not reachable here")
        self.assertEqual(1, code)
        self.assertIn("[failed]", stdout)
        self.assertIn("locked.html", stdout)
        self.assertIn("RESULT: 1 deletion(s) failed", stdout)

    def test_json_report_is_machine_readable(self):
        self.write("build/scratch/data.bin", b"z" * 4)
        report = self.report("--keep-reports", "0")
        self.assertEqual(1, report["schemaVersion"])
        self.assertEqual("dry-run", report["mode"])
        self.assertEqual(DEFAULT_SCOPES, report["scopes"])
        self.assertEqual(4, report["summary"]["candidateBytes"])
        self.assertEqual({"keepReports": 0, "keepApks": 3, "minAgeMinutes": 10.0, "include": []},
                         report["options"])
        candidate = next(row for row in report["items"] if row["path"] == "build/scratch")
        self.assertEqual(["build/scratch/data.bin"], candidate["deletable"])

    def test_include_is_repeatable_and_out_of_scope_roots_are_rejected(self):
        self.write("custom-cache/blob.bin", b"c" * 4)
        report = self.report("--include", "custom-cache", "--keep-reports", "0")
        self.assertEqual([*DEFAULT_SCOPES, "custom-cache"], report["scopes"])
        self.assertEqual(4, report["summary"]["candidateBytes"])

        for bad in ("..", ".gradle", "app/../../outside", str(self.root / "absolute")):
            code, _, stderr = self.run_tool("--include", bad)
            self.assertEqual(2, code, msg=f"accepted out-of-scope include: {bad}")
            self.assertIn("error", stderr)

    def test_repository_root_without_git_fails_closed(self):
        plain = Path(tempfile.mkdtemp(prefix="eta-prune-nogit-")).resolve()
        self.addCleanup(shutil.rmtree, plain, True)
        self.write("build/scratch/data.bin")
        stdout, stderr = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
            code = prune_main(["--root", str(plain), "--json"])
        self.assertEqual(2, code)
        self.assertIn("no .git", stdout.getvalue() + stderr.getvalue())

    def test_dry_run_and_apply_are_mutually_exclusive(self):
        with contextlib.redirect_stderr(io.StringIO()):
            with self.assertRaises(SystemExit) as raised:
                prune_main(["--root", str(self.root), "--dry-run", "--apply"])
        self.assertEqual(2, raised.exception.code)


if __name__ == "__main__":
    unittest.main()
