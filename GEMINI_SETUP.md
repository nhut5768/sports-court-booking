# Gemini — AI Sân Nhà

> Chuẩn bị đổi provider: xem [docs/AI_PROVIDERS.md](docs/AI_PROVIDERS.md). Key Gemini hiện chỉ đọc từ `GEMINI_API_KEY` trong environment; property `app.ai.gemini.api-key` không còn được dùng. Adapter OpenAI-compatible dùng bộ biến `CHAT_*`, không tự fallback sang Gemini.

## Kết quả kiểm tra local

Luồng mới tìm và đặt sân qua hội thoại, cấu hình, demo H2/Gemini giả lập và các giới hạn kiểm chứng: xem [docs/AI_BOOKING.md](docs/AI_BOOKING.md). Các kết quả cũ bên dưới mô tả lần kiểm tra cấu hình trước đây, không thay cho báo cáo chức năng mới.

Đã gọi máy chủ tại cổng 8080: `GET /api/assistant/status` trả HTTP 200 với `available=false`; gửi một tin nhắn thử qua `POST /api/assistant/messages` kèm CSRF và cookie hợp lệ trả HTTP 503 do cấu hình. Yêu cầu dừng trước bước gọi Google, nên chưa có bằng chứng key bị Google từ chối, model không tồn tại hay hết quota.

Terminal của phiên sửa code không có cả `GEMINI_API_KEY` và `GEMINI_MODEL`. Đây là môi trường terminal kiểm tra, không phải bằng chứng hai biến đều thiếu trong một JVM đã được khởi động từ terminal khác. Status mới cho biết có/thiếu và lỗi cấu hình trong chính JVM đang phục vụ ứng dụng.

## Cấu hình và chạy lại

Code đọc `app.ai.gemini.api-key` và `app.ai.gemini.model`; `application.properties` ánh xạ lần lượt từ **`GEMINI_API_KEY`** và **`GEMINI_MODEL`** cho mọi profile. Model là ID dạng `gemini-...`, không kèm `models/`, URL, dấu ngoặc kép literal hoặc tiền tố `GEMINI_MODEL=`. Model phải được project/key của bạn hỗ trợ cho `generateContent` và đầu ra JSON có cấu trúc; không tự chọn model mặc định hoặc đổi provider.

Trong cùng PowerShell sẽ chạy Maven, nhập key ẩn và model được cấp quyền:

```powershell
$geminiSecureKey = Read-Host 'Nhập Gemini API key' -AsSecureString
try {
    $env:GEMINI_API_KEY = ([System.Net.NetworkCredential]::new('', $geminiSecureKey)).Password
} finally {
    $geminiSecureKey.Dispose()
    Remove-Variable geminiSecureKey
}
$env:GEMINI_MODEL = Read-Host 'Nhập ID model gemini-... (không kèm models/)'

# Chỉ báo có/thiếu, không in key.
Write-Output ('GEMINI_API_KEY present: ' + (-not [string]::IsNullOrWhiteSpace($env:GEMINI_API_KEY)))
Write-Output ('GEMINI_MODEL present: ' + (-not [string]::IsNullOrWhiteSpace($env:GEMINI_MODEL)))

# Với môi trường demo local đang dùng:
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=demo"
```

Dừng phiên Maven cũ trước khi chạy lại để tiến trình Java mới nhận biến môi trường. Chỉ đặt hai biến Gemini; giữ các biến OAuth/SMTP hiện có. Không lưu key trong file được commit, tham số dòng lệnh, URL hay tin nhắn. Profile demo vẫn dùng H2 RAM theo cấu hình cũ; khởi động lại sẽ tạo lại dữ liệu demo. Với môi trường khác, giữ profile và cấu hình database đang dùng.

Sau khi khởi động, từ một terminal khác:

```powershell
Invoke-RestMethod 'http://localhost:8080/api/assistant/status' |
    Select-Object available,keyConfigured,modelConfigured,configurationCode,lastCallCode
```

Đổi cổng theo tiến trình thực tế. Status có `Cache-Control: no-store`, không trả API key, giá trị model, prompt hoặc nội dung phản hồi Google.

- `keyConfigured` / `modelConfigured`: có giá trị cấu hình hay chưa.
- `configurationCode`: `READY`, `MISSING_KEY`, `INVALID_KEY`, `MISSING_MODEL`, `INVALID_MODEL`.
- `available=true`: cấu hình đủ và hợp lệ về cú pháp để gửi yêu cầu.
- `lastCallCode=NOT_CHECKED`: chưa có lần gọi Gemini; status không gọi provider và không tiêu quota.
- `lastCallCode=OK`: lần gọi AI client gần nhất trả ý định JSON hợp lệ. Các mã khác phản ánh lần gọi thất bại gần nhất trong tiến trình.

Mở website, chọn **Tìm & đặt sân**. Chọn từng bước không gọi Gemini; nhập câu tự nhiên cần diễn giải mới kiểm tra lần gọi thực tế. Widget giữ CSRF/cookie, hiển thị nguồn phản hồi và số lượt yêu cầu AI trong phiên. Khi provider lỗi/quota, không tự retry và chờ 60 giây trước yêu cầu AI tiếp theo; vẫn chọn/tìm/đặt bằng backend ngay được. Không bỏ CSRF để thử API và không giả lập phản hồi Gemini thành công.

## Phân loại lỗi

| Code của ứng dụng | HTTP của ứng dụng | Ý nghĩa |
|---|---|---|
| `MISSING_KEY`, `MISSING_MODEL` | 503 | Thiếu cấu hình trong JVM; chưa gọi Gemini. |
| `INVALID_KEY`, `INVALID_MODEL` | 503 | Sai định dạng cấu hình; chưa gọi Gemini. |
| `AUTHENTICATION` | 503 | Google từ chối xác thực key, gồm HTTP 401 hoặc ErrorInfo `API_KEY_INVALID` / `API_KEY_EXPIRED`. |
| `PERMISSION` | 503 | Google trả 403 hoặc project cần kiểm tra quyền/hạn chế; không suy ra mọi 403 đều là key sai. |
| `MODEL` | 503 | Endpoint model trả 404; kiểm tra ID, API version và hỗ trợ `generateContent`. |
| `REQUEST` | 502 | Google trả 400/422 không có dấu hiệu key invalid đã biết; kiểm tra payload/tính năng model. |
| `QUOTA` | 429 | Google trả 429; header `Retry-After: 60`, không tự retry. |
| `RATE_LIMIT`, `BUSY` | 429 | Giới hạn hoặc tải cục bộ Sân Nhà; phân biệt với quota provider. |
| `TIMEOUT` | 504 | Hết thời gian chờ. |
| `CONNECTION` | 503 | Không kết nối được Gemini. |
| `UPSTREAM` | 502 | Gemini trả lỗi 500/502/503. |
| `INVALID_RESPONSE`, `INCOMPLETE`, `BLOCKED` | 502 hoặc 503 | Phản hồi không hợp lệ, bị cắt hoặc bị chặn; không tạo câu trả lời giả. |
| `BACKEND` | 500 | Lỗi xử lý nội bộ Sân Nhà, tách khỏi lỗi xác thực Google hoặc Gemini. |

HTTP 401/403 của provider được chuyển thành code AI an toàn để trình duyệt không hiểu nhầm là người dùng bị đăng xuất hoặc thiếu quyền tài khoản Sân Nhà. Backend chỉ phân tích trường trạng thái/ErrorInfo có cấu trúc; không trả hoặc log `error.message`, metadata, response body, prompt, key hay exception message. Log AI chứa enum lỗi/HTTP status; lỗi backend chỉ ghi exception class.

Đối chiếu định dạng lỗi theo [tài liệu GenerateContent của Google](https://ai.google.dev/gemini-api/docs/generate-content/api-errors). Model có thể kiểm tra theo [Models API](https://ai.google.dev/api/models), đặc biệt `supportedGenerationMethods`; danh sách model không thay thế một lần thử `generateContent` để xác nhận quyền/quota thực tế.

## File sửa và kiểm thử

- `src/main/java/vn/uth/court/AiIntentClient.java`: trạng thái cấu hình an toàn, phân loại lỗi provider/kết nối, ghi mã lỗi đã làm sạch.
- `src/main/java/vn/uth/court/AiUnavailableException.java`: thông báo riêng theo nguyên nhân.
- `src/main/java/vn/uth/court/AssistantController.java`: status mở rộng, HTTP/code đúng nhóm lỗi, lỗi backend an toàn và phục hồi trạng thái bận.
- `src/main/resources/static/vendor/san-nha-assistant.js`: hiển thị thông báo trạng thái an toàn từ backend.
- Kiểm thử: `AiIntentClientTest.java`, `AssistantIntegrationTest.java`, `AiConfigurationResilienceTest.java`.
- Không sửa cấu hình hoặc luồng OAuth/OTP/SMTP và database trong phần sửa Gemini này; giữ thay đổi có sẵn của người dùng.

Kiểm thử tự động dùng HTTP server Gemini giả trong JVM hoặc Mockito, không gọi Gemini thật hay gửi mail thật:

```powershell
.\mvnw.cmd "-Dtest=AiIntentClientTest,AssistantIntegrationTest,AiConfigurationResilienceTest,CourtMessagingIntegrationTest,GoogleOtpIntegrationTest" test
git diff --check
```
