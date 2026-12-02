-- MySQL local: persistent application data, not demo/H2.
-- Run using an account with CREATE permission for sports_court_booking.
-- Safe to repeat: existing tables and rows are preserved.
CREATE DATABASE IF NOT EXISTS sports_court_booking
  CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE sports_court_booking;
SET NAMES utf8mb4;
SET time_zone = '+07:00';

-- Start the application with the mysql profile after this script.
-- Flyway applies V1__init.sql through the latest migration (currently V15).
-- Do not SOURCE the migrations manually: Flyway maintains their checksums/history.
-- No demo accounts, courts, bookings or messages are inserted by this script.
SELECT DATABASE() AS database_name, @@character_set_database AS character_set,
       @@collation_database AS collation_name;
