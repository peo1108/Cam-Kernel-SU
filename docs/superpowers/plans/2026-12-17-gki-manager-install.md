# Cài GKI trong Manager — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Máy Y700 Gen5 đã root LKM cài, cập nhật và gỡ GKI ngay trong Manager; kernel tải từ `caesarvn.xyz` theo bản phát hành.

**Architecture:** CI đính kèm `gki-<target>-<ver>.Image.xz` + `.json` vào mỗi bản `cam-v*`; feed chép chúng lên `/dl/`. Manager chọn file khớp máy, tải bằng token, gọi `camd gki install-kernel`, camd ghép kernel vào bản sao `boot` gốc (Rust, cùng luật với `gki/pack_boot.py`) rồi ghi.

**Tech Stack:** Rust (camd, `lzma-rust2` 0.16), Kotlin/Compose Miuix (Manager), bash/YAML (CI), Node (feed).

**Spec:** `docs/superpowers/specs/2026-12-17-gki-manager-install-design.md` (bước 1: `docs/superpowers/specs/2026-12-17-gki-y700-design.md`)

## Global Constraints

- Chỉ cài trong app; không zip AK3; không SFS; không tự flash ngầm; không OTA ROM / slot không hoạt động.
- Ghép kernel luôn từ bản sao `boot` gốc `/data/adb/cam/gki/boot<slot>-stock.img`, không từ `boot` đang chạy.
- `init_boot` giữ bản vá LKM: GKI → LKM tự im; gỡ GKI (ghi `boot` gốc) → LKM tự chạy.
- Tên file phát hành: `gki-<target>-<ksu_version>.Image.xz`, `gki-<target>-<ksu_version>.json`; `.json` có `target, model, rom, release, version, ksu_version, source_id, kernel_sha256 (Image giải nén), stock_boot_sha256`.
- Mục GKI chỉ hiện khi model, ROM (một phần của `ro.build.display.id` tách theo `_`) và `uname -r` khớp một `.json`.
- Lệnh kernel qua root service/`Cam` facade, lệnh camd qua `execCamd`; UI Miuix glass.
- Commit trên `main`, add từng path.

## Review Focus

1. Cập nhật GKI khi `boot` đang là GKI cũ → phải ghép từ bản sao gốc; test `install_uses_stock_copy` (Task 2).
2. Tải hỏng / file bị thay → sha256 kernel giải nén khác `.json` → từ chối trước khi ghi; test (Task 2).
3. Máy khác ROM hoặc kernel khác → không hiện mục GKI; test `GkiCatalogTest.noMatchOnOtherRom/Release` (Task 4).
4. Bản phát hành chưa có GKI cho phiên bản Manager → chọn bản mới nhất ≤ Manager; không có thì ẩn; test (Task 4).
5. Đang GKI mà trang chủ vẫn báo cảnh báo upstream "GKI chỉ để thử nghiệm" → `HomeUiState` test (Task 6).

---

### Task 1: `pack` trong Rust

**Files:** Create `userspace/camd/src/gki_pack.rs`; Modify `userspace/camd/src/main.rs`.

**Interfaces:** Produces `pub fn pack(stock: &[u8], kernel: &[u8]) -> anyhow::Result<Vec<u8>>` (cùng luật `gki/pack_boot.py`: magic, v4, ramdisk 0, footer `AVBf`, dời trailer + vbmeta, cập nhật footer, từ chối khi không vừa).

- [ ] Test (host) giống `gki/test_pack_boot.py`: `same_kernel_gives_same_image`, `replaces_kernel_and_size`, `signature_moves_after_new_kernel`, `footer_and_vbmeta_follow_the_image`, `refuses_kernel_overlapping_footer`, `refuses_non_v4_header`, `refuses_ramdisk_in_boot`, `refuses_missing_footer`.
- [ ] Chạy → FAIL; viết `pack`; chạy → PASS.
- [ ] Kiểm chéo: test host đọc `gki/out/y700g5-088-stock/boot_b.img` + `gki/out/google-13938768/Image` nếu có (bỏ qua nếu thiếu) → sha256 = `5173be64…`.
- [ ] Commit `camd: Pack a GKI kernel into the stock boot image`.

### Task 2: `camd gki install-kernel` + trạng thái

**Files:** Modify `userspace/camd/src/gki.rs`, `cli.rs`, `defs.rs` (`GKI_INSTALLED_PATH`), `userspace/camd/Cargo.toml` (`lzma-rust2 = "0.16"`).

**Interfaces:**
- Consumes `gki_pack::pack`.
- Produces `GkiKernelInfo { target, model, rom, release, version, ksu_version, source_id, kernel_sha256, stock_boot_sha256 }::from_json`; `pub fn stock_copy_for_install(backup_exists, current_sha, stock_sha) -> Result<StockSource>` (`StockSource::Backup | Partition`); CLI `camd gki install-kernel <Image.xz> --info <json>`; `camd gki status` thêm `"installed": gki_installed.json` (`target, ksu_version, source_id`) và `"source_id"` đang chạy.

- [ ] Test: `kernel_info_reads_ci_json`, `refuses_kernel_sha_mismatch`, `install_uses_stock_copy` (có bản sao → `Backup` dù `boot` đang khác gốc), `install_first_time_needs_stock_partition` (không bản sao + `boot` khác gốc → lỗi).
- [ ] Viết: giải nén xz, kiểm sha256, `check_device`, lấy `boot` gốc (bản sao hoặc phân vùng đúng sha → tạo bản sao), `pack`, ghi + đọc lại, `gki_pending.json`, `gki_installed.json`. `restore` xoá `gki_installed.json`.
- [ ] `cargo ndk check/clippy`, `cargo fmt`, host test toàn bộ đạt.
- [ ] Commit `camd: Install a downloaded GKI kernel over the stock boot copy`.

### Task 3: CI + feed

**Files:** Modify `gki/build.sh` (`--image-only` ra `gki-<target>-<ver>.Image.xz` + `.json`), `.github/workflows/release.yml` (job `gki`, đính kèm), `site/scripts/build-feed.mjs` (chép `gki-*` cho mọi bản giữ lại), `docs/CAM_CHANGES.md` mục 8 (cổng `fastboot boot`).

- [ ] `build.sh --image-only`: `xz -T0 -9` Image, `.json` theo Global Constraints. Chạy trong WSL → có 2 file, `.json` đúng.
- [ ] `release.yml`: job `gki` (matrix theo `targets.json`, dọn đĩa, `bash gki/build.sh <id> --image-only`), upload artifact; job release tải và thêm `gki/gki-*` vào `files`.
- [ ] `build-feed.mjs`: giữ `gki-*` cho cả beta (lọc `a.name.endsWith('.apk') || a.name.startsWith('gki-')`); `node --test site/api/test/*.test.mjs` đạt.
- [ ] Commit `ci: Ship GKI kernels with each release`.

### Task 4: Manager — danh mục GKI

**Files:** Create `manager/app/src/main/java/cam/caesar/vn/gki/GkiCatalog.kt`, test `manager/app/src/test/java/cam/caesar/vn/gki/GkiCatalogTest.kt`.

**Interfaces:** Produces `data class GkiBuild(target, ksuVersion: Long, sourceId, imageUrl, imageSha256?, infoUrl, release, rom, model)`; `fun parseGkiBuilds(releasesJson: String, includePrereleases: Boolean): List<GkiBuild>` (ghép cặp `.Image.xz`/`.json` theo tên; cần `.json` đã tải để biết model/rom/release → hàm `fun GkiBuild.withInfo(infoJson: String): GkiBuild`); `fun pickGkiBuild(builds, device: GkiDevice, managerVersion: Long): GkiBuild?`; `data class GkiDevice(model, displayId, release)`.

- [ ] Test: `pairsImageAndJson`, `skipsReleaseWithoutJson`, `matchesDevice`, `noMatchOnOtherRom`, `noMatchOnOtherRelease`, `prefersManagerVersion`, `fallsBackToNewestNotAboveManager`, `ignoresPrereleasesUnlessAsked`.
- [ ] Viết; `./gradlew :app:testDebugUnitTest --tests '*GkiCatalogTest*'` đạt.
- [ ] Commit `manager: Find GKI kernels for this device in the release feed`.

### Task 5: Manager — cài / cập nhật / gỡ

**Files:** Modify `ui/screen/install/InstallScreen.kt`, `InstallMiuix.kt`, `InstallUiState.kt`, `ui/screen/flash/FlashUtils.kt` (`FlashIt.InstallGki(build)`, `FlashIt.UninstallGki`), `ui/util/CamCli.kt` (`installGki`, `uninstallGki`, `gkiStatus`), strings (vi + en).

- [ ] Install: mục "Kiểu root" khi `pickGkiBuild` có kết quả; đang LKM → "Cài GKI" (hộp thoại xác nhận); đang GKI → "Cập nhật GKI" (khi `source_id` khác) và "Gỡ GKI (về LKM)".
- [ ] `installGki`: tải `.json` + `.Image.xz` (client có token, như cập nhật APK) vào cache, kiểm sha256 file nếu feed có, `execCamd("gki install-kernel … --info …")` ghi log; `uninstallGki` = `gki restore`.
- [ ] Build debug, cài lên tablet, chạy cả ba đường trên máy (Task 7).
- [ ] Commit `manager: Install, update and remove GKI from the Install page`.

### Task 6: Manager — trang chủ

**Files:** Modify `ui/screen/home/HomeUiState.kt`, `HomeMiuix.kt`, ViewModel nạp `gki status`; test `HomeUiStateTest` (hoặc file test hiện có của Home).

- [ ] `showGkiWarning` chỉ khi `lkmMode == false` và **không** có `installed.target` của Cam; thêm `runtimeLabel` (`LKM`/`GKI`), `showGkiUpdate` (target có bản và `source_id` khác), `gkiCheckFailed` (thẻ + nút "Về LKM").
- [ ] Test các cờ; build; commit `manager: Show GKI state and updates on Home`.

### Task 7: Thử trên tablet + tài liệu

- [ ] Đẩy `Image.xz` + `.json` (build WSL) lên máy; `camd gki install-kernel` từ adb → reboot → `gki status` ok, `device_smoke.sh` 15/15 → `camd gki restore` → reboot → LKM chạy.
- [ ] Manager debug: kiểm danh mục bằng feed thật khi có bản phát hành chứa GKI; trước đó thử đường UI bằng `execCamd` với file cục bộ đã tải (debug-only không thêm code: đặt file vào cache bằng adb).
- [ ] `docs/CAM_CHANGES.md` (dòng 107, mục 8), `gki/README.md`, `AGENTS.md`; commit `docs: Record installing GKI from the Manager`.
