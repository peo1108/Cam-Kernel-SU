#!/usr/bin/env python3
"""Lists the commits of Google's kernel branch that touch a file of the fixed series and are
neither in it nor written down in its NOTES.md. Run it before a new series is released.

    python3 gki/check_fixes.py [target] --repo <kernel/common clone> --rev <branch or ref>

Android's own follow-up commits carry no "Fixes:" tag, so a search for tags misses them: the first
build with the MADV_DONTNEED patches lacked eight, and the tablet logged 48 lock warnings.
Every commit listed has to be read: add it to the series, or note it in NOTES.md as
"- `<hash>` <reason>". Exit status 1 while the list is not empty.
"""
import argparse
import json
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))


def included(patches):
    return {h for text in patches for h in re.findall(r"\(cherry picked from commit ([0-9a-f]{40})", text)}


def skipped(notes):
    return dict(re.findall(r"^- `([0-9a-f]{12,40})` (.+)$", notes, re.M))


def touched(patches):
    names = set()
    for text in patches:
        for old, new in re.findall(r"^diff --git a/(\S+) b/(\S+)$", text, re.M):
            names |= {old, new}
    return sorted(names)


def missing(log, in_series, left_out):
    return [(h, s) for h, s in log
            if h not in in_series and not any(h.startswith(x) for x in left_out)]


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("target", nargs="?", default="y700g5-088")
    ap.add_argument("--repo", required=True, help="a kernel/common clone with the branch fetched")
    ap.add_argument("--rev", required=True, help="Google's branch, e.g. aosp/android16-6.12-2025-09")
    args = ap.parse_args()
    with open(os.path.join(HERE, "targets.json"), encoding="utf-8") as f:
        target = next(t for t in json.load(f)["targets"] if t["id"] == args.target)
    folder = os.path.join(HERE, "..", target["fixes"]["dir"])
    patches = []
    for name in sorted(os.listdir(folder)):
        if name.endswith(".patch"):
            with open(os.path.join(folder, name), encoding="utf-8", errors="replace") as f:
                patches.append(f.read())
    with open(os.path.join(folder, "NOTES.md"), encoding="utf-8") as f:
        notes = skipped(f.read())
    base = re.search(r"-g([0-9a-f]{12})-", target["release"]).group(1)
    out = subprocess.run(
        ["git", "-C", args.repo, "log", "--no-merges", "--format=%H%x09%cs %s", f"{base}..{args.rev}",
         "--", *touched(patches)],
        check=True, capture_output=True, encoding="utf-8", errors="replace").stdout
    log = [tuple(line.split("\t", 1)) for line in out.splitlines()]
    left = missing(log, included(patches), notes)
    for h, subject in left:
        print(h[:12], subject)
    print(f"{len(patches)} patches, {len(log)} commits on {args.rev} touch their files, "
          f"{len(notes)} noted, {len(left)} to read", file=sys.stderr)
    return 1 if left else 0


if __name__ == "__main__":
    sys.exit(main())
