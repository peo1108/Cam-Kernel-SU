"""gki/targets.json: what build.sh and the Manager rely on."""
import json
import os
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
TARGETS = json.load(open(os.path.join(HERE, "targets.json"), encoding="utf-8"))["targets"]
BY_ID = {t["id"]: t for t in TARGETS}
HEX64 = set("0123456789abcdef")


class TargetsTest(unittest.TestCase):
    def test_ids_are_unique(self):
        self.assertEqual(len(BY_ID), len(TARGETS))

    def test_every_target_names_its_rom_and_stock_images(self):
        for t in TARGETS:
            for key in ("model", "rom", "release", "version", "stock_kernel_sha256",
                        "stock_boot_sha256", "stock_init_boot_sha256"):
                self.assertTrue(t.get(key), f"{t['id']}: {key}")
            for key in ("stock_kernel_sha256", "stock_boot_sha256", "stock_init_boot_sha256"):
                self.assertEqual(len(t[key]), 64, f"{t['id']}: {key}")
                self.assertTrue(set(t[key]) <= HEX64, f"{t['id']}: {key}")
            # camd matches the ROM as one '_'-separated part of ro.build.display.id
            self.assertNotIn("_", t["rom"])

    def test_built_targets_have_a_pinned_manifest(self):
        for t in TARGETS:
            if "same_kernel_as" in t:
                continue
            for key in ("manifest", "manifest_branch", "google_bid", "build_timestamp"):
                self.assertTrue(t.get(key), f"{t['id']}: {key}")
            self.assertTrue(os.path.isfile(os.path.join(HERE, "..", t["manifest"])), t["manifest"])

    def test_shared_kernels_are_the_same_kernel(self):
        for t in TARGETS:
            base_id = t.get("same_kernel_as")
            if not base_id:
                continue
            base = BY_ID.get(base_id)
            self.assertIsNotNone(base, f"{t['id']}: no target {base_id}")
            self.assertNotIn("same_kernel_as", base, "one level only: build.sh builds the base")
            for key in ("model", "release", "version", "stock_kernel_sha256"):
                self.assertEqual(t[key], base[key], f"{t['id']}: {key}")
            # a different ROM: its own boot image around the same kernel
            self.assertNotEqual(t["rom"], base["rom"])
            self.assertNotEqual(t["stock_boot_sha256"], base["stock_boot_sha256"])

    def test_every_target_has_its_init_boot_recipe(self):
        # camd rebuilds the stock init_boot from it (gki/ramdisk_recipe.py)
        folder = os.path.join(HERE, "..", "userspace", "camd", "src", "stock_init_boot")
        self.assertEqual({f"{i}.txt" for i in BY_ID}, set(os.listdir(folder)))
        for t in TARGETS:
            with open(os.path.join(folder, f"{t['id']}.txt"), encoding="utf-8") as f:
                head = f.read().split("\n")[:3]
            self.assertEqual(head, [f"model {t['model']}", f"rom {t['rom']}",
                                    f"sha256 {t['stock_init_boot_sha256']}"], t["id"])


if __name__ == "__main__":
    unittest.main()
