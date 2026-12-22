"""gki/check_fixes.py: which commits of Google's branch the fixed series still lacks."""
import os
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


if __name__ == "__main__":
    unittest.main()
