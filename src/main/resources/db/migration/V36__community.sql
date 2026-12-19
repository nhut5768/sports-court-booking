-- Cộng đồng Sân Nhà: khách và chủ sân đăng bài (tiêu đề, giới thiệu, tối đa 4 ảnh hoặc 1 video ngắn),
-- thích, bình luận (trả lời một cấp), chia sẻ ra ngoài và báo cáo nội dung xấu.
-- Bài gắn với một đơn đã chơi xong của chính người đăng thì mang nhãn "Đã chơi tại ..." (played_booking_id).
-- Bị báo cáo từ 3 người trở lên thì bài/bình luận tự ẩn (status HIDDEN) chờ quản trị viên xem.
CREATE TABLE community_posts (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  author_id BIGINT NOT NULL,
  title VARCHAR(100) NOT NULL,
  body VARCHAR(1000) NOT NULL,
  sport VARCHAR(40) NOT NULL,
  court_id BIGINT NULL,
  played_booking_id BIGINT NULL,
  status VARCHAR(10) NOT NULL,
  hidden_reason VARCHAR(20) NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_community_post_author FOREIGN KEY (author_id) REFERENCES accounts(id),
  CONSTRAINT fk_community_post_court FOREIGN KEY (court_id) REFERENCES courts(id),
  CONSTRAINT fk_community_post_booking FOREIGN KEY (played_booking_id) REFERENCES bookings(id),
  CONSTRAINT ck_community_post_status CHECK (status IN ('VISIBLE', 'HIDDEN'))
);
CREATE INDEX ix_community_post_feed ON community_posts (status, sport, id);
CREATE INDEX ix_community_post_author ON community_posts (author_id, created_at);

CREATE TABLE community_post_media (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  post_id BIGINT NOT NULL,
  stored_name VARCHAR(80) NOT NULL,
  content_type VARCHAR(40) NOT NULL,
  video BOOLEAN NOT NULL,
  sort_order INT NOT NULL,
  CONSTRAINT fk_community_media_post FOREIGN KEY (post_id) REFERENCES community_posts(id) ON DELETE CASCADE,
  CONSTRAINT uq_community_media_name UNIQUE (stored_name)
);
CREATE INDEX ix_community_media_post ON community_post_media (post_id, sort_order);

CREATE TABLE community_post_likes (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  post_id BIGINT NOT NULL,
  account_id BIGINT NOT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_community_like_post FOREIGN KEY (post_id) REFERENCES community_posts(id) ON DELETE CASCADE,
  CONSTRAINT fk_community_like_account FOREIGN KEY (account_id) REFERENCES accounts(id),
  CONSTRAINT uq_community_like UNIQUE (post_id, account_id)
);
CREATE INDEX ix_community_like_recent ON community_post_likes (created_at, post_id);

CREATE TABLE community_comments (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  post_id BIGINT NOT NULL,
  parent_id BIGINT NULL,
  author_id BIGINT NOT NULL,
  body VARCHAR(500) NOT NULL,
  status VARCHAR(10) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_community_comment_post FOREIGN KEY (post_id) REFERENCES community_posts(id) ON DELETE CASCADE,
  CONSTRAINT fk_community_comment_parent FOREIGN KEY (parent_id) REFERENCES community_comments(id) ON DELETE CASCADE,
  CONSTRAINT fk_community_comment_author FOREIGN KEY (author_id) REFERENCES accounts(id),
  CONSTRAINT ck_community_comment_status CHECK (status IN ('VISIBLE', 'HIDDEN'))
);
CREATE INDEX ix_community_comment_post ON community_comments (post_id, id);
CREATE INDEX ix_community_comment_author ON community_comments (author_id, created_at);

CREATE TABLE community_reports (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  post_id BIGINT NULL,
  comment_id BIGINT NULL,
  reporter_id BIGINT NOT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_community_report_post FOREIGN KEY (post_id) REFERENCES community_posts(id) ON DELETE CASCADE,
  CONSTRAINT fk_community_report_comment FOREIGN KEY (comment_id) REFERENCES community_comments(id) ON DELETE CASCADE,
  CONSTRAINT fk_community_report_reporter FOREIGN KEY (reporter_id) REFERENCES accounts(id),
  CONSTRAINT uq_community_report_post UNIQUE (post_id, reporter_id),
  CONSTRAINT uq_community_report_comment UNIQUE (comment_id, reporter_id)
);
-- Mỗi báo cáo trỏ tới đúng một bài hoặc một bình luận (CommunityService ghi như vậy). MySQL không cho đặt CHECK
-- trên cột có khóa ngoại ON DELETE CASCADE, nên quy tắc này nằm trong mã.
