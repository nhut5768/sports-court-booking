-- Phí duy trì tài khoản chủ sân theo tháng thay cho phí mở tài khoản và chiết khấu doanh thu.
-- Cột opening_amount, commission_rate và các khoản OPENING/MONTHLY cũ được giữ để tra cứu lịch sử.
ALTER TABLE fee_settings ADD COLUMN monthly_amount DECIMAL(18,0) NOT NULL DEFAULT 0;
ALTER TABLE fee_settings ADD COLUMN due_day INTEGER NOT NULL DEFAULT 10;
ALTER TABLE fee_charges ADD COLUMN due_at TIMESTAMP(6) NULL;
CREATE INDEX idx_fee_overdue ON fee_charges(kind,status,due_at);
