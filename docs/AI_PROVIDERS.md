# Provider API cho chat Sân Nhà

Nghiệm thu Groq cục bộ ngày 2026-12-02 và chẩn đoán HTTP 400/429 được ghi riêng tại [GROQ_CHAT_ACCEPTANCE.md](GROQ_CHAT_ACCEPTANCE.md). Các số liệu “chưa cấu hình” bên dưới mô tả đợt chuẩn bị adapter trước đó.

## Cấu hình

Giữ `CHAT_PROVIDER=gemini` (mặc định) để dùng `GEMINI_API_KEY` và `GEMINI_MODEL` như hiện có. Chọn provider tương thích OpenAI bằng các biến môi trường của **tiến trình server**:

| Biến | Giá trị |
| --- | --- |
| `CHAT_PROVIDER` | `openai-compatible` |
| `CHAT_BASE_URL` | Base HTTPS, ví dụ `https://api.nha-cung-cap.example/v1`; cũng nhận URL đầy đủ kết thúc `/chat/completions` |
| `CHAT_MODEL` | Model ID đúng của nhà cung cấp, có hỗ trợ tool/function calling |
| `CHAT_API_KEY` | Key của provider, chỉ đọc trực tiếp từ environment |
| `CHAT_RESPONSE_FORMAT` | Tùy chọn: `json_object` (mặc định), `json_schema` nếu provider hỗ trợ, hoặc `none` |
| `CHAT_TOKEN_PARAMETER` | Tùy chọn: `max_tokens` (mặc định) hoặc `max_completion_tokens`, theo model/provider |

Không có base URL/model mặc định trỏ một dịch vụ trả phí. Không đọc `OPENAI_API_KEY` hay tự dùng key Gemini khi provider mới thiếu key. Không tự chuyển provider, đăng ký dịch vụ hoặc bật billing. Thiếu/sai cấu hình chỉ vô hiệu hóa AI; website và nghiệp vụ hiện có vẫn khởi động.

Đổi các biến cần khởi động lại tiến trình ứng dụng; không đổi provider giữa một vòng gọi công cụ.

### Gemini dự phòng (từ 2026-12-11)

Khi `CHAT_PROVIDER` không phải `gemini` mà `GEMINI_API_KEY` và `GEMINI_MODEL` hợp lệ, Gemini làm dự phòng cho nhà cung cấp chính (Groq). Không cần biến mới; `deploy/compose.yaml` đã truyền sẵn hai biến này. `GET /api/assistant/status` trả `fallbackConfigured` (không có key).

- Mỗi câu hỏi chỉ dùng một provider cho mọi vòng: phần gọi công cụ mang ID/thought signature riêng của từng provider nên không chuyển giữa chừng.
- Vòng đầu của nhà cung cấp chính lỗi `QUOTA`, `UPSTREAM`, `TIMEOUT`, `CONNECTION`, lỗi xác thực/model/request hoặc thiếu cấu hình: cả câu hỏi chạy lại trên Gemini. `BUSY` (giới hạn của Sân Nhà), `BLOCKED` và lỗi đầu ra mô hình không chuyển.
- Nhà cung cấp chính bị tạm dừng: hết hạn mức theo `Retry-After` (tối thiểu 60 giây, quota ngày không gợi ý thì 1 giờ, tối đa 1 ngày); lỗi xác thực/model 10 phút; lỗi khác 60 giây. Trong thời gian đó câu hỏi mới đi thẳng sang Gemini.
- Có dự phòng sẵn sàng thì lỗi của nhà cung cấp chính không khóa phiên chat của khách. Gemini cũng lỗi thì khóa tạm như trước.
- Lịch sử gửi cho mô hình chỉ gồm văn bản, nên câu sau dùng provider khác vẫn giữ ngữ cảnh.

`AiEnvironmentCredentials` đọc `System.getenv` cho cả hai provider. Không còn binding key từ `app.ai.gemini.api-key` hoặc property file. Test chỉ inject key giả qua test seam; production không có key mặc định. Model và các tùy chọn không phải bí mật vẫn được binding qua properties.

Nhập key kín trong PowerShell riêng, không dán vào chat hoặc câu lệnh có giá trị key:

```powershell
$env:CHAT_PROVIDER = 'openai-compatible'
$env:CHAT_BASE_URL = 'https://api.nha-cung-cap.example/v1' # thay bằng endpoint thực
$env:CHAT_MODEL = 'model-id-thuc'
$providerSecret = Read-Host 'API key' -AsSecureString
$env:CHAT_API_KEY = [Net.NetworkCredential]::new('', $providerSecret).Password
Remove-Variable providerSecret
```

Sau khi đã có endpoint/model/key hợp lệ, nghiệm thu giới hạn trên H2:

```powershell
.\scripts\check-assistant-provider-real.ps1
.\scripts\run-assistant-demo.ps1 -RealAi -SkipTests -Port 18092
# Sau khi không cần nữa ở terminal hiện tại:
Remove-Item Env:CHAT_API_KEY
```

Script đầu không gọi API nếu thiếu cấu hình; không đọc DPAPI/Gemini để thay thế. Khi đủ cấu hình, probe chỉ dùng ba câu mới, tối đa chín vòng provider, dừng ngay khi lỗi. Report: `target/assistant-compatible-real.json`. Demo thứ hai dùng H2 riêng trong RAM, fixture QA hiện có; PID/lệnh dừng được in ra. Key chỉ được tiến trình con kế thừa qua environment, không có trong argv hoặc file args.

## Phân tách giao thức

`AiIntentClient` giữ prompt, schema công cụ, giới hạn vòng/token/thời gian và giao diện gọi hiện có. `ChatProvider` tách cấu hình, xác thực HTTP, mã hóa request, giải mã response và lỗi provider. Giữ cấu trúc nội bộ `role/parts/functionCall/functionResponse` để tái sử dụng ngữ cảnh; nó không được gửi nguyên dạng sang giao thức khác.

- `GeminiChatProvider`: `generateContent`, `x-goog-api-key`, `functionDeclarations`, `functionResponse`, giữ nguyên thought signature.
- `OpenAiCompatibleChatProvider`: Chat Completions `/chat/completions`, Bearer auth, `model/messages/tools/tool_choice`, `arguments` là JSON string; tool result dùng `role=tool`, ghép `tool_call_id` chính xác. Không gửi envelope/header Gemini.
- Giữ `reasoning_content` nếu provider trả trường đó cho lượt gọi tool tiếp theo; không log hoặc hiển thị reasoning. Không tuyên bố hỗ trợ mọi extension riêng của vendor.
- Kiểm tra tool ID thiếu/sai/trùng, kết quả mồ côi, arguments lỗi, tên hàm ngoài whitelist, nhiều tool calls ngoài giới hạn, refusal, `length`, `content_filter`. Trường hợp không hỗ trợ bị chặn; không báo thành công giả hoặc gọi lại bằng một giao thức khác.
- `json_schema` là lựa chọn cấu hình có chủ đích; không tự retry request khi provider từ chối schema. JSON mode chỉ gửi khi đến vòng trả lời cuối không dùng tool. Nếu tắt JSON mode, câu trả lời cuối vẫn phải parse đúng hợp đồng nội bộ.
- Hỗ trợ modern Chat Completions tools; không phải Responses API, legacy `functions/function_call`, streaming hoặc Azure cũ cần `api-version`/header riêng. Provider/model phải hỗ trợ các trường được cấu hình, gồm `parallel_tool_calls=false`. Không bảo đảm tương thích chỉ dựa trên nhãn “OpenAI-compatible”.

HTTPS bắt buộc cho endpoint ngoài máy; HTTP chỉ cho loopback test. Từ chối URL có userinfo/query/fragment để tránh nhét key vào URL. HttpClient không theo redirect. URL chỉ đến từ cấu hình server, không từ khách/model/công cụ.

## Nghiệp vụ và phục hồi

Controller, ngữ cảnh phiên, dữ liệu công khai/đánh giá, công cụ tìm sân/lịch/chính sách, phiếu đặt/hủy, BookingService và QR được tái sử dụng. Không có parser câu mẫu hoặc wizard trở lại. Quyền, CSRF, giá/lịch mới nhất, transaction, chống xác nhận lặp và rollback vẫn do backend quyết định. Kết quả đơn riêng/phiếu/token/QR không gửi lại model. Tin nhắn chủ sân không đổi luồng.

UI dùng nhãn AI chung và `interpretedByAi`, trả tên provider nhưng không trả key. `interpretedByGemini` còn cho client cũ, chỉ đúng khi provider thực là Gemini.

Giữ giới hạn ba vòng và tối đa hai công cụ/tin, output 2048 token/vòng, payload và usage guard, thời gian tổng 55s/request provider tối đa 25s. Hết ngân sách thời gian là timeout trước khi gửi HTTP. Không auto retry provider, trừ một lần thử lại khi mô hình trả sai định dạng (`tool_use_failed`) và Gemini dự phòng bên dưới. Thử lại bằng tay giữ nguyên request ID, không thêm tin người dùng trùng.

Lỗi HTTP và parse được log bằng metadata an toàn. Phút/ngày chỉ được phân biệt khi `QuotaFailure` chỉ rõ; còn lại `UNSPECIFIED`. `insufficient_quota` được ghi `ACCOUNT`, không đoán là quota ngày. Đọc `Retry-After` giây hoặc `RetryInfo` hợp lệ; cooldown tối thiểu 60s, tôn trọng hint lớn hơn. Quota ngày rõ nhưng thiếu hint dùng chính sách chờ bảo thủ 24h, không tuyên bố đây là giờ reset của provider. Không log body lỗi, key, headers, args, reasoning, danh tính hoặc project metadata.

## Bằng chứng hiện tại

Xem `docs/AI_PROVIDER_VERIFICATION.json` cho số liệu cuối và `target/assistant-provider-final-tests.log`, `target/assistant-provider-wire-final.log` cho test/build. Các test protocol dùng HTTP server loopback, không gọi dịch vụ AI thật. Bộ hội thoại backend được chạy lại qua wire OpenAI mock: nhiều lượt, giữ sân/điều kiện, phiếu/xác nhận/QR, xem/hủy đơn, kiểm tra quyền và không gửi kết quả riêng cho model. Có hồi quy Gemini và nhắn chủ sân.

Cập nhật 2026-12-02 — nghiệm thu Groq thật (`openai/gpt-oss-120b`, H2 RAM, tài khoản QA): `target/groq-live-ui/report.json` **PASS** — 5 tin tự nhiên, không retry provider: giới thiệu → tìm sân có giá/giờ thực → phiếu → xác nhận (thử lại trả cùng đơn) → xem đơn → xem trước hủy; đơn QA được tạo rồi hủy, không thanh toán. Build cuối `target/groq-final-build.log`: 141 test, 0 lỗi/bỏ qua. Chi tiết nguyên nhân lỗi 400/429 và bản sửa: [GROQ_CHAT_ACCEPTANCE.md](GROQ_CHAT_ACCEPTANCE.md).

`target/assistant-compatible-real.json` là probe độc lập **trước** bản sửa cuối, dừng ở 429 (giới hạn 8.000 TPM) nên vẫn `UNVERIFIED`; không dùng nó làm bằng chứng đạt. Nghiệm thu này chỉ chứng minh một kịch bản trên một provider/model; chưa phải nghiệm thu production/MySQL, chưa bao phủ mọi cách diễn đạt hay provider OpenAI-compatible khác. Không commit/push/triển khai trong đợt này.

Tham chiếu giao thức: [Chat Completions](https://developers.openai.com/api/reference/resources/chat), [Function calling](https://developers.openai.com/api/docs/guides/function-calling).
