"""gki/check_fixes.py: which commits of Google's branch the fixed series still lacks."""
import unittest

import check_fixes

A, B, C, D = "a" * 40, "b" * 40, "c" * 40, "d" * 40


class CheckFixesTest(unittest.TestCase):
    def test_included_reads_every_origin_line(self):
        text = f"x\n(cherry picked from commit {A})\ny\n(cherry picked from commit {B})\n"
        self.assertEqual(check_fixes.included([text, f"(cherry picked from commit {C})"]), {A, B, C})

    def test_skipped_reads_hash_and_reason(self):
        notes = "# Notes\n\n- `895db845699b` touches a KMI struct\n- plain text\n"
        self.assertEqual(check_fixes.skipped(notes), {"895db845699b": "touches a KMI struct"})

    def test_missing_drops_included_and_skipped_by_prefix(self):
        log = [(D, "four"), (C, "three"), (B, "two"), (A, "one")]
        self.assertEqual(check_fixes.missing(log, {A}, {C[:12]}), [(D, "four"), (B, "two")])

    def test_touched_reads_old_and_new_names(self):
        patch = "diff --git a/mm/madvise.c b/mm/madvise.c\n+++ b/mm/madvise.c\ndiff --git a/x.h b/y.h\n"
        self.assertEqual(check_fixes.touched([patch]), ["mm/madvise.c", "x.h", "y.h"])


if __name__ == "__main__":
    unittest.main()
