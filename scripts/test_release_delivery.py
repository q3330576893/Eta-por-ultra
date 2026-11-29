"""Offline synthetic fixtures; no APK signing, real releases or device coverage."""
import copy
import hashlib
import json
from pathlib import Path
import tempfile
import unittest

try:
    from scripts.release_contract import select_release_notes, verify_release_bundle
    from scripts.release_metadata import update_panel
except ModuleNotFoundError:
    from release_contract import select_release_notes, verify_release_bundle
    from release_metadata import update_panel

COMMIT = "aea88cc1ea3efe6aaba2097e9f5596b22b1dd586"
BASE = "https://github.com/q3330576893/Eta-por-ultra"


class ReleaseDeliveryTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="eta-synthetic-release-")
        self.addCleanup(self.tmp.cleanup)
        self.apk = Path(self.tmp.name) / "Eta-Ultra.apk"
        self.apk.write_bytes(b"SYNTHETIC FIXTURE ONLY - not an APK")
        digest = hashlib.sha256(self.apk.read_bytes()).hexdigest()
        self.info = dict(version="3.5.6.29", versionCode=2026112129, commit=COMMIT,
                         applicationId="io.github.mangi.eta", buildType="release", debuggable=False,
                         tag="v3.5.6.29", sha256=digest, size=self.apk.stat().st_size,
                         releaseUrl=BASE + "/releases/tag/v3.5.6.29",
                         downloadUrl=BASE + "/releases/download/v3.5.6.29/Eta-Ultra.apk",
                         latestDownloadUrl=BASE + "/releases/latest/download/Eta-Ultra.apk")
        panel = (f"<!-- release-info:start -->\n[3.5.6.29]({self.info['releaseUrl']})\n"
                 f"{BASE}/commit/{COMMIT}\nversionCode `2026112129`\n`{digest}`\n"
                 f"{self.info['latestDownloadUrl']}\n<!-- release-info:end -->")
        self.readmes = {"README.md": panel, "README_EN.md": panel}
        self.sums = digest + "  Eta-Ultra.apk\n"

    def check_bundle(self, **overrides):
        args = dict(commit=COMMIT, tag_commit=COMMIT, tag="v3.5.6.29",
                    repository="q3330576893/Eta-por-ultra", apk=self.apk,
                    checksums=self.sums, readmes=self.readmes)
        args.update(overrides)
        return verify_release_bundle(self.info, **args)

    def test_synthetic_complete_fixture_is_explicitly_offline(self):
        result = self.check_bundle()
        self.assertEqual("passed", result["status"])
        self.assertEqual("not-requested", result["network"])
        self.assertEqual("not-verified", result["signature"])

    def test_commit_and_tag_target_must_both_match(self):
        for args in [dict(commit="b" * 40), dict(tag_commit="c" * 40), dict(tag="v3.5.6.28")]:
            with self.subTest(args=args):
                self.assertEqual("failed", self.check_bundle(**args)["status"])

    def test_hash_size_filename_build_and_url_contradictions(self):
        for key, value in [("sha256", "0" * 64), ("size", 999), ("applicationId", "io.github.mangi.eta.beta"),
                           ("debuggable", True), ("buildType", "debug"), ("versionCode", "2026112129"),
                           ("downloadUrl", BASE + "/releases/download/v3.5.6.29/app.apk")]:
            original = copy.deepcopy(self.info)
            with self.subTest(key=key):
                self.info[key] = value
                self.assertEqual("failed", self.check_bundle()["status"])
            self.info = original
        self.assertEqual("failed", self.check_bundle(apk=self.apk.with_name("app.apk"))["status"])

    def test_checksums_and_both_readmes_are_mandatory(self):
        for sums in ["", self.sums + self.sums, "0" * 64 + "  Eta-Ultra.apk\n"]:
            self.assertEqual("failed", self.check_bundle(checksums=sums)["status"])
        self.assertEqual("failed", self.check_bundle(readmes={"README.md": self.readmes["README.md"]})["status"])
        self.readmes["README_EN.md"] = self.readmes["README_EN.md"].replace("2026112129", "2026112128")
        self.assertEqual("failed", self.check_bundle()["status"])

    def test_only_exact_release_is_selected_and_history_retained(self):
        history = "## 历史（2026-11-28）\n本地开发；未推送或公开发布\n"
        text = ("<!-- eta-unreleased:start -->未公开发布<!-- eta-unreleased:end -->\n"
                "<!-- eta-release:3.5.6.29:start -->\nOnly 29.\n<!-- eta-release:3.5.6.29:end -->\n"
                "<!-- eta-release:3.5.6.28:start -->Only 28.<!-- eta-release:3.5.6.28:end -->\n" + history)
        self.assertEqual("Only 29.", select_release_notes(text, "3.5.6.29"))
        self.assertTrue(text.endswith(history))
        with self.assertRaises(ValueError):
            select_release_notes(text, "3.5.6.30")

    def test_draft_assertions_duplicate_nested_and_empty_entries_fail(self):
        for body in ["本地开发", "未公开发布", "local development only", "unreleased", "", "<!-- eta-release:3.5.6.28:start -->nested"]:
            with self.subTest(body=body), self.assertRaises(ValueError):
                select_release_notes(f"<!-- eta-release:3.5.6.29:start -->{body}<!-- eta-release:3.5.6.29:end -->", "3.5.6.29")
        duplicate = "<!-- eta-release:3.5.6.29:start -->x<!-- eta-release:3.5.6.29:end -->" * 2
        with self.assertRaises(ValueError):
            select_release_notes(duplicate, "3.5.6.29")

    def test_readme_update_changes_one_native_panel_only(self):
        path = Path(self.tmp.name) / "README.md"
        path.write_text("before\n<!-- release-info:start -->old<!-- release-info:end -->\nafter", encoding="utf-8")
        update_panel(path, "new")
        self.assertEqual("before\n<!-- release-info:start -->\nnew\n<!-- release-info:end -->\nafter", path.read_text(encoding="utf-8"))
        path.write_text("no panel", encoding="utf-8")
        with self.assertRaises(ValueError):
            update_panel(path, "new")


    def test_base_version_entry_covers_run_numbered_builds(self):
        text = "<!-- eta-release:3.5.7:start -->Covers every 3.5.7 run.<!-- eta-release:3.5.7:end -->"
        self.assertEqual("Covers every 3.5.7 run.", select_release_notes(text, "3.5.7.4"))
        with self.assertRaises(ValueError):
            select_release_notes(text, "3.5.8.1")


if __name__ == "__main__":
    unittest.main()
