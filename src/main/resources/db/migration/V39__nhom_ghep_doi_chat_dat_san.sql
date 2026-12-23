-- Nhóm ghép đội: chat nhóm và đặt sân chia tiền (xem docs/GHEP_DOI.md).
-- Thành viên nhóm = chủ tin và những người có lời mời đã đồng ý; chỉ họ đọc và gửi được tin nhắn.
CREATE TABLE team_messages (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  request_id BIGINT NOT NULL,
  sender_id BIGINT NOT NULL,
  content VARCHAR(1000) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_team_message_request FOREIGN KEY (request_id) REFERENCES team_requests(id) ON DELETE CASCADE,
  CONSTRAINT fk_team_message_sender FOREIGN KEY (sender_id) REFERENCES accounts(id) ON DELETE CASCADE
);
CREATE INDEX ix_team_message ON team_messages(request_id, id);

-- Đặt sân cho nhóm = kèo riêng của nhóm trên sân của chủ sân: không hiện công khai, chỉ thành viên vào được,
-- mỗi người chuyển phần chia đều cho chủ sân (SePay tự xác nhận hoặc chủ sân xác nhận tay như kèo của chủ sân).
-- team_request_id chỉ để dẫn về tin; private_group mới quyết định kèo riêng (tin bị xóa thì kèo vẫn riêng).
ALTER TABLE play_matches ADD COLUMN private_group BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE play_matches ADD COLUMN team_request_id BIGINT NULL;
ALTER TABLE play_matches ADD CONSTRAINT fk_play_match_team_request FOREIGN KEY (team_request_id) REFERENCES team_requests(id) ON DELETE SET NULL;
-- Người bấm đặt sân (trưởng nhóm): được chuyển thay phần còn thiếu và hủy đặt sân cho cả nhóm.
ALTER TABLE play_match_members ADD COLUMN organizer BOOLEAN NOT NULL DEFAULT FALSE;
-- Lúc đã báo trưởng nhóm rằng người này quá hạn chuyển tiền (để chỉ báo một lần).
ALTER TABLE play_match_members ADD COLUMN grace_notified_at DATETIME(6) NULL;
