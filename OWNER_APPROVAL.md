# Duyệt chủ sân — Sân Nhà

Cập nhật V20: chủ sân mới có phí mở tài khoản dương chỉ được quản lý sân sau khi admin xác nhận khoản phí. Xem [PLATFORM_FEES.md](PLATFORM_FEES.md). Đồng ý điều khoản, OTP, duyệt và thanh toán vẫn là các trạng thái riêng; chủ sân hiện có được miễn phí mở.

Cập nhật V19: đăng ký mới cần chọn đồng ý điều khoản; chủ sân cũ giữ kết quả duyệt nhưng cần xác nhận điều khoản trước khi quản lý sân. Xem [OWNER_TERMS.md](OWNER_TERMS.md) để nghiệm thu luồng tích hợp mới nhất. Xác nhận điều khoản không tự hoàn tất OTP hoặc phê duyệt.

Chủ sân mới có `owner_approval_required=true`, `owner_approval_status=PENDING` và email chưa xác thực. Các trường này do server quyết định; dữ liệu role/trạng thái gửi thêm từ form không được dùng để cấp quyền.

Luồng: đăng ký → đăng nhập → OTP email → `/owner/application` chờ admin → admin duyệt → `/owner` quản lý sân. Xác thực OTP chỉ cập nhật xác thực email. Duyệt hồ sơ chỉ cập nhật quyết định, admin, thời gian, lý do và nhật ký. Chỉ chủ sân mới đủ **cả xác thực email lẫn APPROVED**, tài khoản không khóa, mới được tạo/đăng/quản lý sân.

Trước OTP, filter ưu tiên chuyển về `/email/verify`, kể cả khi truy cập trang hồ sơ. Sau OTP nhưng chưa duyệt, GET trang quản lý chuyển về hồ sơ; POST quản lý sân trả 403. Service `BookingService.saveCourt` cũng kiểm tra quyền dưới khóa tài khoản nên không chỉ dựa vào giao diện. Các thao tác trên sân dùng chung `requireOwner` cũng kiểm tra điều kiện này.

## Migration và dữ liệu cũ

Thêm **V18__owner_approval.sql** sau V17, không sửa migration trước. Migration chỉ thêm cột và index. Tài khoản cũ có `owner_approval_required=false`, trạng thái APPROVED để chủ sân hiện có tiếp tục hoạt động; không tự đánh dấu email cũ đã xác thực. Không thay profile database hoặc xóa/reset dữ liệu.

Bản sửa không tự chạy migration trên MySQL đang phục vụ. Khi sẵn sàng dùng bản mới, launcher local có sẵn sẽ backup trước migration còn thiếu, Flyway kiểm tra checksum và áp dụng V18, Hibernate vẫn `validate`:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-local.ps1 -Restart
```

Không dùng `-SkipBuild` cho lần đầu chạy code mới. Không cần nhập lại các credential DPAPI đã lưu.

## Thử bằng tài khoản chủ sân và admin

1. Mở `/register/owner`, đăng ký bằng email nhận được thư thật và số điện thoại chưa dùng.
2. Đăng nhập: phải tới `/email/verify`, chưa xem trạng thái chờ duyệt trước khi hoàn tất OTP.
3. Gửi OTP, xác thực. Phải chuyển đến `/owner/application` và thấy **Đang chờ admin duyệt**. Thử `/owner/courts/new`: quay về hồ sơ; gửi POST tạo sân có CSRF vẫn bị 403.
4. Dùng cửa sổ trình duyệt khác đăng nhập tài khoản **ADMIN hiện có**. Mở **Duyệt chủ sân** tại `/admin/owners`. Danh sách chờ chỉ gồm hồ sơ đã xác thực email.
5. Chọn **Xem hồ sơ**, kiểm tra thông tin rồi duyệt hoặc từ chối. Từ chối bắt buộc nhập lý do, tối đa 250 ký tự. Trang chi tiết ghi người xử lý bằng ID admin, thời gian và lịch sử; nhật ký chung `/admin/audit` có nhãn tiếng Việt cho hai hành động.
6. Nếu duyệt: chủ sân dùng lại phiên hiện có, vào `/owner`, tạo/đăng sân. Nếu từ chối: trang hồ sơ hiển thị lý do và quyền quản lý vẫn bị chặn.
7. Gửi lại cùng quyết định không tạo thêm lịch sử hoặc ghi đè người/thời gian/lý do ban đầu. Quyết định trái với hồ sơ đã xử lý bị từ chối. Hiện chưa có luồng mở lại hồ sơ sau từ chối; trang hướng dẫn liên hệ quản trị viên, không tự cấp quyền hoặc tự đổi trạng thái.

Admin sửa email của chủ sân mới đã duyệt sẽ yêu cầu OTP lại, giữ trạng thái duyệt riêng. Quyền quản lý bị khóa cho đến khi email mới được xác thực. Admin không thể duyệt hồ sơ chưa OTP hoặc tài khoản đang khóa.

Không có tài khoản admin/mật khẩu mặc định được thêm. Dùng admin hiện có; không đưa mật khẩu hay OTP vào log hoặc báo cáo.

## Kiểm thử

`OwnerApprovalIntegrationTest` dùng H2 riêng và mail sender giả, không gửi thư thật. Kiểm tra chuỗi đăng ký → OTP → chờ duyệt → được duyệt → tạo sân, CSRF, phân quyền admin, POST/service bị chặn khi pending/rejected, email độc lập với duyệt, hàng đợi chỉ nhận email đã xác thực, ghi nhận lý do/người/thời gian, gửi lặp và duyệt đồng thời chỉ có một lịch sử. Các bài đăng ký trước được cập nhật theo hợp đồng mới; bài migration kiểm tra tài khoản cũ giữ nguyên email chưa xác thực và không bị ép duyệt lại.

```powershell
.\mvnw.cmd clean verify
git diff --check
```

Kết quả phiên sửa: `clean verify` thành công, **231 tests**, không lỗi; `git diff --check` đạt. Do Windows khóa JAR ứng dụng local đang chạy, toàn bộ Maven được chạy trong bản sao nguồn `.local/owner-approval-verify` để không dừng dịch vụ. Đã đối chiếu hash **193 file nguồn/POM**, không có khác biệt. Chưa áp dụng V18 lên MySQL đang phục vụ trong phiên này.
