CREATE TABLE assistant_booking_quotes (
 id VARCHAR(36) NOT NULL PRIMARY KEY,
 customer_id BIGINT NOT NULL,
 court_id BIGINT NOT NULL,
 snapshot VARCHAR(4000) NOT NULL,
 expires_at DATETIME(6) NOT NULL,
 state VARCHAR(16) NOT NULL,
 booking_id BIGINT NULL,
 replacement_id VARCHAR(36) NULL,
 INDEX idx_assistant_quote_customer (customer_id),
 INDEX idx_assistant_quote_court (court_id),
 INDEX idx_assistant_quote_expiry (expires_at)
) ENGINE=InnoDB;
