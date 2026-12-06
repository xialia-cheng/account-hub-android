#!/usr/bin/env python3
"""Base-10 carry auto-versioning helper for Account Hub Android.

Rule:
- Every version major.minor.patch maps to integer code = major * 100 + minor * 10 + patch.
- Incrementing always adds 1 with base-10 carry on both patch and minor:
  0.1.0 -> 0.1.1 -> ... -> 0.1.9 -> 0.2.0 -> ... -> 0.9.9 -> 1.0.0 -> 1.0.1.
- Android versionCode equals the integer code (monotonically increasing, >= 11 for 0.1.1).
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
from typing import Iterable

VERSION_PATTERN = re.compile(r"^v?(\d+)\.(\d+)\.(\d+)$")
DEFAULT_BASE_CODE = 10  # 0.1.0


def parse_version_code(tag: str) -> int | None:
    match = VERSION_PATTERN.match(tag.strip())
    if not match:
        return None
    major, minor, patch = (int(part) for part in match.groups())
    return major * 100 + minor * 10 + patch


def format_version_name(code: int) -> str:
    if code < 0:
        raise ValueError(f"Version code must be non-negative, got {code}")
    major = code // 100
    minor = (code // 10) % 10
    patch = code % 10
    return f"{major}.{minor}.{patch}"


def compute_next_version(tags: Iterable[str], base_code: int = DEFAULT_BASE_CODE) -> tuple[int, str]:
    max_code = base_code
    for tag in tags:
        parsed = parse_version_code(tag)
        if parsed is not None and parsed > max_code:
            max_code = parsed
    next_code = max_code + 1
    return next_code, format_version_name(next_code)


def read_git_tags() -> list[str]:
    result = subprocess.run(
        ["git", "tag", "--list"],
        check=True,
        capture_output=True,
        text=True,
    )
    return [line.strip() for line in result.stdout.splitlines() if line.strip()]


def run_self_tests() -> None:
    cases = [
        ([], (11, "0.1.1")),
        (["v0.1.0"], (11, "0.1.1")),
        (["v0.1.0", "v0.1.1"], (12, "0.1.2")),
        (["v0.1.8", "v0.1.9"], (20, "0.2.0")),
        (["v0.9.8", "v0.9.9"], (100, "1.0.0")),
        (["v1.0.0"], (101, "1.0.1")),
        (["v1.9.9"], (200, "2.0.0")),
        (["v9.9.9"], (1000, "10.0.0")),
        (["release-beta", "v0.1.2", "v0.1.0", "notes"], (13, "0.1.3")),
    ]
    for tags, expected in cases:
        actual = compute_next_version(tags)
        assert actual == expected, f"tags={tags}: expected {expected}, got {actual}"


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description="Compute next base-10 carry version from git tags.")
    parser.add_argument("--test", action="store_true", help="Run self-tests and exit.")
    parser.add_argument("--tags", nargs="*", help="Explicit list of tags instead of reading git.")
    args = parser.parse_args(argv)

    if args.test:
        run_self_tests()
        print("next_version.py self-tests passed.")
        return 0

    tags = args.tags if args.tags is not None else read_git_tags()
    code, name = compute_next_version(tags)
    print(f"VERSION_CODE={code}")
    print(f"VERSION_NAME={name}")
    print(f"VERSION_TAG=v{name}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
