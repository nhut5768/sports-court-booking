# MySQL local: cài mới và khôi phục dữ liệu

Luồng chính dùng sports_court_booking tại 127.0.0.1:3306. Profile mysql bật Flyway và ddl-auto=validate; không dùng H2/demo/create-drop, không tự tạo dữ liệu mẫu. setup-local.sql chỉ tạo database utf8mb4, không tạo bảng. Đã đọc đủ 13 entity và V1–V15 trước khi chuẩn bị bộ này; không sửa migration đã áp dụng.

## Cài mới bằng MySQL Workbench

1. Kết nối MySQL local bằng tài khoản quản trị. File > Open SQL Script > database/setup-local.sql, chạy script. Database đã tồn tại được giữ nguyên.
2. Administration > Users and Privileges > Add Account: tạo court_app, host localhost, đặt mật khẩu riêng bằng các ô nhập của Workbench. Nếu user đã tồn tại thì dùng lại, không đổi mật khẩu. Không đưa password vào SQL/Git.
3. Sau khi tạo user, chọn và chạy lệnh GRANT được ghi chú trong setup-local.sql. Quyền chỉ trên sports_court_booking.*; DML cho ứng dụng, DDL cho Flyway local, TRIGGER để sao lưu trigger nếu có. Không cần quyền toàn server hay GRANT OPTION.
4. Chạy từ thư mục dự án:

       powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1 -DatabaseName sports_court_booking

   Nếu app đang chạy, thêm -Restart. Script hỏi secret ẩn khi thiếu; tái dùng cấu hình Process/User hoặc Windows Credential Manager. Bind 127.0.0.1:8082, mở http://localhost:8082. Flyway tự tạo V1–V15; không import snapshot tạo bảng rồi lại chạy migration từ đầu. Không tạo tài khoản hay password mặc định. Khách/chủ sân tự đăng ký; admin đầu tiên dùng bootstrap-admin.ps1 theo tài liệu ACCOUNT_ADMIN.md.

## Backup database hiện tại

Dừng ứng dụng Sân Nhà (Ctrl+C cửa sổ launcher); không ghi dữ liệu hoặc chạy migration bằng Workbench trong lúc backup. Điều này giữ SQL và thư mục ảnh cùng trạng thái. Script kiểm tra ứng dụng Java đang chạy và từ chối xuất nếu chưa dừng.

    powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\backup-local.ps1

Tùy chọn: -DatabaseName ten_database, -DatabaseUser ten_user, -UploadDir duong_dan_upload_dang_dung, -BackupRoot duong_dan_ngoai_du_an, -MysqlBin "C:\Program Files\MySQL\MySQL Server 26.10\bin". MySQL luôn là local 127.0.0.1:3306; không đọc cấu hình Aiven/Render. Mặc định thư mục ảnh là UPLOAD_DIR hoặc uploads của dự án.

Backup mặc định nằm ở thư mục san-nha-backups cùng cấp thư mục dự án, bên ngoài Git. Mỗi bản có thư mục riêng, chỉ tài khoản Windows hiện tại và SYSTEM được truy cập. Chỉ dùng bản có COMPLETE.txt:

- database.sql: cấu trúc và toàn bộ dữ liệu hiện có, bao gồm flyway_schema_history, ID/khóa ngoại, tài khoản và hash password hiện có, chủ sân, sân, price_rules, blocked_slots, booking/cọc, chat, thông báo, đánh giá, admin và stored_uploads. Không tự tạo bản ghi hay mật khẩu.
- uploads.zip: toàn bộ thư mục ảnh local, giữ nguyên courts/{courtId}/{storedName} và payment-qr/{ownerId}/{storedName}. Nếu không có thư mục và toàn bộ ảnh đã ở stored_uploads thì không cần ZIP.
- manifest.json: SHA-256 để kiểm tra SQL/ZIP, tên database nguồn và thời điểm UTC; không chứa password.

mysqldump dùng single-transaction/quick cho InnoDB, hex-blob cho ảnh BLOB, tắt GTID/tablespaces để dễ khôi phục local. Không dùng --databases nên dump không có CREATE DATABASE/USE cố định; không thêm DROP TABLE. Không xuất tài khoản đăng nhập MySQL hay key Google/Gemini. Script không in SQL, account/QR, stdout/stderr của mysqldump. Lỗi để lại file partial, không tạo COMPLETE.txt; không dùng bản chưa hoàn tất.

SQL chứa dữ liệu cá nhân và hash password cần thiết để khôi phục tài khoản. Giữ thư mục backup riêng tư, không đưa vào Git hoặc chia sẻ công khai. Dữ liệu được giữ nguyên như đang có; bản backup không xác minh các sân cũ có phải cơ sở kinh doanh thật hay không.

## Khôi phục bằng MySQL Workbench

Khôi phục là nhánh riêng với cài mới. **Chỉ import vào database MỚI TRỐNG**, không import đè sports_court_booking đang sử dụng. Dừng ứng dụng trong lúc khôi phục.

1. Kiểm tra SHA-256 của database.sql và uploads.zip bằng Get-FileHash, so với manifest.json.
2. Trong Workbench, tạo schema mới, ví dụ sports_court_restore_20261102, charset utf8mb4 / utf8mb4_unicode_ci. Xác nhận schema có 0 bảng bằng information_schema.tables. Không khởi động web trỏ vào schema này trước khi import: Flyway sẽ tạo bảng khiến schema hết rỗng.
3. Server > Data Import > Import from Self-Contained File: chọn database.sql. Default Target Schema: chọn schema mới trống, không chọn database đang dùng. Chọn Dump Structure and Data, Start Import; kiểm tra Import Progress không có lỗi. Không dùng tùy chọn force/continue on error.
4. Nếu có uploads.zip, giải nén vào một thư mục ảnh mới, giữ nguyên cấu trúc thư mục. SQL một mình không chứa byte ảnh khi local đang dùng filesystem. Nếu chế độ database đã được dùng thì BLOB gốc nằm trong stored_uploads và được giữ trong SQL; phục hồi phải dùng cùng app.storage.mode. Không đổi chế độ lưu ảnh trong quá trình restore.
5. Cấp user ứng dụng quyền trên schema mới (cùng nhóm quyền đã ghi trong setup-local.sql, thay tên schema). Đặt UPLOAD_DIR trỏ vào thư mục ảnh vừa giải nén, rồi chạy:

       $env:UPLOAD_DIR = 'E:\HKDN\san-nha-restored-uploads'
       powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1 -DatabaseName sports_court_restore_20261102

6. Giữ nguyên toàn bộ flyway_schema_history đã import; dùng mã nguồn cùng phiên bản với backup. Không xóa lịch sử, baseline hay repair để bỏ qua lỗi checksum. Flyway validate các migration đã có và chỉ chạy migration mới hơn khi nâng phiên bản có chủ ý. Không chạy setup tạo bảng hoặc import sports_court_live.sql trong nhánh restore này.
7. Kiểm tra đăng nhập, chủ sân/sân, giá/khung giờ, booking, chat hai chiều, ảnh sân và QR. Khởi động lại app rồi kiểm tra dữ liệu vẫn còn. Chỉ chuyển sử dụng bản khôi phục sau khi đã đối chiếu; database cũ vẫn giữ nguyên.

Tham khảo chính thức: [mysqldump](https://dev.mysql.com/doc/refman/8.4/en/mysqldump.html), [Workbench Data Import/Restore](https://dev.mysql.com/doc/workbench/en/wb-admin-export-import-management.html).

Các file sports_court_booking.sql, setup.sql, create-real-database.sql và sports_court_live.sql là luồng cũ; không dùng chúng để import đè database đang chạy. Bộ này không thay đổi Aiven/Render và không deploy.

## Kết quả kiểm tra local ngày 2026-11-02

Đã chạy backup thật bằng scripts/backup-local.ps1, kiểm tra đủ 14 bảng và SHA-256 SQL/ZIP. Backup được lưu bên ngoài dự án tại E:\HKDN\san-nha-backups\sports_court_booking-20261102-211502-a06e88ff; thư mục có ACL riêng cho người dùng Windows hiện tại và SYSTEM. Không đưa SQL hoặc dữ liệu cá nhân vào log.

Sau khi khởi động lại ứng dụng bằng launcher mysql: health UP, kết nối thực tế sports_court_booking tại MySQL local; CHECKSUM TABLE EXTENDED của cả 14 bảng không thay đổi so với trước restart; 15 migration đều success. Không thêm dữ liệu thử để kiểm tra lưu bền vững. Chưa thực hiện restore sang schema mới trong phiên này; không import đè database hiện có.
