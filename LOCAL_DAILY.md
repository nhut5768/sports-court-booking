# Chạy Sân Nhà hằng ngày trên Windows

Tại thư mục dự án, dùng cùng tài khoản Windows:

Thiết lập một lần (tái sử dụng credential cũ, chỉ hỏi phần thiếu):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\setup-local.ps1
```

Chạy hằng ngày, tự nạp cấu hình và mở trình duyệt:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-local.ps1
```

Lệnh này build JAR, kiểm tra MySQL local, khởi động tại **http://localhost:8082**. Sau lần build mới nhất có thể dùng `-SkipBuild`. Ctrl+C dừng tiến trình Java do launcher tạo. Không dừng ứng dụng khác đang chạy. Không dùng `run-live.ps1` để chuyển dữ liệu: script đó có luồng tạo schema riêng.

Nếu launcher cũ vẫn chạy (gồm phiên kiểm tra đang chạy nền), dùng `-Restart -SkipBuild` để thay đúng tiến trình của JAR trong workspace này; không dừng tiến trình cổng 8080 hoặc JAR ở dự án khác. Sau khi cập nhật key cũng dùng tùy chọn `-Restart` để Java nạp lại cấu hình.

Cập nhật key hoặc cấu hình đã lưu:

```powershell
.\scripts\setup-local.ps1 -Update GEMINI_API_KEY
.\scripts\setup-local.ps1 -Update GEMINI_MODEL
.\scripts\setup-local.ps1 -Update SPRING_MAIL_PASSWORD
.\scripts\setup-local.ps1 -Update GOOGLE_CLIENT_ID
```

Cập nhật một trường Google sẽ hỏi lại cả ID và Secret để giữ cặp đồng bộ. Khởi động lại launcher để Java nhận cấu hình mới. Các trường DB có thể cập nhật bằng `-Update DB_USERNAME`, `-Update DB_PASSWORD`, `-Update DB_NAME`; chỉ chọn database local đã kiểm tra, có Flyway history.

## Lưu trữ và bảo mật

- Kho `.local/credentials.dpapi` dùng `ConvertFrom-SecureString` không truyền key, tức Windows DPAPI CurrentUser. Chỉ tài khoản Windows đã lưu trên máy đó giải mã được. DACL thư mục chỉ cho SID hiện tại truy cập. File `.previous` là bản mã hóa trước lần cập nhật.
- `.local/` được Git ignore, gồm cấu hình mã hóa, log local và bản sao lưu database. Không gửi thư mục này hoặc đưa vào Git. DPAPI không phải bản sao lưu có thể chuyển máy; máy/tài khoản Windows mới cần thiết lập lại.
- Tận dụng `local-credentials.ps1` để đọc kho Windows Credential Manager cũ khi chưa có DPAPI; không xóa kho cũ để các script backup cũ vẫn hoạt động.
- Lưu DB user/password/name; Google ID/Secret; sáu biến SMTP; Gemini key/model. Mật khẩu và key nhập bằng prompt kín. Credential được truyền vào Java qua môi trường tiến trình, không qua argv hay file plaintext.
- Cấu hình DPAPI đã lưu được ưu tiên hơn biến môi trường cũ. Launcher loại bỏ override database/OAuth/Gemini có thể kéo ứng dụng sang môi trường khác và buộc datasource về `127.0.0.1:3306`.

## Database và xác nhận thực tế

Database mặc định `sports_court_booking`, profile `mysql`, Hibernate `validate`, không seed demo và không tạo/reset database. Trước khi Java chạy, kiểm tra kết nối và Flyway history không có migration lỗi. Nếu còn migration mới, tạo bản `mysqldump --single-transaction` trong `.local/backups` trước; backup thất bại thì không chạy migration. Flyway tiếp tục kiểm tra checksum và áp dụng migration còn thiếu; không baseline/repair tự động.

Các thay đổi V16/V17 bổ sung bảng/cột OTP, không xóa bản ghi cũ. Script không chuyển dữ liệu từ H2 RAM của tiến trình demo khác; giữ tiến trình đó đang chạy nếu còn dữ liệu cần xuất/chuyển. Không đóng terminal demo trước khi xử lý dữ liệu cần giữ. Dữ liệu MySQL đã có được giữ trong database cũ.

Google Console cần callback **http://localhost:8082/login/oauth2/code/google** cho đúng OAuth client. Kiểm tra endpoint chuyển sang Google chỉ chứng minh redirect, không chứng minh đăng nhập thành công.

Sau khi đóng và mở PowerShell mới, chạy lệnh hằng ngày rồi xác nhận trong trình duyệt: đăng nhập Google → OTP nếu email chưa xác thực → nhận thư thật và xác nhận → hỏi AI một câu. `/api/assistant/status` chỉ kiểm tra cấu hình; một câu chat thành công mới xác nhận gọi Gemini. Launcher hằng ngày không tự gọi Gemini trả phí hoặc gửi OTP chỉ để kiểm tra.

Kiểm thử kho bằng dữ liệu giả, có ghi đè cấu hình và giải mã từ tiến trình mới:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local-settings.ps1
```

Kiểm thử này không thay credential thật và không phải xác nhận gửi mail/đăng nhập Google/chat thật.

## Kết quả kiểm tra thực tế của phiên thiết lập

- DPAPI đã được đọc ở PowerShell mới, gồm cả kiểm thử ghi đè và giải mã file giả.
- Launcher mới tự nạp credential thật, backup thành công, Flyway nâng database cũ từ V15 lên V17, không có migration lỗi.
- Số tài khoản/sân/đặt sân trước và ngay sau migration giữ nguyên **7 / 4 / 11**.
- Đã dừng đúng Java thử nghiệm và khởi động lại launcher từ một PowerShell mới, không nhập lại credential; trình duyệt tự mở tại cổng 8082.
- Người dùng xác nhận Google và OTP thật thành công ở lần chạy thứ hai.
- Chat Gemini thật ở lần chạy thứ hai trả **HTTP 200**, `lastCallCode=OK`.
- Người dùng xác nhận không cần chuyển dữ liệu H2 demo cổng 8080. Tiến trình demo không bị dừng hoặc reset bởi script.
- PowerShell parser: không lỗi; `git diff --check` đạt; `.local` và mọi file credential/backup/log bên trong được Git ignore.
