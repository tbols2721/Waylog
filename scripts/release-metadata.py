#!/usr/bin/env python3
"""Check the synchronized Waylog version and reject downgrade releases."""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
VERSION = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\Z")


def version_tuple(value):
    if not VERSION.fullmatch(value):
        raise ValueError("expected a canonical numeric major.minor.patch version")
    return tuple(map(int, value.split(".")))


def metadata(root):
    gradle = (root / "app/build.gradle").read_text()
    xcode = (root / "ios/Waylog.xcodeproj/project.pbxproj").read_text()
    names = re.findall(r"^\s*versionName\s+'([^']+)'\s*$", gradle, re.M)
    codes = re.findall(r"^\s*versionCode\s+(\d+)\s*$", gradle, re.M)
    ios = re.findall(r"^\s*MARKETING_VERSION = ([^;]+);\s*$", xcode, re.M)
    if len(names) != 1 or len(codes) != 1 or not ios or set(ios) != {names[0]}:
        raise ValueError("Android and all iPhone target versions must match")
    version_tuple(names[0])
    if not 0 < int(codes[0]) <= 2100000000:
        raise ValueError("invalid Android versionCode")
    return names[0], int(codes[0])


def candidate(root, previous_tag):
    version, code = metadata(root)
    if not previous_tag.startswith("v"):
        raise ValueError("previous release tag must start with v")
    old = version_tuple(previous_tag[1:])
    if version_tuple(version) < old:
        raise ValueError("release version decreased")
    return version, code, version_tuple(version) > old


if __name__ == "__main__":
    try:
        version, code, newer = candidate(ROOT, sys.argv[1])
        print(f"version={version}\ncode={code}\nnewer={str(newer).lower()}")
    except (ValueError, IndexError) as exc:
        sys.exit(str(exc))
