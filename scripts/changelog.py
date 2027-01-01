#!/usr/bin/env python3
"""Validate the single bundled change ledger; render exact public documents offline."""
import argparse
import datetime
import html
import json
import re
import unicodedata
import runpy
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CATALOG = Path("ios/Waylog/Help/changelog.json")
PLATFORMS = {"android": "Android", "ios": "iPhone", "viewer": "Desktop viewer"}
KINDS = {"Added", "Improved", "Fixed", "Security", "Changed", "Removed"}
VERSION = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\Z")
NOTICE = "Dates record the change entry, not a promise of publication. Earlier versions are not exhaustively listed."

def unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Duplicate JSON member")
        result[key] = value
    return result

def load(root=ROOT):
    with (root / CATALOG).open("rb") as file:
        raw = file.read(65537)
    if len(raw) > 65536:
        raise ValueError("Changelog exceeds bound")
    payload = json.loads(raw, object_pairs_hook=unique_object)
    if type(payload) is not dict or set(payload) != {"schema", "releases"} or type(payload["schema"]) is not int or payload["schema"] != 1:
        raise ValueError("Invalid schema")
    rows = payload["releases"]
    if type(rows) is not list or not 1 <= len(rows) <= 100:
        raise ValueError("Invalid release count")
    previous = None
    for row in rows:
        if type(row) is not dict or set(row) != {"version", "date", "changes"}:
            raise ValueError("Invalid record")
        value = row["version"]
        if type(value) is not str or not VERSION.fullmatch(value) or len(value) > 30:
            raise ValueError("Invalid version")
        version = tuple(map(int, value.split(".")))
        if previous is not None and version >= previous:
            raise ValueError("Versions must be unique and strictly descending")
        previous = version
        date = row["date"]
        if type(date) is not str or datetime.date.fromisoformat(date).isoformat() != date:
            raise ValueError("Invalid date")
        changes = row["changes"]
        if type(changes) is not list or not 1 <= len(changes) <= 40:
            raise ValueError("Invalid change count")
        for change in changes:
            if type(change) is not dict or set(change) != {"kind", "platforms", "text"} or change["kind"] not in KINDS:
                raise ValueError("Invalid change")
            targets = change["platforms"]
            if type(targets) is not list or not targets or len(targets) != len(set(targets)) or not set(targets) <= PLATFORMS.keys():
                raise ValueError("Invalid platform scope")
            text = change["text"]
            if (type(text) is not str or not 1 <= len(text) <= 500 or text.strip() != text
                    or any(unicodedata.category(c) in {"Cc", "Cf", "Cs", "Zl", "Zp"} for c in text)
                    or re.search(r"[<>`\[\]\\*_~#@|]|[a-z][a-z0-9+.-]*://|(?:https?|ftp|sftp|file|data|mailto|javascript|vbscript|tel|sms):|www\.", text, re.I)):
                raise ValueError("Changes must be bounded plain text, not markup or URLs")
    metadata = runpy.run_path(str(root / "scripts/release-metadata.py"))["metadata"]
    if rows[0]["version"] != metadata(root)[0]:
        raise ValueError("Latest change record must equal Android and iPhone versions")
    return rows

def markdown(rows):
    chunks = ["# Waylog changelog", "", NOTICE, ""]
    for row in rows:
        chunks.extend([f"## {row['version']} — {row['date']}", ""])
        for change in row["changes"]:
            scope = ", ".join(PLATFORMS[p] for p in change["platforms"])
            chunks.append(f"- **{change['kind']} · {scope}:** {change['text']}")
        chunks.append("")
    return "\n".join(chunks)

def viewer(rows):
    parts = ['<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Waylog · What\'s new</title>',
             '<style>html{color-scheme:light dark}body{font:1rem/1.65 system-ui,sans-serif;margin:1.5rem auto;padding:0 1rem;max-width:48rem}li{margin:.65rem 0}h2{font-size:1.3rem}a:focus-visible{outline:3px solid currentColor}</style>',
             '<main><h1>What\'s new in Waylog</h1><p>Desktop viewer changes and shared documentation. This page works offline.</p>',
             f'<p>{html.escape(NOTICE)}</p>']
    for row in rows:
        changes = [c for c in row["changes"] if "viewer" in c["platforms"]]
        if not changes:
            continue
        parts.append(f'<section><h2>{html.escape(row["version"])} · {html.escape(row["date"])}</h2><ul>')
        for c in changes:
            parts.append(f'<li><strong>{html.escape(c["kind"])}</strong> · {html.escape(c["text"])}</li>')
        parts.append('</ul></section>')
    return "\n".join(parts+['</main></html>',''])

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    mode=parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--check",action="store_true")
    mode.add_argument("--render",action="store_true")
    mode.add_argument("--release-notes",metavar="VERSION")
    args=parser.parse_args()
    rows=load()
    rendered={ROOT/"CHANGELOG.md":markdown(rows),ROOT/"viewer/whats-new.html":viewer(rows)}
    if args.render:
        for path, value in rendered.items(): path.write_text(value,encoding="utf-8")
    else:
        for path, value in rendered.items():
            if path.read_bytes() != value.encode("utf-8"):
                raise SystemExit(f"Generated changelog stale: {path.name}; run --render")
        if args.release_notes:
            if args.release_notes != rows[0]["version"]:
                raise SystemExit("Release request does not match current source")
            print(markdown(rows[:1]),end="")
            print("\nAndroid: update over your previous signed installation to retain history. The iPhone ZIP is Xcode source, not a signed installable app. The desktop ZIP contains the local viewer. Verify the accompanying SHA-256 checksums. Protect exports: they can contain precise locations. Optional desktop map-tile requests reveal the viewed area to the map provider.")
            print(f"\n[Complete changelog](https://github.com/tbols2721/Waylog/blob/v{rows[0]['version']}/CHANGELOG.md)")
if __name__ == "__main__":
    main()
