# Groq chat: chẩn đoán và nghiệm thu cục bộ

Ngày kiểm tra: 2026-12-02. Chỉ dùng H2 RAM và tài khoản QA. Không triển khai production, không chuyển tiền hoặc xác nhận nhận cọc.

## Cấu hình đã dùng

```text
CHAT_PROVIDER=openai-compatible
CHAT_BASE_URL=https://api.groq.com/openai/v1
CHAT_MODEL=openai/gpt-oss-120b
CHAT_RESPONSE_FORMAT=json_object
CHAT_TOKEN_PARAMETER=max_completion_tokens
CHAT_API_KEY=<chỉ nhập kín vào environment của tiến trình>
```

Endpoint thực tế là `https://api.groq.com/openai/v1/chat/completions`. Adapter kiểm thử cả base URL, dấu `/` cuối và URL đã có `/chat/completions`, tránh nối trùng. Model đã được kiểm tra khả dụng và gọi function bằng tài khoản cấu hình; không tự chọn model hoặc fallback Gemini/mock.

## Nguyên nhân lỗi đã quan sát

- HTTP 400, `TOOL_USE_FAILED`: provider báo gọi `commentary` ngoài danh sách `request.tools` sau kết quả backend; một lượt khác gọi `court_details` như tên function thay vì giá trị `action` của `assistant_tool`.
- Đổi sang `tool_choice=none` nhưng giữ nguyên prompt hội thoại/tool cũ vẫn có lượt 400: `Tool choice is none, but model called a tool`.
- HTTP 429, `RATE_LIMIT_EXCEEDED`: thông báo provider nêu rõ Tokens per Minute, giới hạn 8.000 TPM. Đây là bằng chứng giới hạn phút ở các lượt đó; chưa có bằng chứng hết quota ngày. Không retry tự động, tăng timeout, đổi tài khoản hoặc bật trả phí.

Mã sửa giữ native tool calling cho việc hiểu ý định và thực thi công cụ backend. Với đúng Groq/model trên, sau một công cụ công khai, bước tổng hợp dùng prompt riêng, JSON `answer/evidenceIds`, câu hỏi hiện tại và dữ liệu công khai đã lọc. Không chuyển tiếp chỉ dẫn RPC cũ sang bước tổng hợp. Kiểm tra khớp `tool_call_id`/tên hàm/kết quả vẫn chạy trước khi tạo request cuối. Prompt gọi công cụ nêu rõ tên hàm khác với enum `action`; không thêm tool giả hoặc tắt kiểm tra phía provider.

Phiếu, đơn, QR và hủy vẫn do backend trả thẳng UI; không gửi dữ liệu đơn riêng cho model. Chỉ nút xác nhận thực thi đặt/hủy. Quyền, CSRF, giá/lịch mới nhất, hạn phiếu, idempotency và transaction dùng lại nghiệp vụ hiện có.

Log chẩn đoán chỉ ghi HTTP status, mã lỗi, thời gian, token, tên hàm thuộc whitelist và hình dạng request (roles/số tools/tool choice/format). Thông báo lỗi được lọc key đang dùng, chuỗi giống key, chuỗi opaque dài, email và URL; không ghi `failed_generation`, arguments, nội dung hội thoại, headers hoặc reasoning.

## Chạy lại demo

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/start-groq-h2.ps1
```

Nhập **key mới** tại terminal ẩn, không gửi vào chat. Demo chỉ bind `http://127.0.0.1:18092`; H2 trong RAM, không đọc database thật. Giữ terminal chạy. Đăng nhập `qa-customer@demo.invalid` / `LocalDemo123!` (chỉ tài khoản fixture cục bộ).

Kịch bản: “tôi muốn đặt sân” → cung cấp cầu lông, Bình Thạnh, ngày mai 18–20h, 300 nghìn cả buổi → chọn sân đầu tiên bằng lời nói → đọc và đồng ý phiếu → bấm xác nhận → xem mã đơn/QR → “Xem đơn của tôi” → chọn đơn → “Hủy đơn này giúp mình, cho mình xem hậu quả trước” → đọc và xác nhận hủy. Không thanh toán. Giãn các tin nghiệm thu để tôn trọng giới hạn TPM đã quan sát.

## Bằng chứng

Kết quả luồng Groq thật cuối: **PASS**, 5 tin nhắn tự nhiên / 6 lần gọi provider, 22 kiểm tra UI/nghiệp vụ. Đã tìm đúng lịch và giá cả buổi, chọn sân bằng lời nói, lập phiếu chưa tạo đơn, xác nhận tạo đơn/QR, xác nhận lặp trả cùng đơn, xem đơn và hủy sau xác nhận. Đơn QA đã hủy. Không thanh toán. Báo cáo tổng hợp: `docs/GROQ_CHAT_VERIFICATION.json`. Các lượt dùng demo khác được đếm riêng với lượt E2E này.

- `target/groq-final-build.log`: 141 kiểm thử, không lỗi/bỏ qua; package thành công.
- `target/assistant-retry-ui/report.json`: 14 kiểm tra UI bằng HTTP mock; không gọi AI thật. Ảnh retry 390px/320px cùng thư mục.
- `target/groq-live-ui/report.json`: kết quả nghiệm thu Groq thật mới nhất, ghi riêng trạng thái từng tin, phiếu/đơn và dọn đơn QA. Chỉ coi `PASS` trong báo cáo này là đạt luồng thực tế tương ứng.
- `target/groq-live-ui-before-renderer-fix.json`: giữ kết quả lỗi 400 trước sửa; `target/groq-after-fix-rate-limit.json`: giữ lần gặp 429. Không ghi đè lịch sử thành kết quả đạt.
- `target/assistant-compatible-real.json`: kết quả probe độc lập trước bản sửa cuối, từng bị chặn 429; không dùng nó để khẳng định bản sửa cuối đã qua probe.

Nghiệm thu một số hội thoại không chứng minh mọi cách diễn đạt đều đúng. Timeout/quota/response lỗi được kiểm thử bằng mock, không chủ động tiêu hết quota thật. Các thay đổi adapter lần này không phải nghiệm thu production hoặc MySQL mới.
