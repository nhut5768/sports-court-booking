-- Thanh toán tự động qua SePay: mỗi chủ sân (và Sân Nhà cho phí duy trì) có một khóa webhook; SePay gửi biến động
-- tài khoản, hệ thống tìm mã trong nội dung chuyển khoản để tự xác nhận tiền đặt sân, tiền kèo, phí và hoàn tiền.
CREATE TABLE payment_hooks (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  scope_key VARCHAR(30) NOT NULL,
  owner_id BIGINT NULL,
  key_hash CHAR(64) NOT NULL,
  key_hint VARCHAR(8) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  last_event_at TIMESTAMP(6) NULL,
  CONSTRAINT uq_payment_hook_scope UNIQUE (scope_key),
  CONSTRAINT uq_payment_hook_key UNIQUE (key_hash)
);
CREATE TABLE payment_transactions (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  dedup_key VARCHAR(80) NOT NULL,
  scope_key VARCHAR(30) NOT NULL,
  provider_tx_id VARCHAR(40) NOT NULL,
  direction VARCHAR(3) NOT NULL,
  amount DECIMAL(18,0) NOT NULL,
  gateway VARCHAR(50) NULL,
  account_number VARCHAR(40) NULL,
  content VARCHAR(500) NULL,
  reference_code VARCHAR(100) NULL,
  transaction_date VARCHAR(30) NULL,
  outcome VARCHAR(20) NOT NULL,
  target VARCHAR(60) NULL,
  detail VARCHAR(300) NULL,
  received_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT uq_payment_tx UNIQUE (dedup_key),
  CONSTRAINT ck_payment_tx_direction CHECK (direction IN ('IN', 'OUT')),
  CONSTRAINT ck_payment_tx_outcome CHECK (outcome IN ('MATCHED', 'UNMATCHED', 'IGNORED'))
);
CREATE INDEX ix_payment_tx_scope ON payment_transactions (scope_key, id);
