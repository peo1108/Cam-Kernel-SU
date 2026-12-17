# cam patch.exe: patch init_boot / boot on the PC

## Why

Rooting a tablet today means pushing the stock `init_boot` to the device, patching it in the
Manager, pulling it back and flashing it. Cam wants to patch on the PC from the ROM's image.
Cam only for now (no Magisk/APatch). Flashing is out of scope for this version.

## What Cam sees

Double-click `cam patch.exe` (or drop an image on it). One Windows exe, no Python or repo
needed to run it:

1. Pick the mode: `1) init_boot (LKM)` or `2) boot (GKI)`.
2. Pick the channel: `1) Release` or `2) Beta`, then a version from the newest few of that
   channel (Enter = newest). Lists come from the GitHub releases of `peo1108/Cam-Kernel-SU`.
3. Pick the image: a file dialog, unless one was dropped on the exe.
4. The patched file is written next to the input: `init_boot-cam-<version>.img` or
   `boot-cam-gki-<version>.img` (`-2`, `-3` ... when the name is taken; the input is never
   touched). Its sha256 and path are printed; the window waits for a key.

## Rules

- LKM: runs that release's `camd-x86_64-pc-windows-gnu.exe boot-patch -b <img> --kmi <kmi>
  -o <dir> --out-name <name>`, so the LKM and caminit are the ones of the chosen version,
  same as the Manager's "patch a file". KMI: from `gki/targets.json` when the image's sha256 is a
  known `stock_init_boot_sha256` (target `release` -> `android16-6.12`); otherwise a menu of
  the KMIs that camd supports (`camd supported-kmis`), default `android16-6.12`.
  An already Cam-patched image is accepted (camd re-patches it), with an unknown sha.
- GKI: the input must be a stock boot whose sha256 equals `stock_boot_sha256` in one of the
  release's `gki-<target>-<version>.json`; otherwise stop and list the ROMs that release has a
  GKI for. Unpack `.Image.xz`, check `kernel_sha256`, pack with `gki/pack_boot.py` `pack()`
  (same bytes as `camd gki install-kernel`).
- Downloads come straight from the public GitHub releases API (no login, no gh; Cam allowed
  it on 2026-12-17) into `%LOCALAPPDATA%\CamPatch\<tag>\`, reused next time.
- `targets.json` (for the init_boot KMI) is fetched from `main` on GitHub, falling back to the
  copy bundled in the exe when offline.
- No seed (`--seed`): the Manager is pinned to root by its signature in the kernel.

## Approaches

1. **Python, frozen into one exe with PyInstaller (picked).** `scripts/cam_patch/` holds the
   script, its tests and the build script; it imports `gki/pack_boot.py` and bundles
   `gki/targets.json`. Works with every past release, camd untouched. PyInstaller is already
   installed on Cam's PC. The exe is built locally (not in git) and copied to the Desktop.
2. A Rust exe: no Rust toolchain on Windows here, and the GKI packer would be a third copy.
3. New `camd gki pack` subcommand for the PC: only releases after this change would have it,
   and camd needs a release to try it.
(A `.bat` was the first idea; Cam asked for an exe.)

## Left to the builder

Menu wording (Vietnamese), how many versions to list, error texts.
