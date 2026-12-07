-- Kèo giao lưu: khách có đơn đặt sân (đã cọc/đã xác nhận) mở kèo tìm thêm người chơi cùng.
-- Mỗi đơn (hoặc nhóm giờ liền nhau, neo vào giờ đầu) có tối đa một kèo. Sân Nhà không giữ tiền chia.
CREATE TABLE play_matches (
  id BIGINT NOT NULL AUTO_INCREMENT,
  booking_id BIGINT NOT NULL,
  host_id BIGINT NOT NULL,
  level VARCHAR(20) NOT NULL,
  slots_needed INT NOT NULL,
  accepted_count INT NOT NULL DEFAULT 0,
  cost_per_person DECIMAL(12,0) NOT NULL,
  note VARCHAR(500) NULL,
  -- Optional account of the host: when set and cost > 0, a player pays their share before the seat is final.
  bank_code VARCHAR(20) NULL,
  bank_account_no VARCHAR(19) NULL,
  bank_account_name VARCHAR(100) NULL,
  status VARCHAR(20) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_play_match_booking (booking_id),
  KEY idx_play_match_open (status, created_at),
  KEY idx_play_match_host (host_id, created_at),
  CONSTRAINT fk_play_match_booking FOREIGN KEY (booking_id) REFERENCES bookings(id),
  CONSTRAINT fk_play_match_host FOREIGN KEY (host_id) REFERENCES accounts(id),
  CONSTRAINT ck_play_match_slots CHECK (slots_needed BETWEEN 1 AND 20 AND accepted_count BETWEEN 0 AND slots_needed),
  CONSTRAINT ck_play_match_cost CHECK (cost_per_person >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE play_match_members (
  id BIGINT NOT NULL AUTO_INCREMENT,
  match_id BIGINT NOT NULL,
  account_id BIGINT NOT NULL,
  status VARCHAR(20) NOT NULL,
  message VARCHAR(300) NULL,
  created_at DATETIME(6) NOT NULL,
  decided_at DATETIME(6) NULL,
  -- Prepaid share: seat held until payment_due_at; reported by the player, confirmed by the host.
  payment_due_at DATETIME(6) NULL,
  payment_reported_at DATETIME(6) NULL,
  paid_at DATETIME(6) NULL,
  refunded_at DATETIME(6) NULL,
  forfeited BOOLEAN NOT NULL DEFAULT FALSE,
  PRIMARY KEY (id),
  UNIQUE KEY uk_play_match_member (match_id, account_id),
  KEY idx_play_member_account (account_id, created_at),
  KEY idx_play_member_payment_due (status, payment_due_at),
  CONSTRAINT fk_play_member_match FOREIGN KEY (match_id) REFERENCES play_matches(id),
  CONSTRAINT fk_play_member_account FOREIGN KEY (account_id) REFERENCES accounts(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE play_match_messages (
  id BIGINT NOT NULL AUTO_INCREMENT,
  match_id BIGINT NOT NULL,
  sender_id BIGINT NOT NULL,
  content VARCHAR(1000) NOT NULL,
  sent_at DATETIME(6) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_play_message_history (match_id, id),
  CONSTRAINT fk_play_message_match FOREIGN KEY (match_id) REFERENCES play_matches(id),
  CONSTRAINT fk_play_message_sender FOREIGN KEY (sender_id) REFERENCES accounts(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Thông báo về kèo không gắn đơn của người nhận: dẫn thẳng tới trang kèo.
ALTER TABLE notifications ADD COLUMN link VARCHAR(120) NULL;
