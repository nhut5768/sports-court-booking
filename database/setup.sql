-- Run as a MySQL administrator. Replace CHANGE_ME with your own password.
CREATE DATABASE IF NOT EXISTS sports_court_booking CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'court_app'@'localhost' IDENTIFIED BY 'CHANGE_ME';
GRANT ALL PRIVILEGES ON sports_court_booking.* TO 'court_app'@'localhost';
-- Set DB_USERNAME=court_app and DB_PASSWORD to the same password before starting.
