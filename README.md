# Sân Nhà

Website đặt sân thể thao bằng Java 21, Spring Boot, Thymeleaf và MySQL.
Có đăng nhập email/Google, đặt sân và cọc QR, quản lý chủ sân, đánh giá, trợ lý AI đặt sân (Groq hoặc Gemini) và chat khách–chủ sân.

## Giao diện hiện tại

Giao diện xanh thể thao dựa trên Tabler 1.4.0 (MIT), responsive cho khách hàng, chủ sân và quản trị. CSS, JavaScript và ảnh giới thiệu được lưu trong project; không cần cài Node để chạy website. Tài khoản nhận cọc hỗ trợ xem trước QR khi nhập ngân hàng, số tài khoản và tên người nhận.

- [Chi tiết giao diện và kiểm thử](docs/UI_TEMPLATE_REDESIGN.md)
- [Nguồn và giấy phép Tabler](src/main/resources/static/vendor/tabler/README.md)
- [Nguồn ảnh giới thiệu](src/main/resources/static/images/generated/SOURCES.md)

## Thành viên lấy về chạy

Mã mới nhất luôn ở nhánh `main` của repo này (đúng bản đang chạy trên https://sannha.site). Cần **Git** và **JDK 21** (ví dụ Eclipse Temurin 21). MySQL 8.4 chỉ cần cho cách 2.

    git clone https://github.com/nhut5768/sports-court-booking.git
    cd sports-court-booking

Lần sau chỉ cần `git pull` để lấy bản mới.

### Cách 1: xem nhanh, không cần MySQL

Dùng H2 trong RAM và tự tạo dữ liệu mẫu; tắt app là mất dữ liệu.

    .\mvnw.cmd -DskipTests package
    java -jar target\sports-court-booking-1.0.0.jar --spring.profiles.active=demo --server.port=8082

Mở http://localhost:8082 và đăng nhập bằng tài khoản mẫu (mật khẩu `Demo@12345`, chỉ có ở chế độ này):

| Vai trò | Email |
|---|---|
| Khách hàng | `guest@demo.vn` |
| Chủ sân | `owner@demo.vn` |

Lần build đầu tải thư viện Maven nên mất vài phút. Muốn chạy kèm kiểm thử thì dùng `.\mvnw.cmd verify` thay cho dòng build ở trên.

### Cách 2: chạy với MySQL (giữ dữ liệu)

Mở MySQL Workbench, chạy database/setup-local.sql và tạo user/cấp quyền theo chú thích trong file. File chỉ tạo database utf8mb4, Flyway tự tạo bảng. Sau đó chạy:

    powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scriptsun-local.ps1 -DatabaseName sports_court_booking

Mở http://localhost:8082. Lần đầu nhập mật khẩu MySQL bằng nhập ẩn; script nhớ credentials trong Windows Credential Manager của chính máy đó. Google và AI là tùy chọn: để trống nếu chưa có credentials; lỗi AI không làm dừng website hoặc chat chủ sân.

Clone Git chỉ lấy mã nguồn, không lấy database, tài khoản hay ảnh/QR upload. Mỗi thành viên có MySQL riêng và credentials riêng. Cài mới không có dữ liệu sân mẫu; chủ sân tự đăng ký tại /register/owner và thêm sân, khách tại /register/customer hoặc Google (chỉ CUSTOMER). Admin chỉ quản lý tài khoản.

### Đóng góp mã

Tạo nhánh riêng, push lên và mở pull request vào `main`. GitHub Actions tự chạy kiểm thử và quét bảo mật SonarCloud; khi merge vào `main`, bản mới được đưa lên sannha.site sau khi trưởng nhóm duyệt. Chi tiết: [docs/CICD.md](docs/CICD.md).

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
- [Trợ lý AI](docs/AI_ASSISTANT.md), [nhà cung cấp AI](docs/AI_PROVIDERS.md)
- [Chat khách và chủ sân](docs/COURT_MESSAGING.md)
- [Thiết kế và nguồn ảnh](docs/DESIGN_SYSTEM.md)
- [Ảnh minh họa và giấy phép](src/main/resources/static/images/editorial/SOURCES.md)

## Kiểm tra

    .\mvnw.cmd test
    .\mvnw.cmd test "-DsanNha.uiSnapshots=true"
    node scripts/ui-smoke.mjs

CI dùng JDK 21 trên main. Các kiểm thử AI/OAuth không gọi nhà cung cấp thật hoặc phát sinh phí.

Quản trị tài khoản bản local: [ACCOUNT_ADMIN.md](docs/ACCOUNT_ADMIN.md).

Chạy local có Google/AI bằng nhập ẩn: [RUN_LOCAL.md](docs/RUN_LOCAL.md).
