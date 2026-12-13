# Giao diện Sân Nhà (skin "premium")

Lớp giao diện cuối cùng nằm trong `static/css/theme-premium.css`, nạp sau các stylesheet chức năng
(`app.css`, `platform.css`, `workspace.css`…) trong `fragments :: head`. HTML và chức năng giữ nguyên.
CSS này do nhóm tự viết cho Sân Nhà, không chép mã của template bên thứ ba, nên footer không cần dòng ghi công template.

| Khu vực | Phạm vi CSS | Phong cách |
|---|---|---|
| Trang khách (không có `.workspace-nav`) | `body.sn-app:not(:has(.workspace-nav))` | Sáng, thoáng; header trắng mờ dính trên cùng; hero ảnh lớn bo góc với ô tìm kiếm nổi; thẻ sân bo tròn, bóng mềm; lưới môn thể thao dạng bento; footer xanh đậm |
| Chủ sân / admin (có `.workspace-nav`) | `body.sn-app:has(.workspace-nav)` | Sidebar tối (xanh rêu đậm), mục đang chọn viền chanh; thanh trên nổi bo góc; thẻ KPI có ô biểu tượng màu; bảng gọn, tiêu đề cột in hoa nhỏ |
| Font | `static/css/fonts.css`, `static/fonts/` | Public Sans (tự host, OFL 1.1 – xem `static/fonts/LICENSES.md`) |

## Đổi màu
Chỉ sửa biến `--pm-*` trong `:root` đầu `theme-premium.css`:
`--pm-primary` (xanh thương hiệu, kèm `--pm-primary-rgb`), `--pm-deep` / `--pm-deep-2` (nền tối), `--pm-accent` (chanh).

## Logo
- Biểu tượng: một nét mái nhà trắng che quả bóng màu chanh ("bóng về nhà"), có vạch sân bên dưới, trên ô nền xanh đậm (`#14523c` → `#061b14`) có vệt sáng nhẹ phía trên. Ít nét, đậm, nên vẫn rõ ở 16px. Tự vẽ.
- Web: `fragments :: logo` (header, footer, sidebar quản lý), `images/logo.svg` và `images/icon-96.png` cho tab trình duyệt, `images/social/sannha-share.jpg` khi chia sẻ link.
- App Android: `mobile/assets/icon*.png` → `dart run flutter_launcher_icons` (trong `mobile/`) sinh icon thích ứng (nền xanh đậm, hình nằm trong vùng an toàn) và icon Windows.

## Hiệu ứng
- `static/css/motion.css` + `static/vendor/san-nha-motion.js`: nút lên đầu trang, bóng header khi cuộn, số liệu KPI đếm lên.
- Hero trang chủ: ảnh sân nổi bật trôi chậm; 4 ảnh môn thể thao (`images/hero/`) thay nhau hiện mờ dần với hiệu ứng thu phóng (8 giây mỗi ảnh). Chip "x sân đang nhận đặt" có chấm nhấp nháy.
- Theo mùa: `static/vendor/san-nha-season.js`. Tuyết tháng 12, hoa Tết, cánh hoa xuân, nắng hè, mưa, lá thu theo ngày ở Việt Nam. Có nút bật/tắt (nhớ trong trình duyệt); xem thử bằng `?mua=tuyet|tet|xuan|nang|mua|thu|tat`.
- Đèn bàn ở trang Đăng nhập, Đăng ký khách hàng và Đăng ký chủ sân: `static/css/lamp.css` + `static/vendor/san-nha-lamp.js`, gắn trong 3 template đó. Ảnh sân của từng trang làm nền cả trang, form thành thẻ tối, đèn nhỏ ở góc trên bên phải thẻ chiếu xuống form. Kéo dây hoặc bấm dây (bàn phím: Enter/Space) để bật/tắt; đèn tự bật sau khoảng 1 giây và khi bấm vào ô nhập. Mọi luật CSS nằm dưới `body.sn-lamp` do script thêm, nên tắt JavaScript thì trang giữ giao diện cũ.
- Không ẩn nội dung chờ hiệu ứng cuộn. Tắt hết khi người dùng chọn giảm chuyển động.
- `node scripts/ui-smoke.mjs` kiểm tra không có nội dung trong `main` bị để trong suốt (trừ lớp trang trí `aria-hidden`) và lớp hiệu ứng mùa không chặn bấm.

## Đồng bộ web và app
- App Flutter (`mobile/`) dùng cùng bảng màu: `SnColors` trong `mobile/lib/app_config.dart` khớp các biến `--pm-*`.
- Màn hình chờ của app dùng nền xanh đậm và logo mới; thanh trạng thái trắng như header web.

## Ảnh
- Hero dùng ảnh bìa sân nổi bật; khi chưa có thì dùng `images/editorial/hero.jpg`.
- Khối "Dành cho chủ sân" dùng `images/editorial/football.jpg`. Nguồn ảnh: `images/editorial/SOURCES.md`.
- Ảnh luân phiên ở hero và nền trang /app: `images/hero/` (xem `images/hero/SOURCES.md`).
