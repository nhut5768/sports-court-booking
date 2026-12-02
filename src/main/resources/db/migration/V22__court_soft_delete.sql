-- Preserve every court ID and all existing booking/payment/review references.
ALTER TABLE courts ADD COLUMN deleted_at DATETIME NULL;
ALTER TABLE courts ADD COLUMN deleted_by BIGINT NULL;
CREATE INDEX idx_court_owner_deleted ON courts(owner_id,deleted_at);
