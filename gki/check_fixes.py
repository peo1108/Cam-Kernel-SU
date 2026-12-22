#!/usr/bin/env python3
"""Lists the commits of Google's kernel branch that the fixed series may still need: neither in it
nor written down in its NOTES.md. Run it before a new series is released; upstream-watch.yml runs
it every day.

    python3 gki/check_fixes.py [target] [--cves <vulns clone>] [--out <dir>]

Two lists:
- commits that touch a file of the series. Android's own follow-ups carry no "Fixes:" tag, so a
  search for tags misses them: the first build with the MADV_DONTNEED patches lacked eight, and the
  tablet logged 48 lock warnings.
- with --cves, commits that fix a CVE in code built into the Image (the target's built_files.txt).
  A CVE can be assigned long after the fix, so the whole branch is read every time. The clone is
  https://git.kernel.org/pub/scm/linux/security/vulns.git (cve/published/*/*.sha1).

Every commit listed has to be read: add it to the series, or note it in NOTES.md as
"- `<hash>` <reason>". Exit status 1 while a list is not empty. With --out the lists go to
<dir>/title and <dir>/body.md instead (neither when there is nothing), and the status is 0.

The branch is read through android.googlesource.com, no kernel clone needed. (A shallow clone is no
way around it: --shallow-since silently drops nine tenths of the commits.)
"""
import argparse
import collections
import glob
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
COMMON = "https://android.googlesource.com/kernel/common"
ORIGIN = re.compile(r"(?:Upstream commit|cherry picked from commit|^commit) ([0-9a-f]{40})", re.M)

Commit = collections.namedtuple("Commit", "hash date subject origins files")


def included(patches):
    return {h for text in patches for h in re.findall(r"\(cherry picked from commit ([0-9a-f]{40})", text)}


def skipped(notes):
    return dict(re.findall(r"^- `([0-9a-f]{12,40})` (.+)$", notes, re.M))


def touched(patches):
    names = set()
    for text in patches:
        for old, new in re.findall(r"^diff --git a/(\S+) b/(\S+)$", text, re.M):
            names |= {old, new}
    return names


def parse_log(entries):
    """Commits of gitiles' JSON log, without the merges."""
    out = []
    for e in entries:
        if len(e.get("parents", [])) > 1:
            continue
        when = time.strptime(e["committer"]["time"].rsplit(" ", 1)[0], "%a %b %d %H:%M:%S %Y")
        files = {t[k] for t in e.get("tree_diff", []) for k in ("old_path", "new_path")} - {"/dev/null"}
        out.append(Commit(e["commit"], time.strftime("%Y-%m-%d", when), e["message"].split("\n", 1)[0],
                          frozenset(ORIGIN.findall(e["message"])), frozenset(files)))
    return out


def get_json(url):
    for attempt in range(4):
        try:
            with urllib.request.urlopen(url, timeout=90) as r:
                return json.loads(r.read().decode("utf-8", "replace").split("\n", 1)[1])
        except (OSError, ValueError):
            if attempt == 3:
                raise
            time.sleep(5 * 2 ** attempt)


def read_log(since, until):
    """Every commit of since..until; an error stops the run, a part of the log is never returned."""
    url = f"{COMMON}/+log/{urllib.parse.quote(f'{since}..{until}')}?format=JSON&name-status=1&n=1000"
    entries, start = [], ""
    while True:
        page = get_json(url + (f"&s={start}" if start else ""))
        entries += page["log"]
        start = page.get("next")
        if not start:
            return parse_log(entries)


def read_cves(clone):
    """Fixing commit -> its CVEs."""
    out = collections.defaultdict(list)
    for path in sorted(glob.glob(os.path.join(clone, "cve", "published", "*", "*.sha1"))):
        with open(path, encoding="utf-8") as f:
            for h in f.read().split():
                out[h].append(os.path.basename(path)[:-len(".sha1")])
    if not out:
        raise SystemExit(f"no cve/published/*/*.sha1 in {clone}")
    return dict(out)


def missing(log, in_series, left_out, in_rom=frozenset()):
    """The commits nobody has dealt with. in_rom: origins of what the ROM's own branch took."""
    return [c for c in log
            if not ({c.hash} | c.origins) & in_series and not c.origins & in_rom
            and not any(c.hash.startswith(x) for x in left_out)]


def with_cve(commits, cves, built):
    """(commit, CVEs) for the fixes in built code; a commit without a file list counts as built."""
    out = []
    for c in commits:
        ids = sorted({i for h in {c.hash} | c.origins for i in cves.get(h, [])})
        if ids and (not c.files or c.files & built):
            out.append((c, ids))
    return out


def report(target, branch, fixes, companions):
    """Title and body of the issue."""
    def line(c, extra=""):
        return f"- [`{c.hash[:12]}`]({COMMON}/+/{c.hash}) {extra}{c.subject} ({c.date})"

    parts = [f"{len(fixes)} security"] if fixes else []
    parts += [f"{len(companions)} in patched files"] if companions else []
    body = [f"Google's `{branch}` has commits that the fixed series of `{target['id']}` neither has nor notes."]
    if fixes:
        body += ["", "### Fixes a CVE, in code built into the Image", *(line(c, ", ".join(i) + ": ") for c, i in fixes)]
    if companions:
        body += ["", "### Touches a file of the series", *(line(c) for c in companions)]
    body += ["", "### What to do",
             f"Read each one: add it to `{target['fixes']['dir']}` or note it in its `NOTES.md` as "
             "``- `<hash>` <reason>`` (`gki/README.md`, \"The fixed variant\"). The issue closes itself on the next run."]
    return f"GKI {target['id']}: {', '.join(parts)} commit(s) to read", "\n".join(body) + "\n"


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("target", nargs="?", default="y700g5-088")
    ap.add_argument("--cves", help="a clone of the kernel's vulns.git")
    ap.add_argument("--out", help="write title and body.md for an issue here")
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
    cves = read_cves(args.cves) if args.cves else {}
    branch = target["fixes"]["branch"]
    ref = f"refs/heads/{branch}"
    base = re.search(r"-g([0-9a-f]{12})-", target["release"]).group(1)

    log = read_log(base, ref)
    in_rom = frozenset().union(*(c.origins for c in read_log(ref, base)))
    files = touched(patches)
    in_series = included(patches)
    fixes = []
    if cves:
        with open(os.path.join(HERE, args.target, "built_files.txt"), encoding="utf-8") as f:
            built = set(f.read().split())
        fixes = with_cve(missing(log, in_series, notes, in_rom), cves, built)
    listed = {c.hash for c, _ in fixes}
    near = [c for c in log if c.files & files]
    companions = [c for c in missing(near, in_series, notes) if c.hash not in listed]

    print(f"{len(patches)} patches, {len(log)} commits on {branch}, {len(near)} touch their files, "
          f"{len(notes)} noted; to read: {len(fixes)} with a CVE, {len(companions)} others", file=sys.stderr)
    if args.out:
        os.makedirs(args.out, exist_ok=True)
        if fixes or companions:
            title, body = report(target, branch, fixes, companions)
            for name, text in (("title", title + "\n"), ("body.md", body)):
                with open(os.path.join(args.out, name), "w", encoding="utf-8", newline="\n") as f:
                    f.write(text)
        return 0
    for c, ids in fixes:
        print(c.hash[:12], c.date, ",".join(ids), c.subject)
    for c in companions:
        print(c.hash[:12], c.date, c.subject)
    return 1 if fixes or companions else 0


if __name__ == "__main__":
    sys.exit(main())
