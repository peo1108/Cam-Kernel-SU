# Cam Kernel SU Agent Guide

## Agent Quick Start

- For significant features or refactors, sketch an Plan first; keep it updated as you work.
- Use Context7 to pull library/API docs when you touch unfamiliar crates, Android APIs, or JS deps.
- Default to `rg` for searching and keep edits ASCII unless the file already uses non-ASCII.
- Run the component-specific checks below before handing work off; do not skip failing steps.
- When unsure which path to take, favor minimal risk changes that keep kernel/userspace contracts intact.

## Project Overview

Cam Kernel SU is a fork of KernelSU: a kernel-based root solution for Android with a kernel module, Rust userspace daemons, a Kotlin Manager app, and docs/web assets. Everything it changes from upstream, and how to merge upstream, is in `docs/CAM_CHANGES.md`; read it before touching code upstream also changes. Names were changed to Cam (package `cam.caesar.vn`, daemon `camd`, data `/data/adb/cam`, LKM `camsu.ko`); kernel-side symbols keep their KernelSU names on purpose (section 11 of that file).

## Repository Structure

```bash
/kernel/                      # Kernel module - C code for Linux kernel integration
/uapi/                        # Kernel/userspace ABI headers (manager/app/src/main/cpp/uapi links here)
/userspace/camd/              # Userspace daemon - Rust binary for userspace-kernel communication
/userspace/caminit/           # Early init helper that loads the LKM - Rust binary
/manager/                     # Android manager app - Kotlin/Jetpack Compose UI (Miuix glass only)
/gki/                         # GKI boot images with Cam built in for Y700 Gen5 (build.sh, targets.json)
/modules/                     # Cam module library source list (published to the module-repo branch)
/docs/                        # CAM_CHANGES.md (fork notes, merge guide), translated READMEs, plans
/website/                     # KernelSU's documentation website - VitePress (kept for merges, not deployed)
/site/                        # Cam's own website (caesarvn.xyz) - VitePress, deployed by deploy-site.yml
/js/                          # JavaScript library for module WebUI
/.github/workflows/           # CI/CD workflows for building and testing
/scripts/                     # Build and maintenance scripts (Python, shell, sed)
```

## Core Concepts

- **supercall**: Kernel-side IOCTL interface exposed by the `[ksu_driver]` anon-inode and installed via the reboot kprobe hook in `kernel/supercall/supercall.c`, with handlers in `kernel/supercall/dispatch.c`. It maps commands like allowlist/app-profile management, feature toggles, and sepolicy changes. Rust userspace reaches it through `userspace/camd/src/supercalls.rs` (scans or installs the FD, wraps IOCTLs), while the Manager JNI bridge mirrors the same IOCTLs in `manager/app/src/main/cpp/ksu.cc`. The kernel takes manager supercalls from uid 0 only, so the Manager makes every kernel call through its root service (`manager/app/src/main/java/cam/caesar/vn/ui/CamRootService.kt`, AIDL `ICamRootService`); UI code goes through the `Cam` facade (`Cam.kt`), never `CamNative` directly.
- **module**: A flashable ZIP unpacked by `userspace/camd/src/module.rs` into `/data/adb/modules/` (`userspace/camd/src/defs.rs`), with lifecycle scripts (`post-fs-data.sh`, `service.sh`, etc.) executed by camd init events (`userspace/camd/src/init_event.rs`). The Android Manager surfaces module state from camd in `manager/app/src/main/java/cam/caesar/vn/ui/viewmodel/ModuleViewModel.kt`.
- **metamodule**: A special module marked by `metamodule=1` in `module.prop` (installed separately; this repo ships no metamodule of its own). camd enforces a single active metamodule, creates `/data/adb/metamodule -> /data/adb/modules/<id>` symlink, and delegates mounting/meta install hooks via `userspace/camd/src/metamodule.rs`; metamodule scripts run before regular modules in `userspace/camd/src/init_event.rs`. The Manager UI highlights metamodules and warns on uninstall (`manager/app/src/main/java/cam/caesar/vn/ui/screen/module/ModuleMiuix.kt`).
- **app profile**: Per-app policy struct defined in `kernel/policy/app_profile.h` and validated/persisted in `kernel/policy/allowlist.c` to control root grants and non-root behavior (e.g., cumulative umount policy). supercall IOCTLs `KSU_IOCTL_GET/SET_APP_PROFILE` live in `kernel/supercall/dispatch.c` and are consumed by camd/Manager via the JNI bridge (`manager/app/src/main/cpp/ksu.cc`) and Kotlin model `CamNative.Profile` (`manager/app/src/main/java/cam/caesar/vn/CamNative.kt`).
- **sucompat**: Exec/FS compatibility layer that reroutes `/system/bin/su` to camd for allowed UIDs, keeping legacy “call su to root” flows working. The hooks live in `kernel/feature/sucompat.c` and are registered by the syscall hook manager (`kernel/hook/`); feature toggle `KSU_FEATURE_SU_COMPAT` is exposed through supercalls and surfaced to the Manager via `manager/app/src/main/cpp/ksu.cc` (`is_su_enabled` / `set_su_enabled`).
- **allowlist**: Kernel-managed list of UIDs permitted for root, persisted at `/data/adb/cam/.allowlist` with default root/non-root profiles. Core logic is in `kernel/policy/allowlist.c` (bitmap storage, persistence, default profile caching) and is initialized from `kernel/core/init.c`; supercall handlers in `kernel/supercall/dispatch.c` expose getters, deny-list checks, and “should umount modules” decisions. Manager reads and edits it through the JNI calls in `manager/app/src/main/cpp/ksu.cc` and the `Cam` facade. The Manager package itself is pinned to root in `kernel/policy/pkg_tracker.c`, by name and only while `packages.xml` shows it signed with the Manager key (`KSU_MANAGER_CERT`; parser `kernel/policy/pkg_xml.c`, row 36 of `docs/CAM_CHANGES.md`). The kernel never reads APKs.
- **Files tab**: an MT Manager style root file manager in `manager/app/src/main/java/cam/caesar/vn/ui/screen/files/` (row 42 of `docs/CAM_CHANGES.md`). File work runs in `CamFileService` (AIDL `ICamFileService`); the logic lives in plain Kotlin under `manager/app/src/main/java/cam/caesar/vn/files/` (`RootFs`, `FileOpEngine`, `ArchiveOps`) behind `FsBackend`, so JVM tests drive it with `FakeFs`. On a device run the debug-only `DeviceCheck` (see its header) after touching that code: JVM tests miss Android-only behavior (FUSE without symlinks, ICU regex, mount namespaces).
- **root hiding check**: The Manager page in `manager/app/src/main/java/cam/caesar/vn/ui/screen/hidingcheck/` (also opened per app from the App Profile) combines three views: `camd hiding-audit` (`userspace/camd/src/hiding_audit.rs`; `--uid` looks through one running app, `--rules` takes the Manager's rules; Duck's AVC lookup and App Zygote timing probes run in an `app_zygote` child, `avc_lookup.rs`, `zygote_timing.rs`), an isolated-process probe (`manager/app/src/main/java/cam/caesar/vn/hiding/`, raw syscalls in `manager/app/src/main/cpp/hiding_probe.cc`), and app profiles that keep module mounts. What it looks for comes from the signed `manager/app/src/main/assets/hiding-rules.json`; change it only with `scripts/sign_hiding_rules.py`, which also writes and signs the copy the feed serves (`site/feed/`, with the `KSU` mount source old Managers need, row 86) (section 12 of `docs/CAM_CHANGES.md`).

## Component Workflows

### Kernel (`kernel/`)

- Kernel changes are C-only; keep interfaces aligned with supercall and allowlist expectations in userspace/Manager.
- If you alter IOCTLs or profiles, update the corresponding wrappers in camd (`supercalls.rs`) and Manager JNI (`manager/app/src/main/cpp/ksu.cc`).
- Host tests for Cam's own kernel logic (`policy/pkg_tracker.c`: seed, Manager pin and its signature and appid check; `policy/pkg_xml.c`; the context parsing of `feature/selinux_hide.c`, built from the module source by `tests/extract_fn.awk`): `make -C kernel/tests` on Linux/WSL (ASan + UBSan; 32 + 18 on 2026-11-08). `make check-format` covers `kernel/tests` too.
- `feature/selinux_hide.c` hooks must refuse before doing extra work (permission check first): apps time these paths (Duck Detector's `attr/current` probe; section 12 of `docs/CAM_CHANGES.md`).

### GKI kernel for Y700 Gen5 (`gki/`)

- Besides the LKM, Cam builds a GKI boot image with Cam built in for the TB323FU ROMs in `gki/targets.json` (row 106 of `docs/CAM_CHANGES.md`, `gki/README.md`). The kernel must stay the stock one: `bash gki/build.sh <target>` (WSL, ~24 GB tree in `~/gki-build`) stops unless `/proc/version`, the config and `vmlinux.symvers` match the stock ROM; `--no-ksu` checks the toolchain against Google's own Image.
- It builds what is committed (version and source id of HEAD, like the LKM): commit `kernel/` changes first. A ROM with the same kernel as another target says `same_kernel_as` (043 uses 088's, row 108): `build.sh` of the base writes its files too, and `gki/test_targets.py` checks the pair. `python -X utf8 -m unittest discover -s gki -p 'test_*.py'` tests the boot packer.
- Targets with `fixes` in `targets.json` (Y700 Gen5, Y900, Y700 Gen4) have a second kernel: `build.sh <target> --fixed` applies `gki/<target>/fixes/` and writes `gkifix-<target>-<version>.*` (row 114; `gki/README.md`, "The fixed variant"). Both have the same version number, only the source id differs. After changing the series run `gki/check_fixes.py` (daily in `upstream-watch.yml`, issue `upstream-gki`) and `scripts/qemu_gki_stress.sh`; read `fixes/NOTES.md` first, some patches only work together (eight of the Y700's). The Y900's (row 116) is released to beta devices only and had not booted on a Y900 when it was: keep `"beta": true` until it has. The same goes for the Y700 Gen4's (row 117), released since 1.2.8-beta.12. `"release": false` keeps a series out of releases (`gki/ci_matrix.py`).
- Try a new image with `fastboot boot` (writes nothing) before `camd gki flash`; `camd gki restore` puts the stock boot back.
- Users install it from the Manager's Install page, no AnyKernel3 zip (row 107): each release attaches `gki-<target>-<version>.Image.xz` + `.json` (`build-gki.yml`, `build.sh --image-only`) and the Manager runs `camd gki install-kernel` (`gki_pack.rs` packs the same bytes as `pack_boot.py`). The page's GKI side also patches a stock boot image file or a ROM link (`camd gki patch`, row 111). The `init_boot` keeps the LKM patch, so uninstalling (`gki restore`) brings the LKM back; once the GKI has booted twice `camd gki remove-lkm` can write the stock `init_boot` (row 112), and `gki restore` then puts the LKM back first. A ROM that is not in `targets.json` but has a listed stock kernel installs too (camd compares `stock_kernel_sha256` with the kernel in its boot, row 113), only without `remove-lkm`. A new ROM in `targets.json` also needs its recipe: `python -X utf8 gki/ramdisk_recipe.py <id> <stock init_boot.img>`.

### Userspace Rust (`userspace/camd`, `userspace/caminit`)

For Rust projects in `userspace/camd` and `userspace/caminit`, ALWAYS run these commands in sequence after making code changes (on Windows, run them in WSL; `docs/CAM_CHANGES.md` section 5 has the setup):

1. `cargo ndk -t arm64-v8a check` (verify compilation)
2. `cargo ndk -t arm64-v8a clippy` (lints and warnings)
3. `cargo fmt` (format)
4. Fix any errors or warnings before considering the task complete.
5. Host tests (WSL): `cd userspace/camd && cargo test --target x86_64-unknown-linux-gnu`; caminit: `cd userspace/caminit && cargo test --target x86_64-unknown-linux-gnu --lib` (9 on 2026-10-16; `--lib` because the `#![no_main]` binary cannot run as a test). All pass (226 on 2026-12-22, plus `real_roms_round_trip`, ignored without the stock images: `CAM_STOCK_DIR=<gki/out> cargo test ... -- --ignored`); `embedded_module_uses_release_asset_layout` only checks the `.ko` size when CI has put it in `bin/`. CI runs the same tests (`.github/workflows/test.yml`).

### Android Manager App (`manager/`)

```bash
cd manager
# Must have camd binaries first!
mkdir -p app/src/main/jniLibs/arm64-v8a
cp ../userspace/camd/target/aarch64-linux-android/release/camd app/src/main/jniLibs/arm64-v8a/libcamd.so

# Then build
./gradlew clean assembleRelease
```

Unit tests: `./gradlew :app:testDebugUnitTest` (74 classes, 537 tests, all pass on 2026-12-31; CI runs them in `test.yml`). Instrumented tests for the root services and AIDL (`app/src/androidTest`, 15 tests, pass on the tablet 2026-11-04; CI has no device): `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest`, then `scripts/device_android_test.sh`. Never `connectedAndroidTest`: it uninstalls the Manager afterwards. See `docs/PROJECT_REVIEW.md` for status and open risks. Without the tablet: `scripts/emu_y700.sh` (the one x86_64 AVD, android16-6.12, LKM late-loaded; the customer-like second AVD was dropped, row 79 of `docs/CAM_CHANGES.md`) and `scripts/qemu_y700_lkm.sh` (the ROM's arm64 kernel in QEMU, LKM and hooks only); neither replaces it for flashing, boot guard or hiding timing. On a device: `scripts/device_smoke.sh` (adb, read-only; CI never loads the LKM) and `scripts/device_shell_adb_only_test.sh` (flips the feature in the kernel only, puts it back). Before a release, and after changing hiding rules or the kernel: `python -X utf8 scripts/device_detector_scan.py` (Duck Detector, Luna, Chunqiu through uiautomator, compared with the device's clean scan in `scripts/detector_baselines/`; `--save` after a scan judged clean; row 99 of `docs/CAM_CHANGES.md`). After touching the boot guard (`boot_guard.rs`, `boot_evidence.rs`, the module rc code in `module.rs`): `scripts/device_bootguard_test.sh` (real boot loops that stop by themselves, about 15 reboots; header of the script). The Baseline Profile (`app/src/release/generated/baselineProfiles`, made by `manager/baselineprofile`) is regenerated by hand with `scripts/device_baseline_profile.sh`, never `generateBaselineProfile` (it uninstalls the Manager); `--benchmark` measures cold start (row 65 of `docs/CAM_CHANGES.md`).

Important: Manager build REQUIRES camd binaries to be present in `jniLibs` before building. Gradle packs whatever `libcamd.so` is there and never rebuilds it: after changing camd, copy a fresh build in, or the APK ships the old daemon (CI builds both from the same commit). `check<Variant>CamdSource` compares the `CAMD_SOURCE_ID` built into that camd with the committed `userspace/`, `uapi/` and Cargo files: a debug build warns, a release build stops (`-PallowStaleCamd` packs it anyway). From CI, install the `manager` artifact, never `manager-gradle` (no `libcamd.so` in it). `libcamd.so` is gitignored: when it is lost or broken, rebuild it with `scripts/build_camd.sh` (WSL) or take the installed Manager's with `scripts/build_camd.sh --from-device`; never save `adb exec-out su -c cat` output there without checking it is an ELF (Gradle now refuses a non-ELF `libcamd.so`). On Windows, run Gradle from the `K:` drive (`docs/CAM_CHANGES.md` section 5).

### Cam website (`site/`)

```bash
cd site
npm ci
npm run build   # data (releases, CHANGELOG.md, module-repo) is read at build time
```

CI (`deploy-site.yml`) rsyncs `docs/.vitepress/dist` to the VPS; see row 38 of `docs/CAM_CHANGES.md`.
The Manager gets updates from `caesarvn.xyz/api/ota/releases` with its account token (Settings → Account) and hiding rules / the module library from `caesarvn.xyz/feed/`, never from GitHub (the repository goes private). Business rules (memberships, prices, payments, beta testers) live in `site/api`: tests `node --test site/api/test/api.test.mjs site/api/test/business.test.mjs` (23, pass on 2026-11-07; grants kept by email need a proven address, row 54 of `docs/CAM_CHANGES.md`; problem reports from the Manager, row 98), deploy `site/scripts/deploy-api.sh`. Section 14 of `docs/CAM_CHANGES.md`.

### Website (`website/`)

```bash
cd website
# Using bun (preferred)
bun install
bun run docs:build  # Production build
```

### JavaScript Web UI (`js/`)

- JS packages back module WebUI pieces; follow existing package manager lockfile and run the relevant lint/test scripts before publishing changes.

## Releasing

- Releases are OTA updates for every installed Manager: tag `cam-vX.Y.Z` (never `v*`, those are upstream tags) after adding a `## X.Y.Z - YYYY-MM-DD` entry to `CHANGELOG.md`; the Release workflow stops when the entry is missing. Details: section 8 of `docs/CAM_CHANGES.md`.

## Common Pitfalls

- Only one metamodule can be active; keep meta hooks in sync with camd expectations.
- Manager JNI mirrors every supercall; kernel or camd API changes must be reflected there to avoid runtime drift.
- Do not skip the `cargo ndk` steps; plain `cargo check` will not validate Android targets.
- Manager builds fail if `libcamd.so` is missing; create it before any Gradle command.
- On Windows checkouts `manager/app/src/main/cpp/uapi` is a junction: `git status` always shows it deleted. Never commit it, and never run `git checkout`, `git stash` or `git clean` on it: git would delete `uapi/*.h` at the repo root.
- `hiding-rules.json` is signed byte for byte (`.gitattributes` marks it `-text`): edit it, bump `version`, re-sign, or the Manager rejects the download and `HidingRulesRepositoryTest` fails.

## Git Commit

- The repository has one branch: commit on `main`, never create feature, fix or `merge-upstream-*` branches (upstream merges go straight into `main`, section 4 of `docs/CAM_CHANGES.md`). `module-repo` is the data branch `module-repo.yml` force-pushes; leave it alone.

- Mirror existing history style: `<scope>: <summary>` with a short lowercase scope tied to the touched area (e.g., `kernel`, `camd`, `caminit`, `manager`, `docs`, `scripts`). Keep the summary concise, sentence case, and avoid trailing period.
- Prefer one scope; if multiple areas change, pick the primary one rather than chaining scopes. For doc-only changes use `docs:`; for multi-lang string updates use `translations:` if that matches log history.
- Keep subject lines brief (target ≤72 chars), no body unless necessary. If referencing a PR/issue, append `(#1234)` at the end as seen in history.
- Before committing, glance at recent `git log --oneline` to stay consistent with current prefixes and capitalization used in this repo.
