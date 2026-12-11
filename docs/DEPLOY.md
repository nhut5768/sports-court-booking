# Triển khai Sân Nhà — sannha.site, Ubuntu 22.04

Tài liệu chuẩn bị cho VPS 2 CPU / RAM 4 GB / ổ 30 GB. Chưa kết nối VPS, đổi DNS hay triển khai trong phiên chuẩn bị. Luôn dùng `bash deploy/compose.sh ...`; `compose.yaml` ở gốc vẫn phục vụ MySQL local, không phải stack VPS.

## Kiến trúc và dữ liệu

- Spring Boot Java 21, profile cố định `prod,mysql,hosting`; không H2/demo, không seed, không tự tạo owner/admin. Dùng tài khoản admin thực đã có trong bản xuất local; không tạo mật khẩu mặc định trực tuyến.
- MySQL **26.10.0** được chọn khớp server local đã kiểm tra thực tế, thay vì hạ bản dump xuống MySQL 8.4 từ Compose cũ. Không dùng tag `latest`. Nguồn local có Flyway **V21**, các bảng InnoDB và collation `utf8mb4_unicode_ci`; có một admin đang hoạt động. Không sửa migration V1–V21.
- MySQL và ứng dụng không publish cổng host. Chỉ Caddy công khai 80/TCP, 443/TCP và 443/UDP. Network database nội bộ; app có network ra ngoài để gọi Google/Gmail/Gemini.
- `DATA_SET=primary` tạo volume `sannha_primary_mysql` và `sannha_primary_uploads`. Chứng chỉ dùng `sannha_caddy_data`, cấu hình Caddy dùng `sannha_caddy_config`, giữ nguyên qua các lần cập nhật.
- App chạy UID/GID 10001. Bật cơ chế `database` đã có của ImageStorageService để đọc được cả ảnh file cũ lẫn ảnh gốc trong `stored_uploads`; ảnh mới lưu DB, file/cached ảnh nằm trên volume riêng. Backup luôn gồm SQL **và** uploads.
- App giới hạn 1536 MB, heap 768 MB; MySQL 1 GB (buffer pool 256 MB, tối đa 40 kết nối); Caddy 256 MB. Pool JDBC 8, Tomcat 60 luồng theo profile hosting hiện có. Log xoay tối đa 10 MB × 3/container.
- Dùng một instance app. Cookie Secure + HttpOnly + SameSite=Lax và forwarded headers theo proxy đã bật; Caddy loại header Forwarded giả. SSE `/api/messages/events` flush ngay, không giới hạn thời gian đọc stream; client tiếp tục reconnect theo luồng hiện có. Restart app có thể yêu cầu đăng nhập lại, không xóa dữ liệu.

Caddy tự cấp/gia hạn HTTPS khi DNS và cổng đã sẵn sàng; toàn bộ `www` chuyển 308 về apex. Không cần cron Certbot. Không bật access log chứa query OAuth; request object bị loại khỏi error log.

## 1. Chuẩn bị gói mã nguồn hiện tại trên Windows

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\package-vps.ps1
```

Gói trong `.local/packages/sannha-source-*.zip` lấy **source đang có, kể cả thay đổi chưa commit**, đầy đủ migrations mới. Không dùng `git archive HEAD` lúc này vì sẽ thiếu các chức năng chưa commit. Script chọn whitelist: mã nguồn, Dockerfile, script container và deploy, tài liệu; loại `.git`, `.local`, real `.env`, DB, ảnh, backup và DPAPI. Gói source và gói dữ liệu là hai thứ riêng biệt. Không cần commit/push.

Khi có IP, dùng SCP/SFTP qua SSH đã kiểm tra fingerprint để gửi source ZIP và gói backup riêng. Chưa chạy các lệnh có `VPS_IP` ở phiên này:

```powershell
scp -P SSH_PORT .local\packages\sannha-source-TIMESTAMP.zip SSH_USER@VPS_IP:~/
```

## 2. Sao lưu local để chuyển dữ liệu

Chọn cửa sổ bảo trì, ngừng các tiến trình Sân Nhà local trước khi xuất để không có thay đổi SQL/ảnh trong lúc snapshot. Không dừng MySQL. `scripts/backup-local.ps1` từ chối nếu app vẫn chạy; không tự kill tiến trình.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\backup-local.ps1
```

Script tái sử dụng DPAPI CurrentUser mới trong `scripts/local-settings.ps1`, có fallback Windows vault cũ; chỉ hỏi kín nếu thiếu mật khẩu. Mặc định xuất ngoài Git vào `E:\HKDN\san-nha-backups\sports_court_booking-TIMESTAMP-ID`. Chọn đúng tài khoản Windows đã lưu cấu hình. Không chuyển file DPAPI sang Linux.

Một bản hoàn tất có `database.sql`, `manifest.json`, `COMPLETE.txt`, và `uploads.zip` nếu có thư mục uploads. Dump có toàn bộ dữ liệu, BLOB và Flyway history; manifest có SHA256 SQL/ZIP. Không nhập SQL vào DB đang dùng. Script kiểm tra từng ảnh tham chiếu phải tồn tại trong filesystem hoặc stored_uploads, không tự bỏ ảnh thiếu. Bản không có COMPLETE không hợp lệ. Chỉ sau export hoàn tất mới khởi động lại local bằng launcher thường dùng; nếu local tiếp tục nhận dữ liệu sau snapshot thì phải xuất lại ở thời điểm cắt chuyển chính thức.

Chuyển **toàn bộ thư mục của một bản backup** qua SCP/SFTP vào `/opt/sannha/deploy/incoming/local-final/`. Đây là dữ liệu riêng (tài khoản, băm mật khẩu, thông tin cá nhân/ảnh), không đưa vào Git, chat hoặc thư mục web. Không chuyển riêng SQL rồi bỏ ảnh/manifest. Chưa tạo bản xuất mới trong phiên chuẩn bị vì app local vẫn đang hoạt động.

## 3. Chuẩn bị Ubuntu sau khi VPS sẵn sàng

Đăng nhập SSH với thông tin thật, kiểm tra fingerprint. Cài Docker Engine + Compose plugin từ [hướng dẫn Ubuntu chính thức](https://docs.docker.com/engine/install/ubuntu/), dùng Compose 2.30+; không cần cài JDK/MySQL host.

Các lệnh bên dưới chạy bằng root (hoặc sudo tương ứng):

```bash
apt-get update
apt-get install -y python3 unzip openssl ca-certificates gzip util-linux
systemctl enable --now docker
install -d -m 700 /opt/sannha /var/backups/sannha
# Giải nén source ZIP đã chuyển, vào thư mục /opt/sannha mới chuẩn bị.
unzip /path/to/sannha-source-TIMESTAMP.zip -d /opt/sannha
cd /opt/sannha
install -d -m 700 deploy/incoming deploy/backups
umask 077
cp deploy/.env.example deploy/.env
chmod 600 deploy/.env
```

Không giải nén source mới đè toàn bộ lên một thư mục chứa dữ liệu/credential mà không kiểm tra. Script đóng gói không chứa `.env`; giữ file thật và volumes qua mỗi lần cập nhật.

Tạo hai mật khẩu database khác nhau **không in ra terminal**:

```bash
python3 - <<'PY'
from pathlib import Path
import secrets
p = Path('deploy/.env')
s = p.read_text()
for key in ('DB_PASSWORD', 'MYSQL_ROOT_PASSWORD'):
    old = '\n' + key + '=\n'
    if old not in s:
        raise SystemExit('Password already set; existing config preserved')
    s = s.replace(old, '\n' + key + "='" + secrets.token_hex(32) + "'\n")
p.write_text(s)
p.chmod(0o600)
PY
sudoedit /opt/sannha/deploy/.env
```

Trong editor riêng, điền ACME_EMAIL, **cùng cặp** GOOGLE_CLIENT_ID/GOOGLE_CLIENT_SECRET, Gmail App Password, Gemini API key và **model thực đang chạy local**. Không đưa key vào lệnh shell/history/log. Với giá trị chứa `$`, dùng single quote theo cú pháp .env của Compose; không `source deploy/.env`. Không chạy `docker compose config` ra màn hình hoặc `docker inspect` toàn bộ ENV; dùng `config --quiet` hoặc preflight đã lọc output. Quyền đọc ENV container tương đương quyền quản trị Docker, chỉ cấp cho người quản trị tin cậy.

Gmail phải là `nhut0868103349@gmail.com`, host `smtp.gmail.com`, port 587, AUTH/STARTTLS true. Code hiện có bắt buộc STARTTLS, xác minh danh tính TLS, timeout 5 giây và tên gửi **Sân Nhà**. Không thêm mật khẩu vào Dockerfile, build ARG, image layer hoặc file commit.

Credential khởi tạo MySQL chỉ được áp dụng khi volume database rỗng; sửa DB_PASSWORD/MYSQL_ROOT_PASSWORD trong .env không tự đổi mật khẩu user đã có. Giữ nguyên chúng khi cập nhật app; xoay mật khẩu MySQL cần một quy trình riêng đồng bộ user và cấu hình.

Giữ ít nhất khoảng 10 GB trống cho image build, restore và snapshot; kiểm tra `df -h`, `docker system df`. 30 GB cần theo dõi số ảnh/backup, copy backup offsite và quản lý giữ lại. Không dùng `docker compose down -v` hay prune volumes. Có thể build trong cửa sổ bảo trì hoặc build image trên máy khác cùng kiến trúc rồi chuyển `docker save`/registry riêng, để tránh tranh RAM khi app đang chạy.

Firewall nhà cung cấp và UFW: cho phép đúng cổng SSH thực trước khi bật firewall, 80/TCP, 443/TCP, 443/UDP; không mở 3306/8080. Docker có thể bỏ qua một số luật UFW cho published ports nên Compose chủ động **không publish** app/MySQL. Chưa thay firewall hoặc kết nối máy chủ trong phiên chuẩn bị.

## 4. DNS và Google OAuth

Sau khi xác nhận IP:

| Record | Tên | Giá trị |
|---|---|---|
| A | `@` / `sannha.site` | IPv4 VPS thực |
| CNAME | `www` | `sannha.site` |

TTL 300 trong giai đoạn cắt chuyển. Xóa/sửa record A cũ xung đột khi được cho phép. Chỉ thêm AAAA khi VPS đã có IPv6 hoạt động, firewall IPv6 và HTTPS đã sẵn sàng; không để AAAA trỏ máy khác. Nếu dùng Cloudflare, bắt đầu DNS-only để kiểm tra trực tiếp Caddy. Kiểm tra cả apex và www phân giải đúng trước khi khởi động proxy cấp cert.

Google Cloud → OAuth client loại Web application hiện có:

- Authorized JavaScript origin: `https://sannha.site`.
- Authorized redirect URI **đúng tuyệt đối**: `https://sannha.site/login/oauth2/code/google`.
- Thêm `sannha.site` trong authorized domains/consent screen khi cần; giữ cặp client ID/secret cùng client. Không thay callback local nếu còn dùng hằng ngày.
- `www` chuyển về apex trước đăng nhập nên không dùng callback www. Nếu consent screen còn Testing, tài khoản thử phải nằm trong danh sách test users; chuẩn bị chuyển trạng thái theo yêu cầu Google trước khi mở công khai.

OTP Sân Nhà sau Google, điều khoản, duyệt chủ sân, phí mở và các quyền server hiện có giữ nguyên. Proxy cung cấp scheme/host HTTPS để callback không bị sinh thành HTTP/container hostname.

## 5. Kiểm tra SMTP 587 và cấu hình trước khi chạy

```bash
cd /opt/sannha
bash deploy/preflight.sh
# Chỉ kiểm tra đường ra và TLS, không đăng nhập SMTP/không gửi mật khẩu:
timeout 20 openssl s_client -starttls smtp -connect smtp.gmail.com:587 \
  -servername smtp.gmail.com -brief </dev/null
bash deploy/compose.sh pull mysql caddy tools
# Khi image app chưa tồn tại, build trong lúc app vẫn chưa chạy:
bash deploy/compose.sh build app
bash deploy/compose.sh run --rm --no-deps --entrypoint /bin/true app
bash deploy/compose.sh run --rm --no-deps --entrypoint caddy caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
```

`preflight` kiểm tra tên biến có đủ, password DB khác nhau >=24 ký tự, profile/port/storage/cookie đúng, không in giá trị. Không kiểm chứng key hợp lệ hoặc quota. OpenSSL thất bại: kiểm tra outgoing firewall/quy định VPS, hỏi nhà cung cấp về port 587; không đổi sang SMTP không TLS, không giả lập mail thành công. Việc thực gửi OTP phải nghiệm thu sau khi VPS hoạt động.

## 6. Restore local trước lần chạy đầu

Không `up` app trên DB trống trước khi import; như vậy tránh Flyway tạo schema đè lên kế hoạch nhập history cũ. Không cần database/setup.sql hoặc tự baseline/repair Flyway.

```bash
cd /opt/sannha
# Chỉ dùng khi stack đang dừng; lần đầu chưa có container cũng hợp lệ.
bash deploy/compose.sh stop
bash deploy/restore.sh deploy/incoming/local-final imported01
# Sau thành công, sửa DATA_SET=imported01 trong deploy/.env (các secret giữ nguyên).
sudoedit deploy/.env
bash deploy/preflight.sh
bash deploy/compose.sh up -d --wait --wait-timeout 300 mysql app caddy
bash deploy/compose.sh ps
curl --fail https://sannha.site/health
curl -I https://www.sannha.site/
```

Restore script kiểm tra completion/checksum, từ chối stack đang chạy và tên dataset đã có volume; tạo DB MySQL **mới, rỗng**, import SQL giữ Flyway history, giải nén ảnh an toàn và gán UID 10001. Không xóa volume cũ, không tự bật app/proxy. Archive chứa symlink/hardlink, đường dẫn thoát thư mục, trùng path hoặc quá giới hạn sẽ bị từ chối. Nếu restore thất bại, giữ target chưa hoàn tất để kiểm tra và dùng **tên dataset mới** cho lần thử sau; không nhập chồng hoặc xóa dữ liệu cũ để thử lại.

Caddy certificates ban đầu chưa có thì tự xin khi DNS/cổng đã đúng; không cần certificate từ local. Sau startup, Flyway xác thực toàn bộ checksum rồi chỉ áp dụng migration mới hơn snapshot. Bản source hiện có V21 nên snapshot V21 không bị chạy lại migration. Không chấp nhận Flyway validation error bằng cách sửa migration cũ.

Nghiệm thu: HTTP→HTTPS và www→apex; login password/Google→OTP; email OTP thật, quên mật khẩu; Gemini chat thật (phân biệt cấu hình/quota/model); ảnh cũ/QR tải được; CSRF không tắt; chủ sân/khách/admin đúng quyền; đặt nhóm giờ, giữ chỗ, phí và doanh thu. SSE: mở DevTools Network của `/api/messages/events` khi đã đăng nhập, xác nhận event/heartbeat tới ngay; không dán cookie lên chat. Chạy `curl -N` chỉ với cookie riêng được bảo vệ nếu thật sự cần. Kiểm tra dữ liệu/ID/số đơn và số tiền so với manifest/local snapshot trước khi cho ghi dữ liệu công khai.

## 7. Backup trên VPS và phục hồi thảm họa

```bash
cd /opt/sannha
BACKUP_ROOT=/var/backups/sannha bash deploy/backup.sh
```

Backup ngừng **những app/proxy vốn đang chạy**, dump MySQL bằng credential nội bộ không nằm argv host, giữ BLOB/triggers/routines/events, pack uploads và hai volume Caddy, ghi SHA256/metadata rồi mới tạo COMPLETE. Kết thúc (kể cả lỗi) khôi phục trạng thái chạy ban đầu; không tự bật app vốn đã tắt. Các tác vụ backup/restore dùng flock chống chạy đè nhau. Gói có dữ liệu cá nhân, băm mật khẩu **và private key TLS**, cần quyền riêng/mã hóa offsite; real `.env` không nằm trong gói này, lưu credential riêng bằng kênh bảo mật.

Đã có service/timer mẫu (backup khoảng 03:15 giờ Việt Nam, có downtime ngắn). Chỉ bật sau khi đã thử một bản và có kế hoạch offsite/dung lượng:

```bash
install -m 644 deploy/sannha-backup.service deploy/sannha-backup.timer /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now sannha-backup.timer
systemctl list-timers sannha-backup.timer
```

Copy các bản COMPLETE offsite sau mỗi lần chạy và kiểm tra hash. **Từ 11/12/2026 backup tự xoay vòng** bằng `deploy/prune-backups.sh`: giữ 14 bản hằng đêm và 5 bản `ci-<commit>` (trước mỗi lần deploy) mới nhất, chỉ tính bản có `COMPLETE.txt`; không bao giờ xóa `pre-*` (chụp tay trước thay đổi lớn), bản chưa hoàn tất hay thư mục khác. Chạy sau mỗi lần deploy (`ci-deploy.sh`) và sau backup hằng đêm (`ExecStartPost` của `sannha-backup.service`). Đổi số bản bằng `KEEP_DAILY`/`KEEP_CI`; xem trước bằng `bash deploy/prune-backups.sh --dry-run`. Không coi backup trong cùng ổ 30 GB là bảo vệ khi VPS/ổ bị mất. Nên có cảnh báo dung lượng và lịch restore diễn tập.

Phục hồi thảm họa: chuẩn bị source/image đúng release, `.env` bảo mật riêng, chuyển cả bản backup hoàn tất; dừng stack rồi dùng dataset mới. Trên máy **chưa có dữ liệu Caddy**, thêm `--certificates` để phục hồi hai volume TLS (script từ chối ghi đè thư mục cert đã có):

```bash
bash deploy/compose.sh stop
bash deploy/restore.sh /private/path/to/COMPLETE-backup disaster01 --certificates
# Sửa DATA_SET=disaster01 trong deploy/.env, APP_IMAGE đúng bản đã backup.
bash deploy/preflight.sh
bash deploy/compose.sh up -d --wait --wait-timeout 300 mysql app caddy
```

Nếu đã có volume certificate khỏe, bỏ `--certificates`; không xóa/gộp đè cert. Caddy cũng có thể xin lại cert trên máy mới khi DNS/cổng đúng.

## 8. Cập nhật và rollback

Dùng tag app mới cho mỗi release, giữ image/source release trước; không ghi đè tag release cũ. Không thay DATA_SET hay MySQL image khi cập nhật app thông thường.

1. Kiểm tra release/source mới và dung lượng trước, tắt timer trong cửa sổ cập nhật để tránh backup chạy giữa migration.
2. Ghi lại tag app và DATA_SET hiện tại. Backup có chế độ giữ app/proxy dừng để không có dữ liệu mới trong cửa sổ rollback:

```bash
systemctl stop sannha-backup.timer  # nếu đã cài
BACKUP_ROOT=/var/backups/sannha bash deploy/backup.sh --leave-stopped
# Đưa source mới vào, giữ deploy/.env và toàn bộ volume.
# Sửa APP_IMAGE=sannha:release-002, không thay DATA_SET.
sudoedit deploy/.env
bash deploy/preflight.sh
bash deploy/compose.sh build app
bash deploy/compose.sh up -d --wait --wait-timeout 300 mysql app caddy
curl --fail https://sannha.site/health
# Nghiệm thu các luồng chính rồi bật lại timer nếu vốn được sử dụng.
systemctl start sannha-backup.timer
```

Build lỗi trước khi app mới chạy: khôi phục APP_IMAGE tag cũ rồi `up` lại; database chưa được app mới migrate. Nếu app mới đã chạy migration, **không mặc định chạy binary cũ trên schema mới**. Rollback đầy đủ: dừng stack; dùng source/Compose/image release cũ tương ứng; restore backup trước cập nhật vào dataset mới (`rollback01`); sửa APP_IMAGE/DATA_SET rồi preflight/up lại. Các volume bản lỗi giữ nguyên để điều tra, không `down -v`, không import chồng. Snapshot rollback không chứa các giao dịch phát sinh sau nó; duy trì cửa sổ không ghi cho tới khi chấp nhận release để tránh phải bỏ giao dịch mới.

MySQL nâng phiên bản là quy trình riêng: không tự đổi tag hoặc gắn volume server đời mới cho server cũ. Phải diễn tập dump/restore và đối chiếu số liệu trước. HTTPS keys/volumes không đổi khi rollback app/dataset.

## 9. Kết quả kiểm tra chuẩn bị và phần phải kiểm tra khi có VPS

- Maven clean verify: **271 tests đạt** trong bản sao source riêng, không dừng app local hoặc chạy migration lên DB local/production. Đã đối chiếu hash 229 file source/POM với bản kiểm thử: 0 khác biệt; các migration giữ nguyên.
- Compose model đã được CLI Docker Compose chính thức xác thực với biến giả; preflight kiểm tra chỉ in trạng thái/tên biến. Caddyfile được Caddy chính thức validate, không chạy server hay xin cert.
- Kiểm thử archive/config và backup/restore dùng Docker giả, không chạy container thật. Bash syntax và PowerShell parser được kiểm tra. Kết quả cuối: **21 bài đạt** (13 archive/config/lệnh tài liệu, 5 luồng vận hành giả lập và 3 proxy HTTP thật trên loopback); Bash syntax và hai script PowerShell không có lỗi cú pháp. Proxy loopback xác nhận SSE không nén/flush trước khi upstream đóng stream, lọc header giả và redirect www 308 giữ path/query; không thử HTTPS/ACME hay kết nối VPS. CLI kiểm tra: Docker Compose 5.7.1, Caddy 2.11.9, tải từ release chính thức và đối chiếu checksum SHA256/SHA512.
- Máy hiện tại không có Docker daemon/WSL Linux: **chưa build/chạy Linux image hoặc restore MySQL thật trong container**. Phải chạy build, preflight, restore diễn tập, kiểm tra quyền volume, SMTP 587, DNS/ACME, Google callback/OTP/Gemini/SSE trên VPS sau khi có IP. Không coi validate tĩnh là đã triển khai thành công.
- Local được kiểm tra read-only: MySQL 26.10.0, Flyway V21, một admin hoạt động, InnoDB và collation tương thích; không xuất/mang credential lên source. Không tạo DB, đổi dữ liệu hoặc dừng ứng dụng local trong phiên chuẩn bị.

Tài liệu tham chiếu chính thức: [MySQL Docker image và các tag](https://hub.docker.com/_/mysql), [Caddy Automatic HTTPS](https://caddyserver.com/docs/automatic-https), [Caddy reverse_proxy/SSE](https://caddyserver.com/docs/caddyfile/directives/reverse_proxy), [Compose interpolation/.env](https://docs.docker.com/compose/how-tos/environment-variables/variable-interpolation/), [Docker Ubuntu và lưu ý firewall](https://docs.docker.com/engine/install/ubuntu/).
