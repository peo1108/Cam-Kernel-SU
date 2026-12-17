# Cài GKI trong Manager (bước 2 của GKI Y700 Gen5)

Ngày: 2026-12-17
Nhánh: main
Tiếp theo: `docs/superpowers/specs/2026-12-17-gki-y700-design.md` (bước 1: build kernel GKI 088, `camd gki`,
đã `fastboot boot` thử trên tablet, row 106 của `docs/CAM_CHANGES.md`).

## Ý người dùng (đã chốt 2026-12-17)

- Thông thường người dùng root LKM trước rồi flash GKI bằng AnyKernel3. Cam đưa việc này **vào APK**: máy đã
  root LKM có chỗ "Cài GKI"; bấm vào thì Manager **tự tải từ server rồi flash**; ra bản Cam mới thì GKI
  **cập nhật được**.
- Có GKI thì **LKM tắt**; **gỡ GKI** thì **LKM tự bật lại**.
- **Chỉ cài trong app**, không làm zip AnyKernel3.
- Chưa làm SFS (để sau, thêm như một biến thể).

## Sự thật đã kiểm

- Giữ `init_boot` vá LKM: khi kernel có Cam, caminit bỏ qua `camsu.ko` (`userspace/caminit/src/init.rs`
  `has_kernelsu()`), đã thấy khi `fastboot boot` (không còn `camsu` trong `lsmod`, `runtime_mode: built-in`).
  Ghi lại `boot` gốc thì lần boot sau caminit nạp lại LKM. Vậy "LKM tắt / tự bật lại" không cần sửa `init_boot`.
- Bootloader của tablet (và máy khách) báo khoá (EFISP): `fastboot boot` chạy, cứu bằng `fastboot flash` thì
  chưa biết. Lỗi kernel = bootloop như LKM hỏng; chặn bằng cổng phát hành (dưới).
- Server: bản phát hành nằm ở `caesarvn.xyz/dl/<tag>/<file>` (chặn theo thành viên, `site/api/routes/device.mjs`
  `/api/dl/check`), Manager đọc `/api/ota/releases` (dạng GitHub, có `assets`, `browser_download_url`,
  `digest`; `update/UpdateInfo.kt`), gửi `Authorization: Bearer <token>` cho `caesarvn.xyz` (`account/Account.kt`).
- Manager có màn Install (`ui/screen/install/`) và màn Flash có log (`ui/screen/flash/`, `FlashIt`), so bản
  LKM bằng `source_id` (`HomeUiState.lkmDiffers`). Trang chủ đang hiện `home_gki_warning` của upstream
  ("GKI chỉ để thử nghiệm") khi `lkmMode == false`.

## Cách làm (đã chọn)

| Cách | Được | Mất | Chọn |
|---|---|---|---|
| A. Server gửi **kernel nén** (`Image.xz` + `.json`), camd ghép vào bản sao `boot` gốc trên máy rồi flash (như AnyKernel3 nhưng do camd làm) | File nhỏ (~12–15 MB thay 96 MB); dùng lại kiểm tra của `camd gki flash`; không cần busybox/script AK3 | Phải chuyển `pack_boot.py` sang Rust | **Chọn** |
| B. Server gửi cả `boot.img` 96 MB | camd không cần ghép | Tải nặng mỗi lần cập nhật | Không |
| C. Zip AnyKernel3 | Flash được bằng công cụ khác | Người dùng không cần; mất sao lưu và kiểm tra | Không (người dùng chốt) |

## Thiết kế

### Người dùng thấy gì

1. **Trang Install**, chỉ khi: model `TB323FU`, ROM khớp một target trong danh sách GKI của bản phát hành,
   `uname -r` khớp target, và Cam đang chạy (LKM hoặc GKI). Thêm mục **"Kiểu root"**: `LKM` / `GKI`.
   - Đang LKM, chọn GKI → hộp thoại ngắn: "Cam được gắn vào kernel gốc (phiên bản kernel không đổi). LKM tự
     tắt. Gỡ GKI lúc nào cũng được, LKM tự bật lại." → nút **Cài GKI** → màn Flash có log:
     tải → kiểm sha256 → sao lưu `boot` gốc (lần đầu) → ghép kernel → ghi → đọc lại → "Khởi động lại".
   - Đang GKI: hiện "GKI <version>", nút **Cập nhật GKI** (khi có bản mới) và **Gỡ GKI (về LKM)**.
2. **Trang chủ**: thẻ trạng thái ghi kiểu chạy (`LKM` / `GKI`). Bỏ `home_gki_warning` khi kernel GKI là
   bản Cam cho target đã biết (`gki status` có target); vẫn giữ cảnh báo cũ cho kernel GKI lạ.
   - Khi app mới hơn kernel GKI (`source_id` khác, như `lkmDiffers`): thẻ **"Có kernel GKI mới"** → mở trang
     Install ở mục GKI. Không tự flash ngầm.
   - Lần boot đầu sau flash: nếu `gki_check.json` báo lỗi → thẻ cảnh báo với nút "Về LKM" (`camd gki restore`).
3. **Gỡ GKI**: ghi `boot` gốc đã sao lưu → khởi động lại → LKM chạy.

### camd

- `camd gki install-kernel <Image.xz> --info <json>`: giải nén, kiểm sha256 của kernel trong `.json`,
  kiểm máy/ROM/kernel (`check_device`), sao lưu `boot` gốc như `flash` (lần đầu, kiểm `stock_boot_sha256`),
  **ghép kernel vào bản sao `boot` gốc** (`pack` bằng Rust, cùng luật và cùng test với `gki/pack_boot.py`),
  ghi, đọc lại, `gki_pending.json`. Luôn ghép từ **bản sao gốc**, không từ `boot` đang chạy (nên cập nhật GKI
  chồng lên GKI cũ vẫn đúng).
- `camd gki status` thêm `target` (từ lần flash gần nhất, lưu `gki_installed.json`) và `source_id` đang chạy.
- `camd gki flash <img>` giữ cho dev/thử tay.

### Manager

- Đọc danh sách GKI từ assets của bản phát hành mới nhất mà tài khoản được tải (cùng `/api/ota/releases`):
  `gki-<target>-<ksu_version>.Image.xz` + `gki-<target>-<ksu_version>.json`. Chọn target khớp máy; ưu tiên bản
  có `ksu_version` = bản Manager đang chạy (cùng commit), nếu chưa có thì bản mới nhất ≤ bản Manager.
- Tải bằng client có token (như cập nhật APK), lưu cache, chuyển cho camd qua root service.
- Mọi lệnh kernel đi qua root service/`Cam` facade như hiện nay; lệnh camd qua `execCamd`.

### Phát hành

- `release.yml`: build GKI cho mọi target trong `gki/targets.json` (job riêng, dùng `gki/build.sh --image-only`),
  đính kèm `Image.xz` + `.json` (sha256 của kernel giải nén, release, version, model, rom, `stock_boot_sha256`,
  `ksu_version`, `source_id`). Build GKI hỏng → release dừng.
- Cổng trước khi mở cho khách: tải `Image` từ artifact, đóng ảnh bằng `pack_boot.py`, **`fastboot boot` trên
  tablet**, `device_smoke.sh` đạt. Ghi vào checklist phát hành (`docs/CAM_CHANGES.md` mục 8).

## Không làm

SFS, ROM 043 (chỉ thêm dòng vào `targets.json` khi có dữ liệu ROM đó), zip AK3, tự flash ngầm, cài vào slot
không hoạt động, OTA ROM.

## Thất bại dù chạy được

- Mục GKI hiện trên máy/ROM không có trong danh sách, hay cài được kernel không khớp `uname -r` gốc.
- Cập nhật GKI ghép vào `boot` đang chạy (đã là GKI) thay vì bản sao gốc.
- Gỡ GKI mà LKM không tự chạy lại.
- Trang chủ vẫn báo "GKI chỉ để thử nghiệm" khi đang chạy GKI của Cam.

## Để người làm tự quyết

Tên chuỗi, bố cục chính xác của mục "Kiểu root" (theo Miuix glass hiện có), thư viện giải nén xz trong camd
(crate đã có qua `zip`), cách CI dọn đĩa cho build GKI.
