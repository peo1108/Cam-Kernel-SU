#!/usr/bin/env python3
"""Lists the commits of Google's kernel branch that the fixed series may still need: neither in it
nor written down in its NOTES.md. Run it before a new series is released; upstream-watch.yml runs
it every day. Without a target it checks each one that has fixes.

    python3 gki/check_fixes.py [target ...] [--cves <vulns clone>] [--out <dir>]

Four lists:
- commits that touch a file of the series. Android's own follow-ups carry no "Fixes:" tag, so a
  search for tags misses them: the first build with the MADV_DONTNEED patches lacked eight, and the
  tablet logged 48 lock warnings.
- with --cves, commits that fix a CVE in code built into the Image (the target's built_files.txt).
  A CVE can be assigned long after the fix, so the whole branch is read every time. The clone is
  https://git.kernel.org/pub/scm/linux/security/vulns.git (cve/published/*/*.sha1).
- with --cves, fixes of the stable branch (6.12.y, 6.6.y) that Google's branch does not have. Google takes
  only a few of them: 2,370 CVEs in built-in code were missing on 2026-12-23. Listed are the CVEs
  published after the commit of the clone that NOTES.md names ("CVE list read up to `<hash>`"), in
  code an app without root or a plugged-in device reaches and of a kind that crashes, hangs or loses
  data (STABLE_*). Once they are read, write the new commit there.
- commits of the stable branch that correct or revert a patch of the series ("Fixes:", "This reverts
  commit"), after the commit NOTES.md names ("Stable branch read up to `<hash>`"). Most have no CVE: the
  third batch took a USB audio fix whose backport forgot an unlock.

Every commit listed has to be read: add it to the series, or note it in NOTES.md as
"- `<hash>` <reason>". Exit status 1 while a list is not empty. With --out the lists go to
<dir>/title and <dir>/body.md instead (neither when there is nothing), and the status is 0.

The branches are read through android.googlesource.com and kernel.googlesource.com, no kernel clone needed. (A shallow clone is no
way around it: --shallow-since silently drops nine tenths of the commits.)
"""
import argparse
import collections
import glob
import json
import os
import re
import subprocess
import sys
import time
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
COMMON = "https://android.googlesource.com/kernel/common"
STABLE = "https://git.kernel.org/stable/c"
STABLE_LOG = "https://kernel.googlesource.com/pub/scm/linux/kernel/git/stable/linux"
STABLE_AREAS = re.compile(
    r"^(?:block/|mm/|net/(?:core|ipv4|ipv6|unix)/|sound/(?:core|usb)/"
    r"|drivers/(?:android|hid|input/joystick|usb/core)/|fs/(?:exfat|f2fs|fuse|proc)/|fs/[a-z_]+\.c$"
    r"|kernel/(?:futex|locking|time)/|kernel/(?:exit|fork|signal)\.c$)")
# needs root, or something this kernel or Android does not have or set up
STABLE_SKIP = re.compile(
    r"\b(?:bpf|sockmap|xdp|ioam6?|rpl|seg6|srv6|ip6?_vti|vti6?|ip6?_gre|gre|erspan|ipip|sit|xfrm6?|changelink"
    r"|netfilter|hugetlb|memory_hotplug|ksm|nommu|32-?bit|virtio-?fs)\b", re.I)
# every app is in this code all the time: listed whatever the title says
STABLE_CORE = re.compile(
    r"^(?:drivers/android/|kernel/futex/|net/unix/|fs/fuse/|fs/(?:eventpoll|userfaultfd)\.c$"
    r"|mm/(?:filemap|memory|rmap|userfaultfd)\.c$)")
# elsewhere: what a crash, a hang or lost data is called in a title
STABLE_KIND = re.compile(
    r"use-after-free|\buaf\b|out-of-bounds|\boob\b|overflow|\brac(?:e|es|y|ing)\b|refcount"
    r"|crash|double|barrier|deadlock|livelock|lockup|\bhang|infinite|data loss|corrupt|null\b|null-ptr|panic|stale|uninit", re.I)
ORIGIN = re.compile(r"(?:Upstream commit|cherry picked from commit|^commit) ([0-9a-f]{40})", re.M)

CORRECTS = re.compile(r"^(?:Fixes:|This reverts commit) +([0-9a-f]{8,40})", re.M)

# corrects: the commits it names in Fixes: or reverts
Commit = collections.namedtuple("Commit", "hash date subject origins files corrects", defaults=(frozenset(),))


def included(patches):
    return {h for text in patches for h in re.findall(r"\(cherry picked from commit ([0-9a-f]{40})", text)}


def named(patches):
    """Every hash the series knows its patches by: the branch they come from and upstream."""
    return included(patches) | {h for text in patches for h in ORIGIN.findall(text)}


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
                          frozenset(ORIGIN.findall(e["message"])), frozenset(files),
                          frozenset(CORRECTS.findall(e["message"]))))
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


def read_log(since, until, repo=COMMON):
    """Every commit of since..until; an error stops the run, a part of the log is never returned."""
    url = f"{repo}/+log/{urllib.parse.quote(f'{since}..{until}')}?format=JSON&name-status=1&n=1000"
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


def follow_ups(log, series, left_out):
    """Commits that correct or revert a patch of the series: most have no CVE of their own."""
    return [c for c in missing(log, series, left_out)
            if any(h.startswith(x) for x in c.corrects for h in series)]


def read_up_to(notes, what="CVE list"):
    """The commit of vulns.git (or of the stable branch) that has been read, from NOTES.md."""
    m = re.search(rf"^{what} read up to `([0-9a-f]{{40}})`", notes, re.M)
    return m and m.group(1)


def fixed_in_stable(dyad, release):
    """(version, commit) of the fix the stable branch of release got after it, for a bug release has."""
    def number(v):
        return tuple(int(x) for x in v.split(".")) if re.fullmatch(r"\d+(\.\d+)*", v) else None

    have = number(release)
    for line in dyad.splitlines():
        if line.startswith("#") or line.count(":") != 3:
            continue
        since, _, fixed, commit = line.strip().split(":")
        a, b = number(since), number(fixed)
        if a and b and a <= have < b and b[:2] == have[:2]:
            return fixed, commit
    return None


def worth_reading(title, files, built):
    if STABLE_SKIP.search(title):
        return False
    return (any(STABLE_CORE.match(f) for f in files & built)
            or bool(STABLE_KIND.search(title)) and any(STABLE_AREAS.match(f) for f in files & built))


def git(clone, *args):
    return subprocess.run(["git", "-C", clone, *args], check=True, capture_output=True).stdout.decode("utf-8", "replace")


def stable_fixes(clone, since, release, built, known):
    """(commit, CVEs) for the CVEs published after since; date is the version with the fix."""
    if subprocess.run(["git", "-C", clone, "cat-file", "-e", since + "^{commit}"], capture_output=True).returncode:
        git(clone, "fetch", "-q", "--depth", "1", "origin", since)
    new = git(clone, "diff", "--name-only", "--no-renames", "--diff-filter=A", since, "HEAD", "--", "cve/published")
    out = {}
    for path in sorted(p[:-len(".dyad")] for p in new.split() if p.endswith(".dyad")):
        fix = fixed_in_stable(git(clone, "show", f"HEAD:{path}.dyad"), release)
        if not fix:
            continue
        cna = json.loads(git(clone, "show", f"HEAD:{path}.json"))["containers"]["cna"]
        files = frozenset(f for a in cna.get("affected", []) for f in a.get("programFiles", []))
        origins = frozenset(git(clone, "show", f"HEAD:{path}.sha1").split())
        if worth_reading(cna.get("title", ""), files, built) and not ({fix[1]} | origins) & known:
            out.setdefault(Commit(fix[1], fix[0], cna["title"], origins, files), []).append(os.path.basename(path))
    return list(out.items())


def report(target, branch, fixes, companions, stable=(), head=None, follow=(), tip=None):
    """Title and body of the issue."""
    def line(c, extra=""):
        return f"- [`{c.hash[:12]}`]({COMMON}/+/{c.hash}) {extra}{c.subject} ({c.date})"

    parts = [f"{len(fixes)} security"] if fixes else []
    parts += [f"{len(companions)} in patched files"] if companions else []
    parts += [f"{len(stable)} in stable only"] if stable else []
    parts += [f"{len(follow)} correcting the series"] if follow else []
    body = [f"Google's `{branch}` or the stable branch has commits that the fixed series of `{target['id']}` neither has nor notes."]
    if fixes:
        body += ["", "### Fixes a CVE, in code built into the Image", *(line(c, ", ".join(i) + ": ") for c, i in fixes)]
    if companions:
        body += ["", "### Touches a file of the series", *(line(c) for c in companions)]
    if stable:
        body += ["", "### Fixes a CVE in the stable branch, not in Google's",
                 *(f"- [`{c.hash[:12]}`]({STABLE}/{c.hash}) {', '.join(i)}: {c.subject} ({c.date})" for c, i in stable),
                 "", f"Once these are read, write in `NOTES.md`: CVE list read up to `{head}`"]
    if follow:
        body += ["", "### Corrects a patch of the series, in the stable branch",
                 *(f"- [`{c.hash[:12]}`]({STABLE}/{c.hash}) {c.subject} ({c.date})" for c in follow),
                 "", f"Once these are read, write in `NOTES.md`: Stable branch read up to `{tip}`"]
    body += ["", "### What to do",
             f"Read each one: add it to `{target['fixes']['dir']}` or note it in its `NOTES.md` as "
             "``- `<hash>` <reason>`` (`gki/README.md`, \"The fixed variant\"). The issue closes itself on the next run."]
    return f"GKI {target['id']}: {', '.join(parts)} commit(s) to read", "\n".join(body) + "\n"


def check(target, cves_dir=None):
    """Prints what is left to read for one target; its issue (title, body), or None."""
    folder = os.path.join(HERE, "..", target["fixes"]["dir"])
    patches = []
    for name in sorted(os.listdir(folder)):
        if name.endswith(".patch"):
            with open(os.path.join(folder, name), encoding="utf-8", errors="replace") as f:
                patches.append(f.read())
    with open(os.path.join(folder, "NOTES.md"), encoding="utf-8") as f:
        text = f.read()
    notes, since = skipped(text), read_up_to(text)
    cves = read_cves(cves_dir) if cves_dir else {}
    branch = target["fixes"]["branch"]
    ref = f"refs/heads/{branch}"
    base = re.search(r"-g([0-9a-f]{12})-", target["release"]).group(1)

    log = read_log(base, ref)
    in_rom = frozenset().union(*(c.origins for c in read_log(ref, base)))
    files = touched(patches)
    in_series = included(patches)
    fixes, stable, head = [], [], None
    if cves:
        with open(os.path.join(HERE, target["id"], "built_files.txt"), encoding="utf-8") as f:
            built = set(f.read().split())
        fixes = with_cve(missing(log, in_series, notes, in_rom), cves, built)
        if since:
            known = in_series | in_rom | frozenset().union(*({c.hash} | c.origins for c in log))
            head = git(cves_dir, "rev-parse", "HEAD").strip()
            stable = [(c, i) for c, i in stable_fixes(cves_dir, since, target["release"].split("-")[0], built, known)
                      if missing([c], set(), notes)]
    follow, tip, stable_since = [], None, read_up_to(text, "Stable branch")
    if stable_since:
        news = read_log(stable_since, f"refs/heads/linux-{'.'.join(target['release'].split('.')[:2])}.y", STABLE_LOG)
        follow = follow_ups(news, named(patches), notes)
        tip = news[0].hash if news else stable_since
    listed = {c.hash for c, _ in fixes}
    near = [c for c in log if c.files & files]
    companions = [c for c in missing(near, in_series, notes) if c.hash not in listed]

    print(f"{target['id']}: {len(patches)} patches, {len(log)} commits on {branch}, {len(near)} touch their files, "
          f"{len(notes)} noted; to read: {len(fixes)} with a CVE, {len(companions)} others, "
          f"{len(stable)} in stable only, {len(follow)} correcting the series", file=sys.stderr)
    for c, ids in fixes:
        print(c.hash[:12], c.date, ",".join(ids), c.subject)
    for c in companions:
        print(c.hash[:12], c.date, c.subject)
    for c, ids in stable:
        print(c.hash[:12], c.date, ",".join(ids), c.subject)
    for c in follow:
        print(c.hash[:12], c.date, c.subject)
    if fixes or companions or stable or follow:
        return report(target, branch, fixes, companions, stable, head, follow, tip)
    return None


def join(reports):
    """One issue for all targets: upstream-watch.yml keeps one per project."""
    if len(reports) == 1:
        return reports[0]
    return "; ".join(t for t, _ in reports), "\n".join(f"## {t}\n\n{b}" for t, b in reports)


def run(targets, ids, cves_dir, out):
    chosen = [t for t in targets if "fixes" in t and (not ids or t["id"] in ids)]
    unknown = set(ids) - {t["id"] for t in chosen}
    if unknown:
        raise SystemExit(f"no fixes in targets.json: {', '.join(sorted(unknown))}")
    reports = [r for r in [check(t, cves_dir) for t in chosen] if r]
    if not out:
        return 1 if reports else 0
    os.makedirs(out, exist_ok=True)
    if reports:
        title, body = join(reports)
        for name, text in (("title", title + "\n"), ("body.md", body)):
            with open(os.path.join(out, name), "w", encoding="utf-8", newline="\n") as f:
                f.write(text)
    return 0


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("target", nargs="*", help="default: every target with fixes")
    ap.add_argument("--cves", help="a clone of the kernel's vulns.git")
    ap.add_argument("--out", help="write title and body.md for an issue here")
    args = ap.parse_args()
    with open(os.path.join(HERE, "targets.json"), encoding="utf-8") as f:
        targets = json.load(f)["targets"]
    return run(targets, args.target, args.cves, args.out)


if __name__ == "__main__":
    sys.exit(main())
