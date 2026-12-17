# GKI kernels with Cam built in (Y700 Gen5)

Cam roots every device as an LKM (`camsu.ko`). For the Lenovo Legion Y700 Gen5 (TB323FU) on
the ROMs listed in `targets.json`, it can also run built into the kernel: a GKI boot image
whose kernel is Google's own build of that ROM, plus Cam. Design:
`docs/superpowers/specs/2026-12-17-gki-y700-design.md`.

## What stays the stock kernel's

The ROM ships Google's GKI `Image` unchanged (ci.android.com build `google_bid`, kernel
`kernel_aarch64`; the 088 boot partition's kernel is byte for byte that Image). `build.sh`
rebuilds it from Google's own manifest of that build (`<target>/manifest.xml`, every project
pinned to a commit) with the same `BUILD_NUMBER` and build time, and stops unless:

- `Linux version ...` in the new Image is exactly the stock `/proc/version`;
- the kernel config (`/proc/config.gz`) is exactly the stock one: Cam is built in through
  `obj-y += kernelsu/` in `drivers/Makefile`, with no Kconfig entry (`CONFIG_KSU := y` comes
  from `kernelsu/gki_version.mk`, read by `kernel/Kbuild`);
- `vmlinux.symvers` is Google's (every module CRC unchanged).

The build makes up its own module signing key; the stock GKI modules (system_dlkm) are signed
with Google's. `build.sh` writes Google's certificate (public, `<target>/module_cert.der`,
taken from the stock Image) over the build's in `system_certificate_list`, so those modules
verify as on the stock kernel and module protection is left alone. `--no-ksu` builds the
untouched tree: on 2026-12-17 it differed from Google's Image only in the 20-byte GNU build-id
(it hashes the build's own key; `/sys/kernel/notes` is not readable by shell or apps).

## ROMs that share a kernel

ZUXOS 2.0.11.043 ships the very same kernel as 088 (its `boot.img` holds Google's build
13938768 Image byte for byte; only the vbmeta of the boot image differs, by its fingerprint).
Its target says `"same_kernel_as": "y700g5-088"`: `build.sh y700g5-088` builds the kernel once
and writes `gki-y700g5-043-<version>.Image.xz` + `.json` beside 088's, with 043's ROM and stock
boot sha256, and packs `cam-gki-y700g5-043-<version>.img` when `gki/out/y700g5-043-stock/boot_b.img`
is there (the ROM package's `image/boot.img`). CI builds only targets without `same_kernel_as`.
`test_targets.py` checks that a shared target has the same model, `uname -r`, `/proc/version`
and stock kernel as its base. No 043 device was at hand: the kernel is the one tested on 088,
and 043's boot image round-trips through `pack_boot.py` to its stock sha256.

## Build (WSL or CI)

    bash gki/build.sh y700g5-088            # sync, build, check, pack
    SKIP_SYNC=1 bash gki/build.sh y700g5-088
    bash gki/build.sh y700g5-088 --no-ksu   # Google's tree only, compared with Google's Image

The tree is `~/gki-build/<target>` (about 24 GB). Packing needs the stock boot partition at
`gki/out/<target>-stock/boot_b.img` (`dd` of `boot_b`, sha256 in `targets.json`); for
`--no-ksu` the checks use `gki/out/google-<bid>/` (`Image`, `vmlinux.symvers` from
ci.android.com) and `gki/out/<target>-stock/config` (`zcat /proc/config.gz`). The result is
`gki/out/cam-gki-<target>-<version>.img` with a `.json` beside it.

`pack_boot.py` puts the kernel into the stock boot image (header v4, kernel only), moving the
GKI signature blob and the AVB vbmeta behind it and updating the AVB footer, as magiskboot does
(`python -X utf8 -m unittest discover -s gki -p 'test_*.py'`).

## On the device

    camd gki flash /data/local/tmp/cam-gki-y700g5-088-<version>.img   # .json beside it
    camd gki status
    camd gki restore      # stock boot back: Cam loads as an LKM again

`flash` refuses another model, ROM or stock kernel and a file whose sha256 differs from its
`.json`, keeps the stock boot partition once (`/data/adb/cam/gki/boot<slot>-stock.img`, never
overwritten), writes the running slot and reads it back. At boot-completed camd compares the
running kernel with what was flashed (`gki_check.json`). `init_boot` keeps the LKM patch:
caminit skips loading `camsu.ko` when Cam is already in the kernel. The stock (unpatched)
`init_boot` of 088 is in the tablet's Download folder (sha256 in `targets.json`); 043's is `image/init_boot.img` of its ROM package.

If a flashed kernel does not boot: `fastboot flash boot_b gki/out/y700g5-088-stock/boot_b.img`
(USB cable). Try a new build with `fastboot boot <img>` first: it does not write anything.

## From the Manager

Each `cam-v*` release carries `gki-<target>-<version>.Image.xz` and `.json` (built by
`.github/workflows/build-gki.yml` with `build.sh --image-only`, which writes them to `gki/out/`).
The Manager's Install page offers its own version's kernel when the `.json` matches the device,
ROM and stock kernel, and runs

    camd gki install-kernel <image.xz> --info <json>

which packs the kernel into the kept stock boot (`gki_pack.rs`, the same bytes as
`pack_boot.py`) and writes it as `flash` does. Uninstalling runs `camd gki restore`.
