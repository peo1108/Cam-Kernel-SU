"""gki/check_fixes.py: which commits of Google's branch the fixed series still lacks."""
import json
import os
import subprocess
import tempfile
import unittest
from unittest import mock

import check_fixes
from check_fixes import Commit

A, B, C, D = "a" * 40, "b" * 40, "c" * 40, "d" * 40


def commit(h, origins=(), files=()):
    return Commit(h, "2026-01-02", "subject", frozenset(origins), frozenset(files))


def entry(h, message="s", parents=1, **more):
    return {"commit": h, "parents": ["p"] * parents, "message": message,
            "committer": {"time": "Mon Dec 14 22:46:32 2026 +0000"}, **more}


class CheckFixesTest(unittest.TestCase):
    def test_included_reads_every_origin_line(self):
        text = f"x\n(cherry picked from commit {A})\ny\n(cherry picked from commit {B})\n"
        self.assertEqual(check_fixes.included([text, f"(cherry picked from commit {C})"]), {A, B, C})

    def test_skipped_reads_hash_and_reason(self):
        notes = "# Notes\n\n- `895db845699b` touches a KMI struct\n- plain text\n"
        self.assertEqual(check_fixes.skipped(notes), {"895db845699b": "touches a KMI struct"})

    def test_touched_reads_old_and_new_names(self):
        patch = "diff --git a/mm/madvise.c b/mm/madvise.c\n+++ b/mm/madvise.c\ndiff --git a/x.h b/y.h\n"
        self.assertEqual(check_fixes.touched([patch]), {"mm/madvise.c", "x.h", "y.h"})

    def test_missing_drops_included_noted_and_what_the_rom_has(self):
        log = [commit(A), commit(B, [D]), commit(C), commit("e" * 40, ["f" * 40]), commit("1" * 40)]
        left = check_fixes.missing(log, {A, D}, {C[:12]}, {"f" * 40})
        self.assertEqual([c.hash for c in left], ["1" * 40])

    def test_parse_log_reads_origins_and_files_and_drops_merges(self):
        diff = [{"type": "modify", "old_path": "a.c", "new_path": "a.c"},
                {"type": "add", "old_path": "/dev/null", "new_path": "b.c"}]
        log = check_fixes.parse_log([
            entry(A, f"UPSTREAM: x\n\n[ Upstream commit {C} ]\n(cherry picked from commit {D})", tree_diff=diff),
            entry(B, parents=2),
            entry(C, f"y\n\ncommit {A} upstream.\nsee commit {B}"),
        ])
        self.assertEqual(log[0], Commit(A, "2026-12-14", "UPSTREAM: x", frozenset({C, D}), frozenset({"a.c", "b.c"})))
        self.assertEqual([(c.hash, c.origins, c.files) for c in log[1:]], [(C, {A}, frozenset())])

    def test_read_log_follows_every_page(self):
        pages = [{"log": [entry(A)], "next": B}, {"log": [entry(B)]}]
        with mock.patch.object(check_fixes, "get_json", side_effect=pages) as get:
            self.assertEqual([c.hash for c in check_fixes.read_log("x", "y")], [A, B])
        self.assertTrue(get.call_args_list[1].args[0].endswith(f"&s={B}"))

    def test_read_log_fails_rather_than_return_a_part(self):
        with mock.patch.object(check_fixes, "get_json", side_effect=[{"log": [entry(A)], "next": B}, OSError()]):
            self.assertRaises(OSError, check_fixes.read_log, "x", "y")

    def test_with_cve_keeps_built_code(self):
        cves = {D: ["CVE-1"], C: ["CVE-2"]}
        log = [commit(A, [D], ["built.c"]), commit(B, [D], ["driver.c"]), commit(C), commit("e" * 40, (), ["built.c"])]
        self.assertEqual([(c.hash, i) for c, i in check_fixes.with_cve(log, cves, {"built.c"})],
                         [(A, ["CVE-1"]), (C, ["CVE-2"])])

    def test_read_cves(self):
        with tempfile.TemporaryDirectory() as d:
            self.assertRaises(SystemExit, check_fixes.read_cves, d)
            os.makedirs(os.path.join(d, "cve/published/2026"))
            with open(os.path.join(d, "cve/published/2026/CVE-2026-1.sha1"), "w", encoding="utf-8") as f:
                f.write(f"{A}\n{B}\n")
            self.assertEqual(check_fixes.read_cves(d), {A: ["CVE-2026-1"], B: ["CVE-2026-1"]})

    def test_report_counts_and_links(self):
        target = {"id": "t", "fixes": {"dir": "gki/t/fixes"}}
        title, body = check_fixes.report(target, "br", [(commit(A), ["CVE-1"])], [commit(B)])
        self.assertEqual(title, "GKI t: 1 security, 1 in patched files commit(s) to read")
        self.assertIn(f"/+/{A}) CVE-1: subject (2026-01-02)", body)
        self.assertIn(f"/+/{B}) subject (2026-01-02)", body)

    def test_read_up_to(self):
        self.assertEqual(check_fixes.read_up_to(f"x\nCVE list read up to `{A}` (2026-12-21).\n"), A)
        self.assertIsNone(check_fixes.read_up_to("# Notes\n"))

    def test_fixed_in_stable(self):
        def dyad(*pairs):
            return "# dyad version: 1.2.0\n" + "\n".join(":".join(p) for p in pairs) + "\n"
        fixed = check_fixes.fixed_in_stable
        self.assertEqual(fixed(dyad(("5.15", B, "6.12.40", A), ("5.15", B, "6.16", C)), "6.12.30"), ("6.12.40", A))
        self.assertEqual(fixed(dyad(("0", "0", "6.12.31", A)), "6.12.30"), ("6.12.31", A))
        # the ROM has the fix, the bug came later, or only another branch is fixed
        self.assertIsNone(fixed(dyad(("5.15", B, "6.12.30", A)), "6.12.30"))
        self.assertIsNone(fixed(dyad(("6.12.35", B, "6.12.40", A)), "6.12.30"))
        self.assertIsNone(fixed(dyad(("6.13", B, "6.12.40", A)), "6.12.30"))
        self.assertIsNone(fixed(dyad(("5.15", B, "6.16", A)), "6.12.30"))

    def test_worth_reading(self):
        built = {"kernel/futex/pi.c", "net/ipv6/ioam6.c", "net/sched/sch_sfq.c", "fs/eventpoll.c"}
        self.assertTrue(check_fixes.worth_reading("futex: Fix a race", {"kernel/futex/pi.c"}, built))
        self.assertTrue(check_fixes.worth_reading("eventpoll: fix use-after-free", {"fs/eventpoll.c"}, built))
        self.assertFalse(check_fixes.worth_reading("ipv6: ioam: fix OOB", {"net/ipv6/ioam6.c"}, built))
        self.assertFalse(check_fixes.worth_reading("net_sched: fix a race", {"net/sched/sch_sfq.c"}, built))
        self.assertFalse(check_fixes.worth_reading("mm: fix a race", {"mm/not_built.c"}, built))
        self.assertFalse(check_fixes.worth_reading("usb: Tidy up", {"drivers/usb/core/hub.c"}, {"drivers/usb/core/hub.c"}))
        # code every app uses: whatever the title says
        self.assertTrue(check_fixes.worth_reading("futex: Tidy up", {"kernel/futex/pi.c"}, built))

    def test_stable_fixes_reads_only_cves_published_since_the_pin(self):
        def add(cve, title, commit_, origin, path):
            for ext, text in (("dyad", f"5.15:{D}:6.12.40:{commit_}\n"), ("sha1", origin + "\n"),
                              ("json", json.dumps({"containers": {"cna": {"title": title, "affected": [
                                  {"programFiles": [path]}]}}}))):
                with open(os.path.join(folder, f"{cve}.{ext}"), "w", encoding="utf-8") as f:
                    f.write(text)
            git("add", "-A")
            git("commit", "-q", "-m", cve)

        def git(*args):
            return subprocess.run(["git", "-C", d, "-c", "user.name=t", "-c", "user.email=t@t", *args],
                                  check=True, capture_output=True, text=True).stdout.strip()

        with tempfile.TemporaryDirectory() as d:
            folder = os.path.join(d, "cve/published/2026")
            os.makedirs(folder)
            git("init", "-q")
            add("CVE-2026-1", "mm: fix a race read before", A, B, "mm/gup.c")
            pin = git("rev-parse", "HEAD")
            add("CVE-2026-2", "mm: fix a new race", B, C, "mm/gup.c")
            add("CVE-2026-3", "mm: fix a race, Google has it", C, A, "mm/gup.c")
            found = check_fixes.stable_fixes(d, pin, "6.12.30", {"mm/gup.c"}, {A})
        self.assertEqual(found, [(Commit(B, "6.12.40", "mm: fix a new race", frozenset({C}), frozenset({"mm/gup.c"})),
                                  ["CVE-2026-2"])])

    def test_follow_ups_of_the_series_on_the_stable_branch(self):
        ours, upstream, own = "a" * 40, "b" * 40, "c" * 40
        series = check_fixes.named([f"commit {upstream} upstream.\n(cherry picked from commit {ours})\n"])
        self.assertEqual(series, {ours, upstream})

        def entry(n, message):
            return {"commit": n * 40, "parents": ["0" * 40], "message": message,
                    "committer": {"time": "Mon Dec 01 10:00:00 2025 +0100"}}
        log = check_fixes.parse_log([
            entry("1", f'x: Fix missing unlock\n\nFixes: {ours[:12]} ("x")\n'),
            entry("2", f'x: More\n\nFixes: {upstream[:12]} ("x")\n'),
            entry("3", f'Revert "x"\n\nThis reverts commit {ours}.\n'),
            entry("4", f'y: Unrelated\n\nFixes: {own[:12]} ("y")\n'),
            entry("5", f'x: Taken\n\ncommit {own} upstream.\n\nFixes: {ours[:12]} ("x")\n'),
            entry("6", f'x: Noted\n\nFixes: {ours[:12]} ("x")\n')])
        found = check_fixes.follow_ups(log, series | {own}, {"6" * 12: "read"})
        self.assertEqual([c.hash[0] for c in found], ["1", "2", "3", "4"])
        self.assertEqual([c.hash[0] for c in check_fixes.follow_ups(log, series, {"6" * 12: "read"})], ["1", "2", "3", "5"])

    def test_stable_log_read_up_to(self):
        self.assertEqual(check_fixes.read_up_to(f"Stable branch read up to `{'d' * 40}` (6.12.123).\n", "Stable branch"), "d" * 40)
        self.assertIsNone(check_fixes.read_up_to("nothing", "Stable branch"))

    def test_report_lists_follow_ups(self):
        c = check_fixes.Commit("e" * 40, "2025-12-01", "x: Fix missing unlock", frozenset(), frozenset())
        title, body = check_fixes.report({"id": "t", "fixes": {"dir": "d"}}, "b", [], [], follow=[c], tip="f" * 40)
        self.assertIn("1 correcting the series", title)
        self.assertIn("x: Fix missing unlock", body)
        self.assertIn(f"Stable branch read up to `{'f' * 40}`", body)

    def test_report_lists_stable_fixes_with_the_pin_to_write(self):
        target = {"id": "t", "fixes": {"dir": "gki/t/fixes"}}
        title, body = check_fixes.report(target, "br", [], [], [(Commit(A, "6.12.40", "mm: x", frozenset(), frozenset()),
                                                                 ["CVE-1"])], B)
        self.assertEqual(title, "GKI t: 1 in stable only commit(s) to read")
        self.assertIn(f"- [`{A[:12]}`](https://git.kernel.org/stable/c/{A}) CVE-1: mm: x (6.12.40)", body)
        self.assertIn(f"CVE list read up to `{B}`", body)

    def test_join_puts_the_targets_in_one_issue(self):
        self.assertEqual(check_fixes.join([("GKI a: 1", "x\n")]), ("GKI a: 1", "x\n"))
        title, body = check_fixes.join([("GKI a: 1", "x\n"), ("GKI b: 2", "y\n")])
        self.assertEqual(title, "GKI a: 1; GKI b: 2")
        self.assertEqual(body, "## GKI a: 1\n\nx\n\n## GKI b: 2\n\ny\n")

    def test_every_target_with_fixes_is_checked_and_only_those_with_news_reported(self):
        targets = [{"id": "a", "fixes": {}}, {"id": "b"}, {"id": "c", "fixes": {}}]
        with tempfile.TemporaryDirectory() as d, \
                mock.patch.object(check_fixes, "check", side_effect=[None, ("GKI c: 1", "x\n")]) as check:
            self.assertEqual(check_fixes.run(targets, [], None, d), 0)
            self.assertEqual([c.args[0]["id"] for c in check.call_args_list], ["a", "c"])
            with open(os.path.join(d, "title"), encoding="utf-8") as f:
                self.assertEqual(f.read(), "GKI c: 1\n")
        with mock.patch.object(check_fixes, "check", return_value=None) as check:
            self.assertEqual(check_fixes.run(targets, ["c"], None, None), 0)
            self.assertEqual([c.args[0]["id"] for c in check.call_args_list], ["c"])
            self.assertRaises(SystemExit, check_fixes.run, targets, ["b"], None, None)


if __name__ == "__main__":
    unittest.main()
