-- Ghép đội và tìm đối thủ, tự lấp sân bị hủy, độ uy tín người chơi (xem docs/GHEP_DOI.md).

-- Chủ sân đánh dấu khách không đến: đơn vẫn hoàn tất (tiền đã trả), nhưng trừ điểm uy tín của khách.
ALTER TABLE bookings ADD COLUMN no_show BOOLEAN NOT NULL DEFAULT FALSE;

-- "Báo tôi khi trống": khách chờ một khung giờ đã có người đặt.
CREATE TABLE slot_watches (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  account_id BIGINT NOT NULL,
  court_id BIGINT NOT NULL,
  play_date DATE NOT NULL,
  start_hour INT NOT NULL,
  created_at DATETIME(6) NOT NULL,
  notified_at DATETIME(6) NULL,
  CONSTRAINT fk_slot_watch_account FOREIGN KEY (account_id) REFERENCES accounts (id),
  CONSTRAINT fk_slot_watch_court FOREIGN KEY (court_id) REFERENCES courts (id),
  CONSTRAINT uk_slot_watch UNIQUE (account_id, court_id, play_date, start_hour)
);
CREATE INDEX ix_slot_watch_slot ON slot_watches (court_id, play_date, start_hour);

-- Khung giờ vừa được trả lại do hủy đơn: hiện ở mục "Sân vừa trống". Chỉ là nhật ký: không có khóa ngoại
-- tới courts (đọc luôn join với courts, sân bị xóa thì dòng tự bị bỏ qua; xóa tài khoản chủ sân xóa luôn các dòng này).
CREATE TABLE freed_slots (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  court_id BIGINT NOT NULL,
  play_date DATE NOT NULL,
  start_hour INT NOT NULL,
  freed_at DATETIME(6) NOT NULL,
  notified INT NOT NULL
);
CREATE INDEX ix_freed_slot_time ON freed_slots (freed_at);

-- Hồ sơ người chơi: môn, trình độ, khu vực, buổi hay rảnh; nhận gợi ý ghép đội và báo sân trống.
CREATE TABLE player_profiles (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  account_id BIGINT NOT NULL,
  sports VARCHAR(200) NOT NULL,
  level VARCHAR(20) NOT NULL,
  area VARCHAR(60) NULL,
  times VARCHAR(60) NOT NULL,
  bio VARCHAR(300) NULL,
  open_to_match BOOLEAN NOT NULL,
  slot_alerts BOOLEAN NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_player_profile_account FOREIGN KEY (account_id) REFERENCES accounts (id),
  CONSTRAINT uk_player_profile_account UNIQUE (account_id)
);

-- Tin tìm đồng đội (TEAMMATES) hoặc tìm đội đối thủ (OPPONENT).
CREATE TABLE team_requests (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  author_id BIGINT NOT NULL,
  kind VARCHAR(10) NOT NULL,
  sport VARCHAR(40) NOT NULL,
  level VARCHAR(20) NOT NULL,
  area VARCHAR(60) NULL,
  play_date DATE NOT NULL,
  time_slot VARCHAR(20) NOT NULL,
  players INT NOT NULL,
  note VARCHAR(300) NULL,
  status VARCHAR(10) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_team_request_author FOREIGN KEY (author_id) REFERENCES accounts (id),
  CONSTRAINT ck_team_request_kind CHECK (kind IN ('TEAMMATES', 'OPPONENT')),
  CONSTRAINT ck_team_request_status CHECK (status IN ('OPEN', 'CLOSED'))
);
CREATE INDEX ix_team_request_open ON team_requests (status, sport, play_date);

-- Lời mời ghép: chủ tin mời người được gợi ý, hoặc người khác xin ghép vào tin.
CREATE TABLE team_invites (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  request_id BIGINT NOT NULL,
  from_id BIGINT NOT NULL,
  to_id BIGINT NOT NULL,
  status VARCHAR(10) NOT NULL,
  message VARCHAR(200) NULL,
  created_at DATETIME(6) NOT NULL,
  decided_at DATETIME(6) NULL,
  CONSTRAINT fk_team_invite_request FOREIGN KEY (request_id) REFERENCES team_requests (id) ON DELETE CASCADE,
  CONSTRAINT fk_team_invite_from FOREIGN KEY (from_id) REFERENCES accounts (id),
  CONSTRAINT fk_team_invite_to FOREIGN KEY (to_id) REFERENCES accounts (id),
  CONSTRAINT uk_team_invite UNIQUE (request_id, from_id, to_id),
  CONSTRAINT ck_team_invite_status CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED'))
);

-- Đánh giá nhau sau khi chơi cùng: qua kèo giao lưu hoặc qua lời mời ghép đã nhận.
CREATE TABLE player_ratings (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  rater_id BIGINT NOT NULL,
  rated_id BIGINT NOT NULL,
  match_id BIGINT NULL,
  invite_id BIGINT NULL,
  positive BOOLEAN NOT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_player_rating_rater FOREIGN KEY (rater_id) REFERENCES accounts (id),
  CONSTRAINT fk_player_rating_rated FOREIGN KEY (rated_id) REFERENCES accounts (id),
  CONSTRAINT fk_player_rating_match FOREIGN KEY (match_id) REFERENCES play_matches (id),
  CONSTRAINT fk_player_rating_invite FOREIGN KEY (invite_id) REFERENCES team_invites (id) ON DELETE CASCADE,
  CONSTRAINT uk_player_rating_match UNIQUE (match_id, rater_id, rated_id),
  CONSTRAINT uk_player_rating_invite UNIQUE (invite_id, rater_id, rated_id)
);
CREATE INDEX ix_player_rating_rated ON player_ratings (rated_id);
