ALTER TABLE accounts ADD COLUMN owner_approval_required BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE accounts ADD COLUMN owner_approval_status VARCHAR(20) NOT NULL DEFAULT 'APPROVED';
ALTER TABLE accounts ADD COLUMN owner_reviewed_by BIGINT NULL;
ALTER TABLE accounts ADD COLUMN owner_reviewed_at TIMESTAMP(6) NULL;
ALTER TABLE accounts ADD COLUMN owner_review_reason VARCHAR(250) NULL;
CREATE INDEX idx_owner_approval ON accounts(role,owner_approval_status,email_verified,created_at);
