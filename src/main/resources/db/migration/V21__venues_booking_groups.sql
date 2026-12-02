-- Existing Court IDs remain the default child; every historical FK stays unchanged.
CREATE TABLE venues (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 owner_id BIGINT NOT NULL,
 name VARCHAR(100) NOT NULL,
 address VARCHAR(250) NOT NULL,
 area VARCHAR(100) NOT NULL,
 description VARCHAR(2000) NULL,
 CONSTRAINT fk_venue_owner FOREIGN KEY(owner_id) REFERENCES accounts(id)
) ENGINE=InnoDB;
INSERT INTO venues(id,owner_id,name,address,area,description)
 SELECT id,owner_id,name,address,area,description FROM courts;
ALTER TABLE courts ADD COLUMN venue_id BIGINT NULL;
UPDATE courts SET venue_id=id;
ALTER TABLE courts ADD CONSTRAINT fk_court_venue FOREIGN KEY(venue_id) REFERENCES venues(id);
CREATE INDEX idx_court_venue ON courts(venue_id);
ALTER TABLE bookings ADD COLUMN group_key VARCHAR(36) NULL;
ALTER TABLE bookings ADD COLUMN request_key VARCHAR(100) NULL;
CREATE UNIQUE INDEX uk_booking_request ON bookings(request_key);
CREATE INDEX idx_booking_group ON bookings(group_key);
-- Only unreported holds change; reported and confirmed deposits are untouched.
UPDATE bookings SET hold_until=TIMESTAMPADD(MINUTE,10,created_at)
 WHERE status='PENDING_DEPOSIT' AND deposit_sent_at IS NULL;
