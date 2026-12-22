# Đợt vá 3 cho bản GKI Vá lỗi: lấy thêm từ nhánh ổn định 6.12

Nối tiếp `2026-12-22-gki-two-variants-design.md`. Trạng thái: Cam đã đồng ý hướng này (2026-12-23).

## Vì sao

119 bản vá đang có đều lấy từ nhánh Google giữ cho KMI 5 (`android16-6.12-2025-09`). Google chỉ đưa vào đó một
phần: tính tới 2026-12-23 còn 2.370 CVE sửa từ 6.12.31 trở đi nằm trong code có trong Image mà ROM, bộ patch và
nhánh Google đều chưa có. Đa số không chạm tới được trên máy này, nhưng có những lỗi app thường cũng làm treo máy được.

## Mục tiêu

- Vá những lỗi app chạm tới được mà không cần root, và những lỗi gây treo máy hoặc mất dữ liệu.
- Kernel vẫn là kernel của ROM: `uname -r`, config, `vmlinux.symvers` không đổi, module của máy nạp như cũ.
- Lỗi mới trên nhánh ổn định được báo mỗi ngày, nhưng chỉ ở các khu vực đã lọc.

## Không làm

- Không nhập nguyên 6.12.x: đổi phiên bản và CRC của module.
- Không giữ bản 1.2.8 chính thức lại để chờ; đợt này vào một bản beta sau.
- Không đổi bản Thường.

## Các cách đã cân nhắc

| Cách | Được | Mất |
|---|---|---|
| Chỉ theo nhánh Google | Ít việc, Google đã thử | Thiếu các lỗi app kích được (danh sách ở dưới) |
| Nhập cả nhánh 6.12.x | Đủ hết | Đổi CRC, module của ROM không nạp; hàng nghìn commit không đọc xuể |
| **Chọn từng bản vá từ nhánh ổn định** (đã chọn) | Vá đúng chỗ app chạm tới, vẫn giữ KMI | Phải đọc tay và theo dõi các bản sửa tiếp |

## Thiết kế

- `gki/y700g5-088/fixes/0120-0171`: 52 bản vá (48 bản có trong danh sách chọn, 4 bản sửa tiếp không có số CVE), mỗi bản ghi hash trên `linux-6.12.y`. Danh sách, bản nào phải sửa tay,
  bản nào phải đi cùng nhau, bản nào đã đọc mà bỏ: `NOTES.md`.
- `gki/check_fixes.py` có thêm danh sách thứ ba: CVE công bố sau commit của `vulns.git` ghi trong `NOTES.md`, chỉ nhánh ổn
  định đã sửa, thuộc khu vực app chạm tới. Đọc xong thì ghi commit mới vào `NOTES.md`. Trên dữ liệu thật: khoảng 5 đến 15
  mục mỗi bản 6.12.x; nếu có sẵn lúc chọn thì bộ lọc báo 46 trong 47 CVE của đợt này.
- Danh sách thứ tư của `check_fixes.py`: commit trên nhánh ổn định có dòng `Fixes:` hoặc revert một bản vá trong bộ, kể cả
  không có CVE. Lần dò đầu (6.12.31 đến 6.12.123) ra 6 commit, lấy 4; 3 trong số đó sửa bản vá đã phát hành từ beta.3.

## Kiểm chứng

1. Bộ patch áp lên đúng kernel gốc và ra đúng cây nguồn đã thử.
2. Máy ảo debug (KASAN, lockdep, kmemleak): kselftest, LTP, HID, so với kernel ROM và bản 119 bản vá.
3. Năm chương trình tái hiện lỗi, chạy trên kernel ROM và kernel mới.
4. Build arm64: phiên bản, config, `vmlinux.symvers` trùng ROM; `scripts/qemu_gki_stress.sh`.
5. Tablet: `fastboot boot` trước, rồi mới cài.

Kết quả ghi trong `NOTES.md`.
