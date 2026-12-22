# Hai bản GKI song song: bản thường và bản vá

Nối tiếp `2026-12-17-gki-y700-design.md`, `2026-12-17-gki-manager-install-design.md` và
`2026-12-18-gki-install-options-design.md`. Trạng thái: chờ Cam duyệt (2026-12-22).

## Vì sao

GKI hiện tại giữ nguyên kernel gốc của ROM, tức là giữ cả lỗi bảo mật đã biết từ sau tháng 8/2025. Google vẫn
vá đúng dòng kernel này (`android16-6.12-2025-09`, KMI 5) nhưng ROM không nhận được. Cam muốn một bản GKI đã vá,
đứng cạnh bản thường chứ không thay nó. Ưu tiên của Cam là **ổn định**, không phải thêm FPS.

Bản vá đã build và chạy được trên TB323FU (ROM 088): 109 bản vá, 95 file.

| Nhóm | Số bản vá | Nội dung |
|---|---|---|
| Bảo mật | 87 | Có CVE-2026-53362, -52910, -46300 (đang bị khai thác thật) |
| Chống khựng | 22 | Binder (9), `MADV_DONTNEED` dùng khóa nhỏ (5), `pgsize_migration` bắt buộc đi kèm (8) |

Số đo trên máy: luồng chính chờ `mmap` khi 6 luồng trả từng 4 MiB, p99 từ ~0,67 ms còn ~0,02 ms. Mở app và cuộn
không đổi. Chưa đo trong game thật và chưa chạy dài ngày.

## Mục tiêu

- Mỗi bản phát hành có đủ hai kernel cho Y700 Gen5 (ROM 088 và 043), build từ cùng một commit.
- Người dùng chọn bản trên trang Install, đổi qua lại được, luôn biết máy đang chạy bản nào.
- **Không bao giờ tự đổi bản**: máy chạy bản nào thì chỉ được mời cập nhật bản đó.
- App cũ không thấy bản vá, nên không cài nhầm được.

## Không làm

- Y900 (6.6): để sau, thiết kế không chặn đường.
- SUSFS, tự cứu khi không lên máy, tăng xung, đổi config kernel.
- Bản vá trong `cam patch.exe`: công cụ này vẫn chỉ ghép bản thường.
- Tách riêng "bảo mật" và "chống khựng". Hai bản là đủ, ba bản thì số ca phải thử tăng thêm một nửa.

Coi là thất bại nếu: máy đang chạy bản thường bị chuyển sang bản vá (hoặc ngược lại) mà người dùng không chọn; app
báo sai bản đang chạy; bản vá đổi `uname -r`, `/proc/version`, config hoặc CRC so với ROM.

## Hướng đã cân nhắc

**Phân biệt hai bản**

| Hướng | Được / mất |
|---|---|
| **Cùng target, tên file khác, kernel tự khai bản (chọn)** | Dùng lại hết phần nhận ROM, boot gốc, gỡ LKM. Phải sửa camd và Manager |
| Target mới `y700g5-088-fixed` | Ít sửa build. Nhưng app cũ đọc được tên `gki-*`, thấy hai kernel cùng hợp máy và lấy cái đứng trước: cài nhầm. Phải chép đôi công thức `init_boot` |
| Chỉ ghi bản nào trong `gki_installed.json` | Dễ nhất. Sai khi kernel được nạp bằng `fastboot boot` / `fastboot flash` |

**Chỗ để bản vá**

| Hướng | Được / mất |
|---|---|
| **File `.patch` trong repo (chọn)** | ~510 KB. Build không cần tải thêm, xem được từng bản, giữ tên tác giả và mã commit gốc của Google |
| Cherry-pick lúc build | Repo nhẹ, nhưng phải tải lịch sử kernel mỗi lần build và chỗ đã sửa tay không có nơi ghi |
| Fork riêng kernel | Thêm một repo phải giữ, lệch với cách ghim manifest hiện nay |

## Thiết kế

### 1. Tên gọi

- Trên app: **Thường** và **Vá lỗi**. Trong code và JSON: `standard` và `fixed`.
- File phát hành: bản thường giữ `gki-<target>-<version>.*`; bản vá là `gkifix-<target>-<version>.Image.xz` + `.json`.
  App cũ và `cam patch.exe` chỉ nhận `^gki-` nên bỏ qua `gkifix-`.

### 2. Kernel tự khai mình là bản nào

`KSU_IOCTL_GET_SOURCE_ID` trả chuỗi tối đa 47 ký tự, hiện dùng 40 (mã nguồn `kernel/` + `uapi/`).

- Bản thường: `<40 hex>`, như cũ.
- Bản vá: `<40 hex>+<6 hex>`; 6 hex là 6 ký tự đầu của mã băm thư mục bản vá.

Có dấu `+` là bản vá. Bộ bản vá đổi thì chuỗi đổi, nên Trang chủ mời cập nhật bằng đúng phép so `source_id` đang có.
Không đổi uapi, không đổi `kernel/`: `build.sh` ghi giá trị vào `gki_version.mk`. App thường không gọi được
supercall nên không nhìn thấy dấu này.

### 3. Bản vá và build (`gki/`)

- `gki/y700g5-088/fixes/`: `0001-*.patch` ... theo thứ tự, mỗi file có dòng `(cherry picked from commit ...)`;
  `NOTES.md` ghi chỗ sửa tay và bản đã xem rồi bỏ, kèm lý do. `.gitattributes`: `*.patch -text`, vì Windows
  đổi xuống dòng là vá hỏng.
- `targets.json`: target có bản vá thêm `"fixes": {"dir": "gki/y700g5-088/fixes", "beta": true}`. ROM 043 đi theo
  088 qua `same_kernel_as` như bản thường.
- `build.sh <target> --fixed`: áp bản vá vào cây đã ghim, giấu khỏi git bằng `--assume-unchanged` để chuỗi phiên bản
  không có `-dirty`, rồi build. **Ba phép kiểm hiện có giữ nguyên**: `/proc/version`, config, `vmlinux.symvers`. Không
  khớp là dừng.
- JSON phát hành của bản vá thêm `"variant": "fixed"`, `"beta": <bool>`, và `source_id` có đuôi. JSON của bản thường
  không đổi. JSON của ảnh đóng sẵn (`cam-gki-*.img.json`, bản vá là `cam-gkifix-*.img`) thêm `variant` và `source_id`.

### 4. camd (`gki.rs`)

- Đọc `variant` (thiếu = `standard`), ghi vào `gki_installed.json` và `gki_pending.json`.
- `gki status` thêm `"variant"`, lấy từ **kernel đang chạy** (có `+` hay không), không lấy từ file.
- Kiểm tra sau khởi động so thêm `source_id`. Hiện chỉ so số bản, mà hai bản cùng số: đổi bản mà máy vẫn chạy kernel
  cũ thì sẽ bị báo nhầm là thành công. File pending cũ không có `source_id` thì bỏ qua phép so này.
- `gki flash` đang ghi `source_id` của kernel đang chạy vào `gki_installed.json`; sửa thành của ảnh được ghi, khi JSON
  có khai.
- `gki patch`: tên file bản vá là `boot-cam-gkifix-<version>.img`.
- Không đổi: bản sao boot gốc, `restore`, `remove-lkm`, nhận ROM theo kernel gốc. Đổi bản luôn ghép từ boot gốc.

### 5. Manager

Trang Install, bên GKI, có thêm thẻ chọn bản phía trên ba mục cài. Thẻ chỉ hiện khi có bản vá cho máy này.

```
 ┌ Kiểu root ──────────────────────────┐
 │ LKM                     Chưa cài    │
 │ GKI            33430 · Vá lỗi       │
 │ Đang chạy      GKI 33430            │
 │        [  LKM  |  GKI  ]            │
 └─────────────────────────────────────┘
 ┌ Bản GKI ────────────────────────────┐
 │        [ Thường | Vá lỗi ]          │
 │ Kernel của ROM, thêm bản vá bảo mật │
 │ và chống khựng của Google.          │
 └─────────────────────────────────────┘
   ○ Chọn và vá file
   ○ Tải xuống và vá file
   ● Cài trực tiếp
     Đổi từ bản Thường sang bản Vá lỗi 33430
```

- Mở sẵn bản đang chạy; máy đang LKM thì mở "Thường".
- Lựa chọn áp dụng cho cả ba mục. Đổi bản dùng `GkiAction.Switch` với câu riêng, dù số bản lớn, nhỏ hay bằng nhau.
- `lookupGki` nhận thêm bản cần tìm và chỉ xét kernel của bản đó. Không có thì nói lý do (thêm một lý do: "Chưa có bản
  vá lỗi cho phiên bản app này"), **không lấy bản kia thế vào**.
- Trang chủ: thẻ cập nhật chỉ tìm bản đang chạy.
- Bản vá còn `beta: true` thì nút chọn chỉ hiện khi bật "Nhận bản thử nghiệm". Máy đang chạy bản vá luôn thấy nút và
  luôn được cập nhật, kể cả khi tắt mục đó.

### 6. CI, phát hành, feed

- `build-gki.yml`: thêm một job cho mỗi target có `fixes`, chạy song song. Job 088 hiện mất 27-28 phút, nên thời gian
  phát hành gần như không đổi; tốn thêm khoảng 28 phút máy CI mỗi lần.
- Job bản vá hỏng thì dừng phát hành, như job bản thường. Thiếu một nửa mà vẫn ra bản thì người dùng bản vá kẹt ở bản
  cũ mà không ai biết.
- `release.yml` gom cả `gkifix-*`. `build-feed.mjs` đang lọc `gki-`, phải thêm `gkifix-`, nếu không app không tải được.
  Mỗi bản phát hành nặng thêm ~22 MB (hai ROM).

### 7. Giữ bản vá đúng và mới

Lần build đầu của nhóm chống khựng thiếu 8 bản đi kèm và gây 48 cảnh báo khóa bộ nhớ trên máy, vì bản vá riêng của
Android không có dòng `Fixes:`. Quy trình phải bắt được loại lỗi này:

- `gki/check_fixes.py` (chạy tay trong WSL): với **mọi file** mà bộ bản vá đụng tới, liệt kê commit trên nhánh Google
  chưa có trong bộ và chưa ghi trong `NOTES.md`. Danh sách trống mới được phát hành bộ mới.
- `scripts/qemu_gki_stress.sh` + `.c`: đưa bài thử đang có vào repo (bộ nhớ, binder, giả trình nạp thư viện). Bài này
  đã bắt được lỗi ở bản build hỏng. Bắt buộc 0 sai và 0 cảnh báo kernel.
- Soát nhánh Google mỗi tháng một lần, hoặc ngay khi có lỗi kernel Android bị khai thác thật.

## Thử nghiệm

- Python: `targets.json` có `fixes` hợp lệ, thứ tự và mã commit gốc của từng bản vá, không file nào có CRLF.
- Rust: JSON cũ không có `variant`; đọc bản từ `source_id`; cùng số bản nhưng khác `source_id` thì kiểm tra sau khởi động
  phải báo lỗi; pending cũ vẫn đọc được.
- Kotlin: app cũ (regex cũ) không thấy `gkifix-`; đang chạy bản nào chỉ được mời bản đó; đổi bản cùng số; cờ `beta`;
  thiếu bản vá thì không rơi về bản thường.
- Máy ảo: bài QEMU trên cả hai kernel.
- Tablet: Thường -> Vá -> Thường -> gỡ GKI, mỗi bước xem `gki status`, `device_smoke.sh`, `dmesg`, quét Duck.

## Lộ trình

1. **Máy của Cam**: đang chạy bản vá từ 2026-12-22 (Cam 33425). Kernel này còn mang `source_id` của bản thường, nên khi
   có bản chính thức phải chọn "Vá lỗi" một lần.
2. **Code**: `gki/` và CI, rồi camd, rồi Manager. Mỗi phần tự chạy được và có test.
3. **Beta**: phát hành với `beta: true` khi máy của Cam qua ít nhất 5 ngày dùng thường ngày, có chơi game và để ngủ
   qua đêm, không tự khởi động lại, không cảnh báo mới trong `dmesg` và pstore.
4. **Mọi khách**: Cam quyết định, đổi `beta` thành `false` trong bản phát hành kế tiếp. Mặc định vẫn là "Thường".

## Giới hạn đã biết

- Chỉ sửa được code nằm trong `boot`. Lỗi trong Bluetooth, NFC, TLS, TIPC (module ở phân vùng khác) vẫn còn.
- Khoảng 950 bản sửa CVE khác chỉ có ở nhánh mới hơn, chưa đưa vào. Không được quảng cáo là "đã vá hết".
- App cũ hơn bản có tính năng này sẽ mời bản thường cho máy đang chạy bản vá. Chỉ xảy ra khi hạ cấp app.

## Để người làm quyết

Tên hàm và kiểu dữ liệu, câu chữ cuối cùng và bản dịch, cách chia commit.
