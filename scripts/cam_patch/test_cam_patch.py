"""Tests for cam_patch.py: python -X utf8 -m unittest discover -s scripts/cam_patch -p "test_*.py" """

import hashlib
import json
import lzma
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(REPO / "gki"))

import cam_patch  # noqa: E402
import pack_boot  # noqa: E402
from test_pack_boot import make_boot  # noqa: E402

TARGETS = json.loads((REPO / "gki" / "targets.json").read_text(encoding="utf-8"))
WIN_CAMD = "camd-x86_64-pc-windows-gnu.exe"


def sha(b):
    return hashlib.sha256(b).hexdigest()


def release(tag, prerelease=False, assets=(), draft=False):
    return {
        "tag_name": tag,
        "prerelease": prerelease,
        "draft": draft,
        "assets": [{"name": n, "size": 1, "browser_download_url": "https://x/" + n} for n in assets],
    }


class PureLogic(unittest.TestCase):
    def test_version_of(self):
        self.assertEqual(cam_patch.version_of("cam-v1.2.7-beta.6"), "1.2.7-beta.6")
        self.assertEqual(cam_patch.version_of("cam-v1.2.6"), "1.2.6")

    def test_kmi_from_release(self):
        self.assertEqual(
            cam_patch.kmi_from_release("6.12.30-android16-5-g1750f757fabe-ab13938768-4k"),
            "android16-6.12",
        )
        self.assertEqual(
            cam_patch.kmi_from_release("6.6.102-android15-8-gab8eb70a71b8-ab14350911-4k"),
            "android15-6.6",
        )
        self.assertIsNone(cam_patch.kmi_from_release("4.19.157-perf+"))
        self.assertIsNone(cam_patch.kmi_from_release(""))

    def test_kmi_for_image(self):
        y700 = next(t for t in TARGETS["targets"] if t["id"] == "y700g5-088")
        y900 = next(t for t in TARGETS["targets"] if t["id"] == "y900g4-026")
        self.assertEqual(
            cam_patch.kmi_for_image(y700["stock_init_boot_sha256"], TARGETS), "android16-6.12"
        )
        self.assertEqual(
            cam_patch.kmi_for_image(y900["stock_init_boot_sha256"].upper(), TARGETS),
            "android15-6.6",
        )
        self.assertIsNone(cam_patch.kmi_for_image("0" * 64, TARGETS))

    def test_releases_for(self):
        rels = [
            release("cam-v1.2.7-beta.6", True, [WIN_CAMD, "gki-y700g5-088-33397.json"]),
            release("cam-v1.2.7-beta.5", True, [WIN_CAMD]),
            release("cam-v1.2.7-beta.9", True, [WIN_CAMD, "gki-a-1.json"], draft=True),
            release("cam-v1.2.6", False, [WIN_CAMD]),
            release("cam-v1.2.5", False, ["Cam.apk"]),
        ]
        tags = lambda xs: [r["tag_name"] for r in xs]  # noqa: E731
        self.assertEqual(
            tags(cam_patch.releases_for(rels, "lkm", beta=True)),
            ["cam-v1.2.7-beta.6", "cam-v1.2.7-beta.5"],
        )
        self.assertEqual(tags(cam_patch.releases_for(rels, "lkm", beta=False)), ["cam-v1.2.6"])
        self.assertEqual(tags(cam_patch.releases_for(rels, "gki", beta=True)), ["cam-v1.2.7-beta.6"])
        self.assertEqual(cam_patch.releases_for(rels, "gki", beta=False), [])

    def test_gki_infos_match(self):
        infos = [{"target": "a", "stock_boot_sha256": "AB" * 32}, {"target": "b", "stock_boot_sha256": "cd" * 32}]
        self.assertEqual(cam_patch.gki_infos_match("ab" * 32, infos)["target"], "a")
        self.assertEqual(cam_patch.gki_infos_match("CD" * 32, infos)["target"], "b")
        self.assertIsNone(cam_patch.gki_infos_match("ef" * 32, infos))

    def test_output_path(self):
        with tempfile.TemporaryDirectory() as d:
            src = Path(d) / "init_boot.img"
            src.write_bytes(b"x")
            first = cam_patch.output_path(src, "lkm", "1.2.7-beta.6")
            self.assertEqual(first, Path(d) / "init_boot-cam-1.2.7-beta.6.img")
            first.write_bytes(b"y")
            second = cam_patch.output_path(src, "lkm", "1.2.7-beta.6")
            self.assertEqual(second, Path(d) / "init_boot-cam-1.2.7-beta.6-2.img")
            second.write_bytes(b"z")
            self.assertEqual(
                cam_patch.output_path(src, "lkm", "1.2.7-beta.6"),
                Path(d) / "init_boot-cam-1.2.7-beta.6-3.img",
            )
            self.assertEqual(
                cam_patch.output_path(src, "gki", "1.2.7"), Path(d) / "boot-cam-gki-1.2.7.img"
            )


class PatchGki(unittest.TestCase):
    def setUp(self):
        self.stock = make_boot(b"K" * 10000)
        self.kernel = b"NEWKERNEL" * 3000
        self.xz = lzma.compress(self.kernel, format=lzma.FORMAT_XZ)
        self.info = {
            "target": "y700g5-088",
            "stock_boot_sha256": sha(self.stock),
            "kernel_sha256": sha(self.kernel),
        }

    def test_patch_gki_matches_pack_boot(self):
        out = cam_patch.patch_gki(self.stock, self.xz, self.info)
        self.assertEqual(out, pack_boot.pack(self.stock, self.kernel))

    def test_patch_gki_wrong_stock(self):
        with self.assertRaises(cam_patch.PatchError):
            cam_patch.patch_gki(self.stock[:-1] + b"\1", self.xz, self.info)

    def test_patch_gki_wrong_kernel(self):
        info = dict(self.info, kernel_sha256="0" * 64)
        with self.assertRaises(cam_patch.PatchError):
            cam_patch.patch_gki(self.stock, self.xz, info)


class FakeResponse:
    """urlopen() stand-in: serves `data`, raising OSError after `fail_after` bytes if set."""

    def __init__(self, data, fail_after=None):
        self.data, self.pos, self.fail_after = data, 0, fail_after

    def read(self, n=-1):
        if self.fail_after is not None and self.pos >= self.fail_after:
            raise OSError("connection reset")
        n = len(self.data) - self.pos if n < 0 else n
        if self.fail_after is not None:
            n = min(n, self.fail_after - self.pos)
        chunk = self.data[self.pos : self.pos + n]
        self.pos += len(chunk)
        return chunk

    def __enter__(self):
        return self

    def __exit__(self, *a):
        return False


class Download(unittest.TestCase):
    ASSET = {"name": "x.bin", "size": 300000, "browser_download_url": "https://x/x.bin"}
    DATA = bytes(range(256)) * 1171 + b"\0" * 224

    def test_download_writes_and_reuses(self):
        with tempfile.TemporaryDirectory() as d:
            calls = []

            def opener(url, timeout=None):
                calls.append(url)
                return FakeResponse(self.DATA)

            p = cam_patch.download(self.ASSET, Path(d), opener=opener)
            self.assertEqual(p.read_bytes(), self.DATA)
            self.assertEqual(cam_patch.download(self.ASSET, Path(d), opener=opener), p)
            self.assertEqual(len(calls), 1)

    def test_download_is_atomic(self):
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaises(cam_patch.PatchError):
                cam_patch.download(
                    self.ASSET, Path(d), opener=lambda u, timeout=None: FakeResponse(self.DATA, 100000)
                )
            self.assertEqual(list(Path(d).iterdir()), [])

    def test_download_short_file(self):
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaises(cam_patch.PatchError):
                cam_patch.download(
                    self.ASSET, Path(d), opener=lambda u, timeout=None: FakeResponse(self.DATA[:5])
                )
            self.assertEqual(list(Path(d).iterdir()), [])


class RunCamd(unittest.TestCase):
    def fake(self, d, body):
        script = Path(d) / "fake camd.py"
        script.write_text("import sys\nargs = sys.argv[1:]\n" + body, encoding="utf-8")
        return [sys.executable, str(script)]

    def test_run_camd_passes_args(self):
        with tempfile.TemporaryDirectory(prefix="dự án ") as d:
            cmd = self.fake(
                d,
                "import pathlib\n"
                "o = args[args.index('-o') + 1]; n = args[args.index('--out-name') + 1]\n"
                "pathlib.Path(o, n).write_text(' '.join(args[:5]), encoding='utf-8')\n",
            )
            img = Path(d) / "init boot.img"
            img.write_bytes(b"x")
            out = Path(d) / "init_boot-cam-1.img"
            cam_patch.run_camd(cmd, img, "android16-6.12", out)
            self.assertEqual(
                out.read_text(encoding="utf-8"), f"boot-patch -b {img} --kmi android16-6.12"
            )

    def test_run_camd_failure(self):
        with tempfile.TemporaryDirectory() as d:
            cmd = self.fake(
                d,
                "import pathlib\n"
                "o = args[args.index('-o') + 1]; n = args[args.index('--out-name') + 1]\n"
                "pathlib.Path(o, n).write_bytes(b'half')\n"
                "print('Patch Error: boom'); sys.exit(1)\n",
            )
            img = Path(d) / "init_boot.img"
            img.write_bytes(b"x")
            out = Path(d) / "init_boot-cam-1.img"
            with self.assertRaises(cam_patch.PatchError) as cm:
                cam_patch.run_camd(cmd, img, "android16-6.12", out)
            self.assertIn("boom", str(cm.exception))
            self.assertFalse(out.exists())

    def test_run_camd_no_output(self):
        with tempfile.TemporaryDirectory() as d:
            cmd = self.fake(d, "print('ok')\n")
            img = Path(d) / "init_boot.img"
            img.write_bytes(b"x")
            with self.assertRaises(cam_patch.PatchError):
                cam_patch.run_camd(cmd, img, "android16-6.12", Path(d) / "o.img")


class IdentifyImage(unittest.TestCase):
    def test_identify_image(self):
        y700 = next(t for t in TARGETS["targets"] if t["id"] == "y700g5-088")
        self.assertEqual(
            cam_patch.identify_image(y700["stock_boot_sha256"], TARGETS), ("y700g5-088", "boot")
        )
        self.assertEqual(
            cam_patch.identify_image(y700["stock_init_boot_sha256"], TARGETS),
            ("y700g5-088", "init_boot"),
        )
        self.assertIsNone(cam_patch.identify_image("1" * 64, TARGETS))


if __name__ == "__main__":
    unittest.main()
