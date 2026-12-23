-- Dịch vụ chụp hình / quay video highlight trong kèo giao lưu (xem docs/KEO_GIAO_LUU.md).
-- Chủ sân bật khi mở kèo: media_fee là phí cố định lúc mở kèo (null = kèo không có dịch vụ).
-- Khách tích khi vào kèo: media_service = true thì số tiền phải chuyển cộng thêm media_fee (một lần cho cả nhóm).
ALTER TABLE play_matches ADD COLUMN media_fee DECIMAL(12,0) NULL;
ALTER TABLE play_matches ADD CONSTRAINT ck_play_match_media_fee CHECK (media_fee IS NULL OR media_fee >= 0);
ALTER TABLE play_match_members ADD COLUMN media_service BOOLEAN NOT NULL DEFAULT FALSE;
-- Giao video/ảnh: chủ sân dán link (Drive, YouTube...) sau buổi chơi; quá hạn chưa gửi thì khách yêu cầu hoàn phí dịch vụ
-- qua luồng hoàn tiền sẵn có của kèo (refund_amount = phí dịch vụ, refund_status...).
ALTER TABLE play_match_members ADD COLUMN media_link VARCHAR(500) NULL;
ALTER TABLE play_match_members ADD COLUMN media_sent_at DATETIME(6) NULL;
