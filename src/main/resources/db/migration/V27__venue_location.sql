-- Optional map pin for each venue (WGS84, as used by Google Maps). Existing venues keep NULL and fall back to their address.
ALTER TABLE venues ADD COLUMN latitude DECIMAL(9,6) NULL;
ALTER TABLE venues ADD COLUMN longitude DECIMAL(9,6) NULL;
