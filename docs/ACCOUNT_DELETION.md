# Xóa vĩnh viễn CUSTOMER/OWNER

ADMIN mở `/admin/accounts/{id}` để xem số lượng dữ liệu bị mất, cảnh báo ảnh hưởng lịch sử/đối soát của các bên và nhập chính xác email hiện tại. POST giữ CSRF. Service kiểm tra ADMIN đang hoạt động, cấm xóa ADMIN/chính mình. Tài khoản đang hoạt động và tài khoản đã xóa mềm đều dùng cùng quy trình. Không tự thanh lọc tài khoản cũ.

Preview được lưu trong phiên admin; khi xác nhận, service khóa dữ liệu và so lại số lượng. Nếu thay đổi phải tải lại trang. Số liệu bao gồm các hàng liên quan của bên còn lại.

## Tái hiện lỗi giữ email/điện thoại

Xóa mềm chỉ đặt `deleted_at`, khóa tài khoản và thu hồi phiên; hàng `accounts` vẫn tồn tại nên UNIQUE email/điện thoại và kiểm tra trùng khi đăng ký tiếp tục chặn. Không bỏ kiểm tra trùng hoặc tái sử dụng hàng cũ. ADMIN xác nhận xóa vĩnh viễn qua GET `/admin/accounts/{id}` rồi POST `/admin/accounts/{id}/delete`; quy trình này cũng áp dụng cho tài khoản đã xóa mềm trước đây, sau khi kiểm tra nghĩa vụ.

`AccountDeletionIntegrationTest.adminFormDeletionReleasesIdentityAndOwnerSignupStartsFresh` tái hiện cả hai trạng thái, gửi xác nhận qua controller thật rồi đăng ký OWNER bằng cùng email (khác hoa/thường) và số điện thoại. Kiểm tra ID mới, OTP mới, xét duyệt PENDING, không còn thông tin người duyệt/sân cũ và không cho client tự cấp ADMIN hay trạng thái xác thực. Đăng ký email khác nhưng trùng điện thoại vẫn bị chặn. `AccountDeletionMigrationTest` kiểm tra migration giữ nguyên dữ liệu, không tự thanh lọc tài khoản.

## Quan hệ đã rà soát

- `accounts`: hồ sơ, mật khẩu, email/điện thoại, Google subject, ngân hàng/QR, bằng chứng OTP, điều khoản, duyệt chủ sân và trạng thái phí nằm trong hàng tài khoản.
- `email_otp.account_id`; `otp_rate` là bucket dùng chung không giữ danh tính, nên giữ nguyên.
- `venues.owner_id`; `courts.owner_id/venue_id`; `price_rules`, `blocked_slots`, `court_images` theo sân. Địa điểm chứa sân thuộc chủ khác bị chặn để sửa quan hệ, không xóa sân của họ.
- `bookings.customer_id/court_id`: thông tin thanh toán/cọc nằm trong đơn. `notifications`, `reviews` tham chiếu đơn, tài khoản/sân.
- `fee_charges.owner_id/confirmed_by`; `fee_charge_items.charge_id/booking_id/court_id` (hai cột sau là quan hệ logic, không có FK); `fee_events.charge_id/actor_id`. Xóa chi tiết theo đơn dù khoản phí tổng hợp thuộc chủ khác; không tự đổi số tiền đã đối soát của họ. Cảnh báo mất lịch sử trước xác nhận.
- `court_conversations.customer_id/owner_id/court_id`; `court_chat_messages.conversation_id/sender_id`, reply AI trong hội thoại. Xóa hội thoại liên quan và tin nhắn trước tài khoản/sân.
- `admin_audit.actor_id/target_id`: xóa nhật ký cũ liên quan, ghi một sự kiện mới chỉ giữ admin thực hiện, thời gian, hành động và mô tả cố định; `target_id=NULL`, không giữ ID/email/điện thoại/tên/lý do tự do của người bị xóa.
- `stored_uploads.object_key`: BLOB không có FK. File riêng ở `courts/{id}/...` và `payment-qr/{id}/...` được đưa vào queue; không đụng tài nguyên static/file dùng chung.
- Không có bảng yêu thích trong schema hiện hành. Bảng token reset cũ đã bỏ ở V9. OAuth client và phiên nằm trong session; thu hồi sau commit, đóng SSE, kiểm tra ID mỗi request. Authentication mang ID bất biến để chống nhận nhầm tài khoản mới cùng email.

## Nghĩa vụ và giao dịch

Khóa `admin_control`, tài khoản đích và các sân sở hữu/có đơn của khách theo thứ tự ID. Cùng khóa tài khoản/sân được dùng bởi đăng nhập Google, OTP, chỉnh hồ sơ, đặt sân và thay đổi đơn. READ_COMMITTED kiểm tra lại trạng thái sau khóa. Giữ bật FK; lỗi khiến toàn bộ xóa rollback.

Chặn đơn ngoài COMPLETED/CANCELLED; phí chưa xử lý; đơn hoàn tất có doanh thu chưa chốt phí (kể cả khách của chủ khác); cọc đơn đã hủy chưa xác nhận xử lý/mất cọc. Không giả lập thanh toán/hoàn tiền. Schema chưa có bằng chứng hoàn cọc riêng nên các đơn cần hoàn cọc tiếp tục bị chặn.

Migration V24 chỉ cho phép audit target NULL và tạo queue, không xóa dữ liệu hiện có. Xóa hàng con theo thứ tự phụ thuộc, cuối cùng xóa tài khoản. Email/điện thoại/Google subject được giải phóng; ID mới do auto-increment cấp. Đăng ký lại qua OTP, điều khoản hiện hành khi đăng ký OWNER, duyệt PENDING và phí theo cấu hình, không kế thừa sân/quyền/bằng chứng xác thực.

Queue file ghi cùng transaction. Worker chỉ nhìn thấy queue đã commit; lỗi giữ job để thử lại. Rollback không dọn file. File còn tham chiếu được giữ. Kiểm thử dùng H2 và thư mục tạm, không tự chọn tài khoản production để xóa.

## Backup và triển khai

Chỉ triển khai sau Maven `clean verify` và `git diff --check` đạt; đối chiếu source kiểm thử với source đóng gói. Backup trực tuyến database trước khi app mới chạy Flyway V24. Giữ nguyên dataset/cấu hình/volumes; không nhập đè database local, không commit/push.

**Bản backup trước xóa vẫn chứa dữ liệu tại thời điểm sao lưu. Xóa trên database đang hoạt động không đồng nghĩa đã xóa khỏi mọi bản backup.** Backup cần bảo vệ và chính sách lưu giữ riêng; chức năng này không sửa/xóa backup cũ.
