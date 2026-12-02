-- San Nha / MySQL local. Run as a database administrator.
-- Fresh installation only creates the database. Flyway creates application tables.
-- Safe to repeat: no existing database/table/row is removed or replaced.
CREATE DATABASE IF NOT EXISTS sports_court_booking
  CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

-- Create the application login in MySQL Workbench:
-- Administration > Users and Privileges > Add Account
-- Login Name: court_app; Limit to Hosts Matching: localhost
-- Choose a unique password in the password fields; no password belongs in this file.
-- If court_app already exists, keep its existing password.
-- After creating the login, select and execute the following grant as administrator:
-- GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES, TRIGGER
--   ON sports_court_booking.* TO 'court_app'@'localhost';
-- DML is used by the application; DDL is required for local Flyway migrations.
-- These are schema-level privileges, not global privileges; no GRANT OPTION is needed.
-- No user, default password, business tables or sample rows are created here.
SELECT SCHEMA_NAME, DEFAULT_CHARACTER_SET_NAME, DEFAULT_COLLATION_NAME
FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = 'sports_court_booking';
