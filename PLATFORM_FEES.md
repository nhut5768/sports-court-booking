# Phí mở tài khoản, chiết khấu và doanh thu hệ thống

## Thiết kế và điều kiện mở quyền

Thêm migration **V20__platform_fees.sql** sau V19, không sửa migration trước và không xóa/reset dữ liệu. Phiên sửa code không chạy migration vào MySQL đang phục vụ.

- Mặc định phí mở tài khoản **0 VNĐ**, chiết khấu **5%**. Admin cấu hình chiết khấu trong **5–10%**, tối đa hai chữ số thập phân. Phí mở phải là số VNĐ nguyên không âm.
- Tài khoản có sẵn khi áp dụng V20 mang trạng thái `EXEMPT_LEGACY` — **Miễn phí, tài khoản hiện có**. Không tạo khoản phải thu mở tài khoản cho các tài khoản này. Miễn phí mở không đồng nghĩa miễn chiết khấu tháng.
- Khi chủ sân mới đăng ký, phí mở được chụp theo cấu hình server trong cùng giao dịch tạo tài khoản. Nếu bằng 0: `NOT_REQUIRED`, khoản phí `WAIVED`. Nếu dương: `DUE`. Form không thể tự đặt số tiền hoặc xin miễn phí bằng tham số. Phí hiện hành và tỷ lệ được hiển thị trước đăng ký.
- Bốn điều kiện độc lập cho chủ sân mới: OTP email, điều khoản hiện hành, admin duyệt và phí mở hoàn tất nếu có. Filter và service lưu/quản lý sân đều kiểm tra. Admin duyệt không tự đánh dấu thanh toán; chủ sân báo chuyển tiền chưa mở quyền. Chỉ admin xác nhận nhận tiền mới chuyển phí mở sang `PAID`.
- Chủ sân chưa duyệt có thể xem khoản phải trả nhưng chưa được báo chuyển khoản hoặc nhận hướng dẫn thanh toán để tránh thu trước khi duyệt hồ sơ. Trang phí được mở dù chưa hoàn tất phí; OTP/điều khoản vẫn được ưu tiên trước. Chiết khấu tháng còn nợ không tự khóa quyền quản lý sân.
- Nếu admin từ chối hồ sơ trước thanh toán, khoản phí mở đang DUE chuyển `VOID`, có lịch sử người/thời gian hủy và không tính vào còn phải thu hay đã thu. Không hủy hoặc hoàn tự động khoản đã báo chuyển/đã trả; trường hợp bất thường cần đối soát riêng, thao tác từ chối sẽ không làm mất dữ liệu giao dịch.

## Ngân hàng hệ thống và QR

Hiện chưa có thông tin **mã ngân hàng, số tài khoản, tên chủ tài khoản nhận phí hệ thống** được cung cấp hoặc ghi vào cấu hình mới. Không tự lấy tài khoản nhận cọc của một chủ sân làm tài khoản thu phí của Sân Nhà.

Admin đi tới `/admin/revenue/settings`, nhập ngân hàng nhận phí thực tế. Ngân hàng dùng danh sách `AppConstants.BANKS`; QR dùng chung helper `VietQr` với QR tiền cọc hiện có. Không có thông tin ngân hàng thì chưa bật được phí mở dương hoặc chốt kỳ có số tiền phải trả. Vẫn cho cấu hình phí mở 0 và xem ước tính doanh thu/chiết khấu.

Mỗi khoản có nội dung duy nhất **SN PHI {id}**, QR có số tiền và nội dung sẵn. Số tiền, ngân hàng và nội dung của khoản đã lập được giữ nguyên khi thay đổi cấu hình; cấu hình mới áp dụng cho khoản được lập sau đó. Khi đổi ngân hàng, admin cần đối soát các khoản còn chờ theo tài khoản ghi trong từng khoản phí.

## Chốt chiết khấu tháng

Admin xem trước theo ID chủ sân và tháng tại `/admin/revenue/preview`. Tính tổng **toàn bộ `Booking.amount` của các đơn `COMPLETED`**, theo **ngày chơi** trong tháng, đúng cách truy vấn doanh thu hiện có. Không cộng đơn hủy, đơn mới xác nhận, cọc đang giữ hay tiền cọc bị giữ lại vào doanh thu này.

Công thức: `tổng doanh thu COMPLETED × tỷ lệ / 100`, làm tròn **một lần trên tổng** tới VNĐ, `HALF_UP`. Chỉ chốt tháng đã kết thúc; trước chốt là ước tính và dùng tỷ lệ hiện hành. Khi chốt lưu owner/tháng, tổng doanh thu, tỷ lệ, số tiền, số đơn và từng **booking ID, court ID, ngày chơi, thành tiền**. Thay đổi tỷ lệ hoặc dữ liệu đặt sân sau đó không thay đổi kỳ đã chốt. Nếu không có doanh thu/phí bằng 0, ghi `WAIVED`, không giả lập đã nhận thanh toán.

Kỳ chốt phản ánh các đơn đã COMPLETED tại thời điểm chốt. Đơn hoàn tất muộn sau khi chốt không được tự cộng vào kỳ đã đóng; hiện chưa có luồng điều chỉnh/mở lại kỳ. Admin cần kiểm tra và hoàn tất đối soát đơn trước khi chốt. Không tự gọi lại hoặc tạo khoản thu khác để bù mà thiếu quy trình điều chỉnh.

## Thanh toán và tổng hợp

Luồng: **DUE → REPORTED → PAID**. Chủ sân mở `/owner/fees`, chọn khoản và báo **Tôi đã chuyển khoản**. Admin đối chiếu tiền ngân hàng, sau đó xác nhận tại chi tiết khoản phí. Đây là xác nhận thủ công, chưa tích hợp tra cứu ngân hàng/webhook hoặc hoàn/hủy khoản phí.

Lưu người thao tác và thời gian cho sự kiện lập khoản, báo chuyển và xác nhận; lưu người/thời gian admin xác nhận trực tiếp trên khoản phí. Các giao dịch dùng khóa quản trị và khóa khoản phí. Có unique constraint theo owner/loại/kỳ; dữ liệu đơn có booking ID duy nhất; sự kiện có unique theo khoản/hành động. Lặp hoặc đồng thời không tạo thêm kỳ hay ghi đè người/thời gian xác nhận lần đầu.

Mục **Doanh thu hệ thống** trong thanh điều hướng admin (`/admin/revenue`) có:

- Phí mở đã thu, chiết khấu đã thu và tổng đã thu: **chỉ SUM khoản PAID**, không cộng REPORTED/WAIVED, không join lịch sử để nhân bản số tiền.
- Chờ xác nhận: tổng REPORTED. Còn phải thu: tổng DUE + REPORTED của các khoản đã lập/kỳ đã chốt, gồm phần đang chờ xác nhận; không cộng ước tính chưa chốt.
- Doanh thu đặt sân làm căn cứ được hiển thị riêng, chỉ lấy doanh thu snapshot các kỳ MONTHLY phù hợp bộ lọc; không cộng vào tổng thu phí hệ thống.
- Bộ lọc tháng, ID chủ sân, loại phí và trạng thái. Tháng của phí mở là tháng lập khoản; tháng của chiết khấu là kỳ doanh thu. Tổng áp dụng trên toàn bộ kết quả lọc, không chỉ trang hiện tại. Bảng có phân trang, chi tiết kỳ/căn cứ và xác nhận thanh toán.

Trang chủ sân và admin đọc cùng khoản phí, không lưu trạng thái riêng ở trình duyệt. VNĐ dùng định dạng Việt Nam, ví dụ **100.000 VNĐ**. Endpoint admin kiểm tra cả Spring Security role lẫn quyền ADMIN đang hoạt động trong service. Chủ sân chỉ xem/báo chuyển các khoản của chính mình; mọi POST có CSRF. Không nhận số tiền, trạng thái đã trả hoặc người xác nhận từ client.

## Nghiệm thu local

1. Chạy bản mới, để launcher backup và Flyway lần lượt áp dụng migration còn thiếu (V18/V19/V20 nếu chưa chạy):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-local.ps1 -Restart
```

Không dùng `-SkipBuild` cho lần đầu sau sửa. Credential DPAPI giữ nguyên. Không có migration nào được tự áp dụng trong phiên sửa này.

2. Admin hiện có → **Doanh thu hệ thống** → **Cấu hình phí và ngân hàng hệ thống**. Khi chưa có ngân hàng thật, kiểm tra cảnh báo và không thử chuyển tiền. Điền thông tin nhận phí của hệ thống rồi chọn phí mở và tỷ lệ 5–10%.
3. Đăng ký chủ sân mới với checkbox điều khoản, OTP, admin duyệt. Nếu có phí mở: `/owner` chuyển tới `/owner/fees`; chủ sân báo chuyển vẫn chưa được tạo sân. Chỉ sau admin xác nhận mới mở quyền, đồng thời doanh thu hệ thống tăng đúng một lần.
4. Với chủ sân cũ, trang phí hiển thị miễn phí mở tài khoản. Dữ liệu và quyền đã được duyệt giữ nguyên, vẫn cần xác nhận điều khoản hiện hành theo luồng trước đó.
5. Tạo dữ liệu COMPLETED của tháng trước theo luồng đặt sân hiện có; admin xem trước/chốt kỳ. Kiểm tra tổng, tỷ lệ và từng đơn. Đổi cấu hình tỷ lệ rồi mở lại kỳ: giữ số cũ. Gửi chốt lặp không sinh kỳ thứ hai.
6. Chủ sân thanh toán kỳ, admin xác nhận, dùng các bộ lọc và so sánh tổng với bảng chi tiết. Khoản chỉ báo chuyển không được tính đã thu; nhấn xác nhận lặp không làm tăng tổng.

Kiểm thử `FeeIntegrationTest`: miễn phí mặc định/legacy, đủ bốn điều kiện, làm tròn, chỉ tính COMPLETED, snapshot bất biến, cấu hình ngân hàng/tỷ lệ, bộ lọc và tổng hợp, phân quyền/CSRF, báo/confirm qua HTTP đồng bộ, giả mạo số tiền/miễn phí, đóng/xác nhận đồng thời. Kiểm thử migration kiểm tra default cũ được miễn, phí 0 và tỷ lệ 5. Tất cả dùng H2 riêng, mail giả, không chuyển tiền hoặc gọi ngân hàng thật.

Kết quả cuối: **Maven clean verify thành công, 252 tests, không lỗi**; `git diff --check` đạt. Do JAR local bị Windows khóa, toàn bộ Maven chạy trong `.local/platform-fees-final-verify`; đối chiếu hash **220 file nguồn/POM** không khác biệt. V18/V19 giữ nguyên. Chưa áp dụng V20 vào database đang chạy và chưa thực hiện chuyển khoản ngân hàng thật.

Các file chính mới: `FeeService`, `FeeController`, `FeeSettings`, `FeeCharge`, `FeeChargeItem`, `FeeEvent` cùng repository/initializer; helper `VietQr`, `Vnd`; migration V20; các trang `admin-revenue`, `fee-settings`, `fee-preview`, `fee-detail`, `owner-fees`; kiểm thử `FeeIntegrationTest`. Tích hợp vào `Account`, `AccountService`, filter phiên, điều hướng đăng nhập, duyệt chủ sân, nav admin/chủ sân và QR cọc hiện có. Các kiểm thử đăng ký/OTP/điều khoản được giữ và cập nhật phần dọn dữ liệu tài chính của fixture.
