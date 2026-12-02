# Gmail OTP — Sân Nhà

Ứng dụng dùng SMTP Gmail thật, STARTTLS bắt buộc, kiểm tra danh tính TLS và timeout kết nối/đọc/ghi 5 giây. Không có SMTP vẫn khởi động được; yêu cầu gửi mã sẽ báo dịch vụ email chưa sẵn sàng. Bộ kiểm thử thay `OtpMailer` bằng mock, không gửi email thật.

## Cấu hình thực tế

Truyền các biến môi trường vào tiến trình Java hoặc mục Secrets của môi trường chạy:

| Biến | Giá trị |
|---|---|
| `SPRING_MAIL_HOST` | `smtp.gmail.com` |
| `SPRING_MAIL_PORT` | `587` |
| `SPRING_MAIL_USERNAME` | `nhut0868103349@gmail.com` |
| `SPRING_MAIL_PASSWORD` | App Password của Gmail hệ thống, chỉ đặt trong môi trường/secret store |
| `SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH` | `true` |
| `SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE` | `true` |

Tên người gửi là **Sân Nhà**. Bật xác minh hai bước cho Gmail và tạo App Password theo chính sách tài khoản. Không đưa mật khẩu vào lệnh có lưu lịch sử, file được commit hoặc log. Không bật chẩn đoán SMTP/debug chứa nội dung thư.

Trang quên mật khẩu luôn dùng thông báo trung tính, có điều kiện, kể cả khi SMTP từ chối gửi; không hiển thị thông báo gửi thành công để tránh dò email tồn tại. Lỗi gửi vẫn làm hoàn tác OTP. Thiếu cấu hình SMTP được báo rõ và giống nhau cho mọi email. Trang xác thực email hiển thị lỗi gửi cụ thể đã được làm sạch.

## Kiểm tra trên máy local

1. Dùng H2 riêng: `./mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=demo`. Profile này giữ cấu hình H2 hiện có, không kết nối MySQL/Aiven. Khởi động lại sẽ mất dữ liệu demo.
2. Đăng ký khách hàng hoặc chủ sân. Tài khoản mới cần xác thực email trước khi sử dụng các chức năng tài khoản. Mở `/email/verify`, nhập email đăng ký, chọn **Gửi / gửi lại OTP**, lấy mã từ hộp thư Gmail và xác nhận.
3. Đăng xuất, chọn **Quên mật khẩu?** tại `/login`. Nhập email tài khoản, nhận mã rồi nhập mã và mật khẩu mới. Đăng nhập lại bằng mật khẩu mới; các phiên cũ bị thu hồi bằng `securityVersion`.
4. Kiểm tra hộp thư rác nếu chưa thấy thư. Không ghi mã OTP vào báo cáo hay log.

Tài khoản mật khẩu cũ giữ nguyên chính sách xác thực, tiếp tục hoạt động và có liên kết xác thực trong trang tài khoản. Không tự liên kết email Google với tài khoản nội bộ. Tài khoản chỉ dùng Google không được cấp mật khẩu nội bộ bằng luồng quên mật khẩu.

## OTP sau đăng nhập Google

### Cấu hình OAuth chung cho mọi profile

`application.properties` ánh xạ `GOOGLE_CLIENT_ID` và `GOOGLE_CLIENT_SECRET` sang `app.oauth.google.client-id` / `app.oauth.google.client-secret`, dùng chung cho `demo`, MySQL và production. Không ghi giá trị thật vào file này. Cũng hỗ trợ cấu hình chuẩn `spring.security.oauth2.client.registration.google.client-id` / `client-secret` khi được cung cấp từ bên ngoài. Chọn cả cặp theo nhóm: app, sau đó Spring, cuối cùng tên biến môi trường gốc. Nếu nhóm được ưu tiên có một giá trị nhưng thiếu giá trị còn lại, Google bị vô hiệu hóa; không ghép ID của nhóm này với Secret từ nhóm khác. Hai giá trị cùng nhóm vẫn cần được lấy từ cùng một OAuth client trong Google Console, không thể chứng minh quan hệ này chỉ bằng chuỗi cấu hình.

`GoogleOAuthConfig` đọc cấu hình khi tạo bean sau khi nạp cấu hình profile, luôn cung cấp một repository và chỉ đăng ký `google` khi đủ cả hai credential. Thiếu/blank/mới có một credential thì repository không có registration Google; ứng dụng vẫn chạy. `SecurityConfig` và `googleEnabled` của trang đăng nhập cùng kiểm tra `findByRegistrationId("google")`, không suy ra từ việc bean tồn tại.

Profile `demo` không có cấu hình loại trừ hoặc tắt OAuth. Kiểm thử đã xác nhận nguồn `SystemEnvironmentPropertySource` có đủ hai biến sẽ bật Google trong `demo`; không tái hiện được thông báo chưa cấu hình trong điều kiện đó. Nếu trình duyệt vẫn hiển thị thông báo, cần đối chiếu tiến trình đang phục vụ trang với bản build và môi trường JVM, thay vì kết luận `demo` tự tắt Google.

Sau khi khởi động lại bản build mới, kiểm tra dòng log trạng thái, không chứa giá trị credential:

```text
Google OAuth enabled=true (client ID present=true, client secret present=true)
```

Nếu log báo `false`, credential chưa được phân giải đủ trong JVM đó. Nếu cả ba giá trị đều `true` nhưng trang vẫn báo chưa cấu hình, kiểm tra đang mở đúng cổng/tiến trình của bản build mới. Thay đổi biến môi trường trong một PowerShell không cập nhật tiến trình Java đã chạy trước đó.

Chạy từ thư mục dự án sau khi đã đặt hai biến môi trường trong PowerShell:

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=demo"
```

Google Console cần có callback khớp địa chỉ ứng dụng, theo mẫu `http://localhost:<cổng>/login/oauth2/code/google`. Không in hoặc đưa client secret vào lệnh chạy, URL hoặc log.

### Chẩn đoán callback thất bại

Failure handler cũ chỉ chuyển hướng về `failed` và không lưu nguyên nhân an toàn, nên không thể truy lại exception của lần lỗi đã qua chỉ từ trang đăng nhập. Handler mới ghi một dòng `Google OAuth login failed` gồm exception class, mã OAuth theo danh sách cho phép, class nguyên nhân, mã OAuth lồng bên trong, phân loại nguyên nhân và HTTP status nếu có. Không ghi exception message, stack trace, response body, mô tả Google, token, code, state, nonce, email, query string hoặc credential. Mã OAuth lạ được thay bằng `unknown` để tránh dữ liệu tùy ý lọt vào log.

| Dấu hiệu an toàn | Hướng kiểm tra |
|---|---|
| `invalid_client` / `client_authentication_rejected` | Đối chiếu Client ID và Secret từ cùng OAuth client trong Google Console; kiểm tra secret còn hiệu lực và nhóm cấu hình được chọn. Chỉ lỗi này chưa đủ chứng minh cụ thể hai giá trị thuộc hai client khác nhau. |
| `authorization_request_not_found` hoặc `invalid_state_parameter` | Bắt đầu lại tại cùng scheme/host/port và cùng trình duyệt; kiểm tra cookie phiên, proxy và đăng nhập chồng nhiều tab. Không bỏ qua kiểm tra state. |
| `invalid_grant` | Bắt đầu đăng nhập mới; kiểm tra code hết hạn/đã dùng và callback trùng địa chỉ đăng ký. Không đưa code vào log. |
| `invalid_id_token` / `id_token_validation_failed` | Kiểm tra cấu hình client, issuer/audience, đồng hồ máy chủ, nonce và kết nối khóa công khai; giữ nguyên kiểm tra OIDC của Spring Security. |
| `google_email_conflict` | Dùng tài khoản nội bộ hiện có. Không tự liên kết chỉ vì email trùng. |
| `google_role`, `account_locked`, `google_identity` | Kiểm tra chính sách vai trò, trạng thái khóa hoặc email Google chưa được xác minh. Không bỏ qua điều kiện bảo mật. |
| `network_timeout`, `tls_failure`, `dns_failure` | Kiểm tra mạng/TLS của JVM, không vô hiệu hóa xác minh TLS. |

Sau khi chạy lại bản build mới, thực hiện một lần đăng nhập Google mới và kiểm tra đúng dòng chẩn đoán đã làm sạch. Không gửi toàn bộ callback URL, response Google, file credential JSON hay log HTTP/token cho người khác. Các giá trị `google_error` trên trang chỉ là nhóm lỗi cố định, không chứa payload provider.

Đã kiểm tra endpoint local tạo authorization URL đến `accounts.google.com`, có callback đúng mẫu và không chứa `client_secret` trong query. Đây không phải bằng chứng callback đã được đăng ký trong Google Console hay Secret khớp với Client ID. Lỗi gửi SMTP sau khi Google thành công vẫn chuyển tới `/email/verify` để thử lại; lỗi `/login?google_error=...` nằm ở giai đoạn OAuth/OIDC hoặc ánh xạ tài khoản trước bước OTP.

- Spring Security xác minh danh tính OIDC; `email_verified=true` của Google chỉ cho phép sử dụng email đó làm địa chỉ nhận mã, không thay thế OTP của Sân Nhà.
- `otp_verified_email` lưu email đã xác thực bằng OTP Sân Nhà. Chỉ tiêu thụ mã `VERIFY` thành công mới ghi trường này. Không tự chuyển trạng thái Google hoặc cờ `email_verified` cũ thành bằng chứng OTP.
- Sau callback Google, nếu email hiện tại chưa khớp `otp_verified_email`, hệ thống tự yêu cầu gửi OTP và chuyển đến `/email/verify`. SMTP lỗi hoặc đạt giới hạn vẫn giữ tài khoản ở luồng xác thực và hiển thị lỗi an toàn, cho phép thử gửi lại.
- Email trên trang này chỉ đọc. Server dùng email của principal trong phiên cho cả gửi lại và xác nhận; bỏ qua email bị sửa trong request. Chưa xác thực chỉ truy cập được ba endpoint xác thực, tài nguyên tĩnh phục vụ trang và đăng xuất; các chức năng khác bị chặn ở filter, API trả 403.
- Sau OTP thành công, chuyển theo vai trò và yêu cầu đổi mật khẩu hiện có. Đăng nhập Google lần sau với cùng email không gửi lại hoặc yêu cầu OTP, kể cả khi SMTP đang thiếu cấu hình.
- Nếu Google trả về email đã xác minh mới cho cùng subject, kiểm tra xung đột trước khi cập nhật email, xóa bằng chứng OTP cũ và thu hồi phiên cũ. Mã gắn với email cũ không được dùng cho địa chỉ mới. Phiên được gắn ID tài khoản và đối chiếu Google subject để địa chỉ cũ được đăng ký lại không làm phiên cũ truy cập nhầm tài khoản.

Thử thực tế với Google OAuth đã cấu hình: đăng nhập Google → nhận OTP tại đúng email Google → xác nhận → vào trang theo vai trò. Đăng xuất và đăng nhập lại cùng email sẽ không yêu cầu mã mới. Nếu chưa nhận mã, trang xác thực cho gửi lại theo giới hạn 60 giây và hạn mức gửi hiện có.

OTP băm bằng BCrypt, sinh bằng SecureRandom, hết hạn sau 300 giây, tối đa 5 lần sai, gắn tài khoản/email/mục đích. Khóa tài khoản trong giao dịch bảo đảm chỉ tiêu thụ một lần. Gửi lại sau tối thiểu 60 giây thay mã cũ; nếu gửi thất bại, giao dịch hoàn tác. Giới hạn 5 yêu cầu/email/giờ và 20 yêu cầu/IP/giờ, tính cả email không tồn tại. Bộ đếm được lưu trong database qua giao dịch riêng, sử dụng 1024 bucket SHA-256 cố định để giới hạn kích thước và đồng bộ giữa các instance; va chạm bucket có thể khiến giới hạn chặt hơn. IP lấy từ `getRemoteAddr()`, không tự tin header chuyển tiếp do client cung cấp; proxy phải được cấu hình tin cậy ở hạ tầng.

## Migration và kiểm thử

Migration OTP ban đầu: `V16__email_otp.sql`. Bổ sung Google OTP bằng migration mới `V17__san_nha_otp_identity.sql`, không sửa V16 hoặc migration cũ. V17 chỉ thêm cột nullable, không backfill từ cờ xác thực Google. MySQL dùng cú pháp bảng/khóa chuẩn, H2 có kiểm thử migration trong MySQL mode. Không thay profile database hiện tại và không tự chạy migration trên production. Người vận hành cần áp dụng các migration mới theo quy trình đã có trước khi chạy phiên bản mới với schema được validate.

Chạy `./mvnw.cmd clean verify` và `git diff --check`. Kiểm thử OTP gồm thành công, sai mã, hết hạn, dùng lại, gửi lại, giới hạn gửi/thử, lỗi mail, kiểm tra đồng thời, CSRF và tài khoản cũ/mới. MySQL Testcontainers của dự án cần Docker nếu muốn chạy bài kiểm thử đó.

## Các file thay đổi

- Dependency: `pom.xml`.
- Tích hợp tài khoản/bảo mật: `src/main/java/vn/uth/court/Account.java`, `AccountRepository.java`, `AccountService.java`, `AccountSessionFilter.java`, `GoogleAccountService.java`, `GoogleOAuthConfig.java`, `GoogleOAuthFailureHandler.java`, `AuthController.java`, `RoleLoginSuccessHandler.java`, `SecurityConfig.java`.
- OTP mới, cùng thư mục Java: `EmailOtp.java`, `EmailOtpRepository.java`, `EmailOtpService.java`, `EmailOtpController.java`, `OtpMailer.java`, `GmailOtpMailer.java`, `OtpDeliveryException.java`.
- Giới hạn gửi mới, cùng thư mục Java: `OtpRate.java`, `OtpRateRepository.java`, `OtpRateService.java`, `OtpRateInitializer.java`.
- Migration: `src/main/resources/db/migration/V16__email_otp.sql`, `V17__san_nha_otp_identity.sql`.
- Giao diện: `src/main/resources/templates/email-otp.html` (mới), `login.html`, `account.html`.
- Kiểm thử trong `src/test/java/vn/uth/court/`: `EmailOtpIntegrationTest.java`, `OtpConfigurationTest.java`, `GoogleOtpIntegrationTest.java`, `GoogleOAuthConfigurationTest.java`, `GoogleOAuthFailureHandlerTest.java` (mới), `RegistrationFlowsTest.java`, `GoogleLoginIntegrationTest.java`.
- Cấu hình OAuth dùng chung: `src/main/resources/application.properties`.
- Tài liệu: `EMAIL_OTP.md`.

Thay đổi có sẵn của người dùng trong `src/main/resources/static/vendor/court-messages.js` được giữ nguyên.
