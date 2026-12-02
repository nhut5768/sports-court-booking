# Địa điểm, sân con và nhóm giờ — nghiệm thu local

## Dữ liệu và quyền

- `Venue` là địa điểm chung của một chủ sân tại một địa chỉ; `Court` tiếp tục là sân con có ID, giá, ảnh, giờ hoạt động, lịch khóa và lịch đặt riêng. Giữ nguyên liên kết đơn, đánh giá, tin nhắn, ảnh và căn cứ chiết khấu cũ.
- Migration mới **V21** tạo một địa điểm cho mỗi sân cũ và gắn sân cũ làm sân con mặc định. Không gộp các địa điểm chỉ vì địa chỉ giống nhau. Không sửa V1–V20. V21 chỉ đổi hạn của đơn PENDING_DEPOSIT chưa báo cọc thành thời điểm tạo + 10 phút; đơn DEPOSIT_SENT/CONFIRMED giữ nguyên.
- Chủ sân có thể tạo địa điểm với 1–100 sân con trong một lần, thêm sân vào địa điểm có sẵn, sửa tên/ảnh/giá/tạm ngưng từng sân. Sửa thông tin địa điểm đồng bộ địa chỉ/khu vực của các sân con, không thay số tiền trong đơn cũ. Không chuyển sân có lịch sử sang địa điểm khác.
- Quyền OTP, điều khoản, duyệt hồ sơ và phí mở tài khoản tiếp tục được kiểm tra trước khu vực quản lý. Service kiểm tra sở hữu sân/địa điểm. POST có CSRF.

## Đặt nhiều giờ và thanh toán

- Trang tìm kiếm gộp theo địa điểm; bộ lọc ngày chỉ trả địa điểm có ít nhất một sân con còn giờ trống. Giá đại diện là giá thấp nhất trong các sân phù hợp bộ lọc. Đánh giá tổng hợp từ đánh giá thật của các sân con.
- Trang chi tiết có nhóm mỗi 5 sân theo thứ tự dữ liệu, ảnh thật hoặc trạng thái chưa có ảnh, viền/dấu tích cho sân đang chọn. Trạng thái ngày dựa vào số giờ trống, không dựa vào một đơn duy nhất. Desktop danh sách sân bên trái/lịch bên phải; mobile một cột.
- Chọn nhiều giờ trong cùng sân/ngày, xem từng giá rồi xác nhận một lần. Server tự tính giá/cọc theo từng giờ; không nhận tổng tiền từ client. Tiền cọc mỗi giờ theo quy tắc cũ (50%, làm tròn lên nghìn, tối đa giá giờ); tiền cọc nhóm là tổng các khoản đó.
- Tạo nhóm trong một transaction READ_COMMITTED, khóa sân con, kiểm tra mọi giờ và unique active slot key tại database. Một giờ xung đột làm rollback cả nhóm. Hai sân con có thể đặt cùng giờ.
- Mã yêu cầu gắn khách hàng được lưu duy nhất trên dòng đầu tiên; gửi lại cùng sân/ngày/giờ trả lại nhóm cũ, không tạo thêm hoặc gia hạn. Thay nội dung nhưng dùng lại mã bị từ chối. Đơn một giờ và đơn cũ vẫn hoạt động.
- Mỗi giờ vẫn là một Booking để thống kê/chiết khấu chính xác. Cả nhóm dùng chung nội dung chuyển khoản và QR điền tổng cọc. Commit, báo cọc, xác nhận/từ chối cọc, hủy và hoàn tất xử lý cả nhóm trong một transaction. Chỉ hoàn tất khi mọi giờ đã kết thúc.
- Hạn giữ chỗ mới chung là **10 phút từ thời điểm tạo server**. Reload không thay hạn. Đếm ngược dùng mốc server, không dựa đồng hồ máy khách. Tác vụ nền mỗi 5 giây giải phóng lịch; yêu cầu đặt mới cũng dọn nhóm quá hạn ngay dưới khóa sân. Sau hạn, server từ chối báo cọc dù tác vụ nền chưa chạy.
- Báo cọc và hết hạn cùng khóa sân và đọc lại Booking để không ghi đè trạng thái cũ. Nhóm đã báo cọc không tự hết hạn. Theo hành vi cũ, chủ sân chủ động báo chưa nhận được cọc cho thêm một hạn 10 phút chung để kiểm tra lại; tải lại trang không cấp thêm thời gian.

## Dashboard

`/owner`: chọn địa điểm, sân con, khoảng ngày và trạng thái; danh sách đơn và báo cáo cùng phạm vi. Hiển thị riêng số lượt đặt/nhóm và số khung giờ. Tiền thuê hoàn tất, cọc giữ lại khi khách hủy và cọc đang giữ tách riêng; cọc đã nằm trong tiền thuê hoàn tất nên không cộng lần hai. Các phí/chiết khấu hệ thống vẫn ở `/owner/fees`, không cộng thành doanh thu đặt sân.

## Cách thử

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-local.ps1 -Restart
```

Launcher dùng DPAPI hiện có, kiểm tra MySQL local và backup trước migration còn thiếu. Không dùng `-SkipBuild` sau khi đổi source.

1. Chủ sân đủ điều kiện → Thêm sân mới → nhập tên địa điểm, số sân thực tế (ví dụ 20), tên sân đầu, giá, giờ và ảnh. Sau lưu sửa từng sân để đặt tên/giá/ảnh riêng; thử tạm ngưng một sân và khóa riêng một giờ.
2. Khách → tìm địa điểm → chọn ngày, nhóm Sân 1–5 / 6–10… → chọn sân con, 2–3 giờ → xác nhận. Kiểm tra từng giờ, tổng/cọc, nội dung và QR nhóm. Reload chi tiết: hạn giữ nguyên.
3. Báo cọc trong 10 phút → chủ sân xem một dòng bất kỳ của nhóm, kiểm tra tổng cọc và xác nhận. Kiểm tra mọi giờ chuyển trạng thái cùng nhau. Không báo cọc: sau hạn + tối đa một chu kỳ nền, lịch được trả lại.
4. Thử hai trình duyệt đặt giờ trùng cùng sân: chỉ một nhóm thành công; nhóm thua không có giờ được tạo riêng lẻ. Cùng giờ khác sân đặt được.
5. Chủ sân lọc địa điểm/sân/ngày/trạng thái, đối chiếu nhóm và khung giờ, cọc và doanh thu. Chiết khấu tháng tiếp tục dựa trên từng Booking COMPLETED.

## Kiểm tra tự động và trình duyệt

- `MultiCourtIntegrationTest`: nhóm nhiều giờ, giá/cọc, retry, validation, quyền/CSRF/OTP, 20 sân/phân nhóm, độc lập sân/khóa/giá, transaction rollback, đồng thời đặt/expiry, trạng thái nhóm và dashboard.
- `VenueMigrationTest`: chạy SQL V21 trên H2 MySQL mode với dữ liệu cũ, giữ ID/liên kết và đơn đã báo/xác nhận cọc.
- Kiểm thử nghiệp vụ cũ giữ nguyên, chỉ cập nhật thời hạn 10 phút và dọn fixture Venue.
- `scripts/check-multicourt-local.ps1 -Phase Before|After`: đối chiếu số dòng, tổng ID/tiền Booking và mapping Venue trên database local bằng cấu hình DPAPI; không in credential.
- `scripts/smoke-multicourt-browser.mjs`: Chrome headless qua CDP/Node có sẵn, chỉ chạy trên **H2 demo cô lập cổng 8083**, không tạo dữ liệu thử trên MySQL. Tạo 20 sân, kiểm tra desktop/mobile, đặt 2 giờ và reload hạn. Ảnh lưu riêng trong `.local/multicourt-browser`.

Ảnh mẫu người dùng chưa xuất hiện trong ngữ cảnh công cụ; bố cục thực hiện theo mô tả yêu cầu. Không giả lập ảnh hoặc đánh giá.

## Kết quả phiên triển khai

- `Maven clean verify`: **BUILD SUCCESS, 271 tests, 0 failures, 0 errors, 0 skipped**. Bao gồm 18 bài MultiCourtIntegrationTest và một bài migration V21. Kiểm thử tranh chấp và thời hạn sử dụng H2/Clock điều khiển, không đợi 10 phút thật hoặc chuyển tiền thật.
- `git diff --check` đạt. Đối chiếu V18/V19/V20 với bản đã kiểm thử ở phiên thu phí: không thay đổi.
- Đã chạy bản đóng gói cuối qua `scripts/start-local.ps1`, dùng DPAPI đã lưu. Lần khởi động áp dụng V21 có backup trước migration: `.local/backups/sports_court_booking-20261113-185134494.sql` (78.579 byte). MySQL local đã ở V21, kiểm tra Hibernate schema và 21 checksum Flyway thành công.
- Đối chiếu trước/sau giữ nguyên số tài khoản/sân/đơn/khóa/đánh giá/ảnh, tổng ID Booking và tổng tiền Booking. **4 sân cũ, 11 đơn cũ** giữ nguyên; mọi sân cũ có địa điểm cùng chủ sở hữu. Các đơn chưa báo cọc quá hạn được tác vụ nền hủy theo quy tắc mới, không xóa lịch sử.
- HTTP thật trên MySQL local: `/health`, `/`, `/courts/1`, `/login`, `/register/owner` đều 200; tài nguyên CSS/JS mới tải được. Nút Google, redirect tới Google và trạng thái cấu hình Gemini đều có. Không đăng nhập lại Google, gửi OTP hoặc gọi chat Gemini thật trong phiên này.
- Chrome headless trên **H2 demo cô lập** đã tạo 20 sân con, kiểm tra 4 nhóm sân, desktop 1440×1100/mobile 390×844 không tràn ngang; đổi sang ngày khác tự tải lịch và xóa giờ; đổi sân xóa giờ; đặt 2 giờ qua form thật, số tiền/chi tiết nhóm đúng và reload giữ hạn. Không có exception JavaScript. Đã kiểm tra ảnh chụp và sửa xung đột CSS chú thích màu với thư viện Tabler.
- Ảnh kiểm tra nằm trong `.local/multicourt-browser/`, gồm `owner-*`, `children-*`, `schedule-*`, `confirm-mobile`, `group-*`. H2 demo 8083 đã tắt; **MySQL local 8082 vẫn chạy**, health 200. Dữ liệu thử trình duyệt không được ghi vào MySQL.
- Chưa commit, push hoặc triển khai trực tuyến. Không thay credential/OAuth/SMTP/Gemini trong source.

Các file chính: `Venue`, `VenueRepository`, `VenueService`, `VenueController`; `Court`/`CourtForm`; `Booking`/`BookingRepository`/`BookingService`/`BookingController`; `HomeController`, `OwnerController`, `ReviewService`/`ReviewRepository`, `DepositHoldJob`, `AppConstants`; V21; các template chi tiết/xác nhận/đơn/dashboard/form sân; `subcourts.css`, `multi-hours.js`; hai lớp kiểm thử mới và fixture cũ; hai script kiểm tra local/trình duyệt nêu trên. Các thay đổi từ những phiên trước được giữ nguyên.
