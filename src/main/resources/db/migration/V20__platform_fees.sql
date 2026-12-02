ALTER TABLE accounts ADD COLUMN opening_fee_status VARCHAR(24) NOT NULL DEFAULT 'EXEMPT_LEGACY';
CREATE TABLE fee_settings (
 id BIGINT NOT NULL PRIMARY KEY,
 opening_amount DECIMAL(18,0) NOT NULL DEFAULT 0,
 commission_rate DECIMAL(5,2) NOT NULL DEFAULT 5.00,
 bank_code VARCHAR(20) NULL,bank_account_no VARCHAR(30) NULL,bank_account_name VARCHAR(100) NULL
) ENGINE=InnoDB;
INSERT INTO fee_settings(id,opening_amount,commission_rate) VALUES(1,0,5.00);
CREATE TABLE fee_charges (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,owner_id BIGINT NOT NULL,
 kind VARCHAR(20) NOT NULL,period_key VARCHAR(20) NOT NULL,month_key VARCHAR(7) NOT NULL,
 amount DECIMAL(18,0) NOT NULL,revenue DECIMAL(18,0) NOT NULL,rate DECIMAL(5,2) NOT NULL,booking_count INTEGER NOT NULL,
 status VARCHAR(20) NOT NULL,created_at TIMESTAMP(6) NOT NULL,reported_at TIMESTAMP(6) NULL,
 confirmed_at TIMESTAMP(6) NULL,confirmed_by BIGINT NULL,
 bank_code VARCHAR(20) NULL,bank_account_no VARCHAR(30) NULL,bank_account_name VARCHAR(100) NULL,
 CONSTRAINT uq_fee_period UNIQUE(owner_id,kind,period_key),
 CONSTRAINT fk_fee_owner FOREIGN KEY(owner_id) REFERENCES accounts(id),
 CONSTRAINT fk_fee_confirmed_by FOREIGN KEY(confirmed_by) REFERENCES accounts(id)
) ENGINE=InnoDB;
CREATE INDEX idx_fee_dashboard ON fee_charges(month_key,status,kind,owner_id);
CREATE TABLE fee_charge_items (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,charge_id BIGINT NOT NULL,booking_id BIGINT NOT NULL,
 court_id BIGINT NOT NULL,play_date DATE NOT NULL,amount DECIMAL(18,0) NOT NULL,
 CONSTRAINT uq_fee_booking UNIQUE(booking_id),
 CONSTRAINT fk_fee_item_charge FOREIGN KEY(charge_id) REFERENCES fee_charges(id)
) ENGINE=InnoDB;
CREATE TABLE fee_events (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,charge_id BIGINT NOT NULL,actor_id BIGINT NOT NULL,
 action VARCHAR(20) NOT NULL,created_at TIMESTAMP(6) NOT NULL,
 CONSTRAINT uq_fee_event UNIQUE(charge_id,action),
 CONSTRAINT fk_fee_event_charge FOREIGN KEY(charge_id) REFERENCES fee_charges(id),
 CONSTRAINT fk_fee_event_actor FOREIGN KEY(actor_id) REFERENCES accounts(id)
) ENGINE=InnoDB;
