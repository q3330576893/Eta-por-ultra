#!/usr/bin/env python3
"""Tests for scripts/check_release_consistency.py (ETA-01)."""

from __future__ import annotations

import io
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))

from check_release_consistency import (  # noqa: E402
    base_version_from_gradle,
    check_dist,
    check_notes,
    check_readme,
    heading_version,
    main,
)

GRADLE = 'val releaseBaseVersionName = "3.5.8"\nval releaseBaseVersionCode = 2026112300\n'
SHA = "4b3ff7ecada20c9bc15e1cbfc1508637cf202e9e4852b9d245e3991b6ddc2459"


def notes(current: str = "v3.5.8", entry: str = "- 灵屏不息屏开关会真正保存。") -> str:
    return (
        "# Eta Ultra 发布说明\n\n"
        f"## 当前公开发布摘要 — {current}\n\n"
        f"<!-- eta-release:3.5.8:start -->\n### v3.5.8\n\n{entry}\n<!-- eta-release:3.5.8:end -->\n\n"
        "## 历史发布\n\n"
        "<!-- eta-release:3.5.6.29:start -->\n### v3.5.6.29\n\n- 旧条目。\n<!-- eta-release:3.5.6.29:end -->\n"
    )


class NotesTests(unittest.TestCase):
    def test_consistent_notes_have_no_problems(self):
        self.assertEqual([], check_notes(GRADLE, notes()))

    def test_base_version_is_read_from_gradle(self):
        self.assertEqual("3.5.8", base_version_from_gradle(GRADLE))

    def test_missing_release_name_is_reported(self):
        with self.assertRaises(ValueError):
            base_version_from_gradle("val releaseBaseVersionCode = 1\n")

    def test_missing_entry_is_reported(self):
        text = notes().replace("<!-- eta-release:3.5.8:start -->", "<!-- eta-release:old:start -->")
        problems = check_notes(GRADLE, text)
        self.assertTrue(any("eta-release:3.5.8" in p for p in problems), problems)

    def test_duplicate_entry_is_reported(self):
        text = notes() + "\n<!-- eta-release:3.5.8:start -->\n### again\n<!-- eta-release:3.5.8:end -->\n"
        problems = check_notes(GRADLE, text)
        self.assertTrue(any("exactly one" in p for p in problems), problems)

    def test_empty_entry_is_reported(self):
        text = (
            "# Eta Ultra 发布说明\n\n## 当前公开发布摘要 — v3.5.8\n\n"
            "<!-- eta-release:3.5.8:start -->\n\n<!-- eta-release:3.5.8:end -->\n"
        )
        problems = check_notes(GRADLE, text)
        self.assertTrue(any("empty" in p for p in problems), problems)

    def test_entry_with_heading_but_no_bullet_is_reported(self):
        problems = check_notes(GRADLE, notes(entry=""))
        self.assertTrue(any("no bullet" in p for p in problems), problems)

    def test_draft_assertion_blocks_the_release(self):
        problems = check_notes(GRADLE, notes(entry="- 本版尚未发布，等待验收。"))
        self.assertTrue(any("development-only" in p for p in problems), problems)

    def test_entry_without_bullets_is_reported(self):
        problems = check_notes(GRADLE, notes(entry="就是一些改动。"))
        self.assertTrue(any("no bullet" in p for p in problems), problems)

    def test_headline_must_name_the_shipped_version(self):
        problems = check_notes(GRADLE, notes(current="v3.5.7"))
        self.assertTrue(any("headline" in p for p in problems), problems)

    def test_headline_version_is_parsed_from_second_level_heading(self):
        self.assertEqual("3.5.8", heading_version(notes()))


class DistTests(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.apk = self.dir / "Eta-Ultra.apk"
        self.apk.write_bytes(b"apk-bytes")
        self.info = {
            "version": "3.5.8.42",
            "versionCode": 2026112342,
            "tag": "v3.5.8.42",
            "commit": "c4343ce" + "0" * 33,
            "sha256": SHA,
            "size": len(b"apk-bytes"),
            "releaseUrl": "https://github.com/o/r/releases/tag/v3.5.8.42",
            "downloadUrl": "https://github.com/o/r/releases/download/v3.5.8.42/Eta-Ultra.apk",
            "latestDownloadUrl": "https://github.com/o/r/releases/latest/download/Eta-Ultra.apk",
        }
        self.write(SHA256SUMS=f"{SHA}  Eta-Ultra.apk\n")

    def write(self, **files):
        if "info" in files:
            (self.dir / "release-info.json").write_text(
                json.dumps(files["info"], ensure_ascii=False), encoding="utf-8"
            )
        if "SHA256SUMS" in files:
            (self.dir / "SHA256SUMS.txt").write_text(files["SHA256SUMS"], encoding="ascii")

    def test_consistent_dist_has_no_problems(self):
        self.write(info=self.info)
        self.assertEqual([], check_dist(self.dir, repository="o/r"))

    def test_checksum_mismatch_is_reported(self):
        self.write(info=self.info, SHA256SUMS="0" * 64 + "  Eta-Ultra.apk\n")
        problems = check_dist(self.dir, repository="o/r")
        self.assertTrue(any("disagrees with release-info.json" in p for p in problems), problems)

    def test_tag_must_match_version(self):
        self.write(info={**self.info, "tag": "v3.5.8"})
        problems = check_dist(self.dir, repository=None)
        self.assertTrue(any("does not match version" in p for p in problems), problems)

    def test_size_must_match_the_packaged_apk(self):
        self.write(info={**self.info, "size": 999})
        problems = check_dist(self.dir, repository=None)
        self.assertTrue(any("size" in p and "disagrees" in p for p in problems), problems)

    def test_repository_urls_are_checked(self):
        self.write(info={**self.info, "downloadUrl": "https://example.invalid/x.apk"})
        problems = check_dist(self.dir, repository="o/r")
        self.assertTrue(any("downloadUrl" in p for p in problems), problems)

    def test_missing_metadata_is_reported(self):
        problems = check_dist(self.dir, repository=None)
        self.assertTrue(any("release-info.json" in p for p in problems), problems)


class ReadmeTests(unittest.TestCase):
    PANEL = (
        "<!-- release-info:start -->\n"
        "**最新正式版：[3.5.8.42](https://github.com/o/r/releases/tag/v3.5.8.42)**\n\n"
        f"SHA-256：`{SHA}`\n"
        "<!-- release-info:end -->\n"
    )

    def test_matching_panel_is_clean(self):
        self.assertEqual([], check_readme(self.PANEL, version="3.5.8.42", sha=SHA, label="README.md"))

    def test_stale_panel_is_reported(self):
        problems = check_readme(self.PANEL, version="3.5.9.1", sha=SHA, label="README.md")
        self.assertEqual(2, len(problems), problems)

    def test_missing_sha_is_reported(self):
        problems = check_readme(self.PANEL, version="3.5.8.42", sha="a" * 64, label="README.md")
        self.assertTrue(any("SHA-256" in p for p in problems), problems)


class EndToEndTests(unittest.TestCase):
    def test_main_reports_consistency_for_a_clean_tree(self):
        root = Path(tempfile.mkdtemp())
        (root / "app").mkdir()
        (root / "app/build.gradle.kts").write_text(GRADLE, encoding="utf-8")
        (root / "RELEASE_NOTES.md").write_text(notes(), encoding="utf-8")
        buf = io.StringIO()
        stdout, sys.stdout = sys.stdout, buf
        try:
            code = main(["--root", str(root)])
        finally:
            sys.stdout = stdout
        self.assertEqual(0, code, buf.getvalue())
        self.assertIn("3.5.8", buf.getvalue())

    def test_main_fails_on_a_stale_headline(self):
        root = Path(tempfile.mkdtemp())
        (root / "app").mkdir()
        (root / "app/build.gradle.kts").write_text(GRADLE, encoding="utf-8")
        (root / "RELEASE_NOTES.md").write_text(notes(current="v3.5.7"), encoding="utf-8")
        buf = io.StringIO()
        stdout, sys.stdout = sys.stdout, buf
        try:
            code = main(["--root", str(root)])
        finally:
            sys.stdout = stdout
        self.assertEqual(1, code)
        self.assertIn("[problem]", buf.getvalue())


if __name__ == "__main__":
    unittest.main()
