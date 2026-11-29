"""Retention deletion tests touch only this test's new TemporaryDirectory."""
from pathlib import Path
import subprocess
import tempfile
import unittest

from scripts.release_retention import apply, boundary, plan


class ReleaseRetentionTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="eta-retention-fixture-")
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name).resolve()
        subprocess.run(["git", "init", "--quiet", str(self.root)], check=True)

    def file(self, path, content=b"fixture"):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(content)
        return target

    def rows(self, **kwargs):
        return {row["path"]: row for row in plan(self.root, **kwargs)["entries"]}

    def test_default_dry_run_requires_idle_assertion_and_changes_nothing(self):
        path = self.file("app/build/tmp/a.tmp")
        report = plan(self.root)
        self.assertEqual("dry-run", report["mode"])
        self.assertEqual(0, report["candidateBytes"])
        self.assertEqual("active-build-or-idle-unconfirmed", report["entries"][0]["reason"])
        self.assertTrue(path.exists())
        with self.assertRaises(ValueError):
            apply(self.root, report, build_idle=False)

    def test_explicit_apply_deletes_only_candidate_and_reports_bytes(self):
        path = self.file("app/build/intermediates/classes/A.class", b"12345")
        keep = self.file("app/build/outputs/apk/release/Eta-Ultra.apk")
        report = plan(self.root, build_idle=True)
        self.assertEqual(5, report["candidateBytes"])
        self.assertTrue(path.exists())
        result = apply(self.root, report, build_idle=True)
        self.assertFalse(path.exists())
        self.assertTrue(keep.exists())
        self.assertEqual(5, result["deletedBytes"])
        self.assertEqual("deleted", result["entries"][0]["status"])
        self.assertIsInstance(result["freeBytesDelta"], int)

    def test_sources_git_release29_latest_apk_png_and_evidence_are_preserved(self):
        paths = ["app/src/main/a.kt", ".git/fixture.tmp", "app/build/tmp/Release29/a.tmp",
                 "app/build/tmp/3.5.6.29.txt", "app/build/tmp/Eta-Ultra.apk", "app/build/tmp/10nativePNG/a.png",
                 "app/build/tmp/ui.png", "app/build/tmp/acceptance/a.log", "app/build/tmp/diagnostics/a.zip",
                 "app/build/tmp/signing/a.tmp", "app/build/tmp/user/a.tmp", "app/build/tmp/receipt.txt",
                 "app/build/tmp/a.kt", "app/build/tmp/a.keystore"]
        for path in paths:
            self.file(path)
        report = plan(self.root, build_idle=True)
        self.assertEqual(0, report["candidateBytes"])
        apply(self.root, report, build_idle=True)
        self.assertTrue(all((self.root / path).exists() for path in paths))

    def test_tracked_generated_path_is_protected(self):
        self.file("app/build/tmp/tracked.tmp")
        subprocess.run(["git", "-C", str(self.root), "add", "-f", "app/build/tmp/tracked.tmp"], check=True)
        self.assertEqual("git-tracked", self.rows(build_idle=True)["app/build/tmp/tracked.tmp"]["reason"])

    def test_active_marker_and_explicit_target_are_protected(self):
        self.file("app/build/tmp/debug/a.tmp")
        self.assertEqual(0, plan(self.root, build_idle=True, active_targets=("app/build/tmp/debug",))["candidateBytes"])
        self.file(".eta-build-active")
        self.assertEqual(0, plan(self.root, build_idle=True)["candidateBytes"])

    def test_reports_require_nonempty_archived_summary_and_proof_stays_unchanged(self):
        path = self.file("app/build/reports/tests/result.xml")
        self.assertEqual("raw-report-without-archived-summary", self.rows(build_idle=True)["app/build/reports/tests/result.xml"]["reason"])
        summary = self.file("acceptance/summary.md", b"fixture archive summary")
        report = plan(self.root, build_idle=True, summary_path="acceptance/summary.md")
        summary.write_bytes(b"changed")
        result = apply(self.root, report, build_idle=True)
        self.assertEqual("skipped", result["entries"][0]["status"])
        self.assertTrue(path.exists())

    def test_mutated_candidate_is_skipped_without_removal(self):
        path = self.file("app/build/tmp/a.tmp", b"before")
        report = plan(self.root, build_idle=True)
        path.write_bytes(b"after")
        result = apply(self.root, report, build_idle=True)
        self.assertTrue(path.exists())
        self.assertEqual(0, result["deletedBytes"])
        self.assertEqual("skipped", result["entries"][0]["status"])

    def test_parent_traversal_and_outside_repository_are_excluded(self):
        for path in ["../outside.tmp", str(self.root / "absolute.tmp")]:
            with self.assertRaises(ValueError):
                boundary(self.root, path)
        with self.assertRaises(ValueError):
            plan(self.root, build_idle=True, active_targets=("../outside",))
        with self.assertRaises(ValueError):
            plan(self.root, build_idle=True, summary_path="../outside")

    def test_symlink_is_not_followed_or_removed(self):
        self.file("outside/keep.tmp")
        (self.root / "app/build/tmp").mkdir(parents=True)
        try:
            (self.root / "app/build/tmp/link").symlink_to(self.root / "outside", target_is_directory=True)
        except OSError as error:
            self.skipTest(f"host symlink privilege absent: {error}")
        report = plan(self.root, build_idle=True)
        self.assertEqual(0, report["candidateBytes"])
        self.assertIn("symlink", report["entries"][0]["reason"])
        apply(self.root, report, build_idle=True)
        self.assertTrue((self.root / "outside/keep.tmp").exists())
        self.assertTrue((self.root / "app/build/tmp/link").is_symlink())

    def test_missing_git_and_summary_in_cleanup_scope_fail_closed(self):
        nested = self.root / "unrelated"
        nested.mkdir()
        with self.assertRaises(ValueError):
            plan(nested, build_idle=True)
        self.file("app/build/reports/summary.txt")
        with self.assertRaises(ValueError):
            plan(self.root, build_idle=True, summary_path="app/build/reports/summary.txt")


if __name__ == "__main__":
    unittest.main()
