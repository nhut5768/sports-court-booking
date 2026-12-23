# Kèo giao lưu

Tính năng cho khách đã đặt sân mở **kèo** để tìm thêm người chơi cùng. Người khác xin tham gia, chủ kèo duyệt, rồi cả nhóm hẹn giờ trong chat riêng của kèo.

## Luồng sử dụng

1. **Mở kèo:** chỉ mở được từ một đơn đã **báo chuyển cọc** (`DEPOSIT_SENT`) hoặc **đã xác nhận** (`CONFIRMED`), và giờ chơi chưa bắt đầu.
   - Vào trang đơn `/bookings/{id}`, bấm **Mở kèo giao lưu**.
   - Điền trình độ, số người cần thêm (1–20), chi phí dự kiến mỗi người và ghi chú.
   - Tùy chọn: điền tài khoản ngân hàng của chủ kèo để bật **giữ chỗ bằng chuyển khoản trước** (xem mục "Chống bùng kèo").
   - Chi phí gợi ý = tiền sân ÷ (số người cần thêm + 1), làm tròn lên tới 1.000đ. Chủ kèo sửa được, trong khoảng 0 đến tổng tiền sân.
   - Đơn nhiều giờ liền nhau chỉ có một kèo, gắn vào giờ đầu tiên.
2. **Tìm kèo:** trang `/matches` công khai, ai cũng xem được. Lọc theo môn, khu vực, ngày và trình độ (kèo "Mọi trình độ" luôn hiện). Trang chỉ liệt kê kèo còn mở, còn chỗ, đơn sân còn hiệu lực và chưa tới giờ chơi.
3. **Xin tham gia:** khách đã đăng nhập, đã xác thực email, gửi yêu cầu kèm lời nhắn tùy chọn. Chủ kèo nhận thông báo.
4. **Duyệt:** chủ kèo bấm **Nhận** hoặc **Từ chối**, người xin nhận thông báo kết quả.
   - Khi đủ người, kèo hiện "Đã đủ người" và rời khỏi danh sách.
   - Người bị từ chối không xin lại được. Người tự rời kèo thì xin lại được.
5. **Chat nhóm:** chỉ chủ kèo và người đang giữ chỗ (đã được nhận, kể cả đang chờ chuyển tiền) mới thấy và nhắn được. Nhóm chat nằm trong khung **Chat Sân Nhà → Hội thoại** (mục "Nhóm kèo giao lưu"), hoặc bấm **Mở nhóm chat** trên trang kèo. Khung chat tự lấy tin mới mỗi 5 giây (`GET /api/matches/chats` liệt kê nhóm, `/api/matches/{id}/messages` đọc/gửi tin).
6. **Rời hoặc đóng kèo:**
   - Người chơi rời kèo thì chỗ được trả lại và chủ kèo nhận thông báo.
   - Chủ kèo đóng kèo thì mọi người đang chờ duyệt hoặc đã tham gia nhận thông báo. Chủ kèo có thể mở lại kèo đó.
   - Kèo tự kết thúc khi đơn sân bị hủy hoặc tới giờ chơi.

> **Kèo riêng của nhóm ghép đội.** Nhóm ghép đội đặt sân chia tiền bằng một kèo riêng (`private_group`). Kèo riêng dùng cùng luồng QR, SePay, chủ sân xác nhận và hoàn tiền như kèo của chủ sân. Nó không hiện công khai và không nhận người ngoài. Xem `docs/GHEP_DOI.md`.

## Chống bùng kèo: chuyển trước phần chi phí

Bật khi kèo có chi phí > 0 **và** chủ kèo điền tài khoản ngân hàng (ngân hàng trong danh sách, 6–19 chữ số, tên không dấu viết hoa). Không điền thì kèo chạy như cũ: được nhận là vào kèo luôn, tiền trả tại sân.

| Bước | Trạng thái người chơi | Ghi chú |
|---|---|---|
| Chủ kèo bấm **Nhận** | `AWAITING_PAYMENT` – Chờ chuyển tiền | Chỗ được giữ 30 phút (không quá giờ chơi). Người chơi thấy QR VietQR, số tài khoản, số tiền và nội dung `SANNHA KEO {kèo} {yêu cầu}`. |
| Người chơi bấm **Tôi đã chuyển tiền** | `PAYMENT_SENT` | Hết đếm giờ; chủ kèo nhận thông báo. |
| Chủ kèo bấm **Đã nhận tiền** | `ACCEPTED` – Đã tham gia | Chỗ chính thức. |
| Chủ kèo bấm **Chưa nhận được** | quay lại `AWAITING_PAYMENT` | Người chơi có thêm 30 phút để kiểm tra và báo lại. |
| Quá hạn mà chưa báo chuyển | `EXPIRED` – Hết hạn chuyển tiền | Chỗ trả lại cho kèo, cả hai bên nhận thông báo. Người chơi được xin lại. |

Hoàn tiền (chủ kèo tự chuyển trả, rồi bấm **Đã hoàn tiền** để báo người chơi):

- Người chơi đã chuyển rồi **rời kèo trước giờ chơi hơn 2 tiếng** (`CUSTOMER_CANCEL_HOURS`) → chủ kèo phải hoàn.
- **Rời sát giờ** (ít hơn 2 tiếng) hoặc không đến → mất số tiền đã chuyển (`forfeited`). Trang kèo cảnh báo trước khi bấm Rời kèo.
- Chủ kèo **đóng kèo** hoặc **đơn sân bị hủy** → hoàn cho mọi người đã chuyển.
- Khi còn khoản chưa hoàn, người đó không xin lại kèo được cho tới khi chủ kèo bấm Đã hoàn tiền.

Việc hết hạn được xử lý mỗi lần có người mở danh sách/trang kèo hoặc thao tác trên kèo, nên không cần job chạy nền.

## Dịch vụ chụp hình / quay video highlight

Dịch vụ tùy chọn, phí 200.000đ (`PlayMatchService.MEDIA_FEE`). Phí này là tiền thuê máy và người quay chụp trong giờ chơi.

1. **Chủ sân bật khi mở kèo:** tích ô "Có dịch vụ chụp hình / quay video highlight" ở `/owner/matches`. Mức phí lúc mở kèo được lưu vào `play_matches.media_fee`, nên đổi hằng số sau này không ảnh hưởng kèo cũ. Kèo không bật thì khách không thấy ô tích, và gửi lên cũng bị từ chối.
2. **Khách tích khi vào kèo nếu muốn:** "Tôi muốn chụp hình / quay video highlight". Khách tích thì số tiền phải chuyển = phần tiền sân × số chỗ + 200.000đ. Phí chỉ tính một lần cho cả nhóm, dù khách dẫn theo người đi cùng. Khách không tích thì trả như bình thường.
3. Chủ sân thấy nhãn "📷 Đặt quay/chụp highlight" cạnh người đã đặt trên trang kèo, và nhận thông báo khi khách giữ chỗ có đặt dịch vụ.

### Giao video / ảnh

1. **Chủ sân gửi link sau buổi chơi:** sau giờ bắt đầu, trang kèo của chủ sân có ô "Gửi link video/ảnh" cạnh từng người đã đặt. Chủ sân dán link Drive, YouTube hay Google Photos. Chỉ nhận link `http(s)` có tên miền, tối đa 500 ký tự; sửa lại được bằng "Cập nhật link". Sân Nhà không lưu file video, nên ổ đĩa VPS không bị đầy.
2. **Khách nhận thông báo** và thấy nút "Mở video/ảnh highlight" trong mục "📷 Video / ảnh highlight" trên trang kèo. Link chỉ người đó và chủ sân thấy.
3. **Nhắc chủ sân:** việc cần làm ở `/owner` ("… người chơi chờ nhận video/ảnh highlight"), số trên menu Kèo giao lưu, và dòng "📷 … người chờ video/ảnh" trong bảng kèo. Chỉ tính từ khi buổi chơi bắt đầu.
4. **Hạn giao:** 48 giờ sau giờ kết thúc buổi chơi (`MEDIA_DELIVERY_HOURS`). Quá hạn mà chưa có link, khách (đã được xác nhận tiền) bấm "Chưa nhận được video, yêu cầu hoàn phí" và nhập tài khoản. Khoản hoàn bằng đúng phí dịch vụ, đi qua luồng hoàn tiền của kèo:
   - chủ sân hoàn trong 48 giờ, có QR hoàn tiền;
   - SePay ghi nhận tự động khi nội dung có `HOAN KEO`;
   - trang `/owner/refunds` ghi "hoàn phí quay/chụp".
   Sau khi khách đã yêu cầu hoàn, chủ sân không gửi link cho người đó được nữa. Kèo bị đóng thì không xét giao video, vì người chơi đã được hoàn toàn bộ.

Mọi khoản tiền đều tính từ `PlayMatchService.due()`: mã QR, SePay tự xác nhận (chuyển thiếu phí dịch vụ thì chưa xác nhận), hoàn tiền khi rời kèo đúng hạn (90% của toàn bộ số đã chuyển), và hoàn đủ khi chủ sân đóng kèo. Rời sát giờ thì mất cả phí dịch vụ, như phần tiền sân. Dữ liệu ở migration `V38__keo_quay_chup_highlight.sql`.

## Tiền và quyền riêng tư

- Sân Nhà **không thu, không giữ** tiền chia. Tiền chuyển thẳng vào tài khoản của chủ kèo; Sân Nhà chỉ ghi lại các bước báo chuyển, xác nhận và hoàn tiền.
- Số tài khoản của chủ kèo chỉ hiện cho người đang ở bước chuyển tiền, không hiện trên trang công khai, danh sách kèo hay câu trả lời AI.
- Người khác chỉ thấy **tên gọi** (từ cuối của họ tên). Email và số điện thoại không hiện ở trang kèo, chat nhóm hay câu trả lời AI.

## Chat AI

Tool `matches` (sport/area/date) trả tối đa 5 kèo đang mở, gồm: sân, ngày, giờ, trình độ, số chỗ còn và chi phí dự kiến mỗi người. Kết quả không có tên người chơi. Backend gắn link `/matches/{id}` vào câu trả lời.

## Dữ liệu

Migration `V28__play_matches.sql` tạo các bảng sau:
- `play_matches`: unique theo `booking_id`, ràng buộc CHECK số chỗ và chi phí.
- `play_matches` có thêm `bank_code`, `bank_account_no`, `bank_account_name` (để trống = không thu trước).
- `play_match_members`: unique theo cặp (kèo, người chơi); các cột `payment_due_at`, `payment_reported_at`, `paid_at`, `refunded_at`, `forfeited` cho luồng chuyển trước.
- `play_match_messages`.

Migration cũng thêm cột `notifications.link` để thông báo về kèo dẫn thẳng tới trang kèo.

Khi duyệt người, xác nhận tiền, hết hạn hoặc rời kèo, backend khóa dòng kèo (`PESSIMISTIC_WRITE`) để số người không vượt số chỗ.
