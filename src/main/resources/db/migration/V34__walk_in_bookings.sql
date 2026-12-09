-- Chủ sân tự ghi đơn cho khách đặt ngoài app (gọi điện, đến trực tiếp) để doanh thu tháng đủ cả khách ngoài.
-- Đơn của khách ngoài gắn tài khoản chủ sân làm người đặt, tên và số điện thoại khách lưu riêng.
ALTER TABLE bookings ADD COLUMN source VARCHAR(20) NOT NULL DEFAULT 'ONLINE';
ALTER TABLE bookings ADD COLUMN walk_in_name VARCHAR(100);
ALTER TABLE bookings ADD COLUMN walk_in_phone VARCHAR(20);
ALTER TABLE bookings ADD COLUMN walk_in_note VARCHAR(200);
ALTER TABLE bookings ADD CONSTRAINT ck_booking_source CHECK (source IN ('ONLINE', 'WALK_IN'));
