"""gki/ci_matrix.py: which kernels build-gki.yml builds, and so which a release publishes."""
import json
import os
import unittest

from ci_matrix import include

HERE = os.path.dirname(os.path.abspath(__file__))


class CiMatrixTest(unittest.TestCase):
    def test_a_target_with_fixes_has_two_jobs(self):
        self.assertEqual(include([{"id": "a", "fixes": {"dir": "d"}}, {"id": "b"}]),
                         [{"id": "a", "name": "a", "flag": ""},
                          {"id": "a", "name": "a-fixed", "flag": "--fixed"},
                          {"id": "b", "name": "b", "flag": ""}])

    def test_a_shared_kernel_has_no_job(self):
        self.assertEqual(include([{"id": "a", "same_kernel_as": "b"}]), [])

    def test_a_locked_series_is_not_built_until_the_lock_goes(self):
        def names(fixes):
            return [j["name"] for j in include([{"id": "a", "fixes": fixes}])]
        self.assertEqual(names({"release": False}), ["a"])
        self.assertEqual(names({"release": True}), ["a", "a-fixed"])
        self.assertEqual(names({}), ["a", "a-fixed"])

    def test_the_y700_fixed_kernel_is_released(self):
        with open(os.path.join(HERE, "targets.json"), encoding="utf-8") as f:
            jobs = [j["name"] for j in include(json.load(f)["targets"])]
        self.assertIn("y700g5-088-fixed", jobs)
        self.assertIn("y900g4-026", jobs)
        self.assertIn("y700g4-063-fixed", jobs)


if __name__ == "__main__":
    unittest.main()
