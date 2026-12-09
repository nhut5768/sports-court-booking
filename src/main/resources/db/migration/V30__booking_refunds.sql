-- Thanh toán 100% tiền sân: khi đơn đã trả tiền bị hủy, ghi nhận yêu cầu hoàn tiền.
-- Khách hủy trước giờ chơi từ 3 tiếng trở lên được hoàn 90%; chủ sân hủy thì hoàn 100%.
-- Chủ sân chuyển khoản hoàn lại cho khách trong vòng 48 giờ kể từ khi có tài khoản nhận.
ALTER TABLE bookings ADD COLUMN refund_amount DECIMAL(12,0) NULL;
ALTER TABLE bookings ADD COLUMN refund_status VARCHAR(20) NULL;
ALTER TABLE bookings ADD COLUMN refund_bank_code VARCHAR(20) NULL;
ALTER TABLE bookings ADD COLUMN refund_account_no VARCHAR(30) NULL;
ALTER TABLE bookings ADD COLUMN refund_account_name VARCHAR(100) NULL;
ALTER TABLE bookings ADD COLUMN refund_requested_at DATETIME(6) NULL;
ALTER TABLE bookings ADD COLUMN refund_due_at DATETIME(6) NULL;
ALTER TABLE bookings ADD COLUMN refund_done_at DATETIME(6) NULL;
CREATE INDEX idx_booking_refund ON bookings(refund_status, refund_due_at);
