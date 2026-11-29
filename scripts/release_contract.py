#!/usr/bin/env python3
"""Offline release contracts; no network, credentials, signing or publication."""
from __future__ import annotations

import hashlib
import re
from pathlib import Path

APP_ID = "io.github.mangi.eta"
APK_NAME = "Eta-Ultra.apk"
REPOSITORY = "q3330576893/Eta-por-ultra"
START = "<!-- release-info:start -->"
END = "<!-- release-info:end -->"
DRAFT = re.compile(
    r"本地开发|本地预览|尚未发布|未公开发布|未推送|尚未公开|不代表公开发布|"
    r"local development only|not (?:yet )?(?:a public release|published)|unreleased|\[TODO\]",
    re.IGNORECASE,
)


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _release_note_body(text: str, version: str) -> str:
    start = f"<!-- eta-release:{version}:start -->"
    end = f"<!-- eta-release:{version}:end -->"
    if text.count(start) != 1 or text.count(end) != 1:
        raise ValueError(f"Expected one explicit release-note entry for {version}")
    left = text.index(start) + len(start)
    right = text.index(end)
    if right <= left:
        raise ValueError("Release-note markers are out of order")
    body = text[left:right].strip()
    if not body or "<!-- eta-release:" in body:
        raise ValueError("Empty or nested release-note entry")
    match = DRAFT.search(body)
    if match:
        raise ValueError(f"Current release entry contains a development-only assertion: {match.group(0)}")
    return body


def select_release_notes(text: str, version: str) -> str:
    if not re.fullmatch(r"\d+(?:\.\d+){2,3}", version):
        raise ValueError("Release version must have three or four numeric components")
    # CI builds append the workflow run number, so an entry keyed by the base
    # version (3.5.7) covers every 3.5.7.N run without a pre-written marker.
    candidates = [version]
    if version.count(".") == 3:
        candidates.append(version.rsplit(".", 1)[0])
    first_error = None
    for candidate in candidates:
        try:
            return _release_note_body(text, candidate)
        except ValueError as error:
            first_error = first_error or error
    raise first_error


def read_panel(text: str) -> str:
    if text.count(START) != 1 or text.count(END) != 1:
        raise ValueError("Expected exactly one release-info panel")
    left = text.index(START) + len(START)
    right = text.index(END)
    if right <= left:
        raise ValueError("README panel markers are out of order")
    return text[left:right]


def verify_release_bundle(info: dict, *, commit: str, tag_commit: str, tag: str,
                          repository: str, apk: Path, checksums: str,
                          readmes: dict[str, str]) -> dict:
    """Validate captured inputs; this does not verify a live release or APK signature."""
    errors: list[str] = []
    version = info.get("version", "")
    if not re.fullmatch(r"\d+(?:\.\d+){2,3}", str(version)):
        errors.append("invalid version")
    if not re.fullmatch(r"[0-9a-f]{40}", commit) or info.get("commit") != commit:
        errors.append("source commit mismatch")
    if tag_commit != commit:
        errors.append("resolved tag commit mismatch")
    if tag != "v" + str(version) or info.get("tag") != tag:
        errors.append("tag/version mismatch")
    if (info.get("applicationId"), info.get("buildType"), info.get("debuggable")) != (APP_ID, "release", False):
        errors.append("package/build type mismatch")
    code = info.get("versionCode")
    if type(code) is not int or not 0 < code <= 2_100_000_000:
        errors.append("invalid versionCode")
    base = "https://github.com/" + repository
    urls = {
        "releaseUrl": f"{base}/releases/tag/{tag}",
        "downloadUrl": f"{base}/releases/download/{tag}/{APK_NAME}",
        "latestDownloadUrl": f"{base}/releases/latest/download/{APK_NAME}",
    }
    for name, expected in urls.items():
        if info.get(name) != expected:
            errors.append(name + " mismatch")
    if apk.name != APK_NAME or not apk.is_file():
        errors.append("fixed APK missing or filename mismatch")
    else:
        actual = sha256_file(apk)
        if actual != info.get("sha256"):
            errors.append("APK hash mismatch")
        if apk.stat().st_size != info.get("size"):
            errors.append("APK size mismatch")
        matches = re.findall(r"(?m)^([0-9a-fA-F]{64}) [ *]Eta-Ultra\.apk\s*$", checksums)
        if len(matches) != 1 or matches[0].lower() != actual:
            errors.append("SHA256SUMS fixed APK mismatch or duplicate")
    if set(readmes) != {"README.md", "README_EN.md"}:
        errors.append("both README captures are required")
    for name, text in readmes.items():
        try:
            panel = read_panel(text)
        except ValueError as error:
            errors.append(f"{name}: {error}")
            continue
        required = [f"[{version}]({urls['releaseUrl']})", f"/commit/{commit}",
                    f"versionCode `{code}`", f"`{info.get('sha256', '')}`", urls["latestDownloadUrl"]]
        if not all(item in panel for item in required):
            errors.append(name + ": metadata panel mismatch")
    return {"status": "passed" if not errors else "failed", "errors": errors,
            "network": "not-requested", "signature": "not-verified", "commit": commit,
            "tag": tag, "checks": "captured metadata/tag target/APK bytes/checksum/README only"}
