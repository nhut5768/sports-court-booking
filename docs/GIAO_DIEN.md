# Giao diện dựa trên template

Hai lớp theme nạp sau cùng trong `fragments :: head`. HTML và chức năng giữ nguyên; chỉ thêm thanh trên cùng (`.sn-topbar`) và dòng ghi công ở footer.

| Khu vực | File | Template gốc | Giấy phép / nghĩa vụ |
|---|---|---|---|
| Trang khách (không có `.workspace-nav`) | `static/css/theme-fitness.css` | [Fitness](https://themewagon.com/themes/fitness-template/) – Designed by HTML Codex, Distributed by ThemeWagon | Miễn phí **khi giữ link ghi công tác giả** ở footer ("Designed By HTML Codex"). Muốn bỏ phải mua Credit Removal License tại htmlcodex.com. |
| Không gian chủ sân / admin (có `.workspace-nav`) | `static/css/theme-sneat.css` | [Sneat free](https://github.com/themeselection/sneat-bootstrap-html-admin-template-free) – ThemeSelection | MIT. Không chép mã nguồn Sneat, chỉ tái tạo phong cách; footer vẫn ghi nguồn theo đề nghị của tác giả. |
| Font | `static/css/fonts.css`, `static/fonts/` | Barlow Condensed, Roboto, Public Sans (tự host) | OFL 1.1 / Apache 2.0 – xem `static/fonts/LICENSES.md` |

## Đổi màu
- Trang khách: biến `--fx-*` đầu `theme-fitness.css`. Màu gốc của Fitness: `--fx-primary:#C80036`, `--fx-dark:#0C1844`.
- Quản lý: `--sn-primary` và `--sn-primary-rgb` đầu `theme-sneat.css`. Màu gốc Sneat: `#696cff` (105,108,255).

## Ghi chú
- Font tiêu đề của Fitness (Teko) không có dấu tiếng Việt nên thay bằng Barlow Condensed.
- Nút nghiêng dùng `clip-path`; khi focus bàn phím thì bỏ nghiêng để viền focus không bị cắt.
- Ảnh nền hero dùng `images/editorial/hero.jpg` khi sân nổi bật chưa có ảnh.
