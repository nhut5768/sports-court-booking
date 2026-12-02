# Cập nhật bảng giá và xóa mềm sân con

## Thay đổi

- Bảng giá nằm ngay dưới thông tin chính của địa điểm, trước danh sách sân con/lịch. Mỗi lần đổi sân con, trang lấy bảng giá của sân đang chọn; giá khi đặt vẫn được kiểm tra ở server.
- Chủ sân có nút **Xóa** và hộp xác nhận chứa tên sân. Server kiểm tra chủ sở hữu, trạng thái quyền quản lý và khóa cùng bản ghi sân mà luồng đặt sân sử dụng. Các đơn giữ chỗ, báo cọc hoặc đã xác nhận chặn xóa.
- Migration mới `V22__court_soft_delete.sql` chỉ thêm thời điểm/người xóa và index. Sân đã xóa không nhận đặt mới và không xuất hiện trong tìm kiếm; không xóa địa điểm, sân khác, đơn, thanh toán, đánh giá hay dữ liệu tính doanh thu. Bộ lọc chủ sân vẫn cho xem lịch sử sân đã xóa.
- Bỏ cấp mật khẩu tạm ở giao diện, controller và service của OWNER; đường dẫn cũ bị từ chối ở Spring Security. Khôi phục mật khẩu OTP và chức năng admin giữ nguyên.

## Nghiệm thu

1. Mở chi tiết địa điểm trên desktop và mobile: bảng giá xuất hiện ngay sau thông tin chính. Đổi sân con có giá khác và kiểm tra giá/lịch đổi đúng.
2. Vào **Chủ sân → Sân của tôi**, xóa sân không có đơn còn hiệu lực. Kiểm tra hộp thoại ghi đúng tên, sân biến mất khỏi danh sách nhận đặt và đường dẫn công khai trả 404; địa điểm và sân khác còn nguyên.
3. Thử xóa sân đang có đơn giữ chỗ/chờ cọc/đã xác nhận: phải hiện lý do chặn. Dùng tài khoản chủ sân khác không được xóa dù sửa ID.
4. Với sân đã có đơn hoàn tất nhưng không còn đơn hiệu lực: sau xóa vẫn xem được đơn/thanh toán và doanh thu, chọn mục **Đã xóa (lịch sử)** trong bộ lọc.
5. Chi tiết khách đặt không còn nút cấp mật khẩu tạm. Gửi POST đường dẫn cũ bằng OWNER, có CSRF hợp lệ, vẫn bị 403. Dùng **Quên mật khẩu?** để khách tự khôi phục qua OTP.

`CourtDeletionIntegrationTest` kiểm tra quyền, CSRF, chặn đơn hiệu lực, lịch sử, sửa sân đã xóa, yêu cầu lặp và đồng thời đặt/xóa. `CourtDeletionMigrationTest` kiểm tra dữ liệu trước migration được giữ lại. Script `scripts/smoke-owner-update-browser.mjs` chỉ chạy trên H2 demo cô lập cổng 8083, không dùng cho dữ liệu trực tuyến.

Kết quả ngày 14/11/2026: `Maven clean verify` đạt **285 tests, 0 failures/errors/skipped** trên bản sao có mã nguồn trùng hash với workspace. Kiểm tra Chrome thực tế ở 1440×1100 và 390×844 đạt các thao tác đổi sân/giá, xác nhận xóa đúng tên, xóa sân trống, chặn sân có đơn và POST cấp mật khẩu cũ trả 403; không có tràn ngang hoặc lỗi JavaScript. Các kịch bản dùng tài khoản chủ sân và thao tác đồng thời chạy trên dữ liệu H2 cô lập, không tạo/xóa sân thật để thử trên production.

## Cập nhật trực tuyến

Đóng gói mã nguồn đang làm bằng `scripts/package-vps.ps1`. Build image mới trước khi dừng bản đang chạy. Dùng `deploy/backup.sh --leave-stopped` để sao lưu database **trực tuyến**, ảnh và chứng chỉ ngay trước đổi image/migration. Giữ nguyên `.env`, `DATA_SET` và các volume; không chạy restore hoặc nhập database local cho bản cập nhật này. Giữ image cũ, mã nguồn cũ và bản sao lưu để phục hồi theo `DEPLOY.md`.

Đã cập nhật thực tế lúc 13:56 ngày 14/11/2026 (giờ Việt Nam):

- Image `sannha:20261114-owner-v22`, MySQL giữ nguyên `26.10.0`, dataset giữ nguyên `local20261114a`. Flyway xác nhận 22 migrations hợp lệ, chỉ áp dụng V22 mới.
- Đối chiếu 21 bảng trước/sau: giữ số bản ghi (lịch sử Flyway tăng một), giữ ID và tổng tiền/cọc của 15 đơn; 11 sân con cũ giữ nguyên, chưa có sân nào bị xóa bởi quá trình cập nhật. Không import database local.
- Backup trước migration: `/var/backups/sannha/20261114T065539Z.mRSAbu`; gồm SQL, ảnh, chứng chỉ, mã nguồn và cấu hình private để phục hồi. Giữ image cũ `sannha:20261114-first`.
- Bản offsite: `.local/vps-session/downloads/production-pre-v22-20261114T065619Z.tar.gz` (private, bị Git ignore). SHA256 `02921575e015da4d366a172d0467ce5b535c60cee8d62c4ac81ad942d3b07d02`; hash toàn bộ archive và 10 thành phần bên trong đều khớp. Không chia sẻ archive vì có dữ liệu cá nhân và khóa chứng chỉ/cấu hình.
- HTTPS/redirect www, cookie bảo mật, nút/callback Google, quyền anonymous, bốn ảnh gốc và một yêu cầu Gemini thật đều đạt. Chrome kiểm tra trang chi tiết trực tuyến ở desktop/mobile, vị trí bảng giá và chuyển sân con đạt; không có tràn ngang/lỗi JavaScript. `scripts/smoke-owner-public.mjs` chỉ đọc dữ liệu.
- Container khỏe, không có ERROR trong log sau cập nhật, SSH hoạt động; MySQL/app không mở cổng ra Internet. Lịch backup hằng ngày đã bật. Google provider login/OTP inbox và thao tác OWNER bằng tài khoản thật không được lặp lại trong đợt QA trực tuyến này; kiểm thử chức năng tương ứng đã đạt trên dữ liệu cô lập.

Các file chính của đợt này: `Court`, `CourtRepository`, `BookingRepository`, `BookingService`, `CourtMessagingService`, `VenueService`, `OwnerController`, `AccountService`, `SecurityConfig`; các template `detail`, `owner`, `booking-detail`, `booking-table`; CSS `subcourts.css`/`app.css`; migration V22 và các bài kiểm thử xóa sân/luồng cũ. Không commit hoặc push.
