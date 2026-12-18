# Gỡ LKM khỏi init_boot khi chạy GKI

Nối tiếp `2026-12-18-gki-install-options-design.md`. Cam duyệt ngày 2026-12-18.

## Vì sao

Khi chạy GKI, `init_boot` vẫn mang caminit + `camsu.ko`. Module không được nạp, nhưng caminit vẫn chạy trước
init thật (ghi log kernel, bật `printk_devkmsg`, áp `modules.blocklist`). Cam muốn môi trường sạch hết mức: chỉ
còn `boot` khác ROM gốc.

## Làm gì

- Trang Install, bên GKI: **Gỡ LKM khỏi init_boot**. Chỉ hiện khi đang chạy GKI của Cam, không có bản chờ khởi động
  lại, bản này đã khởi động xong ít nhất 2 lần, và `init_boot` thật sự còn LKM (đọc phân vùng, không dùng cờ).
- **Gỡ GKI (về LKM)**: nếu `init_boot` không còn LKM thì cài lại LKM trước, xong mới ghi `boot` gốc. Bước LKM lỗi
  thì dừng, không đụng `boot`.
- Cập nhật GKI khi không còn LKM: hộp xác nhận nói là không còn đường lùi.
- Gỡ vĩnh viễn: trả `boot` và `init_boot` về gốc trước, rồi mới xoá dữ liệu.

## Bản init_boot gốc lấy từ đâu

Máy vá bằng PC không có `cam_backup_*` (tablet của Cam cũng vậy). Ba cách:

| Hướng | Được / mất |
|---|---|
| **Dựng lại từ bản đang vá theo công thức của ROM (chọn)** | Không tải gì, đúng từng byte, SHA-256 xác nhận; mỗi ROM thêm 4 KB trong camd |
| Bắt chọn file / link ROM | Không cần công thức, nhưng phải tải vài GB |
| Chỉ xoá file của Cam khỏi ramdisk (như `boot-restore` cũ) | Không giống bản gốc, còn sót `ksu_config` |

Bản vá giữ nguyên mọi file của ramdisk gốc (init thành `init.real`); chỉ mất thứ tự và số inode. Công thức
(`userspace/camd/src/stock_init_boot/<target>.txt`, tạo bằng `gki/ramdisk_recipe.py`) là các header cpio gốc.
camd nén lại bằng LZ4 như ROM rồi so SHA-256 với `stock_init_boot_sha256`; lệch thì không ghi gì.

## Cài lại LKM

Vá `init_boot` đang có trên máy bằng LKM và caminit đi kèm app, với `ksu_config` và file adb của bản đã gỡ (giữ ở
`/data/adb/cam/gki/init_boot<slot>-lkm.img`). Không có bản giữ thì dùng cấu hình mặc định.

## Phải đúng

- Không ghi phân vùng nào khi chưa có ảnh hoàn chỉnh đã kiểm tra; ghi xong đọc lại.
- Đứt sau bước cài LKM: máy vẫn chạy GKI, có LKM dự phòng.
- ROM mới trong `gki/targets.json` phải có công thức (`gki/test_targets.py`).
