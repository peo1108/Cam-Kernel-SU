# Two GKI Variants Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship a second GKI kernel ("Vá lỗi", `fixed`) beside the plain one (`standard`) for the Y700 Gen5, chosen on the Install page and never switched silently.

**Architecture:** The patches live in the repo as a `.patch` series that `gki/build.sh --fixed` applies to the pinned Google tree. The kernel says which variant it is through a `+<6 hex>` suffix on the existing source id. camd and the Manager carry the variant in their JSON and only ever offer the running variant unless the user picks the other one.

**Tech Stack:** bash + Kleaf (WSL), Python unittest, Rust (camd), Kotlin/Compose (Manager), GitHub Actions, Node (`build-feed.mjs`).

**Spec:** `docs/superpowers/specs/2026-12-22-gki-two-variants-design.md`

## Global Constraints

- `/proc/version`, the kernel config and `vmlinux.symvers` stay the stock ROM's for both variants; the build stops otherwise.
- No change to `kernel/`, `uapi/`, `init_boot`, the stock boot copy, `restore` or `remove-lkm`.
- Wire names: `standard`, `fixed`; a missing `variant` is `standard`. UI names: "Thường", "Vá lỗi" (en: "Standard", "Patched").
- Release files: `gki-<target>-<version>.*` and `gkifix-<target>-<version>.*`. Old Managers must not see `gkifix-`.
- Source id of the fixed kernel: `<40 hex>+<6 hex>` (47 characters, the field holds 47).
- Y700 Gen5 only (`y700g5-088`, `y700g5-043`); `beta: true` at first; the default choice is `standard`.
- Commit on `main`, stage paths explicitly (never `commit -a`), no push and no release without Cam.

## Review Focus

1. The fixed kernel is missing from the feed while the device runs it: say so, never offer the plain one (Task 5).
2. Switching between variants with the same version number, and the old kernel still boots: the check must fail (Task 4).
3. State files written by the camd installed today have no `variant` and no `source_id` in pending: they must still parse (Task 4).
4. Beta updates turned off while the device runs a beta fixed kernel: updates for it keep coming from stable releases (Task 5).
5. A Windows checkout turns patches into CRLF and `git apply` fails: a test must catch it (Task 1).

## Files

| File | Role |
|---|---|
| `gki/y700g5-088/fixes/*.patch`, `NOTES.md` | the series; hand edits and skipped commits |
| `gki/targets.json`, `gki/test_targets.py`, `.gitattributes` | `fixes` field and its checks |
| `gki/build.sh` | `--fixed` |
| `gki/check_fixes.py`, `gki/test_check_fixes.py` | companions still missing on Google's branch |
| `scripts/qemu_gki_stress.sh`, `scripts/qemu_gki_stress.c` | QEMU stress of the patched paths |
| `userspace/camd/src/gki.rs` | variant in JSON, status, boot check, file name |
| `manager/.../gki/{GkiCatalog,GkiStatus,GkiRepository,GkiProblemText}.kt` | lookup and choices per variant |
| `manager/.../install/*`, `flash/FlashUtils.kt`, `util/CamCli.kt`, `HomeViewModel.kt`, strings en + vi | the switch |
| `.github/workflows/{build-gki,release}.yml`, `site/scripts/build-feed.mjs` | build and serve both |

---

### Task 1: The patch series in the repo

**Files:** create `gki/y700g5-088/fixes/`; modify `gki/targets.json`, `gki/test_targets.py`, `.gitattributes`

**Interfaces:** Produces `targets.json` field `"fixes": {"dir": "gki/y700g5-088/fixes", "beta": true}` on `y700g5-088`; patches named `NNNN-<subject>.patch`, applied in name order.

- [ ] **Step 1: Failing tests** in `test_targets.py`, class `FixesTest`:
  - `test_fixes_dir_has_a_numbered_series`: names are `0001-` ... without gaps.
  - `test_every_patch_names_its_origin`: each has `(cherry picked from commit <40 hex>)`.
  - `test_patches_have_no_carriage_return`: `b"\r\n"` in no patch.
  - `test_shared_targets_do_not_repeat_fixes`: a target with `same_kernel_as` has no `fixes`; `beta` is a bool.
- [ ] **Step 2:** `python -X utf8 -m unittest discover -s gki -p 'test_*.py'` -> the new tests fail (no `fixes`).
- [ ] **Step 3:** Export `perf-088` with `git format-patch --zero-commit --no-signature 1750f757fabe..perf-088`; `.gitattributes`: `gki/**/*.patch -text`; write `NOTES.md` (hand edit in `mm/madvise.c`, 3 security picks left out).
- [ ] **Step 4:** Tests pass. In WSL apply the series to a clean `1750f757fabe` worktree: `git diff perf-088` is empty.
- [ ] **Step 5: Commit** `gki: Add the patch series for the fixed kernel`

### Task 2: `build.sh --fixed`

**Files:** modify `gki/build.sh`, `gki/README.md`

**Interfaces:**
- Consumes: `fixes` from Task 1.
- Produces: `gkifix-<target>-<ver>.Image.xz` + `.json` with `variant`, `beta`, `source_id`; `cam-gkifix-<target>-<ver>.img` + `.json`; every `.img.json` gains `source_id` and `variant`. The plain release `.json` is unchanged.

- [ ] **Step 1:** Add the option. `--fixed` with `--no-ksu`, or on a target without `fixes`, exits 2 with a message. Patches come from the committed tree (`git archive` of the bare clone, like `kernel/`).
  - Patch id: `git ls-tree HEAD <dir>/ | grep '\.patch$' | git hash-object --stdin | cut -c1-6`; `KSU_SOURCE_ID=<id>+<patch id>`.
  - Apply with `git apply` one by one, then `update-index --assume-unchanged` on all changed files.
- [ ] **Step 2:** `bash gki/build.sh y900g4-026 --fixed` -> exit 2.
- [ ] **Step 3:** Build `y700g5-088 --fixed`: three "matches" lines, `gkifix-` files for 088 and 043, `strings` of the Image contains the suffixed id once.
- [ ] **Step 4:** Build `y700g5-088` without the option in the same tree: no patched file remains (`git -C common diff` shows only `drivers/Makefile`), the id has no `+`.
- [ ] **Step 5: Commit** `gki: Build a fixed variant with Google's later patches`

### Task 3: Guards for the series

**Files:** create `gki/check_fixes.py`, `gki/test_check_fixes.py`, `scripts/qemu_gki_stress.sh`, `scripts/qemu_gki_stress.c`

**Interfaces:** Produces `included(patch_texts: list[str]) -> set[str]`, `skipped(notes: str) -> dict[str, str]`, `missing(log: list[tuple[str, str]], included: set[str], skipped: set[str]) -> list[tuple[str, str]]`.

- [ ] **Step 1: Failing tests:** `included` reads every `cherry picked from commit` line; `skipped` reads ``- `<hash>` reason`` lines; `missing` drops both by hash prefix and keeps the order.
- [ ] **Step 2:** Implement; `main` fetches the branch named by `--branch` (default `android16-6.12-2025-09`) and exits 1 when `missing` is not empty.
- [ ] **Step 3:** Run it in WSL. Read each missing commit: add it to the series, or list it in `NOTES.md` with the reason. Rebuild if the series changed.
- [ ] **Step 4:** Move the QEMU stress in. `qemu_gki_stress.sh <image>` exits 0 only with every test line present, 0 wrong and no kernel warning. It must exit 1 on the broken build kept from 2026-12-22 and 0 on the good one.
- [ ] **Step 5: Commit** `gki: Check the fixed series for missing companions`

### Task 4: camd

**Files:** modify `userspace/camd/src/gki.rs`, `userspace/camd/src/cli.rs` (help text)

**Interfaces:**
- Produces: `enum Variant { Standard, Fixed }` with `from_json(&Value) -> Variant`, `of_source_id(&str) -> Variant`, `as_str()`; `installed_json(target, cam_version, source_id, variant)`; `patched_name(variant, cam_version, exists)`; `variant: Variant` on `GkiImageInfo`, `GkiKernelInfo`, `Pending`; `source_id: Option<String>` on `GkiImageInfo`, `Pending`; `source_id: String` on `RunningKernel`; `variant`/`installed_variant` on `GkiHealth`. `gki status` prints `"variant"`.

- [ ] **Step 1: Failing tests**

```rust
assert_eq!(Variant::of_source_id("4251b00d"), Variant::Standard);
assert_eq!(Variant::of_source_id("4251b00d+a1b2c3"), Variant::Fixed);
// same version, other variant still running
let p = Pending { source_id: Some("aa+b1".into()), variant: Variant::Fixed, ..pending() };
assert!(!evaluate_boot(&p, &RunningKernel { source_id: "aa".into(), ..running() }).ok);
// written by an older camd
assert!(evaluate_boot(&Pending { source_id: None, ..pending() }, &running()).ok);
assert_eq!(patched_name(Variant::Fixed, 33430, |_| false), "boot-cam-gkifix-33430.img");
```
  Also: old pending / installed / kernel JSON without the new keys parse as `Standard`; `check_stable` refuses when the installed variant is not the running one.
- [ ] **Step 2:** `cargo test --target x86_64-unknown-linux-gnu gki` -> fails to compile.
- [ ] **Step 3:** Implement. `flash` records the image's `source_id` when its JSON has one, else the running kernel's as today.
- [ ] **Step 4:** `cargo ndk -t arm64-v8a check`, `clippy`, `cargo fmt`, all host tests pass.
- [ ] **Step 5: Commit** `camd: Tell the fixed GKI kernel from the plain one`

### Task 5: Manager logic

**Files:** modify `GkiCatalog.kt`, `GkiStatus.kt`, `GkiRepository.kt`, `GkiProblemText.kt`; tests `GkiCatalogTest.kt`, `GkiStatusTest.kt`

**Interfaces:**
- Produces: `enum class GkiVariant(val wire: String, val prefix: String) { Standard("standard", "gki"), Fixed("fixed", "gkifix") }`; `GkiBuild.variant`, `GkiKernelInfo.beta`, `GkiStatus.variant`, `GkiInstalled.variant`, `RootInstall.variant`, all defaulting to Standard/false; `lookupGki(..., variant, allowBetaVariant)`; `GkiProblem.NoFixed`; `GkiAction.Switch`; `GkiChoices.variant`, `GkiChoices.runningVariant`; `GkiRepository.lookup(status): Map<GkiVariant, GkiLookup>`, `findOffer(status)`, `findForBoot(sha256, kernelSha256, variant)`; `fun showsVariants(status: GkiStatus, lookups: Map<GkiVariant, GkiLookup>): Boolean`.

- [ ] **Step 1: Failing tests**
  - `oldNamePatternDoesNotSeeFixedFiles`: the old regex `^gki-(.+)-(\d+)\.Image\.xz$` does not match `gkifix-y700g5-088-33430.Image.xz`; the new parser gives both, each with its variant.
  - `lookupStaysInItsVariant`: feed with only a plain kernel, variant Fixed -> offer null, `NoFixed`.
  - `betaFixedNeedsBetaUpdates`: `beta` info, `allowBetaVariant = false` -> offer null, `BetaOnly`; `true` -> offered.
  - `homeOffersOnlyTheRunningVariant`: running Fixed, Standard offer -> `canUpdate` false.
  - `otherVariantIsASwitch`: versions lower, equal and higher -> `GkiAction.Switch`.
  - `variantsShownWhenOfferedOrRunning`.
  - `oldStatusIsStandard`: status JSON without `variant`.
- [ ] **Step 2:** `./gradlew :app:testDebugUnitTest --tests 'cam.caesar.vn.gki.*'` -> fails.
- [ ] **Step 3:** Implement. `allowBetaVariant = betaUpdates || status.variant == Fixed`. One feed request serves both lookups.
- [ ] **Step 4:** Tests pass.
- [ ] **Step 5: Commit** `manager: Look for GKI kernels per variant`

### Task 6: Manager UI

**Files:** modify `InstallGkiCard.kt`, `InstallMiuix.kt`, `InstallScreen.kt`, `InstallUiState.kt`, `FlashUtils.kt` (`PatchGki.variant`), `CamCli.kt` (`patchGki(..., variant)`), `HomeViewModel.kt`, `values/strings.xml`, `values-vi/strings.xml`

**Interfaces:** Consumes Task 5. Produces `GkiVariantCard(selected, onSelect)` and `InstallScreenActions.onSelectGkiVariant: (GkiVariant) -> Unit`.

- [ ] **Step 1:** Card between the root type card and the options, a `GlassSegmentedControl`, shown when `showsVariants`. It opens on the running variant (Standard on an LKM) and is kept with `rememberSaveable`; the choice drives all three methods.
- [ ] **Step 2:** Strings, en and vi:
  - `gki_variant` "GKI kernel" / "Bản GKI"
  - `gki_variant_standard` "Standard" / "Thường"; `gki_variant_fixed` "Patched" / "Vá lỗi"
  - `gki_variant_standard_summary` "The ROM's own kernel, unchanged." / "Kernel gốc của ROM, giữ nguyên."
  - `gki_variant_fixed_summary` "The ROM's kernel with Google's later security and stutter fixes." / "Kernel của ROM, thêm bản vá bảo mật và chống khựng của Google."
  - `gki_direct_switch` "Switch to %1$s %2$d" / "Đổi sang bản %1$s %2$d"
  - `gki_problem_no_fixed` "No patched kernel for this app version yet" / "Chưa có bản vá lỗi cho phiên bản app này"
- [ ] **Step 3:** The root type rows and the active row add " · Vá lỗi" for the fixed kernel only.
- [ ] **Step 4:** `./gradlew :app:testDebugUnitTest :app:assembleDebug` passes; screenshots of both sides, light and dark.
- [ ] **Step 5: Commit** `manager: Choose between the plain and the patched GKI`

### Task 7: CI, release, feed, docs

**Files:** modify `build-gki.yml`, `release.yml`, `site/scripts/build-feed.mjs`, `docs/CAM_CHANGES.md` (row 114), `AGENTS.md`, `gki/README.md`

- [ ] **Step 1:** The matrix adds `{id, fixed: true}` for each target with `fixes`; artifact `gki-<id>-fixed`; upload `gki/out/gki*-*.Image.xz` and `.json`. Check the `jq` output locally: 3 entries.
- [ ] **Step 2:** `release.yml` collects and attaches `gki/gki*`; `build-feed.mjs` keeps names starting with `gki-` or `gkifix-`.
- [ ] **Step 3:** Document building, updating the series and the monthly check.
- [ ] **Step 4: Commit** `ci: Build and publish the patched GKI`

### Task 8: On the tablet (tell Cam first; writes `boot`)

- [ ] **Step 1:** Install the debug Manager and new camd; Fixed -> Standard -> Fixed with locally built files. After each reboot: `gki status` shows the right variant, `device_smoke.sh` 15/15, no kernel warning, Duck unchanged.
- [ ] **Step 2:** `fastboot boot` the other variant once: `gki status` names the running one, and the boot is not counted as stable.
- [ ] **Step 3:** Record the results in row 114. Release only after Cam's soak period (spec, "Lộ trình").
