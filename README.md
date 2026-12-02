# Sân Nhà

Website đặt sân thể thao bằng Java 21, Spring Boot, Thymeleaf và MySQL.
Có đăng nhập email/Google, đặt sân và cọc QR, quản lý chủ sân, đánh giá, Gemini AI và chat khách–chủ sân.

## Giao diện hiện tại

Giao diện xanh thể thao dựa trên Tabler 1.4.0 (MIT), responsive cho khách hàng, chủ sân và quản trị. CSS, JavaScript và ảnh giới thiệu được lưu trong project; không cần cài Node để chạy website. Tài khoản nhận cọc hỗ trợ xem trước QR khi nhập ngân hàng, số tài khoản và tên người nhận.

- [Chi tiết giao diện và kiểm thử](docs/UI_TEMPLATE_REDESIGN.md)
- [Nguồn và giấy phép Tabler](src/main/resources/static/vendor/tabler/README.md)
- [Nguồn ảnh giới thiệu](src/main/resources/static/images/generated/SOURCES.md)

## Thành viên lấy về chạy

Cần Git, JDK 21 và MySQL 8.4 trở lên. Bản hiện tại được chia sẻ trên nhánh main:

    git clone https://github.com/nhut5768/san-nha-team.git
    cd san-nha-team

Mở MySQL Workbench, chạy database/setup-local.sql và tạo user/cấp quyền theo chú thích trong file. File chỉ tạo database utf8mb4, Flyway tự tạo bảng. Sau đó chạy:

    powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1 -DatabaseName sports_court_booking

Mở http://localhost:8082. Lần đầu nhập mật khẩu MySQL bằng nhập ẩn; script nhớ credentials trong Windows Credential Manager của chính máy đó. Google/Gemini là tùy chọn: để trống nếu chưa có credentials. Gemini free có quota, lỗi AI không làm dừng website hoặc chat chủ sân.

Clone Git chỉ lấy mã nguồn, không lấy database, tài khoản hay ảnh/QR upload. Mỗi thành viên có MySQL riêng và credentials riêng. Cài mới không có dữ liệu sân mẫu; chủ sân tự đăng ký tại /register/owner và thêm sân, khách tại /register/customer hoặc Google (chỉ CUSTOMER). Admin chỉ quản lý tài khoản.

- [Hướng dẫn MySQL, backup và khôi phục bằng Workbench](database/README.md)
- [Quy trình Git cho thành viên](docs/GITHUB_TEAM.md)
- [Tạo admin local bằng mật khẩu riêng](docs/ACCOUNT_ADMIN.md)

Nếu cần cùng bộ dữ liệu, chuyển backup SQL + uploads.zip qua kênh riêng, chỉ restore vào database mới trống; không commit backup, tài khoản, hash password, QR, API key hay file .env. Windows Credential Manager và biến môi trường không được chia sẻ qua Git.

## Hosting miễn phí

Hướng dẫn từng bước: [Render Free + Aiven MySQL](docs/HOSTING_DEMO.md).
Dockerfile và render.yaml ở gốc repository. Chọn main, Dockerfile Path ./Dockerfile, Free.
Ảnh upload trên Render được lưu MySQL, không phụ thuộc ổ đĩa tạm. Chưa tạo tài nguyên cloud tự động.
Không commit .env, ảnh upload, dump hoặc API key. Secret chỉ đặt trong Environment/Secret Files phía server.

## Tài liệu

- [Google OAuth](docs/GOOGLE_OAUTH.md)
- [Gemini AI](docs/AI_ASSISTANT.md)
- [Chat khách và chủ sân](docs/COURT_MESSAGING.md)
- [Thiết kế và nguồn ảnh](docs/DESIGN_SYSTEM.md)
- [Ảnh minh họa và giấy phép](src/main/resources/static/images/editorial/SOURCES.md)

## Kiểm tra

    .\mvnw.cmd test
    .\mvnw.cmd test "-DsanNha.uiSnapshots=true"
    node scripts/ui-smoke.mjs

CI dùng JDK 21 trên main. Các kiểm thử AI/OAuth không gọi nhà cung cấp thật hoặc phát sinh phí.

Quản trị tài khoản bản local: [ACCOUNT_ADMIN.md](docs/ACCOUNT_ADMIN.md).

Chạy local có Google/Gemini bằng nhập ẩn: [RUN_LOCAL.md](docs/RUN_LOCAL.md).
