"""cam patch: patch a stock init_boot (LKM) or boot (GKI) with a Cam release, on the PC.

Frozen into `cam patch.exe` by build_exe.py. Design: docs/superpowers/specs/2026-12-17-cam-patch-design.md

LKM: runs the release's Windows camd (`boot-patch`), so the LKM and caminit are that release's.
GKI: puts the release's `gki-<target>-<version>.Image.xz` into the stock boot with
gki/pack_boot.py, the same bytes `camd gki install-kernel` writes on the device.
"""

import hashlib
import lzma
import re
import sys
from pathlib import Path

if not getattr(sys, "frozen", False):
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent.parent / "gki"))

import pack_boot  # noqa: E402

WIN_CAMD = "camd-x86_64-pc-windows-gnu.exe"
DEFAULT_KMI = "android16-6.12"

_GKI_JSON = re.compile(r"^gki-.+\.json$")
_RELEASE_KMI = re.compile(r"^(\d+)\.(\d+)\.\d+-(android\d+)-")


class PatchError(Exception):
    pass


def version_of(tag: str) -> str:
    return tag[len("cam-v"):] if tag.startswith("cam-v") else tag


def kmi_from_release(release: str) -> "str | None":
    """`6.12.30-android16-5-g…` (uname -r) -> `android16-6.12`."""
    m = _RELEASE_KMI.match(release)
    return f"{m.group(3)}-{m.group(1)}.{m.group(2)}" if m else None


def kmi_for_image(sha256: str, targets: dict) -> "str | None":
    """KMI of a known stock init_boot, from gki/targets.json."""
    sha256 = sha256.lower()
    for t in targets.get("targets", []):
        if t.get("stock_init_boot_sha256", "").lower() == sha256:
            return kmi_from_release(t.get("release", ""))
    return None


def _has_asset(rel: dict, mode: str) -> bool:
    names = [a["name"] for a in rel.get("assets", [])]
    if mode == "lkm":
        return WIN_CAMD in names
    return any(_GKI_JSON.match(n) for n in names)


def releases_for(releases: list, mode: str, beta: bool) -> list:
    """Releases of one channel (Release / Beta) that carry what `mode` needs, API order kept."""
    return [
        r
        for r in releases
        if not r.get("draft") and bool(r.get("prerelease")) == beta and _has_asset(r, mode)
    ]


def gki_infos_match(sha256: str, infos: list) -> "dict | None":
    sha256 = sha256.lower()
    return next((i for i in infos if i.get("stock_boot_sha256", "").lower() == sha256), None)


def output_path(src: Path, mode: str, version: str) -> Path:
    """`init_boot-cam-<v>.img` / `boot-cam-gki-<v>.img` next to src; `-2`, `-3`... when taken."""
    stem = f"init_boot-cam-{version}" if mode == "lkm" else f"boot-cam-gki-{version}"
    out = src.parent / f"{stem}.img"
    n = 2
    while out.exists():
        out = src.parent / f"{stem}-{n}.img"
        n += 1
    return out


def sha256_of(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def patch_gki(stock: bytes, image_xz: bytes, info: dict) -> bytes:
    if sha256_of(stock) != info["stock_boot_sha256"].lower():
        raise PatchError("boot không phải boot gốc mà kernel GKI này được build cho")
    try:
        kernel = lzma.decompress(image_xz, format=lzma.FORMAT_XZ)
    except lzma.LZMAError as e:
        raise PatchError(f"không giải nén được kernel GKI: {e}") from e
    if sha256_of(kernel) != info["kernel_sha256"].lower():
        raise PatchError("kernel GKI tải về bị hỏng (sha256 không khớp)")
    try:
        return pack_boot.pack(stock, kernel)
    except pack_boot.PackError as e:
        raise PatchError(f"không ghép được kernel vào boot: {e}") from e
