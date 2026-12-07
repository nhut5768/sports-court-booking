# Hội thoại LLM Sân Nhà — bản local 01/12/2026

> Cập nhật sửa demo: [ASSISTANT_INTRO_FIX.md](ASSISTANT_INTRO_FIX.md). Câu “tôi muốn đặt sân” và luồng đến phiếu/xác nhận/QR đã được nghiệm thu bằng Gemini thật. Các kết quả timeout/chưa nghiệm thu bên dưới là lịch sử của đợt trước; xem báo cáo sửa lỗi để biết phạm vi và phần chưa xác minh.

`POST /api/assistant/messages` gọi `AiIntentClient.converse`, không dùng `AssistantLanguageService.parse`, `AssistantFlowService.local` hoặc `interpret` để hiểu tin nhắn. `interpret` chỉ giữ cho adapter cũ. Mock chỉ có trong test configuration.

Gemini dùng native functions có schema: `assistant_tool` tra dữ liệu/chuẩn bị phiếu; `ask_customer` hỏi phần thiết yếu còn thiếu hoặc hướng dẫn; `respond_customer` trả lời kèm `evidenceIds`. Backend kiểm tra whitelist/kiểu/giới hạn, giải tham chiếu sân theo thứ tự và sân đang chọn. Không cần ngày/giờ/ngân sách khi hỏi thông tin/đánh giá; không nêu khu vực thì tìm toàn hệ thống. Mọi giá/lịch/đánh giá lấy từ service đang có.

Sau công cụ công khai, model nhận DTO đã lọc để trả lời trực tiếp. Điều kiện, sân đang nói tới và lịch sử công khai được giữ trong phiên. `AssistantGrounding` kiểm tra bằng chứng, một số phát biểu giao dịch bị cấm, URL tự sinh và số tiền không có trong dữ liệu. Đây là lớp phòng vệ, không chứng minh mọi phát biểu tự nhiên đều đúng nghĩa. Prompt yêu cầu không suy ra uy tín/chất lượng từ số lượt đánh giá. Thẻ và liên kết nguồn do backend tạo.

Kết quả đơn riêng, phiếu, token, QR và thông tin ngân hàng đi thẳng UI, không quay lại model. Lỗi công cụ đơn riêng cũng kết thúc vòng model. Mã đơn khách gõ được che trước khi gửi provider, backend giữ để service kiểm tra quyền. Email/điện thoại/chuỗi riêng bị che; OTP/mật khẩu/API key/ngân hàng bị chặn. Không log payload hoặc khóa.

Tái sử dụng catalog/review/search/order/booking service, phiếu và QR. Chỉ nút xác nhận sau khi đồng ý mới tạo/hủy đơn. Giữ CSRF, kiểm tra quyền, hạn phiếu, kiểm tra từng giá/lịch mới nhất trong transaction, idempotency và rollback nhóm. Không tự nhận cọc/chuyển tiền. Đổi lịch trực tiếp chưa hỗ trợ; không hủy đơn cũ rồi đặt lại.

Giới hạn: 3 vòng Gemini và 2 công cụ nghiệp vụ/tin; output 2048 token/vòng (tối đa 6144/tin), dừng nếu tổng usage provider báo vượt 12.000 token, ngân sách thời gian vòng gọi 55s, request provider tối đa 25s. Lịch sử tối đa 8 nội dung/6.000 ký tự; payload tối đa 49KiB. Có rate limit, semaphore và chống gửi lặp. Provider lỗi giữ điều kiện, báo ngắn, cooldown 60s; không tự retry hoặc đẩy về menu. Endpoint điều khiển backend cũ còn hoạt động nhưng UI không tự hiện wizard/gợi ý.

## Ngữ cảnh bổ sung (07/12/2026)

- **Sân khách đang xem:** widget gửi `pageCourtId` khi đang ở trang `/courts/{id}`. Backend chỉ nhận nếu sân công khai, đang nhận đặt. Khi đó ngữ cảnh có `currentPageCourt` (mã, tên, địa điểm, môn, khu vực) và `currentCourt=true` trỏ tới sân này. Sân không hợp lệ thì bỏ qua.
- **Vị trí và chỉ đường:** `court_details` kèm địa chỉ, cho biết chủ sân đã ghim vị trí hay chưa, cùng hai nút do backend tạo: *Chỉ đường (Google Maps)* và *Xem bản đồ trên trang sân*. URL gửi tới model bị thay bằng `[ẩn liên kết]`, và câu trả lời có URL vẫn bị chặn. Widget chỉ mở link `https://www.google.com/maps/dir/?api=1&destination=…`, trong tab mới với `noopener noreferrer`.
- **Kiến thức Sân Nhà:** `policy` trả `AssistantLookupService.knowledgeText()` gồm chính sách, cách đặt, cọc bằng QR, giữ chỗ, hủy và hoàn cọc, đăng ký chủ sân, kênh hỗ trợ. Mọi quy tắc đều lấy từ `AppConstants`/`BookingService`.
- **Khách đăng nhập:** ngữ cảnh `customer` chỉ gồm `signedIn`, tên gọi (từ cuối của họ tên) và một dòng tóm tắt đơn gần nhất (sân · ngày · giờ · trạng thái). Không gửi email, số điện thoại, mã đơn hay số tiền.
- **Lịch trống:**
  - `availability` có `date` và `hours=[]` trả lịch cả ngày: khung còn trống và khung đã đặt hoặc bị khóa của một sân, hoặc tối đa 5 sân cùng môn/khu vực. Nếu sân kín cả ngày thì nêu tối đa 2 ngày gần nhất còn trống trong 7 ngày tới.
  - Khi sân đã chọn bị kín đúng khung yêu cầu, backend gợi ý các giờ khác của sân đó và các sân khác còn trống đúng khung (ưu tiên cùng khu vực, sau đó toàn hệ thống). Các sân gợi ý có thể chọn ngay để lập phiếu.
  - Tìm chung mà không có sân nào trống thì nêu các khung khác còn trống trong ngày.

## Bằng chứng và giới hạn

Kết quả cuối: `docs/ASSISTANT_LLM_VERIFICATION.json`, `target/assistant-llm-final-verified.log` và XML Surefire. Mock kiểm tra giao thức, dữ liệu, phân quyền và transaction; không chứng minh hiểu ngôn ngữ.

Browser test `scripts/check-assistant-llm-browser.mjs` chỉ gọi localhost:18091 với H2 và mock protocol cố định: đánh giá/nguồn → tiện ích → đổi khu vực/toàn hệ thống → sân thứ hai/lịch/giá từng giờ → phiếu → xác nhận/QR → xác nhận lặp → đơn riêng → hủy có xác nhận. Kiểm tra desktop 1440px, mobile 390px/320px, mục nhắn chủ sân và lỗi JavaScript. Ảnh/report: `target/assistant-llm-ui/`. Mock được ghi rõ trên UI.

Gemini thật dùng `scripts/check-assistant-real-ai.ps1`: key từ DPAPI local, chỉ truyền environment của child process; không ghi argv/file/log. H2 riêng trong RAM; tối đa 4 câu/12 provider calls mỗi đợt, dừng khi lỗi, không retry hoặc chuyển tiền. Câu mới gồm tư vấn số lượt, so sánh nối tiếp, đổi ý sang Gò Vấp và buổi tối mơ hồ.

- Đợt 30/11: hai lượt đầu có dữ liệu thật về điểm/số lượt/giá/tiện ích; lượt đổi khu vực bị provider 429 QUOTA. Có suy diễn uy tín từ số lượt, đã siết prompt. Báo cáo: `target/assistant-conversation-real-ai-20261130.json`. Không ghi nhận toàn luồng đạt.
- Đợt 01/12 trước khi buộc hàm trả lời: backend chặn `INVALID_RESPONSE` sau hai calls. Báo cáo: `target/assistant-conversation-real-ai-rejected-20261201.json`.
- Bản native response cuối: timeout sau hai calls, chưa có câu trả lời hoàn chỉnh; đã dừng. Báo cáo: `target/assistant-conversation-real-ai.json`. **Bản cuối chưa nghiệm thu thành công chất lượng Gemini thật**, gồm đổi ý, câu mơ hồ và handoff đặt/hủy qua LLM thật. Mock không thay thế nghiệm thu AI.

Chưa kiểm chứng tải thực tế/MySQL production hoặc độ chính xác ngôn ngữ ngoài mẫu hạn chế. Không có migration mới trong bản đổi hội thoại. Không commit/push/deploy hoặc sửa dữ liệu thật.

## Chạy demo

PowerShell tại dự án:

```powershell
.\scripts\run-assistant-demo.ps1 -RealAi
```

Script chạy các kiểm thử assistant trước, rồi mở server H2 tại `http://127.0.0.1:18091`. Tài khoản fixture: `qa-customer@demo.invalid` / `LocalDemo123!`. `-RealAi` dùng Gemini và quota sẵn có, không bật trả phí; thiếu cấu hình thì dừng. Script in PID và lệnh `Stop-Process -Id ...` để dừng; dữ liệu RAM mất khi tiến trình kết thúc.

Kịch bản: mở chat → hỏi câu mới về sân cầu lông nhiều nhận xét ở Bình Thạnh → hỏi giá/tiện ích hai sân vừa trả → đổi sang Gò Vấp → tìm toàn hệ thống → sân thứ hai ngày mai 18–20h → ngân sách 300k cả buổi → yêu cầu đặt → kiểm tra phiếu/đồng ý/bấm xác nhận → xem mã đơn và QR, không chuyển tiền → xem đơn của tôi → yêu cầu hủy → kiểm tra hậu quả/đồng ý/xác nhận. Khi provider lỗi, giữ phiên và dừng nghiệm thu AI; không dùng mock thay thế.

Demo UI tái lập, không gọi Gemini:

```powershell
.\scripts\run-assistant-demo.ps1
node scripts/check-assistant-llm-browser.mjs
```

Mock trả theo thứ tự test bất kể câu viết, chỉ kiểm tra UI/nghiệp vụ. Muốn chạy lại phải khởi động lại demo. Chuỗi câu nằm trong script browser; đơn QA cuối luồng đã hủy, seed chỉ ở H2. Thêm `-SkipTests` khi kiểm thử vừa đạt.
