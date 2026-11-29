#!/usr/bin/env python3
"""Check captured release inputs offline; never infer publication from a version string."""
from __future__ import annotations
import argparse
import json
from pathlib import Path
try:
    from scripts.release_contract import verify_release_bundle
except ModuleNotFoundError:
    from release_contract import verify_release_bundle


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--release-info", type=Path, required=True)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--checksums", type=Path, required=True)
    parser.add_argument("--readme", type=Path, required=True)
    parser.add_argument("--readme-en", type=Path, required=True)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--tag-commit", required=True, help="Independently captured resolved tag commit")
    parser.add_argument("--repository", default="q3330576893/Eta-por-ultra")
    args = parser.parse_args()
    result = verify_release_bundle(
        json.loads(args.release_info.read_text(encoding="utf-8-sig")), commit=args.commit,
        tag_commit=args.tag_commit, tag=args.tag, repository=args.repository, apk=args.apk,
        checksums=args.checksums.read_text(encoding="utf-8"),
        readmes={"README.md": args.readme.read_text(encoding="utf-8"),
                 "README_EN.md": args.readme_en.read_text(encoding="utf-8")})
    print(json.dumps(result, indent=2, ensure_ascii=False))
    raise SystemExit(0 if result["status"] == "passed" else 1)


if __name__ == "__main__":
    main()
