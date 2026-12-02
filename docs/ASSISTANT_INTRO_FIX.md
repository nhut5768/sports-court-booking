# Sửa câu mở đầu và thử lại — 01/12/2026

## Điều đã xác định

Tái hiện câu `tôi muốn đặt sân` trên demo đang chạy trước khi sửa: HTTP 200, 4342ms, một call Gemini, không phiếu/đơn/form. Vì vậy không tái hiện được lần lỗi cụ thể người dùng đã gặp. Log cũ chỉ có mã lỗi tổng quát; **không đủ bằng chứng để gán lần lỗi ấy cho quota, model, timeout hay parse**.

Phát hiện hai lỗi có thể kiểm chứng trong mã:

1. `AssistantGrounding.clarification` dùng biểu thức nhận tiền chứa nhánh `đ` không có ranh giới từ. Câu hỏi hợp lệ như `Bạn cho mình 2 điều: môn muốn chơi và khu vực nhé?` hoặc `2 địa điểm` bị coi là số tiền và ném `INVALID_RESPONSE`. Đã dùng ranh giới từ Unicode. Kiểm thử hồi quy xác nhận hai câu được chấp nhận, còn khẳng định giá `200 đ` không có dữ liệu vẫn bị chặn. Đây là lỗi thực trong bộ kiểm tra; chưa có log chứng minh chính nó gây ra lần lỗi được báo.
2. Nút thử lại chỉ giữ câu chữ rồi submit form, không giữ payload/request ID gốc. Nếu đã gửi câu khác, thử lại câu cũ có thể sinh request ID và bong bóng người dùng mới. Nút cũng nằm ngoài bong bóng nên thiếu kiểu giao diện. Đã tách `sendNatural(payload, retrying)`, dùng lại ID gốc, gắn nút vào bong bóng lỗi, khóa khi bận, giữ bản nháp và loại nút thừa. Giao diện 44px, focus/hover/disabled nhất quán. Không retry tự động; request cũ sau khi điều kiện đã đổi vẫn bị server kiểm tra revision.

Prompt được làm rõ để ý định đặt sân chưa có điều kiện gọi `ask_customer`, hỏi ngắn môn/khu vực, không mở wizard hoặc gọi nghiệp vụ đặt đơn. Không đổi model, endpoint, timeout, quota hay bật trả phí.

## Chẩn đoán an toàn

`AiIntentClient.Diagnostic` lưu tối đa 24 sự kiện: ID, model, endpoint host, chế độ function calling, stage, HTTP status, mã lỗi provider đã lọc, finish reason, tên hàm whitelist, cờ có thought signature, số token và thời gian. Không lưu header/key, request/response text, args công cụ hoặc giá trị chữ ký. Phân biệt lỗi HTTP, timeout kết nối/request, JSON, candidate, function structure và schema câu trả lời. Controller phân biệt lỗi provider với kiểm tra đầu ra; grounding ghi mã quy tắc cố định, không ghi câu bị chặn.

Log demo: `target/assistant-demo-runtime.log`. Kiểm thử HTTP provider mô phỏng phân biệt HTTP 400 `INVALID_ARGUMENT`, JSON lỗi và `MAX_TOKENS`; kiểm tra không lộ key hoặc body lỗi. Giữ nội dung công cụ công khai và vòng gọi có giới hạn như trước.

## Gemini thật

Model thực tế giữ nguyên: `gemini-3-flash-preview`. Endpoint: `https://generativelanguage.googleapis.com/v1beta/models/gemini-3-flash-preview:generateContent`.

Bản cuối đã chạy ba tin tự nhiên trên H2 và tài khoản QA:

1. `tôi muốn đặt sân` → HTTP 200, một call, `ask_customer`, `STOP`: **“Chào bạn, bạn muốn đặt sân cho môn thể thao nào và ở khu vực nào ạ?”** Không phiếu/đơn/form.
2. Cầu lông, Bình Thạnh, ngày mai 18–20h, 300 nghìn cả buổi → `assistant_tool` rồi `respond_customer`, cả hai HTTP 200/`STOP`. Hai sân có tổng buổi 200.000đ và 240.000đ, đúng giờ đã yêu cầu.
3. Chọn sân đầu tiên → một call `assistant_tool`, backend trả phiếu. Chỉ nút đồng ý/xác nhận mới tạo đơn và QR. Gửi lại xác nhận trả cùng mã đơn.

Bốn calls của bản cuối lần lượt 2854/2044/2215/1948ms, HTTP 200, `STOP`, có thought signature. Không có timeout, HTTP 429 hoặc lỗi parse trong lượt này. Tổng toàn tác vụ: chín calls Gemini thật gồm một call tái hiện ban đầu và hai đợt nghiệm thu, không gọi lại tự động khi lỗi. Điều này không chứng minh provider sẽ không có lỗi gián đoạn trong tương lai.

Raw report cuối: `target/assistant-intro-live/report.json`. `bookingAcceptance=PASS`. Status toàn script vẫn giữ `UNVERIFIED` vì thao tác chạm hủy QA bổ sung chưa phát request khi QR còn thay đổi bố cục; không sửa/xóa bằng chứng ấy. Fallback đã hủy QA qua backend. Test riêng `scripts/check-assistant-cancel-qa.mjs` chờ QR ổn định, kiểm tra hit target rồi chạm thật ở 320px: tám kiểm tra đạt, hủy đơn QA thành công, **không gọi Gemini**. Đã sửa script live chờ QR trước khi chạm; chưa chạy lại cả luồng AI chỉ để kiểm tra thay đổi script này.

Ảnh: `target/assistant-intro-live/intro-desktop.png`, `search-desktop.png`, `quote-mobile390.png`, `quote-mobile320.png`, `receipt-mobile320.png`.

## Kiểm thử và phạm vi

- 109 kiểm thử Java liên quan đạt: native HTTP/schema/log an toàn, nhiều lượt, quyền, giá đổi, tranh giờ, rollback, hạn phiếu và xác nhận lặp. Log: `target/assistant-intro-final-tests.log`.
- 14 kiểm tra retry desktop/390px/320px đạt bằng **HTTP/mạng mô phỏng**, không gọi AI, không sửa DB. Bao gồm thử lại sau một tin khác, double click, request ID gốc, không trùng bong bóng và giữ bản nháp. Report/ảnh: `target/assistant-retry-ui/`.
- Tám kiểm tra cleanup UI/backend QA đạt, không AI: `target/assistant-cancel-qa/report.json`.
- `git diff --check` và kiểm tra cú pháp JavaScript đạt. Không commit/push/deploy, không thay đổi dữ liệu thật hoặc chuyển tiền. H2 QA đã hủy đơn rồi được dọn bằng cách dừng tiến trình demo; demo sạch được mở lại.

Chạy demo: `powershell -File scripts/run-assistant-demo.ps1 -RealAi`. Script in PID để dừng. Các script browser chỉ dùng localhost và fixture QA. Không dùng mock làm bằng chứng AI thật; không khẳng định đã xác định nguyên nhân lịch sử khi thiếu log.
