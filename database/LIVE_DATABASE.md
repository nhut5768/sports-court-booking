# Database vận hành sạch

Chạy **scripts/run-live.ps1** để chuẩn bị và chạy sports_court_live trên localhost:8082. Giữ nguyên database sports_court_booking cũ. Lần đầu cần mật khẩu quản trị MySQL để tạo database mới và cấp quyền cho tài khoản ứng dụng đã có. Mật khẩu quản trị nhập ẩn, không lưu. Các lần sau dùng credentials ứng dụng trong Windows Credential Manager.

## Bộ SQL đầy đủ

**sports_court_live.sql** có 14 bảng (13 bảng nghiệp vụ/hệ thống và bảng lịch sử Flyway), khóa ngoại và chỉ mục hiện tại. Chỉ có dữ liệu kỹ thuật: lịch sử migration V1–V15 với checksum tương ứng mã nguồn, và một dòng khóa quản trị admin_control. Không chứa tài khoản, hash mật khẩu, sân, booking, tin nhắn, review hoặc ảnh cũ. Không có DROP TABLE, TRUNCATE hoặc DELETE. Chỉ import vào database rỗng; không dùng --force.

Script kiểm tra database mới trước khi import. Nếu đã có bảng nhưng không có lịch sử Flyway hợp lệ thì dừng để kiểm tra, không tự sửa/xóa. Các cập nhật sau này tiếp tục do Flyway quản lý; không nhập lại snapshot này.

## Nguồn dữ liệu thật

Database rỗng là điểm bắt đầu cho vận hành, không phải danh sách địa điểm đã xác minh. Chủ sân tự đăng ký, tạo sân với địa chỉ, giá, giờ mở cửa và ảnh thực tế. Khách tự đăng ký/Google, đặt sân và nhắn chủ sân; lịch sử lưu MySQL. Lịch trống lấy từ booking và lịch khóa thực tế. AI chỉ đọc kết quả từ database; không tự tạo sân/giá/lịch trống.

Bốn sân cũ có tên trùng bộ dữ liệu demo trong SeedData; không thể coi chúng là sân kinh doanh thật chỉ vì đã lưu trong MySQL. Không sao chép các dữ liệu đó sang database mới. Chưa có chủ sân cung cấp dữ liệu thật thì trang tìm sân phải rỗng, không thay bằng danh sách giả.

Không tự tạo tài khoản OWNER/ADMIN. Nếu cần admin đầu tiên cho database sạch, chạy scripts/bootstrap-admin.ps1 -DatabaseName sports_court_live -Email <email thật của quản trị>; nhập password duy nhất bằng lời nhắc ẩn. Admin chỉ quản lý tài khoản, không thay chủ sân nhập sân.

## Giới hạn triển khai

Hiện chỉ localhost:8082; chưa push/deploy. Seed chỉ hoạt động trên profile demo riêng; bị chặn khi đồng thời có mysql/prod/shared/render/hosting, kể cả đặt app.demo.seed=true. Chưa có kiểm thử tải nên không cam kết số lượng người dùng đồng thời. Các ràng buộc chống trùng booking, quan hệ tài khoản, phân quyền chat và transaction hiện tại được giữ nguyên.
