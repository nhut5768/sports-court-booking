# Cộng đồng Sân Nhà

Nơi khách và chủ sân chia sẻ kinh nghiệm sau mỗi trận: bài viết có tiêu đề, phần giới thiệu và tối đa 4 ảnh hoặc 1 video ngắn. Người khác thích, bình luận và chia sẻ bài ra Zalo, Facebook. Mỗi bài gắn với sân đều có nút dẫn về đặt sân.

Vòng lặp: **chơi → đăng bài → thích, bình luận, chia sẻ → người mới thấy → đặt sân → chơi**.

## Luồng sử dụng

1. **Đăng bài** (`/community/new`):
   - Ai có tài khoản cũng đăng được, không cần chơi xong trận. Cụ thể: khách đang hoạt động (tài khoản bắt buộc xác thực email thì phải xác thực xong), hoặc chủ sân đã được duyệt hồ sơ. Quản trị viên không đăng bài.
   - Tiêu đề tối đa 100 ký tự, giới thiệu tối đa 1.000 ký tự, chọn môn.
   - Tệp: tối đa 4 ảnh JPEG/PNG/WEBP (mỗi ảnh 10 MB), **hoặc** 1 video MP4/MOV/WEBM tối đa 20 MB. Trình duyệt báo trước nếu video dài hơn 30 giây.
   - Có 4 mẫu gợi ý: Pha bóng đẹp, Mẹo cho người mới, Review sân, Tìm đồng đội.
   - Khách có thể gắn một **trận đã chơi xong của chính mình**. Bài khi đó mang nhãn **"Đã chơi tại {sân} · {ngày}"**, và môn lấy theo sân. Trang đơn đã hoàn tất có nút **Chia sẻ lên Cộng đồng** điền sẵn trận đó.
   - Chủ sân gắn được sân của mình, bài có nhãn **Chủ sân**.
   - Tối đa 5 bài mỗi tài khoản trong 24 giờ.
2. **Bảng tin** (`/community`): công khai, ai cũng xem được.
   - Hai tab: **Mới nhất** và **Nổi bật tuần** (nhiều lượt thích trong 7 ngày). Lọc được theo môn.
   - Đầu tab Mới nhất có khung "Nổi bật tuần này" gồm 3 bài.
   - Video tự phát không tiếng khi lướt tới.
   - Người đã đăng nhập thấy thêm khung "Hoạt động trên bài của bạn".
3. **Trang bài** (`/community/{id}`): công khai, có ảnh xem trước khi dán link lên Zalo, Facebook.
4. **Thích:** bấm tim để thích, bấm lại để bỏ, không tải lại trang. Người đăng được báo ở lượt thích đầu tiên và các mốc 10, 50, 100, 500.
5. **Bình luận:** tối đa 500 ký tự, trả lời được một cấp. Trả lời một câu trả lời thì vẫn xếp dưới bình luận gốc.
   - Người đăng bài được báo khi có bình luận mới. Người được trả lời cũng được báo.
   - Người viết bình luận, người đăng bài và quản trị viên xóa được bình luận, kèm các câu trả lời của nó.
   - Mỗi tài khoản tối đa 30 bình luận mỗi giờ.
6. **Chia sẻ:** nút Chia sẻ mở bảng chia sẻ của điện thoại; máy không hỗ trợ thì chép link. Trang bài có thêm link chia sẻ nhanh Facebook, Zalo và nút Chép link.
7. **Báo cáo và kiểm duyệt:**
   - Mỗi người báo cáo một bài hoặc bình luận một lần, và không báo cáo nội dung của chính mình.
   - Từ **3 báo cáo** trở lên, nội dung tự ẩn. Bài ẩn chỉ người đăng và quản trị viên mở được.
   - Quản trị viên xem ở **Kiểm duyệt cộng đồng** (`/admin/community`): ẩn, hoặc cho hiện lại (xóa các báo cáo cũ).
8. **Xóa:** người đăng hoặc quản trị viên xóa bài. Ảnh, video, lượt thích, bình luận và báo cáo bị xóa theo. Tệp được đưa vào hàng dọn tệp `account_file_cleanup`.

## Dữ liệu

Migration `V36__community.sql` tạo các bảng sau:

| Bảng | Nội dung |
|---|---|
| `community_posts` | Bài viết; trạng thái `VISIBLE` hoặc `HIDDEN` |
| `community_post_media` | Ảnh, video của bài |
| `community_post_likes` | Lượt thích, mỗi người một lần mỗi bài |
| `community_comments` | Bình luận; `parent_id` là bình luận gốc khi đây là câu trả lời |
| `community_reports` | Báo cáo bài hoặc bình luận |

- Xóa bài sẽ xóa dây chuyền mọi bảng con. Xóa bình luận sẽ xóa các câu trả lời và báo cáo của nó.
- `CommunitySchema.java` khai báo cùng cấu trúc để Hibernate kiểm tra trên MySQL và tạo bảng giống hệt khi chạy H2.

## Lưu tệp

- Tệp lưu theo khóa `posts/{id bài}/{uuid}.{đuôi}`, cùng cơ chế với ảnh sân: thư mục `app.upload-dir`, và bản gốc trong `stored_uploads` khi `app.storage.mode=database`.
- Loại tệp xác định bằng chữ ký đầu tệp, không tin tên hay kiểu tệp do trình duyệt gửi.
- Video phát tại `/media/posts/{id}/{tệp}` có hỗ trợ tua (HTTP Range).
- Giới hạn mỗi tệp của Spring là 21 MB (`spring.servlet.multipart.max-file-size`) để video 20 MB đi qua. Ảnh vẫn bị chặn ở 10 MB trong mã.
- Video làm cơ sở dữ liệu và bản sao lưu lớn lên nhanh hơn ảnh. Cần theo dõi dung lượng sau khi mở chức năng.

## Xóa tài khoản

Xóa vĩnh viễn một tài khoản (`AccountPurgeService`) sẽ xóa:
- bài của tài khoản cùng ảnh, video;
- bình luận của tài khoản, mọi bình luận trên bài của tài khoản và các câu trả lời cho bình luận của tài khoản;
- lượt thích và báo cáo của tài khoản.

Bài của người khác có gắn sân hoặc đơn của tài khoản bị xóa vẫn còn, chỉ mất liên kết tới sân hoặc đơn đó.

## Kiểm thử

`CommunityIntegrationTest` (8 ca) kiểm tra:
- đăng bài kèm ảnh và nhãn "Đã chơi tại";
- chỉ gắn được trận hoặc sân của chính mình;
- quy tắc ảnh và video, kể cả tua video;
- thích và thông báo;
- bình luận và trả lời một cấp;
- 3 báo cáo thì tự ẩn, và quản trị viên cho hiện lại;
- quyền đăng, xóa và giới hạn số bài;
- dữ liệu cộng đồng bị xóa khi xóa tài khoản.
