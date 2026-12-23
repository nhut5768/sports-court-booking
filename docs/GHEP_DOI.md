# Ghép đội, tự lấp sân bị hủy, độ uy tín, dự báo nhu cầu

Bốn chức năng thêm ở migration `V37__ghep_doi_lap_san_uy_tin.sql`. Tất cả đều chấm điểm theo luật cố định, không gọi AI, nên kết quả giải thích được và không gửi dữ liệu khách ra ngoài.

## 1. Ghép đội và tìm đối thủ (`/teammates`)

Khách tạo **hồ sơ người chơi** (`player_profiles`): môn, trình độ, khu vực, buổi rảnh (sáng < 12h, chiều 12–17h, tối từ 17h), có nhận lời mời ghép hay không, có nhận báo sân trống hay không.

Khách đăng **tin** (`team_requests`) loại `TEAMMATES` (tìm đồng đội) hoặc `OPPONENT` (tìm đội đối thủ): môn, trình độ, khu, ngày, buổi, số người cần. Mỗi người tối đa 5 tin đang mở; ngày chơi trong 30 ngày tới.

Điểm hợp (tối đa 90, quy ra phần trăm):

| Tiêu chí | Điểm |
|---|---|
| Cùng trình độ | 30 |
| Lệch một bậc, hoặc một bên "mọi trình độ" | 15 |
| Cùng khu | 25 |
| Tin không ghi khu | 10 |
| Người chơi không ghi khu | 5 |
| Rảnh đúng buổi | 20 |
| Uy tín | +15 rất uy tín, +10 uy tín, +3 trung bình, +5 người mới, −10 cần cải thiện |

Khi đăng tin, 5 người hợp nhất từ 60% trở lên (đã bật nhận lời mời) được báo ngay. Trang chi tiết tin gợi ý thêm: người chơi hợp (chỉ chủ tin thấy), tin cùng môn cùng ngày cùng loại, kèo giao lưu đang mở, sân còn trống đúng buổi.

**Lời mời** (`team_invites`): chủ tin mời người chơi, hoặc người khác xin ghép vào tin. Chỉ người nhận được đồng ý hay từ chối. Số điện thoại của hai bên chỉ hiện sau khi lời mời được đồng ý.

## 2. Tự lấp sân bị hủy

Trên trang sân, khung giờ đã có người đặt có nút **Báo tôi khi trống** (`slot_watches`, tối đa 10 khung đang chờ mỗi người).

Khi một khung giờ được trả lại (khách hủy, hết hạn giữ chỗ chưa thanh toán, chủ sân hủy đơn khách vãng lai), sau khi giao dịch hoàn tất hệ thống báo cho:

1. người đang chờ đúng khung giờ đó;
2. người có hồ sơ bật báo sân trống, cùng môn, cùng khu (hoặc không ghi khu), rảnh đúng buổi.

Mỗi nhóm xếp theo độ uy tín, tổng cộng tối đa 20 người; không báo người vừa hủy và chủ sân. Không báo nếu khung giờ đã qua, ngoài 30 ngày, sân đã tắt, hoặc đã có người khác giữ. Khung giờ vừa trống trong 24 giờ qua và vẫn còn trống được liệt kê ở mục "Sân vừa trống" của trang Ghép đội.

`freed_slots.court_id` cố ý không có khóa ngoại: đây là nhật ký, và để xóa sân không bị vướng.

## 3. Độ uy tín người chơi

Điểm 0–100, bắt đầu từ 70:

- +2 mỗi lượt đã chơi xong (đặt online, không bị báo vắng), tối đa +20;
- +2 mỗi lượt được đánh giá tốt, tối đa +10;
- −15 mỗi lần chủ sân báo không đến;
- −6 mỗi lần hủy sát giờ (đã trả tiền, không được hoàn);
- −8 mỗi lượt bị đánh giá chưa tốt.

Dưới 3 lượt hoạt động là "Người mới". Từ 85 điểm là rất uy tín, từ 70 là uy tín, từ 50 là trung bình, dưới 50 là cần cải thiện.

**Chủ sân báo không đến**: trên trang đơn, sau khi khung giờ kết thúc, với đơn online đã xác nhận hoặc đã hoàn tất. Đơn chuyển sang hoàn tất kèm cờ `bookings.no_show`, khách được báo. Lượt vắng không được đánh giá sân, không dùng để đăng bài cộng đồng.

**Đánh giá người chơi cùng** (`player_ratings`): 👍 hoặc 👎, mỗi người một lần cho mỗi lần chơi, trong 14 ngày sau ngày chơi. Chỉ được đánh giá người đã chơi cùng: hai bên của một lời mời ghép đã đồng ý, hoặc hai thành viên đã được xác nhận chỗ trong cùng một kèo giao lưu.

## 4. Dự báo nhu cầu đặt sân (`/owner/demand`)

Cho chủ sân, theo từng sân hoặc tất cả sân. Lấy đơn chưa hủy và khung giờ kèo giao lưu trong 8 tuần qua, tuần gần nhất nặng nhất (trọng số 8 xuống 1). Tỷ lệ kín của từng thứ và giờ được chia cho số sân.

- Bảng nhiệt theo thứ và giờ mở cửa: từ 70% là dễ kín, dưới 25% là vắng.
- 7 ngày tới: giờ dễ kín còn trống, và giờ thường vắng.
- Gợi ý ngắn: khung đông nhất, khung vắng nên giảm giá hoặc mở kèo giao lưu.

Dưới 10 đơn trong 8 tuần thì trang ghi rõ là chưa đủ dữ liệu để dự báo.

## Xóa tài khoản

`AccountPurgeService` xóa hồ sơ, tin, lời mời, đánh giá và khung giờ đang chờ của tài khoản. Nếu là chủ sân, xóa thêm các bản ghi gắn với sân của họ.

## Kiểm thử

`TeamIntegrationTest` có 8 ca, chạy trên H2. CI kiểm tra migration trên MySQL.
