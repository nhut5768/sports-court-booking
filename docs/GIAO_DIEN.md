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

## Hiệu ứng
- `static/css/motion.css` + `static/vendor/san-nha-motion.js`: nút lên đầu trang, bóng header khi cuộn, số liệu KPI đếm lên.
- Không ẩn nội dung chờ hiệu ứng cuộn, không hiệu ứng thời tiết; tắt hết khi người dùng chọn giảm chuyển động.
- `node scripts/ui-smoke.mjs` kiểm tra không có phần tử nào trong `main` bị để trong suốt.

## Ảnh
- Hero dùng ảnh bìa sân nổi bật; khi chưa có thì dùng `images/editorial/hero.jpg`.
- Khối "Dành cho chủ sân" dùng `images/editorial/football.jpg`. Nguồn ảnh: `images/editorial/SOURCES.md`.
