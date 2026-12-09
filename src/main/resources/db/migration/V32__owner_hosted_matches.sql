-- Kèo giao lưu do chủ sân mở trên sân của mình (khách không tự mở kèo nữa).
-- Kèo tự mang sân, ngày, khung giờ và tổng tiền sân; người chơi trả phần chia đều trước khi vào kèo.
-- Các giờ của kèo được giữ bằng blocked_slots.match_id để khách khác không đặt trùng.
-- Kèo cũ do khách mở vẫn gắn với đơn (booking_id) và được điền sân/giờ/tổng tiền từ nhóm đơn.
ALTER TABLE play_matches MODIFY COLUMN booking_id BIGINT NULL;
ALTER TABLE play_matches ADD COLUMN court_id BIGINT NULL;
ALTER TABLE play_matches ADD COLUMN play_date DATE NULL;
ALTER TABLE play_matches ADD COLUMN start_hour INT NULL;
ALTER TABLE play_matches ADD COLUMN end_hour INT NULL;
ALTER TABLE play_matches ADD COLUMN total_amount DECIMAL(12,0) NULL;

UPDATE play_matches SET
  court_id=(SELECT b.court_id FROM bookings b WHERE b.id=play_matches.booking_id),
  play_date=(SELECT b.play_date FROM bookings b WHERE b.id=play_matches.booking_id),
  start_hour=(SELECT b.start_hour FROM bookings b WHERE b.id=play_matches.booking_id);
UPDATE play_matches SET
  end_hour=(SELECT MAX(g.start_hour)+1 FROM bookings b JOIN bookings g ON g.id=b.id OR g.group_key=b.group_key WHERE b.id=play_matches.booking_id),
  total_amount=(SELECT SUM(g.amount) FROM bookings b JOIN bookings g ON g.id=b.id OR g.group_key=b.group_key WHERE b.id=play_matches.booking_id);

ALTER TABLE play_matches MODIFY COLUMN court_id BIGINT NOT NULL;
ALTER TABLE play_matches MODIFY COLUMN play_date DATE NOT NULL;
ALTER TABLE play_matches MODIFY COLUMN start_hour INT NOT NULL;
ALTER TABLE play_matches MODIFY COLUMN end_hour INT NOT NULL;
ALTER TABLE play_matches MODIFY COLUMN total_amount DECIMAL(12,0) NOT NULL;
ALTER TABLE play_matches ADD CONSTRAINT fk_play_match_court FOREIGN KEY (court_id) REFERENCES courts(id);
ALTER TABLE play_matches ADD CONSTRAINT ck_play_match_hours CHECK (start_hour >= 0 AND end_hour > start_hour AND end_hour <= 24);
CREATE INDEX idx_play_match_when ON play_matches(status, play_date, start_hour);

-- Giờ sân đang giữ cho kèo của chủ sân; đóng kèo thì trả lại.
ALTER TABLE blocked_slots ADD COLUMN match_id BIGINT NULL;
ALTER TABLE blocked_slots ADD CONSTRAINT fk_blocked_slot_match FOREIGN KEY (match_id) REFERENCES play_matches(id);

-- Hoàn tiền cho người chơi giống đơn đặt sân: 90% khi rời kèo từ 3 tiếng trước giờ chơi, toàn bộ khi kèo bị đóng.
-- Người chơi nhập tài khoản nhận; chủ kèo chuyển trong 48 giờ rồi báo đã hoàn (refunded_at) hoặc chưa nhận được tiền.
ALTER TABLE play_match_members ADD COLUMN refund_amount DECIMAL(12,0) NULL;
ALTER TABLE play_match_members ADD COLUMN refund_status VARCHAR(20) NULL;
ALTER TABLE play_match_members ADD COLUMN refund_bank_code VARCHAR(20) NULL;
ALTER TABLE play_match_members ADD COLUMN refund_account_no VARCHAR(30) NULL;
ALTER TABLE play_match_members ADD COLUMN refund_account_name VARCHAR(100) NULL;
ALTER TABLE play_match_members ADD COLUMN refund_requested_at DATETIME(6) NULL;
ALTER TABLE play_match_members ADD COLUMN refund_due_at DATETIME(6) NULL;
CREATE INDEX idx_play_member_refund ON play_match_members(refund_status, refund_due_at);
