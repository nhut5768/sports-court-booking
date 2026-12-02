-- No backfill: neither an existing account nor approval constitutes consent.
ALTER TABLE accounts ADD COLUMN owner_terms_version VARCHAR(40) NULL;
ALTER TABLE accounts ADD COLUMN owner_terms_accepted_at TIMESTAMP(6) NULL;
