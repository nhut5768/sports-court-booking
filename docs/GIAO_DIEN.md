# Giao diện Sân Nhà (skin "premium")

Lớp giao diện cuối cùng nằm trong `static/css/theme-premium.css`, nạp sau các stylesheet chức năng
(`app.css`, `platform.css`, `workspace.css`…) trong `fragments :: head`. HTML và chức năng giữ nguyên.
CSS này do nhóm tự viết cho Sân Nhà, không chép mã của template bên thứ ba, nên footer không cần dòng ghi công template.

| Khu vực | Phạm vi CSS | Phong cách |
|---|---|---|
| Trang khách (không có `.workspace-nav`) | `body.sn-app:not(:has(.workspace-nav))` | Sáng, thoáng; header trắng mờ dính trên cùng; hero ảnh lớn bo góc với ô tìm kiếm nổi; thẻ sân bo tròn, bóng mềm; lưới môn thể thao dạng bento; footer xanh đậm |
| Chủ sân / admin (có `.workspace-nav`) | `body.sn-app:has(.workspace-nav)` | Sidebar nổi (xem dưới); trên máy tính không có thanh trên; thẻ KPI có ô biểu tượng màu; bảng gọn, tiêu đề cột in hoa nhỏ |
| Font | `static/css/fonts.css`, `static/fonts/` | Public Sans (tự host, OFL 1.1 – xem `static/fonts/LICENSES.md`) |

Các lớp nạp sau `theme-premium.css`, theo thứ tự:
- `sidebar.css`: sidebar chủ sân/admin (`workspace-nav.html`). Khung xanh đậm bo tròn; mục dạng viên; mục đang mở nối liền sang **cột thao tác nhanh** bên phải (cột đứng yên, cuối có tên trang viết dọc); ô **Tìm chức năng** (bỏ dấu, Enter mở mục đầu, Ctrl K); thẻ việc đang chờ; thẻ hồ sơ, nút bánh răng mở Hồ sơ / Đổi mật khẩu / Đăng xuất. Trên máy tính sidebar thay thanh trên; điện thoại vẫn có thanh trên và menu trượt. Cũng chứa menu **Tài khoản** (mọi vai trò) cùng phong cách.
- `surfaces.css` + `surfaces-gloss.css`: hệ nền **trắng bóng 3D** dùng chung mọi trang — nền ngọc trai sáng từ trên xuống; thẻ trắng nổi khối (viền sáng trên, mép dưới dày, bóng nhiều lớp); nút bóng; ô nhập lõm. Muốn nền xanh bạc hà phẳng: bỏ dòng nạp `surfaces-gloss.css` trong `fragments :: head`.
- `layout.css`: thứ tự và mật độ trang — việc chính lên trước: trang chủ (tìm → chọn môn → sân → cách đặt → chủ sân), chi tiết sân (tên + giá + nút đặt/nhắn tin → ảnh → bảng giá, sân con, lưu ý | lịch trống 4 cột), lịch của khách (đơn → thông báo → hướng dẫn), tổng quan chủ sân (việc cần làm → phạm vi → số liệu).
- `theme-dark-auto.css` (sinh tự động, **không sửa tay**): bản tối cùng sắc màu cho **mọi** nền sáng trong CSS của site (nền trắng → kính tối; vàng/xanh/đỏ nhạt → cùng màu trong suốt, chữ sáng cùng tông). Thêm/sửa CSS có nền sáng thì chạy lại `node scripts/gen-dark-theme.mjs`.
- `theme-dark.css` (nạp cuối, thắng file tự sinh): **giao diện tối mặc định**, cùng ngôn ngữ với trang đăng nhập — nền rêu đêm có quầng chanh phía trên, thẻ kính tối viền sáng mảnh, chữ ngà, điểm nhấn chanh; cảnh báo tiền vẫn màu hổ phách. Chỉ tác dụng khi `<html data-theme="dark">`; trang đèn (`sn-lamp`) giữ nguyên. Đổi màu tối ở khối biến `--dk-*` đầu file.

## Cột menu của khách

Khách đã đăng nhập dùng cột menu bên trái giống chủ sân trên các trang của mình: `/bookings`, `/matches`, `/teammates`, `/community`, `/messages`, `/account` (`WebAdvice.CUSTOMER_PATHS`). Trang chủ tìm sân và trang sân giữ giao diện công khai. Khách vãng lai vẫn thấy menu ngang như cũ.

Menu dùng chung `workspace-nav.html` (khối `viewer.role == 'CUSTOMER'`, lớp `is-customer`), gồm các nhóm:

- Đặt sân: Tìm sân, Đơn đặt của tôi, Thông báo (số chưa đọc), Tin nhắn.
- Chơi cùng nhau: Kèo giao lưu, Tin tìm đội & lời mời, Hồ sơ người chơi, Cộng đồng.
- Tài khoản: Hồ sơ & ngân hàng, Đổi mật khẩu.

Thẻ cuối menu báo số thông báo chưa đọc, hoặc mời đặt sân mới. Thanh nhanh bên phải có: Đặt sân mới, Kèo giao lưu, Đơn đặt, nút sáng/tối. Mục đang mở sáng theo đường dẫn khớp dài nhất (`template-navigation.js`). Trên điện thoại, menu mở bằng nút "Menu" như của chủ sân.

## Khung Chat Sân Nhà

`css/chat-pro.css` (nạp sau theme-dark.css):

- Header có avatar logo, chấm trạng thái và dòng "Trợ lý trực tuyến".
- Ba chế độ (Tìm & đặt sân / Nhắn chủ sân / Hội thoại) dạng nút phân đoạn có icon.
- Tin của trợ lý và chủ sân có avatar nhỏ bên trái; tin của bạn là bong bóng xanh bên phải; nhãn người gửi dạng chip.
- Gợi ý hỏi nhanh dưới lời chào (`data-chat-quick`): bấm là gửi như tự gõ.
- Ba chấm nhảy khi đang trả lời.
- Ô soạn tin bo tròn, nút gửi dạng icon.
- Dòng thống kê lượt gọi AI được ẩn khỏi giao diện (vẫn cập nhật trong DOM).

Giao diện tối có màu riêng ở cuối file.

## Sáng / tối
`vendor/san-nha-theme.js` nạp chặn ngay đầu `<head>` nên trang vẽ đúng màu từ khung hình đầu (không nháy trắng). Mặc định **tối**; nút mặt trời/mặt trăng (`[data-theme-toggle]`) ở thanh trên và cột thao tác nhanh của sidebar đổi chế độ, nhớ trong `localStorage` (`sn-theme`) và đồng bộ giữa các tab. Khi đổi, màu mới mở ra thành vòng tròn từ chính nút bấm (View Transitions); trình duyệt cũ hoặc người dùng giảm chuyển động thì đổi ngay.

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

## Trang lỗi và bảo trì
- Trang lỗi 404 / 403 / 500 (`templates/error/*.html`) và trang lỗi chung `templates/error.html` dùng chung cảnh sân đêm `templates/error-scenes.html :: stage(kind)` + `static/css/error-pages.css`. Cảnh theo `kind`:
  - `out` (404): số 0 là quả bóng nảy, lăn ra ngoài sân và bị bắt "OUT!";
  - `lights` (500): hai số 0 là đèn pha chập chờn;
  - `card` (403): giơ thẻ đỏ;
  - `bounce` (mặc định, lỗi 400): một quả bóng nảy.
- `WebErrors` đặt `errorScene` cho trang lỗi chung (`bounce` 400, `out` 404, `card` 403); dòng nhỏ phía trên và tiêu đề đổi theo cảnh. Cảnh chỉ để trang trí (`aria-hidden`). Khi người dùng chọn giảm chuyển động, cảnh đứng yên.
- Lớp của từng cảnh trên khung (`err-out`, `err-lights`, `err-card`, `err-bounce`) không được trùng lớp của phần tử bên trong; vì vậy thẻ đỏ dùng `err-redcard`.
- `static/offline.html`: trang "Sân đang tạm nghỉ" tự chứa CSS, JS và logo, không tải gì từ máy chủ. Trang đếm ngược và gọi `/health` mỗi 10 giây; khi máy chủ chạy lại thì tự tải lại. Nếu chính thiết bị mất mạng, trang báo riêng.
- `static/sw.js` (đăng ký bởi `vendor/san-nha-offline.js`, chỉ trên https/localhost):
  - lưu sẵn `offline.html` vào bộ nhớ của trình duyệt;
  - khi mở trang mà không kết nối được máy chủ (VPS tắt hẳn), trình duyệt hiện trang này.
  - Chỉ có tác dụng với người **đã từng vào** site. Service worker không chặn request không phải điều hướng như API, form POST hay ảnh.
  - Đổi nội dung `offline.html` thì tăng `VERSION` trong `sw.js`.
- App chết nhưng VPS còn chạy: Caddy `handle_errors 502 503 504` trả `deploy/maintenance.html` với mã 503 và `Retry-After: 30`; request API nhận một dòng chữ 503.
  - `deploy/maintenance.html` phải là bản sao y hệt `static/offline.html`; `OfflinePageTest` kiểm tra điều này. Sửa trang thì chép lại: `cp src/main/resources/static/offline.html deploy/maintenance.html`.
  - CD không triển khai `Caddyfile`, `compose.yaml` hay `maintenance.html`; cần chạy phiên VPS thủ công.

## Đồng bộ web và app
- App Flutter (`mobile/`) dùng cùng bảng màu: `SnColors` trong `mobile/lib/app_config.dart` khớp các biến `--pm-*`.
- Màn hình chờ của app dùng nền xanh đậm và logo mới; thanh trạng thái trắng như header web.

## Ảnh
- Hero dùng ảnh bìa sân nổi bật; khi chưa có thì dùng `images/editorial/hero.jpg`.
- Khối "Dành cho chủ sân" dùng `images/editorial/football.jpg`. Nguồn ảnh: `images/editorial/SOURCES.md`.
- Ảnh luân phiên ở hero và nền trang /app: `images/hero/` (xem `images/hero/SOURCES.md`).
