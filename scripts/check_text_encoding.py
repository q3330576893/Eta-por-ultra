#!/usr/bin/env python3
"""Fail when tracked text is not UTF-8 or looks double-encoded.

Mojibake in this repository has one shape: UTF-8 bytes were decoded as GBK and
written back as UTF-8. The file stays valid UTF-8 while the characters are wrong
(本轮 becomes 鏈湰). Reversing the transform exposes it, so compare both sides.
"""

from __future__ import annotations

import argparse
import subprocess
import sys
from pathlib import Path

TEXT_SUFFIXES = {
    ".md", ".txt", ".json", ".csv", ".xml", ".kt", ".kts", ".py", ".yml", ".yaml",
    ".gradle", ".properties", ".toml", ".sh", ".ps1", ".html", ".css", ".js", ".ts",
}

# Characters that essentially only appear when UTF-8 Chinese was read as GBK.
MOJIBAKE_MARKERS = "锛銆鏈宸ュ崟璺寰勭殑銆傦紝"


def hanzi_ratio(text: str) -> float:
    visible = [ch for ch in text if not ch.isspace()]
    if not visible:
        return 0.0
    return sum(1 for ch in visible if "\u4e00" <= ch <= "\u9fff") / len(visible)


def marker_ratio(text: str) -> float:
    visible = [ch for ch in text if not ch.isspace()]
    if not visible:
        return 0.0
    rare = sum(
        1 for ch in visible
        if "\u3400" <= ch <= "\u4dbf" or ch in MOJIBAKE_MARKERS
    )
    return rare / len(visible)


def reverse_gbk(text: str) -> str | None:
    try:
        return text.encode("gb18030", "strict").decode("utf-8", "strict")
    except (UnicodeEncodeError, UnicodeDecodeError):
        return None


def check_file(path: Path) -> list[str]:
    problems: list[str] = []
    try:
        text = path.read_bytes().decode("utf-8")
    except UnicodeDecodeError as error:
        return [f"{path}: not valid UTF-8 ({error})"]
    if "\ufffd" in text:
        problems.append(f"{path}: contains U+FFFD replacement characters")
    reversed_text = reverse_gbk(text)
    if (
        reversed_text
        and hanzi_ratio(reversed_text) > hanzi_ratio(text) * 1.5
        and hanzi_ratio(reversed_text) > 0.15
    ):
        problems.append(
            f"{path}: looks double-encoded (UTF-8 read as GBK); "
            f"decoded text starts {reversed_text[:40]!r}"
        )
    if marker_ratio(text) > 0.02 and hanzi_ratio(text) > 0.1:
        problems.append(f"{path}: suspicious mojibake characters present")
    return problems


def tracked_files() -> list[Path]:
    output = subprocess.run(["git", "ls-files", "-z"], check=True, capture_output=True).stdout
    paths = [Path(item) for item in output.decode("utf-8").split("\0") if item]
    return [path for path in paths if path.suffix.lower() in TEXT_SUFFIXES and path.is_file()]


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Check tracked text for UTF-8 validity and GBK mojibake.",
    )
    parser.add_argument("paths", nargs="*", help="extra files, such as a rendered release body")
    arguments = parser.parse_args()
    targets = tracked_files() + [Path(item) for item in arguments.paths]
    problems: list[str] = []
    for path in targets:
        if path.is_file():
            problems.extend(check_file(path))
    for problem in problems:
        print(problem, file=sys.stderr)
    print(f"checked {len(targets)} files, {len(problems)} problem(s)")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
