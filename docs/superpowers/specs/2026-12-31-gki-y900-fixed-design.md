# Bản GKI Vá lỗi cho Y900 (TB522FU)

Nối tiếp `2026-12-22-gki-two-variants-design.md`. Trạng thái: Cam duyệt hướng A ngày 2026-12-31.

## Vì sao

Y900 (target `y900g4-026`, ROM 2.0.15.026, kernel 6.6.102) mới có bản Thường, giữ nguyên lỗi của kernel ROM. Cam muốn
có bản Vá lỗi như Y700 Gen5. Bản Thường đã flash và chạy tốt trên Y900 (Cam, 2026-12-31). Hiện không có máy để thử.

## Mục tiêu

- `bash gki/build.sh y900g4-026 --fixed` ra kernel có `/proc/version`, config và `vmlinux.symvers` trùng ROM.
- Bộ vá riêng cho 6.6 ở `gki/y900g4-026/fixes/`, có `NOTES.md` ghi chỗ sửa tay và bản đã đọc rồi bỏ.
- Việc theo dõi hằng ngày (`upstream-watch.yml`) gồm cả Y900.

## Không làm

- Không đổi phiên bản kernel, config, CRC; không thêm tính năng hay vendor hook.
- Không tự chuyển nhóm chống khựng (binder, `MADV_DONTNEED`) từ 6.12 sang.
- Không vá module ngoài `boot` (Bluetooth, NFC, TLS, TIPC...).
- Không phát hành khi chưa boot trên Y900 thật.

Thất bại nếu: kernel lệch ROM; khách Y900 nhận được bản chưa từng boot trên máy thật; bản vá được ghi là đã thử
trong khi mới chạy máy ảo.

## Hướng đã cân nhắc

| Hướng | Được / mất |
|---|---|
| **A. Bộ vá riêng cho 6.6 (Cam chọn)** | Nhánh `android15-6.6-2025-10` cùng KMI 8, cùng 6.6.102, Google còn vá (220 commit sau kernel ROM, tới 2026-12-23). Thêm bản từ `linux-6.6.y` cho lỗi app chạm tới được |
| B. A + chuyển nhóm chống khựng từ 6.12 | Phải sửa tay code khóa bộ nhớ, dễ treo |
| C. Lên kernel 6.6 mới hơn | Đổi phiên bản so với ROM |

Bộ 171 bản vá của Y700 không dùng nguyên được: thử áp lên cây 6.6 thì 79 khớp, 10 có sẵn, 82 không khớp. Khớp không
có nghĩa là đúng: bản nào có trên nhánh 6.6 thì lấy bản của nhánh 6.6.

## Thiết kế

1. **Bộ vá.** Đọc cả 220 commit của nhánh Google. Lấy bản sửa lỗi trong code nằm trong `Image`; bỏ phần còn lại kèm lý
   do. Sau đó lấy từ `linux-6.6.y` các CVE app chạm tới được, cùng tiêu chí đợt ba của Y700. Mỗi patch giữ tác giả và
   dòng `(cherry picked from commit ...)`. Kèm đủ các bản sửa tiếp (`Fixes:`) của những patch đã lấy.
2. **`targets.json`.** `fixes` của Y900: `branch` là `android15-6.6-2025-10`, `beta: true`, và khóa mới
   `"release": false`.
3. **Khóa phát hành.** `build-gki.yml` bỏ qua job `--fixed` của target có `"release": false`. Mở khóa bằng cách xóa
   dòng đó sau khi boot đạt trên Y900. Build tay không bị ảnh hưởng.
4. **Công cụ.** `check_fixes.py`, `upstream_watch.sh` và bài thử của chúng chạy được cho nhiều target; nhánh ổn định suy
   ra từ phiên bản kernel (6.6 hay 6.12). Mỗi target có `built_files.txt` riêng.
5. **App và camd.** Không đổi: cả hai đã chọn bản theo `variant` trong JSON, không theo máy.

## Kiểm chứng

- Unit test của `gki/`; `check_fixes.py y900g4-026` không còn commit nào chưa xử lý.
- Ba phép so với ROM trong `build.sh`.
- `scripts/qemu_gki_stress.sh` trên ảnh thường và ảnh vá: 0 kết quả sai, 0 cảnh báo mới.
- Còn nợ, cần máy: `fastboot boot`, module của ROM nạp đủ, `device_smoke.sh`, quét Duck, ngủ/thức, dùng dài ngày.

## Để người làm quyết

Thứ tự patch, chia đợt, câu chữ trong ghi chú.
