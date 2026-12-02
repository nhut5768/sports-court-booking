ALTER TABLE accounts ADD COLUMN deleted_at DATETIME(6) NULL;
ALTER TABLE accounts ADD COLUMN deleted_by BIGINT NULL;
ALTER TABLE accounts ADD COLUMN deletion_reason VARCHAR(250) NULL;
CREATE INDEX idx_accounts_deleted_at ON accounts(deleted_at);
