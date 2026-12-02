# Trợ lý AI tìm và đặt sân qua hội thoại

> Bản local 01/12/2026 đã chuyển sang LLM cho từng tin nhắn, bỏ parser ưu tiên và wizard tự hiện. Xem [AI_CONVERSATION_LLM.md](AI_CONVERSATION_LLM.md). Các kết quả parser/production bên dưới là lịch sử, không phải nghiệm thu bản LLM mới.

## Hoàn thiện hội thoại và thao tác đơn — bản local 30/11/2026

**Đợt này chỉ sửa mã, kiểm thử và chạy demo H2; không triển khai production, không commit/push hoặc thay đổi dữ liệu thật.** Ghi chép production bên dưới là lịch sử từ đợt trước, không phải nghiệm thu của bản hội thoại mới.

### Chức năng và ranh giới nghiệp vụ

- `AssistantLanguageService` nhận các cách nói tiếng Việt có/không dấu thường gặp, phân biệt thông tin/tiện ích, tìm sân, xếp hạng/so sánh, tra lịch, chọn sân/lập phiếu, đơn riêng, hủy, hướng dẫn và yêu cầu chưa hỗ trợ. Câu ngoài ngữ pháp dùng Gemini tối đa một lượt; không lặp gọi model sau công cụ.
- Session giữ tác vụ, điều kiện, sân đang chọn và danh sách ID sân theo đúng thứ tự đã hiển thị. “Sân thứ hai” lấy ID ở vị trí 2; “sân này” chỉ dùng sân đã chọn hoặc kết quả duy nhất. Nếu còn nhiều khả năng thì hỏi lại; không tự chọn sân đầu. Đổi khu vực/môn bỏ ràng buộc sân cũ nhưng giữ điều kiện khác. Rẻ hơn trong danh mục dùng giá từ/giờ, trong lịch đặt dùng tổng cả buổi.
- `AssistantCatalogService` tái sử dụng CourtRepository và ReviewService: tên/địa chỉ/môn/khu vực/tiện ích/giờ mở/giá từ/điểm và số lượt công khai. Lọc ô tô chỉ dựa vào mô tả tiện ích đã công bố và từ khóa rõ ràng; không suy ra khi thiếu hoặc có phủ định. So sánh trả các thẻ dữ liệu thật. Tra tiện ích/đánh giá không đòi ngày/giờ/ngân sách; tra lịch đòi ngày và giờ, chưa bắt nhập ngân sách. Muốn lập phiếu mới yêu cầu ngân sách cả buổi hoặc không giới hạn. Ngân sách mỗi giờ chỉ nhân khi số giờ đã rõ; có thể chọn bước giờ sau mà không phải nhập lại ngân sách.
- Không nêu khu vực trong câu tự nhiên thì tìm toàn hệ thống; chọn bước vẫn có lựa chọn “Toàn hệ thống”. Khu vực lấy thêm từ dữ liệu, hỗ trợ cả khu vực ngoài AppConstants (demo có Đà Nẵng). Tối đa 200 ứng viên/3 thẻ mỗi truy vấn được thông báo rõ; giá từ/giờ tách biệt với tổng tiền từ lịch từng giờ.
- Giữ nguyên AssistantBookingService, phiếu DB 5 phút, BookingService.bookHours/commit, khóa/kiểm tra giá từng giờ, phiếu thay thế khi đổi giá, rollback nhóm và QR. Chọn thẻ hoặc “Đặt luôn” chỉ thu thập điều kiện/lập phiếu. Chỉ POST `/confirm` từ nút **Xác nhận đặt sân** với `accepted=true` mới tạo đơn. Không báo chuyển cọc, không xác nhận nhận tiền, không dựng ngân hàng khi thiếu QR.
- `AssistantOrderService` chỉ đọc đơn của CUSTOMER đang đăng nhập, đang hoạt động và đã xác thực; trả thẻ đơn theo nhóm, trạng thái, giờ/tổng/cọc và nguồn. Không gửi dữ liệu đơn, danh tính, QR/ngân hàng hoặc nhận xét sang model. Ngữ cảnh cho model chỉ có điều kiện và ID sân công khai, không có ID đơn hoặc lịch sử riêng.
- “Hủy đơn này” hoặc nút xem hậu quả gọi `/cancel/preview`. Phiếu hủy trong session có UUID, actor, snapshot trạng thái/cọc/từng giờ và hạn 5 phút; UI hiển thị chính sách, cả nhóm giờ và số cọc bị giữ theo **ghi nhận hệ thống**, không kết luận chuyển khoản ngoài hệ thống. Chỉ `/cancel/confirm` với token và đồng ý mới gọi `BookingService.cancel`. Kiểm tra lại quyền, thời hạn hủy và snapshot trong transaction; hậu quả đổi thì phát phiếu mới, chưa hủy. Dùng lại khóa nhóm hiện có; hủy lặp trả trạng thái CANCELLED, lỗi giờ thứ hai rollback cả nhóm.
- Nghiệp vụ chưa có đổi lịch trực tiếp: chat nói rõ chưa hỗ trợ, giữ đơn cũ và hướng dẫn liên hệ chủ sân; không tự hủy/đặt lại hay bịa chênh lệch. Yêu cầu khác ngoài phạm vi được giải thích rõ, không báo thành công giả.
- Khách chưa đăng nhập tra cứu được. Khi cần tài khoản, server giữ nhu cầu trong HttpSession, login thành công trở lại `/?assistant=1`, khách bấm **Tiếp tục yêu cầu đã lưu**; không phải nhập lại sân/ngày/giờ/ngân sách. Nếu session bị hủy/hết hạn hoàn toàn hoặc server khởi động lại thì ngữ cảnh trong RAM không khôi phục; thao tác cũ bị từ chối, cần tra lại. Phiếu đặt trong DB vẫn có cơ chế kiểm tra quyền/idempotency riêng.
- Các nút `/tools` là dispatcher backend có danh sách action cố định, validation và rate limit, không cần model. Giữ CSRF, busy flag, fingerprint/chống gửi lặp, timeout 25 giây provider/35 giây UI, context/payload/token limit và cooldown sau lỗi. Không có SQL, URL hay shell tùy ý. Kết quả dùng textContent và URL nguồn được whitelist; nhận xét không thể đổi chỉ dẫn/quyền. Luồng nhắn chủ sân giữ nguyên, có kiểm thử hồi quy riêng.

### Demo và kịch bản

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-assistant-demo.ps1
```

Script chạy hai bộ kiểm thử assistant rồi khởi động `http://127.0.0.1:18089`, bind loopback, H2 trong RAM, mock Gemini; khóa/model thật bị ghi đè rỗng trong tiến trình demo. Nếu vừa chạy test thành công có thể thêm `-SkipTests`. Dừng bằng Ctrl+C nếu chạy foreground; dữ liệu H2 bị bỏ khi JVM dừng. Không dùng tài khoản thật hoặc database MySQL hiện có.

Đăng nhập tài khoản fixture **qa-customer@demo.invalid / LocalDemo123!**. Mở Chat Sân Nhà, gửi lần lượt:

1. **Sân cầu lông đánh giá tốt ở Bình Thạnh** → 6 lượt 4 sao và 1 lượt 5 sao, công bố tiêu chí/nguồn; không hỏi lịch.
2. **Sân nào có chỗ đậu ô tô?** → chỉ thẻ có tiện ích công bố, giữ môn/khu vực.
3. **Đổi sang Gò Vấp** → giữ lọc ô tô và môn.
4. **Tìm tất cả khu vực** → có cả Đà Nẵng, không bó hẹp Thủ Đức.
5. **Sân thứ hai tối mai 18–20h còn không?** → giữ đúng sân thứ hai; tổng 240.000đ trong fixture (90.000đ giờ 18 và 150.000đ giờ 19), chưa đòi ngân sách.
6. **Ngân sách 300k cả buổi**, rồi **Đặt luôn** → phiếu 240.000đ, cọc 120.000đ, từng giờ và hạn 5 phút; chưa có đơn.
7. Chọn đồng ý và **Xác nhận đặt sân** → mã nhóm/đơn, QR, nội dung chuyển khoản, hạn giữ chỗ; đơn vẫn chờ cọc. Gửi lại cùng token không tạo nhóm mới.
8. **Xem đơn của tôi** → thẻ riêng. Nếu nhiều đơn, chọn đơn trên thẻ trước khi nói **Hủy đơn này**. Xem hậu quả → đồng ý → **Xác nhận hủy đơn** → backend trả trạng thái đã hủy.
9. Thử **Đổi lịch đơn này** → giải thích chưa hỗ trợ, không hủy/đặt mới. Thử câu không dấu như **san thu hai** hoặc **ngan sach 150k moi gio** ở phiên mới.
10. Gửi **kiểm thử hết quota** (chỉ có trong mock demo), rồi chọn từng bước/nhấn các nút backend. Không tự gọi lại AI. Test browser có đặt đơn tiếp trong cooldown.

Để thử giữ nhu cầu khi đăng nhập: đăng xuất → tìm sân với đủ điều kiện → nói **Sân thứ hai** → đăng nhập qua liên kết trong chat → **Tiếp tục yêu cầu đã lưu**. Không tự tạo đơn sau login.

```powershell
# Demo đang chạy ở terminal khác, dùng H2 mới để nghiệm thu dễ lặp:
node scripts/check-assistant-conversation-browser.mjs
# Tùy chọn có chủ ý, tối đa 2 lượt provider; dừng ngay khi lỗi, không retry:
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/check-assistant-real-ai.ps1
```

Script probe đọc cấu hình DPAPI local, đưa riêng GEMINI_API_KEY/GEMINI_MODEL vào môi trường tiến trình, không đưa khóa lên argv/file/output. Nó khởi động JVM khác với H2 mới và mock bị tắt, không chạm production, không thay cài đặt model/trả phí. Lớp probe và fixtures chỉ nằm trong src/test, không đóng gói trong JAR production.

### Kết quả và giới hạn của đợt local này

**210 tests đạt, Maven verify/build và git diff --check đạt; 44 kiểm tra UI đạt ở 1440/390/320px.** Gồm hội thoại yêu cầu, các khu vực/custom area, tham chiếu/mơ hồ, tổng so với giá giờ, ngân sách âm/giờ lẻ, cookie/session mới, login resume, timeout/quota, CSRF/quyền xem/hủy, phiếu hết hạn/đổi hậu quả, hủy lặp/cạnh tranh và lỗi giờ thứ hai rollback. Các ca cũ vẫn kiểm tra phiếu đặt hết hạn/đổi giá/tranh giờ và rollback đặt nhóm. Google login và nhắn chủ sân có trong bộ hồi quy.

**AI thật chưa đạt nghiệm thu chất lượng trong đợt này**: cấu hình local READY nhưng chỉ một lần thử thật trả HTTP 504, code TIMEOUT; chương trình dừng ngay, không thử lại. Không có bằng chứng hết quota, không suy đoán quota. Mock quota/UI được ghi riêng. Báo cáo [ASSISTANT_CONVERSATION_VERIFICATION.json](ASSISTANT_CONVERSATION_VERIFICATION.json), log `target/assistant-conversation-final-verify.log`, UI `target/assistant-conversation-ui/report.json` và ảnh trong cùng thư mục; kết quả thật `target/assistant-conversation-real-ai.json` là UNVERIFIED.

Giới hạn: ngữ pháp tiếng Việt thường gặp có phạm vi hữu hạn, cần nghiệm thu thêm diễn giải đa dạng với Gemini thật; lọc ô tô/tóm tắt nhận xét là trích xuất theo từ khóa bảo thủ; chưa kiểm tra lại MySQL/load cho phần hủy mới; phiếu hủy và ngữ cảnh nằm trong session, mất khi restart/mất session. Không hỗ trợ đổi lịch trong chat. Không chạy production, chuyển tiền hoặc xác nhận thanh toán trong đợt này.

## Nghiệm thu production ngày 30/11/2026

Đã triển khai `sannha:20261130-reviews-chat` lên https://sannha.site bằng quy trình Compose/SSH của dự án, không commit/push. Đối chiếu với release trước có đúng 10 file thuộc chat/chính sách thay đổi; build inputs và V1–V26 giữ nguyên, không migration mới và không nhập đè database. Health sau triển khai và sau dọn QA đều UP.

171 kiểm thử liên quan và Maven verify/build đạt; git diff --check đạt. MySQL 26.10.0 cô lập đã kiểm tra khởi động image mới, Hibernate validate và khả năng chạy image cũ trên cùng schema. Backup DB/uploads/TLS, cấu hình và source trước triển khai đã xác thực checksum; phục hồi thử SQL vào container/volume mới không có network, đối chiếu số dòng tất cả bảng và dấu kiểm tra tên sân/địa điểm đạt. Backup có thêm bản riêng trên máy local, SHA256 sau SFTP khớp server.

**Hai yêu cầu Gemini thật đều đạt, không dùng mock**: tìm theo đánh giá và tra nhận xét một sân cụ thể. Browser production có 27 kiểm tra đạt, desktop 1440px, mobile 390px/320px: sáu lượt 4 sao đứng trên một lượt 5 sao theo tiêu chí công bố; có điểm/số lượt/liên kết nguồn; tra lịch đúng sân; phiếu cần đồng ý; nút xác nhận tạo nhóm hai giờ và QR tải được; gửi lại cùng phiếu trả nhóm cũ, không tạo thêm đơn, không gọi thêm AI. Các cờ báo/nhận cọc trong đơn QA đều trống.

Đã hủy nhóm đơn QA và xóa 3 tài khoản, 3 địa điểm cùng 7 lịch sử/đánh giá giả qua quy trình admin. Các đơn lịch sử giả tạo để thử ReviewService được sửa từ giá trị giả 1đ về 0đ theo đúng ID fixture, sau khi xác nhận không có thanh toán/đối soát, để không tạo nghĩa vụ phí khi dọn; không sửa đơn thật. Dữ liệu gốc được đối chiếu giữ nguyên. Báo cáo [verification](../release-artifacts/reviews-production-20261130-verification.json) chứa image ID, source SHA256, đường dẫn/hash backup, rollback và phạm vi kiểm chứng; [browser](../release-artifacts/reviews-production-20261130-browser.json) chứa kết quả UI.

Chưa kiểm chứng: hội thoại tiếng Việt rộng hơn hai yêu cầu thật, tải lớn hoặc quota thực kéo dài; không cố ý gây lỗi/hết quota trên production. Luồng chọn từng bước khi provider lỗi/quota được kiểm tra bằng test local giả lập. Không thực hiện chuyển tiền, báo/nhận cọc, SMTP/OAuth thật trong đợt này. Rollback chỉ mới thử khả năng tương thích image cũ ở môi trường cô lập, chưa chuyển production về image cũ. Các ghi chú local “chưa thử Gemini thật” bên dưới ghi lại trạng thái trước đợt triển khai này.

## Bổ sung local ngày 30/11/2026

### Tra cứu và xếp hạng đánh giá

Tái sử dụng `Review`, `ReviewRepository` và `ReviewService` (`venueRating`, `venueLatest`), không tạo bảng hay hệ thống đánh giá khác. Hai action công cụ `court_reviews` (courtId nguyên dương) và `top_rated` (môn/khu vực hợp lệ) trả điểm, số lượt, nhận xét và đường dẫn. Phạm vi giống trang sân: gộp các sân con chưa xóa của cùng địa điểm; chỉ giới thiệu địa điểm có sân đang nhận đặt và chủ sân đủ điều kiện. Mỗi địa điểm chỉ xuất hiện một lần. Không có cờ duyệt/ẩn nhận xét trong entity hiện tại; dùng đúng tập nhận xét công khai mà trang sân đang dùng, không mở rộng sang dữ liệu riêng tư.

Xếp hạng trong tối đa 200 sân phù hợp môn/khu vực: nhóm từ 3 lượt đứng trước nhóm 1–2 lượt, cuối cùng là chưa có đánh giá. Trong mỗi nhóm, giảm dần theo `(n × R + 5 × 3,5)/(n + 5)`; hòa điểm ưu tiên số lượt rồi mã sân tăng dần. Mốc 3,5 và trọng số 5 là tham số cố định được công bố trong chat, không phải thống kê toàn hệ thống. Sân một lượt 5 sao không tự đứng trên sân đủ mẫu; mọi kết quả dưới 3 lượt đều có cảnh báo. Sân chưa có đánh giá trả average null, total 0 và thông báo rõ, không tự gán 0 sao.

Tóm tắt bằng trích xuất bảo thủ từ tối đa 10 nhận xét mới nhất: giữ câu nguyên văn có từ mô tả thuận lợi/bất lợi, tối đa 3 câu mỗi nhóm, dẫn liên kết nhận xét gốc; không dùng số sao để suy ra ưu nhược. Câu có phủ định hoặc “nhưng” không được đưa vào nhóm thuận lợi. Không đủ câu rõ thì nói chưa đủ dữ liệu. Đây là quy tắc từ khóa, có thể bỏ sót hoặc phân nhóm chưa đúng sắc thái; UI ghi rõ phạm vi và không coi nhận xét là sự thật đã xác minh. Nhận xét chứa bí mật bị bỏ khỏi phần trích, email/điện thoại/dãy số dài được che bằng bộ lọc sẵn có. Chỉ DTO không có tên, tài khoản, đơn của người đánh giá được trả về chat. **Không gửi bất kỳ nhận xét hoặc kết quả đánh giá nào sang model**, kể cả lượt tiếp theo; chỉ điều kiện tìm chuẩn hóa được đưa vào context. Mọi trích dẫn dùng textContent, không render HTML hoặc thực hiện chỉ dẫn trong nhận xét.

Nút **Tra lịch sân này** gọi `POST /api/assistant/review-select` có CSRF, giới hạn thao tác và kiểm tra ID thuộc kết quả đánh giá trong phiên. Server giữ đúng sân đã chọn khi hỏi ngày/giờ/ngân sách và tra lịch; không lấy sân rẻ hơn thay thế. Có đủ lịch mới lập phiếu, rồi nút xác nhận tạo nhóm đơn/QR theo luồng cũ. Action `review_booking` cũng chỉ tiếp tục tra lịch cho sân trong kết quả, không tạo đơn. Đổi môn/khu vực hoặc chọn từ đầu bỏ ràng buộc sân cũ.

Demo mock: “Tìm sân đánh giá tốt cầu lông Thủ Đức”, hoặc “Xem đánh giá sân 1”. Fixture mới có sân 1 với một lượt 5 sao, sân 2 với sáu lượt 4 sao, sân 3–4 chưa có đánh giá. Chạy browser case riêng bằng `node scripts/check-assistant-browser.mjs --reviews` sau khi khởi động lại demo để có H2 mới. Không nhập fixture vào database thật. Khả năng chọn action và hiểu tiếng Việt với Gemini thật vẫn chưa kiểm chứng.

Nghiệm thu local phần đánh giá ngày 30/11: 157 tests đạt (AssistantBookingIntegrationTest, AiIntentClientTest, AssistantIntegrationTest, CourtIntegrationTest, MultiCourtIntegrationTest), log `assistant-reviews-final-tests.log`; chạy lại 39 ca AssistantBookingIntegrationTest sau tinh chỉnh trích xuất phủ định cũng đạt, log `target/assistant-reviews-summary-tests.log`. Browser case đánh giá có 18 kiểm tra desktop 1440px, mobile 390px/320px, báo cáo `target/assistant-ui/reviews-report.json`. Các ca mới kiểm tra điểm/số lượt từ service cũ, gộp địa điểm, nhiều lượt 4 sao đứng trước một lượt 5 sao, thiếu môn/khu vực, ít/chưa có đánh giá, ID không tồn tại/sân ngừng nhận đặt, không lộ danh tính trong DTO/context model, câu phủ định và nội dung chèn chỉ dẫn, CSRF và luồng đánh giá → đúng lịch sân chọn → phiếu → xác nhận → QR chờ cọc.

Tái sử dụng luồng chọn, tìm sân, phiếu và đặt nhóm giờ hiện có. `AiIntentClient` khai báo function `assistant_tool` với JSON Schema và `ANY`; mỗi tin nhắn chấp nhận tối đa một function call, không có vòng lặp gọi model sau công cụ. Các action: `search`, `court_details`, `policy`, `my_bookings`, `quote`, cùng hướng dẫn cũ. Protocol theo [tài liệu Google GenAI](https://googleapis.github.io/js-genai/). Kết quả text JSON cũ vẫn được tiếp nhận để tương thích các caller và kiểm thử cũ; không hiển thị văn bản tự do của model cho khách.

- `court_details`: ID số nguyên dương, sân đang nhận đặt; tiện ích lấy từ sân, chưa công bố thì nói rõ; ngày hợp lệ mới tra giá/lịch bằng BookingService. Trả liên kết trang sân tới mục chính sách. Không lấy chỉ dẫn từ nội dung tiện ích.
- `policy`: nội dung từ cùng hàm tạo trang công khai `/policies/booking`, dùng các hằng nghiệp vụ hiện hành.
- `my_bookings`: server lấy danh tính từ Principal, kiểm tra CUSTOMER đang hoạt động và đã xác thực; truy vấn tối đa 5 đơn của chính khách. Không nhận customer ID từ model, không cache phản hồi riêng tư, không gửi đơn cho model. Fingerprint chống lặp của tin nhắn gắn với người đang đăng nhập.
- `quote`: chỉ lập phiếu cho ID trong các thẻ vừa tìm; tái sử dụng AssistantBookingService. Không có công cụ tạo đơn, hủy đơn, báo chuyển tiền hoặc xác nhận cọc. Chỉ endpoint nút xác nhận tạo đơn như trước.
- Ngân sách mỗi lượt: một yêu cầu provider, tối đa một function call, đầu ra tối đa 2.048 token. Đầu vào tối đa 1.000 ký tự/tin, 8 lượt context và 6.000 ký tự context; toàn bộ payload tối đa 16 KiB UTF-8 trước khi gửi. Đây là chặn dung lượng bảo thủ, không phải bộ đếm token tính phí của provider. Không gọi API countTokens hoặc tự retry. Giữ nguyên rate limit và fallback chọn từng bước.
- Chặn nội dung ngân hàng trước provider, che dãy số dài cùng bộ lọc bí mật hiện có. Kết quả công cụ, phiếu, QR, tài khoản và ngân hàng không được nối vào context. Giới hạn bộ lọc: đây là heuristic cho đầu vào tự do, không phải cơ chế nhận diện mọi loại thông tin cá nhân.

Đợt này chỉ chạy test/demo local với H2 và provider giả lập. Các ghi chép triển khai cũ bên dưới là lịch sử có sẵn, không phải thao tác trong đợt nâng cấp này. Chưa nghiệm thu function calling, chất lượng hiểu tiếng Việt hoặc quota bằng Gemini thật.

Kết quả chạy ngày 30/11: **BUILD SUCCESS, 121 tests, 0 failure/error/skipped** ở 7 lớp AssistantBookingIntegrationTest, AiIntentClientTest, AssistantIntegrationTest, AssistantBookingMigrationTest, MultiCourtIntegrationTest, CourtMessagingIntegrationTest và AiConfigurationResilienceTest. Log: `target/assistant-upgrade-final-tests.log`. Browser Chrome: **26 kiểm tra đạt**, desktop 1440px, mobile 390px/320px, báo cáo và ảnh `target/assistant-ui/`. Test HTTP function call dùng server loopback giả lập; không gọi Google. Chrome cần chạy ngoài sandbox tiến trình Windows do lỗi tạo IPC; địa chỉ kiểm thử vẫn cố định ở loopback. Không commit/push, triển khai hay thay đổi dữ liệu thật.

Chức năng nằm trong **Chat Sân Nhà → Tìm & đặt sân**. Chọn lần lượt **môn → khu vực → ngày → giờ → ngân sách** ngay trong chat, hoàn toàn bằng backend, không gọi Gemini. Câu tự nhiên cần diễn giải mới dùng Gemini để trích JSON ý định; giá, lịch, phiếu, đơn và QR luôn do backend quyết định. Một tin nhắn như “đặt luôn” không tạo đơn. Chỉ nút **Xác nhận đặt sân**, sau khi đồng ý phiếu, mới gọi nghiệp vụ đặt nhiều giờ.

## Khi Gemini không khả dụng, chống gửi lặp và đo lượt AI

- Luồng chọn, thẻ sân, lập/xác nhận phiếu, đơn và QR không phụ thuộc cấu hình hay quota Gemini. Các lựa chọn nhanh có sẵn cũng không gọi AI. Các lệnh rõ nghĩa “tìm sân”, môn/khu vực chính xác, “mai”, ngày ISO, “20h”, “300k”, “không giới hạn”, “rẻ hơn”, “sân khác”, “đổi giờ” và hướng dẫn đặt/hủy có thể do backend xử lý trực tiếp. Giờ chỉ có số không kèm đơn vị được hiểu trong bước chọn giờ; số tiền thuần được hiểu trong bước ngân sách.
- Mỗi phản hồi ghi nguồn **Sân Nhà · Hệ thống**. Nếu Gemini đã diễn giải điều kiện, hiển thị rõ phần đóng góp đó. Kết quả phát lại ghi “Không gọi lại AI”; lỗi provider ghi “Chưa nhận được kết quả từ Gemini”, không giả làm câu trả lời thành công.
- `GET /api/assistant/flow` trả bước/chọn hiện tại. `POST /api/assistant/flow` nhận `requestId` UUID và action `start/set/reset/other/cheaper/time/budget`; `set` có một field và value đã kiểm tra. Cả khi không có sân vẫn có nút Đổi giờ/Đổi ngân sách/Chọn từ đầu, không cần AI để sửa điều kiện. Không gửi câu tự nhiên để mô phỏng việc bấm các lựa chọn. CSRF vẫn bắt buộc cho POST.
- Client giữ UUID của tin nhắn khi người dùng gửi lại sau lỗi mạng. Server lưu tối đa 32 kết quả trong session, chỉ lưu fingerprint SHA-256 của nội dung, không lưu raw tin nhắn. Cùng ID/cùng nội dung không xử lý lần hai; ID bị dùng cho nội dung khác hoặc điều kiện đã thay đổi bị chặn 409. Hai lần gửi đồng thời bị chặn bằng busy flag; phiếu đặt vẫn có idempotency trong database như trước.
- Với câu tự nhiên giống hệt vừa xử lý, trong 10 giây và điều kiện chưa thay đổi, tái sử dụng kết quả để tránh gọi lại Gemini dù client cấp UUID khác. Kết quả thành công được giữ tối đa 20 phút; lỗi provider giữ 60 giây. Không có vòng lặp tự retry. Sau lỗi provider/quota, chặn gọi Gemini 60 giây trong phiên; các nút chọn backend vẫn dùng ngay. Sau thời gian chờ, chỉ thao tác chủ động mới có thể gọi lại AI.
- Chỉ phần diễn giải AI chịu giới hạn 8 yêu cầu/phút/phiên, tổng 40/phút và tối đa 4 xử lý đồng thời. Luồng lựa chọn backend có giới hạn riêng 60 thao tác/phút, không dùng ngân sách lượt AI. Xóa điều kiện không xóa bộ đếm, rate limit hay thời gian chờ.
- `GET /api/assistant/usage` và mỗi response trả `usage`: `conversationId` ngẫu nhiên độc lập cookie/ID tài khoản, `aiCalls`, `succeeded`, `failed`, `replayedRequests`, `cooldownUntil`. UI hiển thị số lượt. `aiCalls` đếm số lần backend yêu cầu `AiIntentClient.interpret`, tính cả lỗi/backpressure, **không phải số lượt tính phí do Google xác nhận**. Bấm chọn sân/phiếu/QR không tăng số này. Bộ đếm theo phiên chat trình duyệt, mất khi session hết hạn hoặc tiến trình khởi động lại; chưa là hệ thống báo cáo lưu trữ dài hạn.
- Log usage chỉ gồm conversation ID chẩn đoán, số lượt và trạng thái; không dùng session ID, account ID, prompt, email, OTP, mật khẩu hay API key. DTO body được che; log handler body bị tắt để bảo vệ cả khi root DEBUG.

## Cấu hình

Java 21; dùng cấu hình Gemini sẵn có trong [GEMINI_SETUP.md](../GEMINI_SETUP.md): `GEMINI_API_KEY` và `GEMINI_MODEL` dạng `gemini-...`. Nhập khóa qua môi trường riêng của tiến trình, không đặt trong source, URL hay tham số dòng lệnh. `/api/assistant/status` chỉ kiểm tra cấu hình, không gọi provider. Thiếu cấu hình, timeout hay hết quota được báo rõ; liên kết **Tìm sân thường** và luồng đặt sân thường vẫn dùng được. Phiếu đã lập có thể xác nhận khi Gemini lỗi.

MySQL dùng Flyway **V25__assistant_booking_quotes.sql**. Migration chỉ thêm bảng/index phiếu; không nhập đè hoặc đổi dữ liệu tài khoản/đơn. Đợt đưa lên sannha.site đã kiểm tra Flyway V1–V25 và Hibernate validate trên schema MySQL 26.10.0 riêng trước khi áp dụng V25 production; nghiệm thu hoàn tất ngày 24/11/2026. Profile `demo` vẫn dùng H2 riêng, tự tạo schema trong bộ nhớ. Xem [báo cáo production](../release-artifacts/chat-production-20261124-verification.json).

## Điều kiện và xác nhận

- Cần môn, quận/huyện, ngày, các giờ tròn và ngân sách **cho cả buổi**, hoặc nói “không giới hạn”. `18–20h` là hai khung 18–19 và 19–20. Không tự làm tròn `18h30`.
- “Hôm nay/mai” được backend tính từ Clock `Asia/Ho_Chi_Minh`, không lấy ngày của Gemini hay máy người dùng. Chỉ lịch tương lai trong 30 ngày.
- Điều kiện đã chuẩn hóa được giữ trong session 20 phút không hoạt động. “Rẻ hơn” hạ trần dưới lựa chọn rẻ nhất vừa hiển thị; “sân khác” loại những lựa chọn vừa đưa ra; “đổi giờ” giữ các điều kiện còn lại. Nút xóa hội thoại xóa điều kiện nhưng giữ giới hạn tần suất.
- Tra tối đa 200 sân con đang hoạt động, loại sân/chủ sân không còn đủ điều kiện và giờ quá khứ, bị khóa, đã đặt. Lọc bằng tổng giá thực của tất cả giờ; xếp theo tổng tiền rồi ID, hiển thị tối đa 3. Có ảnh thật nếu sân đã tải ảnh; nếu không, thẻ thông báo chưa có ảnh. Chọn thẻ chưa giữ chỗ và chưa tạo đơn.
- Phiếu lưu trong database với UUID ngẫu nhiên, customer ID, court ID, snapshot từng giờ/giá/cọc/chính sách, hạn 5 phút, trạng thái và mã đơn sau khi dùng. Chỉ CUSTOMER hoạt động, đã xác thực email và có số điện thoại được lập/xác nhận phiếu của mình.
- Xác nhận khóa tài khoản khách và sân theo thứ tự của nghiệp vụ hiện có, đọc lại lịch, từng giá, tổng/cọc và thông tin hiển thị. Giá đổi, kể cả đổi giá từng giờ mà tổng không đổi, tạo UUID phiếu mới và bắt khách xác nhận lại. Phiếu cũ không tạo đơn.
- Đặt nhóm giờ qua `BookingService.bookHours` trong cùng transaction với việc tiêu thụ phiếu. Bấm lại cùng phiếu trả đúng các mã đơn cũ. Ghi lỗi ở bất kỳ giờ nào rollback cả nhóm. Tranh giờ trả lại gợi ý thật, không giữ nhóm dở dang.
- Nút xác nhận đồng thời ghi nhận khách đồng ý đến sân qua `BookingService.commit`. Nó **không** gọi `reportDeposit` hoặc xác nhận đã nhận tiền. Đơn vẫn `PENDING_DEPOSIT`; trả QR theo nghiệp vụ sẵn có, hạn giữ chỗ, nội dung chuyển khoản và đường dẫn xem đơn. Nếu chủ sân chưa có QR/ngân hàng hoặc ảnh QR tải lỗi, hiển thị hướng dẫn mở đơn; không tự dựng thông tin ngân hàng.
- UUID là khóa idempotency của nhóm. Phiếu OPEN hết hạn/STALE không dùng lại; phiếu BOOKED chỉ trả lại kết quả cũ, không gia hạn giữ chỗ. Không gửi snapshot phiếu hoặc kết quả đơn cho Gemini.

CSRF giữ nguyên cho messages, select, confirm và xóa lịch sử. Client không được quyết định court/date/hours/amount khi xác nhận: chỉ gửi token và `accepted=true`. Ý định không có SQL, URL, công cụ mạng hoặc quyền thực thi. Đầu ra không tin cậy được hiển thị bằng `textContent`; URL thẻ và đơn do server tạo.

Chỉ gửi thông điệp tìm kiếm đã lọc email, điện thoại, liên kết, chuỗi khóa dài và điều kiện chuẩn hóa cho Gemini. Thông điệp có OTP/mật khẩu/API key/token bị chặn trước khi gọi provider. Không gửi account entity, booking, thông tin ngân hàng, phiếu hay hội thoại của chủ sân. Guard cũng đặt tại `AiIntentClient` cho các caller cũ. Không lưu raw lịch sử mới trong session, không log prompt/provider body/bí mật.

Phiếu dùng liên kết ID logic giống một số bảng phí hiện có. `AccountPurgeService` liệt kê và xóa phiếu liên quan khách/sân/đơn trước dữ liệu gốc, bao gồm UUID. Phiếu tồn tại đến khi xóa tài khoản; hạn 5 phút giới hạn hiệu lực, chưa có job dọn phiếu theo thời gian. Nếu cần retention khi vận hành, bổ sung job riêng và giữ đủ thời gian trả kết quả idempotency.

## Demo local không gọi Gemini thật

Tại project, chạy:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-assistant-demo.ps1
```

Script chạy kiểm thử chính rồi khởi động `AssistantBookingPreview` tại `http://127.0.0.1:18089`, profile demo, H2 trong RAM, seed thường tắt, Gemini Mockito; khóa/model thật bị vô hiệu hóa. Chỉ fixture demo được tạo trong JVM này. Ctrl+C dừng và bỏ database H2. Class preview/Mockito chỉ nằm ở `src/test`, không nằm trong JAR production.

Đăng nhập **qa-customer@demo.invalid / LocalDemo123!** (tài khoản giả chỉ cho demo local). Mở Tìm & đặt sân:

1. Chọn Cầu lông → Thủ Đức → Ngày mai → chọn 18–19 và 19–20 → 500.000đ. Kiểm tra bộ đếm **0 lượt Gemini**.
2. Chọn sân, đồng ý phiếu, Xác nhận đặt sân. Đơn/QR/hạn giữ chỗ xuất hiện, số lượt Gemini vẫn **0**.
3. Gửi **“kiểm thử hết quota”**. Đây là lệnh riêng trong Gemini mock của preview, không có trong production. Lần gọi giả lập lỗi quota, bộ đếm **1 lượt / 1 lỗi**.
4. Bấm Xóa điều kiện, chọn lại 5 bước rồi đặt sân khác. Bộ đếm vẫn **1**, không retry AI và không bị chặn luồng backend.

Cũng có thể thử câu tự nhiên khi mock không đang trong thời gian chờ:

1. “Tìm sân cầu lông” → hỏi khu vực, ngày, giờ và ngân sách.
2. “Thủ Đức ngày mai 18–20h ngân sách 500k” → tối đa 3 thẻ, tổng cả buổi.
3. “sân khác”, “rẻ hơn”, “đổi giờ”, “20h” → điều kiện còn lại được giữ.
4. Chọn sân → xem phiếu, chưa có đơn; checkbox chưa chọn thì nút bị khóa.
5. Chọn checkbox → Xác nhận đặt sân → nhóm mã đơn, QR và hạn giữ chỗ, trạng thái chờ cọc.
6. Mở đơn để thấy luồng cọc thường. **Không chuyển tiền vào QR demo**, không báo đã chuyển cọc.

Mock chỉ hiểu các ví dụ cụ thể trên; khả năng hiểu tiếng Việt tùy ý phải nghiệm thu riêng với Gemini thật. Có thể dùng cấu hình thật theo GEMINI_SETUP khi chạy ứng dụng thường, bằng tài khoản test riêng, không dùng fixture hoặc tài khoản thật của người khác.

## Kiểm thử và UI

```powershell
.\mvnw.cmd '-Dtest=AssistantBookingIntegrationTest,AssistantBookingMigrationTest,AssistantIntegrationTest,AiIntentClientTest,MultiCourtIntegrationTest,AccountDeletionIntegrationTest,CourtMessagingIntegrationTest,AiConfigurationResilienceTest' test
git diff --check
# Trong terminal thứ hai, sau khi demo local đã chạy:
node scripts/check-assistant-browser.mjs
```

Browser script chỉ trỏ loopback 18089, dùng Chrome headless trên Windows. Kiểm tra luồng 5 bước với **0** yêu cầu AI, 3 thẻ, phiếu hai giờ, checkbox, QR/nhóm đơn, chạm mobile và retry trả cùng nhóm. Sau lỗi quota giả lập, kiểm tra không tự retry và tiếp tục chọn/đặt sân với tổng **1** yêu cầu AI. Ảnh/chứng cứ nằm trong `target/assistant-ui/` ở desktop 1440px và mobile 390px/320px. Không dùng script này trên production. Nếu test-compile dùng class cũ do IDE sinh trong `target`, chạy lại Maven với `clean test`.

Kiểm thử tích hợp dùng H2 và Gemini mock, kiểm tra cả phân quyền/CSRF, phiếu khách khác/hết hạn, sai giờ/giá, cạnh tranh xác nhận, giờ bị đặt, thay giá từng giờ, rollback khi ghi giờ thứ hai, Gemini lỗi, lọc bí mật và xóa phiếu cùng tài khoản. HTTP unit test của Gemini dùng HTTP server loopback giả lập, không gọi Google hàng loạt.

Đợt triển khai đã kiểm chứng MySQL 26.10.0, migration V25, khả năng chạy image cũ trên V25 để rollback và luồng HTTPS production bằng fixture riêng: đủ 5 bước → thẻ → phiếu → nhóm đơn → QR tải được, bộ đếm AI bằng 0. Fixture đã dọn, dữ liệu gốc được đối chiếu giữ nguyên. Lỗi kết nối Gemini được gây có kiểm soát trong container cô lập cùng image, mạng ngoài bị chặn và không dùng khóa thật; sau lỗi vẫn đặt sân bằng backend mà không tăng lượt AI. Không cố ý gây lỗi/quota trên dịch vụ production cho người dùng thật.

Chưa kiểm chứng: restore toàn bộ backup thành một môi trường phục hồi, stress concurrency trên MySQL, chất lượng diễn giải/quota thật của Gemini trên production, chuyển tiền/SMTP/Google OAuth thật. Không thực hiện chuyển tiền hoặc xác nhận thanh toán; không nhập đè database, không xóa tài khoản thật, không commit/push. Các bằng chứng local trước đó vẫn nằm trong `AI_BOOKING_VERIFICATION.json`; kết quả triển khai nằm trong báo cáo production riêng.
