# Ghép đội, tự lấp sân bị hủy, độ uy tín, dự báo nhu cầu

Bốn chức năng thêm ở migration `V37__ghep_doi_lap_san_uy_tin.sql`. Tất cả đều chấm điểm theo luật cố định, không gọi AI, nên kết quả giải thích được và không gửi dữ liệu khách ra ngoài.

## 1. Ghép đội và tìm đối thủ (`/teammates`)

Khách tìm và đăng tin ở trang **Kèo giao lưu** (`/matches`): tab "Tìm đồng đội" và tab "Kèo đấu đội". Menu trên cùng không còn mục Ghép đội riêng. Trang `/teammates` vẫn còn và mở từ menu Tài khoản (mục "Tin ghép đội, lời mời và đánh giá"). Ở đó có hồ sơ người chơi, tin đã đăng, lời mời, đánh giá sau buổi chơi, sân vừa trống và khung giờ đang chờ. Hồ sơ người chơi cũng mở thẳng được từ menu Tài khoản. Trang chi tiết tin có link quay về đúng tab của Kèo giao lưu.

Khách tạo **hồ sơ người chơi** (`player_profiles`): môn, trình độ, khu vực, buổi rảnh (sáng < 12h, chiều 12–17h, tối từ 17h), có nhận lời mời ghép hay không, có nhận báo sân trống hay không.

Khách đăng **tin** (`team_requests`) loại `TEAMMATES` (tìm đồng đội) hoặc `OPPONENT` (set kèo đấu đội, tức tìm đội đối thủ): môn, trình độ, khu, ngày, buổi, số người cần. Mỗi người tối đa 5 tin đang mở; ngày chơi trong 30 ngày tới.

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

**Mỗi tin nhận đúng số người cần.**

| | Tìm đồng đội (`TEAMMATES`) | Set kèo đấu đội (`OPPONENT`) |
|---|---|---|
| Ai vào | Từng người: xin ghép, hoặc được người đăng mời | Đội khác **thách đấu** và khai số người của đội (`team_invites.team_players`) |
| Gợi ý | Người chơi hợp (chỉ người đăng thấy) | Đội khác đang set kèo cùng môn, ngày và buổi, kèm nút "Thách đấu"; đội cùng quân số xếp trước |
| Báo khi đăng | 5 người chơi hợp nhất, độ hợp từ 60% | Người đăng của 5 tin set kèo hợp nhất, độ hợp từ 60% |
| Nhận tối đa | Đúng số người tin cần | 1 đội |
| Khi đủ | Tin tự đóng ("đã đủ người") | Tin tự đóng ("đã có đội đối thủ"). Tin set kèo cùng môn, cùng ngày của đội vừa được nhận cũng đóng. |

Khi tin tự đóng, các lời mời còn chờ tự chuyển thành từ chối và người gửi được báo. Người đăng set kèo không mời được từng người chơi. Kèo đấu đội đã có sân do chủ sân mở nằm ở `/matches?tab=teams`, cùng với các tin set kèo đang mở.

### Nhóm chat và đặt sân chia tiền

Khi tin có ít nhất một lời mời được đồng ý, chủ tin và những người đã được đồng ý thành **một nhóm**. Với tin set kèo (`OPPONENT`), nhóm gồm hai đội trưởng và tiền sân chia đôi.

**Chat nhóm** (`team_messages`). Chỉ thành viên đọc và gửi được. Nút "Mở nhóm chat" nằm trên trang tin. Nhóm cũng hiện trong khung Chat Sân Nhà, mục "Nhóm ghép đội". API dùng `/api/teams/chats` và `/api/teams/{id}/messages`, giống chat kèo. Mỗi tin nhắn dài tối đa 1.000 ký tự. Tin đã đóng vẫn chat được. Từ 7 ngày sau ngày chơi, nhóm không gửi thêm được.

**Đặt sân cho nhóm** (`POST /teammates/{id}/book`). Mục "Sân còn trống" có nút "Đặt sân này cho nhóm". Một thành viên chọn giờ bắt đầu và số tiếng, rồi trở thành người đặt. Hệ thống tạo một **kèo riêng** (`play_matches.private_group`, `team_request_id`). Kèo riêng dùng lại luồng thanh toán kèo của chủ sân:

| Bước | Cách xử lý |
|---|---|
| Giữ sân | Các giờ được giữ ngay. Tin ghép đội đóng lại, nhóm chat nhận một dòng báo. |
| Chia tiền | Tiền sân chia đều cho số thành viên, làm tròn lên nghìn đồng. |
| Chuyển tiền | Mỗi người quét QR chuyển phần mình vào tài khoản chủ sân trong 30 phút. Nội dung chuyển khoản theo mẫu `SANNHA KEO m p`. |
| Xác nhận | Chủ sân bật SePay thì hệ thống tự xác nhận. Không bật thì người chơi bấm "Tôi đã chuyển tiền", rồi chủ sân bấm "Đã nhận tiền". |
| Chuyển thay | Người đặt thấy QR của người chưa chuyển và có thể chuyển thay ("Tôi đã chuyển thay"). |
| Quá hạn | Quá 30 phút, người đặt được báo và có thêm 15 phút để chuyển thay. Vẫn thiếu tiền thì sân được trả lại và ai đã chuyển được hoàn đủ. `DepositHoldJob` kiểm tra mỗi 30 giây. |
| Chốt sân | Khi mọi người đã chuyển, sân được chốt. Cả nhóm và chủ sân đều được báo. |
| Hủy | Chỉ người đặt được hủy, và phải hủy trước giờ chơi. Chưa chốt: ai đã chuyển được hoàn đủ. Đã chốt và còn từ 3 tiếng trước giờ chơi trở lên: mỗi người được hoàn 90%. Sát giờ hơn: không hoàn. |

Kèo riêng không hiện ở danh sách kèo, trang chủ và gợi ý AI. Chỉ thành viên và chủ sân mở được trang của kèo. Người ngoài không vào được. Từng thành viên không rời riêng được. Hoàn tiền dùng chung luồng hoàn tiền kèo: người chơi nhập tài khoản, chủ sân chuyển hoàn (SePay tự nhận nội dung `HOAN KEO m p`).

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

Cho chủ sân, theo từng sân hoặc tất cả sân. Lấy đơn chưa hủy và khung giờ kèo giao lưu trong 3 tuần qua, tuần gần nhất nặng nhất (trọng số 3, 2, 1). Tỷ lệ kín của từng thứ và giờ được chia cho số sân.

- Bảng nhiệt theo thứ và giờ mở cửa: từ 70% là dễ kín, dưới 25% là vắng.
- 7 ngày tới: giờ dễ kín còn trống, và giờ thường vắng.
- Gợi ý ngắn: khung đông nhất, khung vắng nên giảm giá hoặc mở kèo giao lưu.

Dưới 10 đơn trong 3 tuần thì trang ghi rõ là chưa đủ dữ liệu để dự báo.

## Xóa tài khoản

`AccountPurgeService` xóa hồ sơ, tin, lời mời, tin nhắn nhóm, đánh giá và khung giờ đang chờ của tài khoản. Nếu là chủ sân, xóa thêm các bản ghi gắn với sân của họ.

## Kiểm thử

`TeamIntegrationTest` có 8 ca. `TeamGroupIntegrationTest` có 4 ca: chat nhóm, đặt sân chia tiền, quá hạn và chuyển thay, hủy. `TeamMatchIntegrationTest` có 3 ca: kèo đấu đội của chủ sân, set kèo nhận một đội, tìm đồng đội nhận đúng số người. Các test chạy trên H2. CI kiểm tra migration trên MySQL.
