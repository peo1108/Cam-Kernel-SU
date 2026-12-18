# Quản lý cài đặt GKI trong Manager (3 mục như LKM)

Nối tiếp `2026-12-17-gki-manager-install-design.md`. Cam chọn hướng này ngày 2026-12-18.

## Vì sao

Máy chạy GKI 33397, app mới hơn, nhưng trang Install không cho lên 33400. Nguyên nhân có thể nhất: app chỉ
hiện "Cập nhật" khi `source_id` khác, mà 33397 và 33400 cùng `source_id` (`4251b00d…`, `kernel/` và `uapi/`
không đổi). Cùng triệu chứng: "Nhận bản thử nghiệm" tắt thì mọi bản GKI (đều là beta) biến mất mà app không
nói gì. Người dùng tưởng phải gỡ GKI rồi cài lại. Ngoài ra bốn mục cài hiện có chỉ ghi LKM, kể cả khi máy
đang chạy GKI.

## Làm gì

- Trang Install của máy có GKI (model trong `gki/targets.json`) có nút gạt **LKM | GKI**, mở sẵn bên đang chạy.
- Bên LKM: như cũ; khi đang chạy GKI có dòng nhắc là LKM chỉ chạy sau khi gỡ GKI.
- Bên GKI, ba mục:
  1. **Chọn và vá file**: `boot.img` gốc -> `boot-cam-gki-<version>.img` trong Download. Không ghi vào máy.
  2. **Tải xuống và vá file**: link ROM -> lấy `boot` -> vá như trên.
  3. **Cài trực tiếp**: ghi slot đang chạy, không cần gỡ trước. Dòng phụ ghi rõ Cài / Cập nhật / Cài lại /
     Về bản cũ hơn theo **số bản**.
- Không cài được thì nói lý do: chưa đăng nhập, không có mạng, máy chủ lỗi, chỉ có bản beta, cần cập nhật app,
  ROM chưa có kernel GKI, không có bản boot gốc trên máy.
- "Gỡ GKI (về LKM)" nằm ở bên GKI.
- Trang chủ chỉ nhắc kernel mới khi `source_id` khác, như cũ: không giục flash lại khi chỉ khác số.

Không làm: mục "sau OTA" cho GKI (Cam bỏ). Mục sau OTA của LKM giữ nguyên.

## Hướng đã cân nhắc

| Hướng | Được / mất |
|---|---|
| **Nút gạt LKM/GKI, GKI có mục riêng (chọn)** | Đúng ý "như LKM", hết nhầm mục nào ghi gì; sửa cả camd |
| Chỉ sửa thẻ GKI hiện có | Nhanh, nhưng không vá được file |

## Ràng buộc

- Kernel chỉ được ghép vào boot gốc khớp `stock_boot_sha256` trong `.json`; camd kiểm lại dù app đã kiểm.
- Không bao giờ đưa kernel mới hơn app; app nói có bản mới hơn khi cập nhật app.
- Vá file không kiểm model của máy đang chạy: file có thể là của ROM khác có hỗ trợ.
- `camd gki patch` không ghi đè file có sẵn (`-2`, `-3`...).

## Các phần

- camd `gki.rs`: `patch_boot(info, stock, kernel)`, `patched_name(version, exists)`,
  `camd gki patch <boot> --kernel <xz> --info <json> -o <dir>`.
- Manager `gki/GkiCatalog.kt`: `lookupGki(...) -> GkiLookup(offer, problem, newerVersion)`; `stockBootSha256`
  trong `GkiKernelInfo`; `GKI_MODELS` (test so với `gki/targets.json`).
- `gki/GkiStatus.kt`: `GkiChoices.directAction`, `directProblem`, `runningVersion`, `checking`.
- `gki/GkiRepository.kt`: `lookup()`, `findForBoot(sha256)`.
- `CamCli.kt`, `FlashUtils.kt`: `FlashIt.PatchGki(boot | url)`.
- UI: `InstallGkiCard.kt`, `InstallMiuix.kt`, `InstallScreen.kt`.
