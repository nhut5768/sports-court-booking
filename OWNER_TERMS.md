# Điều khoản và cam kết chủ sân

Cập nhật V20: luồng mới có thêm điều kiện hoàn tất phí mở tài khoản nếu được cấu hình; không thay nội dung điều khoản phiên bản đã công bố hoặc tự ghi nhận đồng ý. Chi tiết tại [PLATFORM_FEES.md](PLATFORM_FEES.md).

Phiên bản hiện tại: **2026-12-09.2** (`/terms/owners`): khi admin đổi mức phí, hạn nộp hoặc tài khoản nhận, khoản phí duy trì chưa thanh toán đổi theo (ít nhất 3 ngày để nộp nếu số tiền/ngày hạn đổi; phí về 0 thì miễn); khoản đã báo chuyển hoặc đã thu giữ nguyên. Bản 2026-12-09.1 thêm nghĩa vụ thanh toán 100%, hoàn 90% khi khách hủy trước 3 tiếng / 100% khi chủ sân hủy, hoàn tiền trong 48 giờ, phí duy trì tài khoản hằng tháng và giấy tờ xác minh. Mọi chủ sân, kể cả đã đồng ý bản cũ, phải đồng ý lại khi vào khu vực chủ sân.

Phiên bản cũ được giữ nguyên để tra cứu: **2026-12-09.1** tại `/terms/owners?version=2026-12-09.1` (template `owner-terms-2026-12-09.1.html`) và **2026-11-14.1** tại `/terms/owners?version=2026-11-14.1` (template `owner-terms-2026-11-14.1.html`, khai báo trong `OwnerTerms.ARCHIVED`). Phiên bản đó cam kết thông tin chính xác và quyền quản lý sân; giá/lịch/hình ảnh trung thực; không giả mạo, thu tiền gian dối; thực hiện chính sách hủy và hoàn tiền đã công bố; phối hợp xác minh và xử lý vi phạm.

Form `/register/owner` có liên kết đọc và checkbox bắt buộc, mặc định chưa chọn. Server kiểm tra lại sự đồng ý và phiên bản tại `AccountService.registerOwner`, kể cả khi gọi service trực tiếp. Phiên bản và thời điểm đồng ý do server lưu vào tài khoản (`owner_terms_version`, `owner_terms_accepted_at`); client không được tự đặt thời điểm. Form cũ có phiên bản không khớp sẽ được bỏ chọn checkbox để yêu cầu xác nhận lại.

Luồng chủ sân mới: đồng ý điều khoản khi đăng ký → OTP email → hồ sơ chờ duyệt → admin duyệt → quản lý/đăng sân. Đồng ý điều khoản không tự xác thực email hay duyệt hồ sơ; OTP và admin cũng không tự ghi nhận đồng ý điều khoản. Admin xem phiên bản/thời điểm và liên kết nội dung đã xác nhận tại `/admin/owners/{id}`. Server không xét duyệt hồ sơ thiếu sự đồng ý phiên bản hiện hành.

Chủ sân cũ giữ nguyên tài khoản, dữ liệu sân và trạng thái APPROVED từ V18. Khi vào `/owner`, phải đọc và xác nhận tại `/owner/terms` trước khi quản lý tiếp. GET quản lý chuyển đến trang điều khoản; POST quản lý bị 403. `BookingService` kiểm tra cùng điều kiện nên không thể vượt bằng cách bỏ qua giao diện. Xác nhận hợp lệ không đổi trạng thái email/duyệt; gửi lặp cùng phiên bản giữ thời điểm đầu tiên.

Endpoint xác nhận dùng principal của phiên đăng nhập, có CSRF và chỉ dành cho OWNER. Với tài khoản mới chưa OTP, bước xác thực email luôn được ưu tiên trước trang xác nhận hoặc trạng thái hồ sơ.

## Migration và chạy local

Chỉ thêm **V19__owner_terms_consent.sql**. V18 giữ nguyên; không backfill sự đồng ý cho bất kỳ tài khoản cũ nào. Chưa áp dụng V18/V19 vào MySQL đang phục vụ trong phiên sửa code này. Launcher local sẽ backup và để Flyway lần lượt kiểm tra/ap dụng V18 rồi V19 khi bạn chạy bản mới:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-local.ps1 -Restart
```

Không dùng `-SkipBuild` ở lần chạy đầu sau sửa code. Không thay cấu hình DPAPI, OAuth, SMTP, Gemini hoặc profile database.

## Nghiệm thu

1. Tại `/register/owner`, kiểm tra checkbox chưa chọn và mở được nội dung điều khoản. Bỏ checkbox hoặc bỏ/sửa phiên bản trong POST: không tạo tài khoản.
2. Đăng ký với email và số điện thoại mới, chọn đồng ý. Đăng nhập: phải tới OTP. Sau OTP: hồ sơ chờ duyệt, chưa tạo được sân.
3. Admin mở hồ sơ: thấy phiên bản **2026-11-14.1**, thời điểm server và link điều khoản. Duyệt xong chủ sân mới tạo/đăng sân được. OTP không thay đổi PENDING trước khi admin duyệt.
4. Chủ sân cũ đã APPROVED nhưng chưa có consent: vào khu vực chủ sân phải tới `/owner/terms`; bỏ chọn hoặc thiếu CSRF không xác nhận được. Đồng ý hợp lệ: tiếp tục quản lý sân cũ, dữ liệu và trạng thái duyệt không đổi, email không tự chuyển sang xác thực.
5. Gửi lại xác nhận: thời điểm đồng ý không bị ghi đè. CUSTOMER không dùng được endpoint chủ sân. Hồ sơ chưa OTP vẫn được chuyển tới OTP trước các bước trên.

Kiểm thử tự động dùng H2 và mail giả; không gửi OTP/Gemini thật. Bao gồm chuỗi đăng ký–OTP–duyệt–tạo sân, consent thiếu/sai phiên bản, form cũ, quyền service, chủ sân cũ, CSRF, idempotence và migration không backfill. Nội dung công bố của một phiên bản phải được giữ nguyên; khi thay đổi cam kết cần phiên bản mới và giữ nội dung cũ để admin đọc lại đúng bản đã xác nhận.

Kết quả: `Maven clean verify` thành công, **239 tests**, không lỗi; `git diff --check` đạt. Để không dừng JAR local bị Windows khóa, Maven chạy trong bản sao `.local/owner-terms-verify`; đối chiếu **200 file nguồn/POM** không có khác biệt. Hash V18 khớp bản trước, không sửa migration này. Không áp dụng migration vào MySQL đang chạy, không commit/push hoặc triển khai trực tuyến.
