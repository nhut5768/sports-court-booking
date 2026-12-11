# CI/CD Sân Nhà: GitHub Actions → sannha.site, lỗi tự báo BUG sang Jira

Pipeline: [.github/workflows/cicd.yml](../.github/workflows/cicd.yml)

- Repo GitHub của nhóm: https://github.com/nhut5768/sports-court-booking
- Jira: https://hkdnnhom2.atlassian.net, dự án **KAN**

```
push / PR ─┬─► 1. Kiểm thử (mvnw verify) ──────────────┬─► 2. Build image ──► 3. Triển khai ──► 4. Kiểm tra sau triển khai
           ├─► 1a. Schema trên MySQL (Flyway+validate) ┤   Docker, đóng gói    (cần duyệt)       đúng bản vừa deploy,
           └─► 1b. Bảo mật (SonarCloud, Quality Gate) ─┘                                         /health, /, /login
                                  │
                                  │  lỗi ở bất kỳ bước nào
                                  ▼
            5. Tạo BUG trên Jira (kèm commit, người commit, link nhật ký, link SonarCloud)
```

| Sự kiện | Bước chạy |
|---|---|
| Pull request vào `main` | 1 và 1b (SonarCloud ghi kết quả vào PR), không báo Jira |
| Thay đổi chỉ trong `docs/` hoặc file `.md` | Không chạy (không cần test, build hay deploy) |
| Push lên `ui/professional-redesign` | 1 và 1b, nếu lỗi thì báo Jira |
| Push lên `main` | 1 + 1b → 2 → 3 → 4, lỗi thì báo Jira. Bước 3 chỉ chạy khi biến `CD_ENABLED = true` và có người bấm duyệt |
| Chạy tay (Actions → CI/CD → Run workflow) | Như push lên `main`, cho nhánh được chọn |
| Chạy tay, tích **simulate_failure** | Demo: bước kiểm thử cố ý lỗi → BUG `[DEMO]` xuất hiện trên Jira. Không build, không deploy |

## Bước 1a: schema trên MySQL thật

Test thường chạy trên H2 và để Hibernate tự tạo bảng, nên không thấy khi migration Flyway lệch với entity (ví dụ cột `CHAR` mà entity là `VARCHAR`). Production thì chạy Flyway rồi Hibernate `ddl-auto=validate` trên MySQL và dừng ngay nếu lệch. Lần deploy PR #64 đã hỏng vì vậy.

Bước này chạy `MysqlBookingIT` bằng Testcontainers trên **đúng phiên bản MySQL trong `deploy/compose.yaml`**: chạy toàn bộ migration, khởi động ứng dụng với `validate`, rồi thử đặt sân đồng thời. Bước này phải qua thì mới build image. Bước kiểm tra cũng đòi test thực sự chạy (không chấp nhận "bỏ qua vì thiếu Docker").

Sau đó job dựng thêm một MySQL cùng phiên bản ở `127.0.0.1:13317` (database `assistant_llm_qa`, mật khẩu sinh ngẫu nhiên cho từng lần chạy) và chạy `AssistantMysqlAcceptanceTest` (22 test) cùng `AssistantBookingMysqlAcceptanceTest` (42 test). Đây là toàn bộ test hội thoại trợ lý AI và đặt sân (giá, tranh chấp giờ, idempotency, rollback, quyền sở hữu) chạy lại trên MySQL thật. Trước PR #75 hai bộ này luôn bị bỏ qua vì CI không có MySQL đó. Bước kiểm tra đòi cả 64 test thực sự chạy.

## Bước 4: kiểm tra sau triển khai

`/health` trả `{"status":"UP","version":"<12 ký tự đầu của commit>"}`; CI gắn commit vào image lúc build (`APP_REVISION`). Bước 4 so `version` với commit vừa triển khai: nếu `ci-deploy.sh` đã rollback về bản cũ thì site vẫn sống nhưng sai bản, và bước này báo **đỏ**, kèm tạo BUG Jira.

## Bước 1b: kiểm tra bảo mật bằng SonarCloud

Chạy song song với bước 1: `mvnw -Pcoverage verify` (đo độ phủ test bằng JaCoCo) rồi gửi mã lên [SonarCloud](https://sonarcloud.io) phân tích:

- **Vulnerabilities**: lỗ hổng chắc chắn (SQL injection, XSS, lộ thông tin, cấu hình bảo mật sai...).
- **Security Hotspots**: đoạn mã nhạy cảm cần người xem lại (mật khẩu, CSRF, regex, cookie...), đánh dấu Safe/Fixed trên SonarCloud.
- **Bugs, Code Smells, Duplications, Coverage**: chất lượng mã chung.

Pipeline chờ **Quality Gate** (mặc định "Sonar way", chỉ xét mã mới hoặc mã vừa sửa). Không đạt thì bước 1b đỏ, **không build, không deploy**, và tạo BUG trên Jira kèm link SonarCloud. Trên PR, SonarCloud ghi kết quả thẳng vào PR.

Chưa cấu hình SonarCloud thì bước 1b chỉ cảnh báo và cho qua. Cài đặt xem mục e bên dưới.

### Kết quả quét lần đầu (02/12/2026, PR #39)

Kết quả: https://sonarcloud.io/project/overview?id=nhut5768_sports-court-booking. 13.606 dòng mã; Quality Gate của PR: **đạt**. SonarCloud báo 11 vulnerability trên mã có sẵn; nhóm đã xem từng cái:

| Cảnh báo | Vị trí | Đánh giá |
|---|---|---|
| Mật khẩu viết cứng `Demo@12345` (BLOCKER, S6437) | `SeedData.java:82` | Chỉ dùng tạo tài khoản demo khi `app.demo.seed=true` (profile `demo` trên máy cá nhân). Production đặt `APP_DEMO_SEED=false` trong `deploy/compose.yaml`, nên không có tài khoản này. Không phải lỗ hổng trên sannha.site. |
| SQL ghép chuỗi (S2077), 3 chỗ | `AccountPurgeService.java:62, 87, 88` | Tên bảng là hằng số trong mã; giá trị ghép vào là `id` kiểu `long` và danh sách id lấy từ database, không có chuỗi người dùng nhập. Không SQL injection được. |
| Truy vấn ghép chuỗi (S2077), 2 chỗ | `WorkspaceService.java:32, 33` | Chỉ ghép các đoạn JPQL cố định; mọi giá trị lọc đều truyền qua tham số (`:court`, `:venue`, `:status`). An toàn. |
| Giới hạn upload lớn hơn 8 MB (S5693), 4 chỗ | `application*.properties` | Cố ý: ảnh sân tối đa 10 MB, một lần gửi nhiều ảnh tối đa 85 MB. Nếu muốn chặt hơn thì giảm hai giá trị này. |
| Cookie không bật `secure` (S2092) | `application-shared.properties:17` | Profile `shared` chỉ chạy trên `127.0.0.1` ở máy thành viên (HTTP). Production bật `SERVER_SERVLET_SESSION_COOKIE_SECURE=true`. |

Các mục trên có thể đánh dấu **False positive** hoặc **Accept** ngay trên SonarCloud (Issues → chọn issue → đổi trạng thái), kèm lý do ở cột cuối. Ngoài ra SonarCloud báo 62 bug, chủ yếu là trang HTML thiếu thẻ `<title>` (36) và biến đếm nên dùng `AtomicLong`/`AtomicInteger` (13). Đây là các việc chất lượng mã nên sửa dần, không phải lỗ hổng bảo mật.

### Dọn cảnh báo trên toàn bộ mã (09/12/2026)

Quality Gate chỉ xét mã mới, nên các cảnh báo cũ vẫn kéo hạng chung xuống (Bảo mật E, Độ tin cậy D). Đã sửa trong code thay vì chỉ đánh dấu trên SonarCloud:

| Cảnh báo | Cách sửa |
|---|---|
| Mật khẩu demo viết cứng (S6437) | `SeedData` đọc `app.demo.password` trong `application-demo.properties`; giá trị giữ nguyên để tài liệu và script demo không đổi. Production vẫn không tạo tài khoản demo. |
| SQL ghép chuỗi (S2077) | `AccountPurgeService`: mỗi bảng có câu SQL cố định, `id` luôn truyền qua tham số `:id`. `WorkspaceService`: JPQL cố định, bộ lọc tùy chọn viết dạng `(:court is null or ...)`. |
| Bộ đếm không nguyên tử (S3078, 13 chỗ), khóa trên tham số session (S2445), lưu đối tượng không tuần tự hóa vào session (S2441) | `AssistantController`: bộ đếm dùng `AtomicLong`/`AtomicInteger`, khóa bằng `WebUtils.getSessionMutex`, session giữ một holder tuần tự hóa được (hội thoại AI là dữ liệu tạm, không lưu khi khôi phục session). |
| Duyệt tập hợp đang bị sửa (S6417) | `CourtChatEvents` duyệt trên bản sao danh sách người nghe. |
| Có thể NullPointerException (S2259), giá trị trả về bị bỏ (S2201) | `requireOwnedBooking` từ chối khi không có tài khoản; nạp ảnh và bảng giá bằng `Hibernate.initialize`. |
| IllegalArgumentException khi cấu hình Gemini sai (S6416) | Kiểm tra tên model trước, không dùng ngoại lệ để rẽ nhánh. |
| Điều kiện luôn sai (S2583), regex có thể tràn stack (S5998) | `AssistantFlowService`: bỏ kiểm tra thừa, regex giờ dùng lượng từ possessive. |
| Phương thức `@Test` có kiểu trả về (S5810) | `CourtIntegrationTest.completedBooking` là hàm phụ, không phải test: bỏ `@Test`. |

## Thư viện và lỗ hổng (Dependabot)

- **Cảnh báo bảo mật và PR vá tự động** bật trong Settings → Code security. Workflow `dependency-graph.yml` gửi cây thư viện Maven đầy đủ (kể cả thư viện kéo theo) mỗi khi `pom.xml` đổi trên `main`, nên Dependabot thấy được thư viện gián tiếp.
- **Cập nhật phiên bản hằng tuần** (`.github/dependabot.yml`): sáng thứ Hai, mở PR gộp cho Maven và GitHub Actions; app Flutter mỗi tháng. Bỏ qua bản nâng lớn (major). Tomcat, Jackson, Log4j chỉ nhận bản vá (patch) vì đang ghi đè trên Spring Boot 3.5.16. PR của Dependabot chạy CI như thường (SonarCloud chỉ cảnh báo vì Dependabot không đọc được secret), không tự merge, không tự deploy.
- **Spring Boot 3.5.16 là bản 3.5 mã nguồn mở cuối cùng.** Khi có lỗ hổng mới trong thư viện do Spring Boot quản lý, Dependabot báo nhưng không tự sửa được (`security_update_dependency_not_found`): ghi đè phiên bản trong `<properties>` của `pom.xml` (ví dụ `tomcat.version`) như PR #78, #79.
- **Còn 3 cảnh báo Spring Framework 6.2.19** (GHSA-j9f9-w8pj-32f8, GHSA-pc63-qcmh-9cmg, GHSA-549f-4rpc-3rw9): bản vá 6.2.20 chỉ dành cho khách trả phí. Dự án không dùng phần bị lỗi: SSE chỉ gửi JSON (không gửi view fragment), không có XsltView, giao diện là Thymeleaf (không dùng `RequestContext` của JSP/FreeMarker). Đóng hẳn khi lên Spring Boot 4.

## Bước 3 làm gì trên VPS

Script [deploy/ci-deploy.sh](../deploy/ci-deploy.sh) chạy qua SSH với image đã build trên GitHub, nên VPS không phải build (tránh tranh RAM với web đang chạy):

1. **Từ chối trước khi đụng production** (mã thoát 10) khi: tag image lạ; ổ còn dưới 3 GB; bản mới có migration thấp hơn database đang chạy (ví dụ `main` còn V15 trong khi web đã V26). Lớp chặn này tránh việc vô tình đưa bản cũ đè lên web.
2. Nạp image, chạy preflight, **backup** database, uploads và chứng chỉ vào `/var/backups/sannha/ci-<commit>` (web tạm dừng trong lúc dump).
3. Đổi `APP_IMAGE` trong `deploy/.env` (các dòng khác giữ nguyên), khởi động app, chờ healthy, kiểm tra `https://sannha.site/health` và trang chủ.
4. **Lỗi ở bất kỳ bước nào sau khi bắt đầu thì tự quay về image cũ** (mã thoát 20, in `ROLLBACK_COMPLETED`). Database không bị khôi phục tự động; nếu cần thì dùng bản backup ở bước 2 theo [DEPLOY.md](DEPLOY.md). Nếu quay về cũng lỗi thì in `ROLLBACK_FAILED` (mã 30) và phải xử lý tay.
5. Thành công thì giữ 3 image CI gần nhất cùng image đang chạy, xóa image CI cũ hơn; xóa thêm layer không còn tên (`docker image prune`) và cache build cũ hơn 7 ngày (`docker builder prune`, chỉ sinh ra khi có người build tay trên VPS). Không bao giờ xóa volume hay image có tên. Cuối cùng chạy `prune-backups.sh` (được copy lên cùng `ci-deploy.sh`): giữ 5 bản `ci-*` và 14 bản hằng đêm mới nhất, không đụng `pre-*`.

CD chỉ thay **image ứng dụng**. Thay đổi `compose.yaml`, `Caddyfile`, `.env` vẫn làm tay theo [DEPLOY.md](DEPLOY.md).

## Cài đặt một lần

### a. Đưa mã đang chạy lên `main` trước khi bật CD

Hiện bản trên sannha.site (V26) mới hơn `main` của `sports-court-booking` (V15, commit 40e372d) vì các bản gần đây deploy từ mã chưa commit. Phải commit và merge mã hiện tại vào `main` rồi mới đặt `CD_ENABLED = true`. Nếu quên thì bước 1 của script vẫn chặn, nhưng không nên dựa vào đó.

### b. Khóa SSH riêng cho GitHub Actions

Trên máy cá nhân (không dùng mật khẩu root):

```powershell
ssh-keygen -t ed25519 -N '""' -C "github-actions-sannha" -f $HOME\.ssh\sannha_ci
```

Thêm nội dung `sannha_ci.pub` vào cuối `/root/.ssh/authorized_keys` trên VPS, có tiền tố `restrict` để khóa này không mở được port forwarding hay terminal:

```
restrict ssh-ed25519 AAAA... github-actions-sannha
```

Lấy dấu vân tay máy chủ đúng (đã kiểm tra trước đó) từ file `known_hosts` của phiên SSH đang dùng, không dùng `ssh-keyscan` qua mạng chưa tin cậy.

### c. Secrets và variables trên GitHub

Repo → **Settings → Secrets and variables → Actions**:

| Loại | Tên | Giá trị |
|---|---|---|
| Secret | `VPS_HOST` | IP hoặc tên máy chủ VPS |
| Secret | `VPS_USER` | `root` (bỏ trống cũng được) |
| Secret | `VPS_PORT` | cổng SSH (bỏ trống = 22) |
| Secret | `VPS_SSH_KEY` | toàn bộ nội dung file `sannha_ci` (khóa riêng) |
| Secret | `VPS_KNOWN_HOSTS` | dòng known_hosts của VPS |
| Secret | `JIRA_BASE_URL` | `https://hkdnnhom2.atlassian.net` |
| Secret | `JIRA_EMAIL` | email tài khoản Atlassian tạo token (phải là thành viên dự án KAN, có quyền tạo issue) |
| Secret | `JIRA_API_TOKEN` | tạo tại https://id.atlassian.com/manage-profile/security/api-tokens |
| Variable | `JIRA_PROJECT_KEY` | `KAN` |
| Variable | `JIRA_ISSUE_TYPE` | bỏ trống: thử `Bug`, nếu dự án không có loại này thì tạo `Task` có nhãn `bug` |
| Variable | `CD_ENABLED` | `true` khi đã xong bước a và b |
| Secret | `SONAR_TOKEN` | token SonarCloud (mục e) |
| Variable | `SONAR_ORGANIZATION` | `nhut5768` |
| Variable | `SONAR_PROJECT_KEY` | `nhut5768_sports-court-booking` |

Không dán khóa riêng, token hay mật khẩu vào chat, issue hoặc commit.

### d. Bắt buộc duyệt trước khi deploy

Repo → **Settings → Environments → New environment** tên `production` → bật **Required reviewers**, chọn người duyệt (ví dụ trưởng nhóm). Mỗi lần `main` thay đổi, bước 3 sẽ dừng chờ người đó bấm **Approve** trong tab Actions.

### e. SonarCloud

1. Vào https://sonarcloud.io → **Log in with GitHub**.
2. **+ → Analyze new project** → import tài khoản `nhut5768` (cài SonarCloud GitHub App, có thể chỉ cho repo `sports-court-booking`) → chọn repo → **Set up**. Khi được hỏi "New code", chọn **Previous version**.
3. **My Account → Security → Generate token**, sao chép token.
4. Chạy trong terminal của mình: `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\ci\setup-sonarcloud.ps1`. Script nhập token ở chế độ ẩn, kiểm tra token và dự án, tắt **Automatic Analysis** (pipeline phân tích thay, có độ phủ test; bật cả hai thì SonarCloud báo lỗi), rồi lưu `SONAR_TOKEN`, `SONAR_ORGANIZATION`, `SONAR_PROJECT_KEY` vào GitHub.

Repo public nên SonarCloud miễn phí.

## BUG tự động trên Jira

Cài đặt một lần (đăng nhập GitHub CLI, kiểm tra token Jira, lưu secrets, tạo environment `production`, mở PR): `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\ci\setup-github-jira.ps1`. Chỉ thử token Jira: `scripts\ci	est-jira.ps1`. Cả hai tạo một issue `[DEMO]` trong KAN.

Script [scripts/ci/jira_issue.py](../scripts/ci/jira_issue.py) tạo issue loại Bug:

- Tiêu đề: `[CI/CD] <bước lỗi> – commit <7 ký tự>`, ví dụ `[CI/CD] Triển khai lên sannha.site thất bại – commit abcdef1`.
- Nội dung: bước lỗi, nhánh, commit, người commit, dòng đầu commit message, link nhật ký GitHub Actions, 40 dòng cuối nhật ký triển khai (có `ROLLBACK_COMPLETED` / `ROLLBACK_FAILED`).
- Nhãn: `cicd`, `auto-reported`, `cicd-<commit>`. Cùng một commit lỗi lại (chạy lại workflow) thì **thêm bình luận** vào BUG đang mở, không tạo trùng.
- Chưa cấu hình Jira thì bỏ qua kèm cảnh báo; pipeline vẫn báo đỏ đúng bước lỗi.

## Kiểm tra đã làm

- `jira_issue.py` chạy với server Jira giả lập: tạo BUG đúng tiêu đề, nhãn và nội dung; lần lỗi thứ hai cùng commit thêm bình luận; commit khác tạo BUG mới; thiếu cấu hình thì bỏ qua; sai token báo HTTP 401.
- `ci-deploy.sh` chạy với docker/compose/curl giả lập: thành công; container không healthy → rollback; health công khai lỗi → rollback; backup lỗi → giữ nguyên; bản cũ hơn database → từ chối, không backup, không đổi gì; tag lạ hoặc thiếu ổ → từ chối. Thử cố ý làm hỏng script thì các test tương ứng báo lỗi.
- Đã chạy thật ngày 02/12/2026: PR #36 kiểm thử qua; demo `simulate_failure` tạo KAN-67; lần triển khai tự động đầu tiên (PR #37, image `sannha:ci-d8e0337bae98`) qua cả kiểm tra sau triển khai.
- SonarCloud chạy thật lần đầu trên PR #39: bước 1b qua, Quality Gate đạt, SonarCloud tự bình luận kết quả vào PR.
