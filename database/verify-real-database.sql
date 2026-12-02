-- Read-only checks. Run after starting the application with profile mysql.
USE sports_court_booking;
SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;
SELECT 'accounts' AS table_name, COUNT(*) AS row_count FROM accounts
UNION ALL SELECT 'courts', COUNT(*) FROM courts
UNION ALL SELECT 'bookings', COUNT(*) FROM bookings
UNION ALL SELECT 'court_conversations', COUNT(*) FROM court_conversations
UNION ALL SELECT 'court_chat_messages', COUNT(*) FROM court_chat_messages;
SELECT role, COUNT(*) AS account_count FROM accounts GROUP BY role;
SELECT table_name, engine FROM information_schema.tables
WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE' ORDER BY table_name;
