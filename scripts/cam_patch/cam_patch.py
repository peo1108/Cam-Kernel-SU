"""cam patch: patch a stock init_boot (LKM) or boot (GKI) with a Cam release, on the PC.

Frozen into `cam patch.exe` by build_exe.py. Design: docs/superpowers/specs/2026-12-17-cam-patch-design.md

LKM: runs the release's Windows camd (`boot-patch`), so the LKM and caminit are that release's.
GKI: puts the release's `gki-<target>-<version>.Image.xz` into the stock boot with
gki/pack_boot.py, the same bytes `camd gki install-kernel` writes on the device.
"""

import hashlib
import json
import lzma
import os
import re
import subprocess
import sys
import urllib.request
from pathlib import Path

if not getattr(sys, "frozen", False):
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent.parent / "gki"))

import pack_boot  # noqa: E402

REPO = "peo1108/Cam-Kernel-SU"
RELEASES_API = f"https://api.github.com/repos/{REPO}/releases?per_page=100"
TARGETS_URL = f"https://raw.githubusercontent.com/{REPO}/main/gki/targets.json"
WIN_CAMD = "camd-x86_64-pc-windows-gnu.exe"
VERSIONS_SHOWN = 8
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


def _target_of(sha256: str, targets: dict) -> "tuple[dict, str] | None":
    sha256 = sha256.lower()
    for t in targets.get("targets", []):
        for kind in ("init_boot", "boot"):
            if t.get(f"stock_{kind}_sha256", "").lower() == sha256:
                return t, kind
    return None


def identify_image(sha256: str, targets: dict) -> "tuple[str, str] | None":
    """(target id, "init_boot" | "boot") of a known stock image, from gki/targets.json."""
    hit = _target_of(sha256, targets)
    return (hit[0]["id"], hit[1]) if hit else None


def kmi_for_image(sha256: str, targets: dict) -> "str | None":
    """KMI of a known stock init_boot, from gki/targets.json."""
    hit = _target_of(sha256, targets)
    if hit and hit[1] == "init_boot":
        return kmi_from_release(hit[0].get("release", ""))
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


# I/O: GitHub, download cache, camd.

_UA = {"User-Agent": "cam-patch", "Accept": "application/vnd.github+json"}


def _get(url: str, timeout: int = 60):
    return urllib.request.urlopen(urllib.request.Request(url, headers=_UA), timeout=timeout)


def fetch_json(url: str):
    try:
        with _get(url, 30) as r:
            return json.loads(r.read().decode("utf-8"))
    except (OSError, ValueError) as e:
        raise PatchError(f"không tải được {url}: {e}") from e


def fetch_releases() -> list:
    return fetch_json(RELEASES_API)


def _bundled_targets() -> Path:
    base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent.parent.parent / "gki"))
    return base / "targets.json"


def fetch_targets() -> dict:
    """gki/targets.json from main (new ROMs), else the copy bundled in the exe."""
    try:
        return fetch_json(TARGETS_URL)
    except PatchError:
        return json.loads(_bundled_targets().read_text(encoding="utf-8"))


def cache_dir(tag: str) -> Path:
    root = os.environ.get("LOCALAPPDATA") or str(Path.home())
    d = Path(root) / "CamPatch" / tag
    d.mkdir(parents=True, exist_ok=True)
    return d


def download(asset: dict, dest_dir: Path, opener=None) -> Path:
    """Release asset into dest_dir, reused when already there with the API's size.
    Written to `.part` and renamed, so a broken download never looks complete."""
    dest = dest_dir / asset["name"]
    size = int(asset["size"])
    if dest.is_file() and dest.stat().st_size == size:
        return dest
    part = dest.with_name(dest.name + ".part")
    url = asset["browser_download_url"]
    opener = opener or (lambda u, timeout=None: _get(u, timeout))
    print(f"- Tải {asset['name']} ({size / 1048576:.1f} MB)")
    done = shown = 0
    try:
        with opener(url, timeout=60) as r, open(part, "wb") as f:
            while True:
                chunk = r.read(1 << 16)
                if not chunk:
                    break
                f.write(chunk)
                done += len(chunk)
                pct = done * 100 // max(size, 1)
                if pct != shown:
                    shown = pct
                    print(f"\r  {pct}%", end="", flush=True)
        print()
        if done != size:
            raise PatchError(f"{asset['name']}: tải được {done} / {size} byte")
        os.replace(part, dest)
    except OSError as e:
        print()
        part.unlink(missing_ok=True)
        raise PatchError(f"tải {asset['name']} thất bại: {e}") from e
    except BaseException:
        part.unlink(missing_ok=True)
        raise
    return dest


def run_camd(camd_cmd: list, img: Path, kmi: str, out: Path) -> None:
    """`camd boot-patch` of the chosen release, writing exactly `out`."""
    args = [*camd_cmd, "boot-patch", "-b", str(img), "--kmi", kmi]
    args += ["-o", str(out.parent), "--out-name", out.name]
    p = subprocess.run(args, capture_output=True)
    text = (p.stdout + p.stderr).decode("utf-8", "replace")
    lines = [ln for ln in text.splitlines() if ln.startswith("- ")]
    for ln in lines:
        print(" ", ln)
    if p.returncode != 0 or not out.is_file():
        out.unlink(missing_ok=True)
        tail = "\n".join(text.strip().splitlines()[-8:])
        raise PatchError(f"camd patch thất bại (mã {p.returncode}):\n{tail}")


def supported_kmis(camd: Path) -> list:
    p = subprocess.run([str(camd), "supported-kmis"], capture_output=True)
    out = p.stdout.decode("utf-8", "replace").splitlines()
    return [ln.strip()[len("aarch64/"):] for ln in out if ln.strip().startswith("aarch64/")]


# Interactive part.


def ask(title: str, options: list, default: int = 0) -> int:
    print(f"\n{title}")
    for i, o in enumerate(options):
        mark = "  (Enter)" if i == default else ""
        print(f"  {i + 1}) {o}{mark}")
    while True:
        a = input("> ").strip()
        if not a:
            return default
        if a.isdigit() and 1 <= int(a) <= len(options):
            return int(a) - 1
        print(f"  Gõ số từ 1 tới {len(options)}.")


def pick_image(dropped: "Path | None", mode: str) -> Path:
    if dropped:
        return dropped
    kind = "init_boot" if mode == "lkm" else "boot"
    print(f"\n- Chọn file {kind}.img gốc trong cửa sổ vừa mở")
    import tkinter
    from tkinter import filedialog

    root = tkinter.Tk()
    root.withdraw()
    root.attributes("-topmost", True)
    name = filedialog.askopenfilename(
        title=f"Chọn {kind}.img gốc",
        filetypes=[("Ảnh boot", "*.img *.bin"), ("Mọi file", "*.*")],
    )
    root.destroy()
    if not name:
        raise PatchError("chưa chọn file nào")
    return Path(name)


def pick_release(releases: list, mode: str) -> dict:
    while True:
        beta = ask("Chọn kênh:", ["Release", "Beta"]) == 1
        rels = releases_for(releases, mode, beta)
        if rels:
            break
        what = "camd cho Windows" if mode == "lkm" else "kernel GKI"
        print(f"  Kênh {'Beta' if beta else 'Release'} chưa có bản nào có {what}, chọn kênh kia.")
    shown = rels[:VERSIONS_SHOWN]
    labels = [f"{version_of(r['tag_name'])}  ({r.get('published_at', '')[:10]})" for r in shown]
    return shown[ask("Chọn bản Cam:", labels)]


def write_new(out: Path, data: bytes) -> None:
    part = out.with_name(out.name + ".part")
    try:
        part.write_bytes(data)
        os.replace(part, out)
    finally:
        part.unlink(missing_ok=True)


def do_lkm(rel: dict, img: Path, data: bytes, targets: dict) -> Path:
    tag = rel["tag_name"]
    asset = next(a for a in rel["assets"] if a["name"] == WIN_CAMD)
    camd = download(asset, cache_dir(tag))
    sha = sha256_of(data)
    known = identify_image(sha, targets)
    if known and known[1] == "boot":
        raise PatchError(
            f"đây là boot gốc của {known[0]}: máy này patch LKM vào init_boot, "
            "còn boot thì dùng chế độ GKI"
        )
    kmi = kmi_for_image(sha, targets)
    if kmi:
        print(f"- Nhận ra init_boot gốc của {known[0]}: KMI {kmi}")
    else:
        kmis = supported_kmis(camd) or [DEFAULT_KMI]
        default = kmis.index(DEFAULT_KMI) if DEFAULT_KMI in kmis else 0
        kmi = kmis[ask("Không nhận ra ảnh này (ROM lạ hoặc đã patch). Chọn KMI:", kmis, default)]
    out = output_path(img, "lkm", version_of(tag))
    print(f"- Patch bằng camd {version_of(tag)}")
    run_camd([str(camd)], img, kmi, out)
    return out


def do_gki(rel: dict, img: Path, data: bytes, targets: dict) -> Path:
    tag = rel["tag_name"]
    cache = cache_dir(tag)
    infos = []
    for a in rel["assets"]:
        if _GKI_JSON.match(a["name"]):
            info = json.loads(download(a, cache).read_text(encoding="utf-8"))
            info["_json"] = a["name"]
            infos.append(info)
    sha = sha256_of(data)
    info = gki_infos_match(sha, infos)
    if not info:
        known = identify_image(sha, targets)
        roms = ", ".join(f"{i['model']} ROM {i['rom']}" for i in infos)
        hint = ""
        if known and known[1] == "init_boot":
            hint = f" Đây là init_boot của {known[0]}: init_boot dùng chế độ LKM."
        elif known:
            hint = f" Đây là boot gốc của {known[0]}, nhưng bản {version_of(tag)} chưa có GKI cho ROM đó."
        raise PatchError(
            f"boot này không khớp boot gốc nào mà bản {version_of(tag)} có kernel GKI ({roms}). "
            f"Cần đúng boot.img gốc của ROM, chưa patch.{hint}"
        )
    print(f"- Nhận ra boot gốc của {info['target']} ({info['model']} ROM {info['rom']})")
    xz_name = info["_json"][: -len(".json")] + ".Image.xz"
    asset = next((a for a in rel["assets"] if a["name"] == xz_name), None)
    if not asset:
        raise PatchError(f"bản {version_of(tag)} thiếu {xz_name}")
    xz = download(asset, cache).read_bytes()
    out = output_path(img, "gki", version_of(tag))
    write_new(out, patch_gki(data, xz, info))
    return out


def run(dropped: "Path | None") -> None:
    print("Cam patch: patch init_boot (LKM) hoặc boot (GKI) trên PC")
    mode = ["lkm", "gki"][ask("Chọn kiểu patch:", ["init_boot (LKM)", "boot (GKI)"])]
    print("- Lấy danh sách bản Cam từ GitHub")
    rel = pick_release(fetch_releases(), mode)
    img = pick_image(dropped, mode)
    if not img.is_file():
        raise PatchError(f"không thấy file {img}")
    print(f"- Ảnh gốc: {img}")
    data = img.read_bytes()
    targets = fetch_targets()
    out = do_lkm(rel, img, data, targets) if mode == "lkm" else do_gki(rel, img, data, targets)
    print(f"\nXong: {out}")
    print(f"sha256: {sha256_of(out.read_bytes())}")


def _utf8_console() -> None:
    if os.name == "nt":
        import ctypes

        ctypes.windll.kernel32.SetConsoleOutputCP(65001)
        ctypes.windll.kernel32.SetConsoleCP(65001)
    for s in (sys.stdout, sys.stderr, sys.stdin):
        try:
            s.reconfigure(encoding="utf-8")
        except (AttributeError, ValueError):
            pass


def main(argv=None) -> int:
    argv = sys.argv if argv is None else argv
    _utf8_console()
    dropped = Path(argv[1]) if len(argv) > 1 else None
    code = 0
    try:
        run(dropped)
    except PatchError as e:
        print(f"\nLỗi: {e}")
        code = 1
    except KeyboardInterrupt:
        print("\nĐã huỷ.")
        code = 1
    except Exception as e:  # keep the window open on anything unexpected
        print(f"\nLỗi không lường trước: {e!r}")
        code = 1
    try:
        input("\nNhấn Enter để đóng...")
    except (EOFError, KeyboardInterrupt):
        pass
    return code


if __name__ == "__main__":
    sys.exit(main())
