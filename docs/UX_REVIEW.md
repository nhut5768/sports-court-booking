# Rà soát UX/UI Sân Nhà

## Phạm vi đã xem trước khi sửa

Chrome thật, desktop 1440 px và mobile 390 px, trên ứng dụng Spring Boot chạy riêng với H2 và dữ liệu test. Đã mở trang chủ/chi tiết khi chưa đăng nhập; đơn đặt, tài khoản và chi tiết sân của CUSTOMER; tổng quan/phí của OWNER; tổng quan, tài khoản, duyệt chủ sân, doanh thu và nhật ký của ADMIN. 24 ảnh gốc và báo cáo đường dẫn nằm ở `target/ux-before/`. Đây là giao diện ứng dụng được render thực, không phải ảnh mockup; dữ liệu trong ảnh là dữ liệu test.

## Vấn đề và cách xử lý

| Vấn đề quan sát | Thay đổi |
|---|---|
| OWNER dồn mọi nghiệp vụ vào một trang dài; banner và chỉnh địa điểm đứng trước việc cần làm | Các màn Tổng quan, Địa điểm & sân con, Lịch đặt, Đơn đặt, Doanh thu; chỉ số và hàng đợi đặt trước nội dung phụ |
| ADMIN dùng chung tổng quan với danh sách tài khoản; menu thiếu cấu hình phí | Tổng quan riêng với truy vấn thật, sidebar 6 mục và lối tắt tới danh sách đã lọc |
| Điều hướng chưa nhận biết mục theo tham số hoặc trang con | Một mục đang mở, ghi `aria-current`, nhận biết lịch/đơn/sân con và các trang chi tiết |
| Mobile có bảng rộng, thao tác nằm ngoài phần nhìn thấy | Bảng quản lý chuyển thành từng thẻ có nhãn; vùng bảng khác cuộn trong khung, hỗ trợ bàn phím |
| Chưa có biểu đồ và đối chiếu phí cạnh doanh thu OWNER | Biểu đồ từ truy vấn tổng hợp, bảng dữ liệu thay thế, phân biệt hoàn tất/cọc đang giữ/cọc giữ lại/phí |
| Trang chủ đặt danh sách sân thật sau nhiều nội dung giới thiệu | Đưa sân đang nhận đặt lên trước mục môn thể thao, thu gọn hero mobile và giữ giá/vị trí/lịch rõ ràng |
| Mất giờ đã chọn khi quay lại hoặc lỗi đặt | Giữ lựa chọn theo sân/ngày; server chỉ render checkbox cho giờ vẫn trống; đổi ngày/sân dùng phạm vi riêng |
| Trạng thái chờ cọc và đã báo chuyển khó phân biệt | Nhãn/giải thích/hành động tiếp theo riêng; nhãn hết hạn cho giữ chỗ đang quá hạn, không đoán lý do hủy lịch sử |
| Từ chối hồ sơ thiếu xác nhận trên trình duyệt; submitter có tên có thể bị mất khi disable | Yêu cầu lý do trước xác nhận; giữ giá trị thao tác trước chống gửi trùng |
| Nhiều banner và hiệu ứng trang trí trong quản lý | Bỏ banner khỏi luồng công việc, bỏ script hiệu ứng nặng, đồng bộ font/khoảng cách/nút/biểu mẫu/empty/error |

## Ranh giới nghiệp vụ

Không đổi cách tính giá, tiền cọc, doanh thu hay phí. Không tự xác nhận giao dịch. Không sửa migration cũ hoặc thêm migration cho đợt UI này; giữ V23. Biểu đồ OWNER chỉ cộng đơn COMPLETED của chính chủ sân theo ngày chơi; cọc đã nằm trong tiền thuê. Cọc giữ lại và cọc đang giữ được giải thích riêng trong bảng doanh thu hiện có. Phí không bị cộng vào tiền thuê. Biểu đồ ADMIN chỉ cộng phí PAID theo kỳ tháng, có bộ lọc thời gian riêng và diễn giải phạm vi.

`WorkspaceService` là lớp chỉ đọc: kiểm tra vai trò bằng dữ liệu đã lưu, ràng buộc chủ sân trong mọi truy vấn OWNER, tổng hợp trên server, giới hạn hàng đợi 5 mục. Không tải toàn bộ lịch sử đặt sân lên trình duyệt để tính chỉ số. Các kiểm tra phân quyền, OTP/Google, AI và xóa mềm tiếp tục dùng cơ chế hiện có.

## Kiểm chứng và ảnh

`WorkspaceIntegrationTest`: dữ liệu hai chủ sân, số tiền phân biệt, lọc sân/ngày/trạng thái, giới hạn phạm vi OWNER, tổng hệ thống ADMIN, từ chối vai trò khác và giữ lựa chọn sau lỗi. Các bộ kiểm thử cũ tiếp tục kiểm tra đặt nhiều giờ, phân quyền, cọc/phí và V23.

`scripts/ux-browser.mjs`: Chrome desktop/mobile, kiểm tra tràn trang/ảnh/JS, menu đang mở, sidebar thu gọn, drawer và Escape, các màn quản lý, chọn nhiều giờ, quay lại, chống gửi trùng, lý do từ chối và xóa mềm tài khoản test. Ảnh sau sửa trong `target/ux-after/`; ảnh chạy trên HTTPS sau triển khai trong `target/ux-public-after/` nếu đã chạy thành công. Mỗi báo cáo ghi rõ URL gốc, trang thực sự đã truy cập, lỗi và từng kiểm tra đã đạt; không suy diễn vai trò/trang chưa mở.

Không sử dụng tài khoản thật để thao tác nghiệm thu. Không nhập dữ liệu local lên production, không commit/push. Triển khai một lần sau khi kiểm thử đạt và backup trực tuyến được xác thực theo `docs/DEPLOY.md`.
