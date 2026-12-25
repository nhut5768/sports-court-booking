# Kèo giao lưu

**Chỉ chủ sân mở được kèo**, trên sân của mình, ở trang `/owner/matches`. Khách không mở kèo mới. Có hai đường để khách vào kèo: vào kèo của chủ sân, hoặc ghép đội rồi đặt sân chia tiền. Đường thứ hai tạo một kèo riêng, chủ kèo vẫn là chủ sân (xem `docs/GHEP_DOI.md`). Kèo do khách mở từ đơn đặt sân là luồng cũ. Code chỉ giữ để xử lý những kèo tạo từ trước.

Trang `/matches` là mục duy nhất trên menu cho việc chơi cùng nhau. Mục "Ghép đội" riêng đã bỏ khỏi menu trên cùng. Trang có ba tab:

| Tab | Gồm | Ai vào |
|---|---|---|
| **Ghép người** | Kèo ghép người của chủ sân | Từng người, có thể dẫn thêm người đi cùng |
| **Kèo đấu đội** (`?tab=teams`) | Kèo đấu đội của chủ sân, và tin set kèo của các đội chưa có sân | Đội trưởng, một chỗ cho cả đội |
| **Tìm đồng đội** (`?tab=mates`) | Tin của người chưa có sân, cần thêm người | Từng người xin ghép |

Đầu trang có nút "+ Tìm đồng đội" và "+ Set kèo đấu đội" cho khách, và nút "+ Mở kèo trên sân của bạn" cho chủ sân. Bộ lọc dùng chung cho cả ba tab. Mục "Kèo của bạn" gộp các kèo bạn tham gia, tin ghép đội bạn đã đăng, số lời mời hoặc lời thách đấu đang chờ bạn trả lời, và số người đang chờ bạn đánh giá.

## Luồng sử dụng

1. **Mở kèo.** Chủ sân chọn loại kèo (Ghép người hoặc Đấu đội), sân, ngày, khung giờ (tối đa 6 tiếng), số người, trình độ, có nhận quay chụp hay không, và ghi chú. Các giờ được giữ như lịch khóa nên khách khác không đặt trùng. Mọi khách nhận thông báo gợi ý.
   - **Ghép người:** tiền sân chia đều cho số người (từ 2 đến 20), làm tròn lên nghìn đồng.
   - **Đấu đội:** số người nhập là số người mỗi đội (từ 1 đến 20). Kèo luôn có 2 chỗ, mỗi chỗ là một đội, và tiền sân chia đôi.
2. **Tìm kèo.** Trang `/matches` công khai. Lọc theo môn, khu vực, ngày, buổi, trình độ, số tiền tối đa và từ khóa. Trang chỉ liệt kê kèo còn mở, còn chỗ và chưa tới giờ chơi.
3. **Giữ chỗ.** Khách đã đăng nhập bấm vào kèo.
   - Kèo ghép người: chọn số người đi cùng (tối đa 5).
   - Kèo đấu đội: đội trưởng nhập tên đội (không bắt buộc) và số người của đội. Kèo đấu đội không có người đi cùng.

   Giữ chỗ xong, khách có 30 phút để chuyển phần tiền vào tài khoản của chủ sân (xem bảng bên dưới).
4. **Đủ người.** Khi mọi chỗ đều đã trả tiền, kèo hiện "Đã đủ người" (hoặc "Đã đủ 2 đội") và rời khỏi danh sách. Ở kèo đấu đội, hai đội trưởng và chủ sân được báo tên hai đội.
5. **Chat nhóm.** Chỉ chủ kèo và người đang giữ chỗ mới thấy và nhắn được. Nhóm chat nằm trong khung **Chat Sân Nhà → Hội thoại** (mục "Nhóm kèo giao lưu"), hoặc bấm **Mở nhóm chat** trên trang kèo. Khung chat tự lấy tin mới mỗi 5 giây (`GET /api/matches/chats` liệt kê nhóm, `/api/matches/{id}/messages` đọc và gửi tin).
6. **Rời kèo hoặc đóng kèo.**
   - Rời từ 3 tiếng trước giờ chơi trở lên: được hoàn 90%. Rời sát giờ hơn: không hoàn. Chỗ được trả lại cho kèo.
   - Chủ sân đóng kèo: hoàn 100% cho người đã chuyển, giờ sân mở lại cho khách đặt.

> **Kèo riêng của nhóm ghép đội.** Nhóm ghép đội, gồm cả hai đội trưởng của một tin set kèo, đặt sân chia tiền bằng một kèo riêng (`private_group`). Kèo riêng dùng cùng luồng QR, SePay, chủ sân xác nhận và hoàn tiền như kèo của chủ sân. Nó không hiện công khai và không nhận người ngoài. Xem `docs/GHEP_DOI.md`.

## Kèo đấu đội

| | Kèo ghép người | Kèo đấu đội |
|---|---|---|
| Số chỗ | Số người chủ sân nhập | 2 chỗ, mỗi chỗ một đội (`team_match`, `team_size`) |
| Người giữ chỗ | Từng người, kèm người đi cùng | Đội trưởng, khai `team_name` và `team_players` |
| Tiền mỗi chỗ | Tiền sân ÷ số người | Tiền sân ÷ 2 |
| Quay chụp highlight | Một lần cho người đó và người đi cùng | Một lần cho cả đội |
| Thu tiền thành viên | Không có | Việc nội bộ của đội, Sân Nhà không can thiệp |

Thanh toán, xác nhận (SePay hoặc chủ sân xác nhận tay), rời kèo, đóng kèo và hoàn tiền của kèo đấu đội giống kèo ghép người.

## Chống bùng kèo: chuyển trước phần chi phí

Kèo của chủ sân luôn thu trước vào tài khoản của chủ sân. Bảng dưới mô tả cả luồng cũ của kèo do khách mở, trong đó chủ kèo phải bấm Nhận trước.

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

Việc hết hạn được xử lý mỗi lần có người mở danh sách hay trang kèo, và `DepositHoldJob` còn kiểm tra mỗi 30 giây.

### Mục Cần xử lý của chủ sân

Trang `/owner/matches` mở đầu bằng mục **Cần xử lý**, gom việc của mọi kèo nên chủ sân không phải mở từng kèo:

- **Xác nhận tiền chuyển khoản**: mỗi người (hoặc đội) đang `PAYMENT_SENT`, báo sớm nhất trước, kèm kèo, giờ chơi, số tiền, nội dung chuyển khoản `SANNHA KEO {kèo} {chỗ}` và giờ báo chuyển. Hai nút **Đã nhận tiền** / **Chưa nhận được** gọi đúng hai đường xác nhận của trang kèo với `back=owner`, xong quay lại `/owner/matches#can-xu-ly` kèm thông báo kết quả.
- **Gửi video/ảnh highlight**: kèo đã bắt đầu còn người chờ link, nút dẫn tới danh sách người chơi của kèo.
- **Hoàn tiền cho người chơi**: số khoản `REQUESTED`, nút dẫn tới trang Hoàn tiền cho khách.

Bảng **Kèo của bạn** đưa kèo đang có việc lên đầu và gắn nhãn "N khoản chờ xác nhận".

### Thông báo nổi

Người đã đăng nhập (khách, chủ sân) thấy thông báo mới nổi ở góc trên bên phải ngay khi có sự kiện: kèo mới mở, người chơi giữ chỗ hay báo đã chuyển, chủ sân xác nhận, hoàn tiền, đơn đặt sân... Tin nhắn chat vẫn nổi ở góc dưới như cũ.

- `vendor/san-nha-notify.js` hỏi `GET /api/notifications/feed?after={mốc}` mỗi 15 giây khi tab đang mở (và ngay khi quay lại tab). Lần đầu chưa có mốc (`after` bỏ trống) thì máy chủ chỉ trả mốc, không bung lại thông báo cũ. Mốc lưu trong `localStorage` theo tài khoản nên chuyển trang không hiện lại.
- Máy chủ trả `{latest, unread, items}`: tối đa 5 thông báo **chưa đọc** đến sau mốc, mỗi cái có `id`, nội dung, giờ và link. Thông báo đơn đặt sân mở `/owner/bookings/{id}` cho chủ sân, `/bookings/{id}` cho khách.
- Bấm thông báo nổi là đánh dấu đã đọc (`POST /notifications/{id}/read`) rồi mở trang. Thông báo tự ẩn sau 10 giây; rê chuột hoặc focus vào thì dừng đếm, Esc hoặc nút × để đóng. Số trên chuông Thông báo cập nhật theo.
- Trang có vùng `data-live-refresh` (mục Cần xử lý) tự tải lại vùng đó khi có thông báo mới, nên khoản tiền mới hiện ngay không cần F5.

## Dịch vụ chụp hình / quay video highlight

Dịch vụ tùy chọn, phí 200.000đ (`PlayMatchService.MEDIA_FEE`). Phí này là tiền thuê máy và người quay chụp trong giờ chơi.

1. **Chủ sân bật khi mở kèo:** tích ô "Có dịch vụ chụp hình / quay video highlight" ở `/owner/matches`. Mức phí lúc mở kèo được lưu vào `play_matches.media_fee`, nên đổi hằng số sau này không ảnh hưởng kèo cũ. Kèo không bật thì khách không thấy ô tích, và gửi lên cũng bị từ chối.
2. **Khách tích khi vào kèo nếu muốn:** "Tôi muốn chụp hình / quay video highlight". Khách tích thì số tiền phải chuyển = phần tiền sân × số chỗ + 200.000đ. Phí chỉ tính một lần cho cả nhóm, dù khách dẫn theo người đi cùng. Khách không tích thì trả như bình thường.
3. Chủ sân thấy nhãn "📷 Đặt quay/chụp highlight" cạnh người đã đặt trên trang kèo, và nhận thông báo khi khách giữ chỗ có đặt dịch vụ.

### Giao video / ảnh

1. **Chủ sân gửi link sau buổi chơi:** sau giờ bắt đầu, trang kèo của chủ sân có ô "Gửi link video/ảnh" cạnh từng người đã đặt. Chủ sân dán link Drive, YouTube hay Google Photos. Chỉ nhận link `http(s)` có tên miền, tối đa 500 ký tự; sửa lại được bằng "Cập nhật link". Sân Nhà không lưu file video, nên ổ đĩa VPS không bị đầy.
2. **Khách nhận thông báo** và thấy nút "Mở video/ảnh highlight" trong mục "📷 Video / ảnh highlight" trên trang kèo. Link chỉ người đó và chủ sân thấy.
   Trên danh sách **Kèo của bạn** (`/matches`), mỗi kèo người đó có đặt quay/chụp gắn nhãn: "📷 Chờ video highlight", "📷 Đã có video · Xem" (bấm là mở thẳng link ở tab mới) hoặc "📷 Quá hạn video · yêu cầu hoàn phí" (dẫn tới mục hoàn phí trên trang kèo). Đã yêu cầu hoàn phí thì thôi gắn nhãn.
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
