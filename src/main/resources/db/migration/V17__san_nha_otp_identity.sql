-- Google email_verified is an identity claim, not proof of a San Nha OTP.
-- Do not backfill from email_verified: earlier versions also set it for Google logins.
ALTER TABLE accounts ADD COLUMN otp_verified_email VARCHAR(190) NULL;
