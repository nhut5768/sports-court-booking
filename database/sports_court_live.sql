-- Clean operational schema; MySQL local only. No accounts/courts/bookings/messages copied.
-- Import ONLY into an empty sports_court_live database. Never use --force.
CREATE DATABASE IF NOT EXISTS sports_court_live CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE sports_court_live;

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `accounts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `email` varchar(190) COLLATE utf8mb4_unicode_ci NOT NULL,
  `phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `password` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `role` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `created_at` datetime NOT NULL,
  `bank_code` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `bank_account_no` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `bank_account_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `payment_qr` varchar(80) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `payment_qr_type` varchar(80) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `must_change_password` tinyint(1) NOT NULL DEFAULT '0',
  `google_sub` varchar(64) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `locked` tinyint(1) NOT NULL DEFAULT '0',
  `security_version` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_accounts_email` (`email`),
  UNIQUE KEY `uk_accounts_phone` (`phone`),
  UNIQUE KEY `uk_accounts_google` (`google_sub`),
  KEY `idx_accounts_role` (`role`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `admin_audit` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `actor_id` bigint NOT NULL,
  `target_id` bigint NOT NULL,
  `action` varchar(40) COLLATE utf8mb4_unicode_ci NOT NULL,
  `detail` varchar(250) COLLATE utf8mb4_unicode_ci NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `fk_admin_audit_actor` (`actor_id`),
  KEY `fk_admin_audit_target` (`target_id`),
  KEY `idx_admin_audit_created` (`created_at`,`id`),
  CONSTRAINT `fk_admin_audit_actor` FOREIGN KEY (`actor_id`) REFERENCES `accounts` (`id`),
  CONSTRAINT `fk_admin_audit_target` FOREIGN KEY (`target_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `admin_control` (
  `id` bigint NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `blocked_slots` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `court_id` bigint NOT NULL,
  `play_date` date NOT NULL,
  `start_hour` int NOT NULL,
  `slot_key` varchar(80) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_blocked_slots_key` (`slot_key`),
  KEY `idx_blocked_slots_court_date` (`court_id`,`play_date`),
  CONSTRAINT `fk_blocked_slots_court` FOREIGN KEY (`court_id`) REFERENCES `courts` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `bookings` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `court_id` bigint NOT NULL,
  `customer_id` bigint NOT NULL,
  `play_date` date NOT NULL,
  `start_hour` int NOT NULL,
  `amount` decimal(12,0) NOT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `active_slot_key` varchar(80) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `created_at` datetime NOT NULL,
  `deposit_amount` decimal(12,0) DEFAULT NULL,
  `committed_at` datetime DEFAULT NULL,
  `deposit_sent_at` datetime DEFAULT NULL,
  `deposit_confirmed_at` datetime DEFAULT NULL,
  `deposit_forfeited` tinyint(1) NOT NULL DEFAULT '0',
  `hold_until` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bookings_active_slot` (`active_slot_key`),
  KEY `idx_bookings_customer` (`customer_id`,`created_at`),
  KEY `idx_bookings_court_date` (`court_id`,`play_date`),
  KEY `idx_bookings_status_date` (`status`,`play_date`),
  CONSTRAINT `fk_bookings_court` FOREIGN KEY (`court_id`) REFERENCES `courts` (`id`),
  CONSTRAINT `fk_bookings_customer` FOREIGN KEY (`customer_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `court_chat_messages` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `conversation_id` bigint NOT NULL,
  `sender_id` bigint DEFAULT NULL,
  `client_id` varchar(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `content` varchar(1000) COLLATE utf8mb4_unicode_ci NOT NULL,
  `sent_at` datetime(6) NOT NULL,
  `message_kind` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'HUMAN',
  `ai_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'NONE',
  `ai_reply_to` bigint DEFAULT NULL,
  `ai_links` text COLLATE utf8mb4_unicode_ci,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chat_retry` (`conversation_id`,`sender_id`,`client_id`),
  UNIQUE KEY `uk_chat_ai_reply` (`ai_reply_to`),
  KEY `idx_chat_history` (`conversation_id`,`id`),
  KEY `fk_chat_message_sender` (`sender_id`),
  CONSTRAINT `fk_chat_message_conversation` FOREIGN KEY (`conversation_id`) REFERENCES `court_conversations` (`id`),
  CONSTRAINT `fk_chat_message_sender` FOREIGN KEY (`sender_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `court_conversations` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `court_id` bigint DEFAULT NULL,
  `customer_id` bigint NOT NULL,
  `owner_id` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `customer_read_through` bigint NOT NULL DEFAULT '0',
  `owner_read_through` bigint NOT NULL DEFAULT '0',
  `direct_key` varchar(80) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `ai_paused` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chat_customer_court` (`customer_id`,`court_id`),
  UNIQUE KEY `uk_chat_direct` (`direct_key`),
  KEY `idx_chat_owner_updated` (`owner_id`,`updated_at`),
  KEY `idx_chat_customer_updated` (`customer_id`,`updated_at`),
  KEY `fk_chat_court` (`court_id`),
  CONSTRAINT `fk_chat_court` FOREIGN KEY (`court_id`) REFERENCES `courts` (`id`),
  CONSTRAINT `fk_chat_customer` FOREIGN KEY (`customer_id`) REFERENCES `accounts` (`id`),
  CONSTRAINT `fk_chat_owner` FOREIGN KEY (`owner_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `court_images` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `court_id` bigint NOT NULL,
  `stored_name` varchar(80) COLLATE utf8mb4_unicode_ci NOT NULL,
  `content_type` varchar(80) COLLATE utf8mb4_unicode_ci NOT NULL,
  `sort_order` int NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_court_images_stored` (`stored_name`),
  KEY `idx_court_images_court` (`court_id`),
  CONSTRAINT `fk_court_images_court` FOREIGN KEY (`court_id`) REFERENCES `courts` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `courts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `owner_id` bigint NOT NULL,
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `sport` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `area` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `address` varchar(250) COLLATE utf8mb4_unicode_ci NOT NULL,
  `description` varchar(2000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `amenities` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `price` decimal(12,0) NOT NULL,
  `min_price` decimal(12,0) NOT NULL,
  `open_hour` int NOT NULL,
  `close_hour` int NOT NULL,
  `active` tinyint(1) NOT NULL,
  `created_at` datetime NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_courts_owner` (`owner_id`),
  KEY `idx_courts_search` (`active`,`sport`,`area`),
  KEY `idx_courts_min_price` (`min_price`),
  CONSTRAINT `fk_courts_owner` FOREIGN KEY (`owner_id`) REFERENCES `accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `flyway_schema_history` (
  `installed_rank` int NOT NULL,
  `version` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `description` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `script` varchar(1000) COLLATE utf8mb4_unicode_ci NOT NULL,
  `checksum` int DEFAULT NULL,
  `installed_by` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `installed_on` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `execution_time` int NOT NULL,
  `success` tinyint(1) NOT NULL,
  PRIMARY KEY (`installed_rank`),
  KEY `flyway_schema_history_s_idx` (`success`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `notifications` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `account_id` bigint NOT NULL,
  `booking_id` bigint DEFAULT NULL,
  `message` varchar(300) COLLATE utf8mb4_unicode_ci NOT NULL,
  `created_at` datetime NOT NULL,
  `read_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_notifications_account` (`account_id`,`read_at`),
  KEY `fk_notifications_booking` (`booking_id`),
  CONSTRAINT `fk_notifications_account` FOREIGN KEY (`account_id`) REFERENCES `accounts` (`id`),
  CONSTRAINT `fk_notifications_booking` FOREIGN KEY (`booking_id`) REFERENCES `bookings` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `price_rules` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `court_id` bigint NOT NULL,
  `start_hour` int NOT NULL,
  `end_hour` int NOT NULL,
  `price` decimal(12,0) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_price_rules_court` (`court_id`),
  CONSTRAINT `fk_price_rules_court` FOREIGN KEY (`court_id`) REFERENCES `courts` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `reviews` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `booking_id` bigint NOT NULL,
  `court_id` bigint NOT NULL,
  `customer_id` bigint NOT NULL,
  `rating` int NOT NULL,
  `comment` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `created_at` datetime NOT NULL,
  `updated_at` datetime NOT NULL,
  `owner_reply` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `replied_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_reviews_booking` (`booking_id`),
  KEY `idx_reviews_court` (`court_id`,`created_at`),
  KEY `fk_reviews_customer` (`customer_id`),
  CONSTRAINT `fk_reviews_booking` FOREIGN KEY (`booking_id`) REFERENCES `bookings` (`id`),
  CONSTRAINT `fk_reviews_court` FOREIGN KEY (`court_id`) REFERENCES `courts` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_reviews_customer` FOREIGN KEY (`customer_id`) REFERENCES `accounts` (`id`),
  CONSTRAINT `ck_reviews_rating` CHECK ((`rating` between 1 and 5))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `stored_uploads` (
  `object_key` varchar(160) COLLATE utf8mb4_unicode_ci NOT NULL,
  `content` longblob NOT NULL,
  PRIMARY KEY (`object_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;


-- Flyway checksums and system control row only; no business data.

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

/*!40000 ALTER TABLE `flyway_schema_history` DISABLE KEYS */;
INSERT INTO `flyway_schema_history` VALUES (1,'1','init','SQL','V1__init.sql',1372452222,'court_app','2026-10-27 11:27:04',143,1);
INSERT INTO `flyway_schema_history` VALUES (2,'2','deposit','SQL','V2__deposit.sql',-1374034612,'court_app','2026-10-29 11:26:14',95,1);
INSERT INTO `flyway_schema_history` VALUES (3,'3','notifications','SQL','V3__notifications.sql',-1100478556,'court_app','2026-10-29 11:26:14',76,1);
INSERT INTO `flyway_schema_history` VALUES (4,'4','phone login google reset','SQL','V4__phone_login_google_reset.sql',1956717429,'court_app','2026-10-29 11:26:15',313,1);
INSERT INTO `flyway_schema_history` VALUES (5,'5','reset token varchar','SQL','V5__reset_token_varchar.sql',613229715,'court_app','2026-10-29 11:26:15',69,1);
INSERT INTO `flyway_schema_history` VALUES (6,'6','drop google login','SQL','V6__drop_google_login.sql',1601623473,'court_app','2026-10-29 11:26:15',485,1);
INSERT INTO `flyway_schema_history` VALUES (7,'7','reviews','SQL','V7__reviews.sql',-1827917632,'court_app','2026-10-29 11:26:15',49,1);
INSERT INTO `flyway_schema_history` VALUES (8,'8','otp attempts','SQL','V8__otp_attempts.sql',560323681,'court_app','2026-10-29 11:26:15',50,1);
INSERT INTO `flyway_schema_history` VALUES (9,'9','drop password reset','SQL','V9__drop_password_reset.sql',-1076257596,'court_app','2026-10-29 11:26:15',20,1);
INSERT INTO `flyway_schema_history` VALUES (10,'10','hold reset reply','SQL','V10__hold_reset_reply.sql',-209871111,'court_app','2026-10-29 11:26:16',116,1);
INSERT INTO `flyway_schema_history` VALUES (11,'11','google oidc','SQL','V11__google_oidc.sql',-1643686141,'court_app','2026-11-02 02:17:33',151,1);
INSERT INTO `flyway_schema_history` VALUES (12,'12','court customer chat','SQL','V12__court_customer_chat.sql',594820434,'court_app','2026-11-02 03:54:13',68,1);
INSERT INTO `flyway_schema_history` VALUES (13,'13','unified owner ai chat','SQL','V13__unified_owner_ai_chat.sql',-574374369,'court_app','2026-11-02 04:26:36',358,1);
INSERT INTO `flyway_schema_history` VALUES (14,'14','durable uploads','SQL','V14__durable_uploads.sql',2028132640,'court_app','2026-11-02 09:18:54',26,1);
INSERT INTO `flyway_schema_history` VALUES (15,'15','account administration','SQL','V15__account_administration.sql',247635360,'court_app','2026-11-02 09:41:41',106,1);
/*!40000 ALTER TABLE `flyway_schema_history` ENABLE KEYS */;

/*!40000 ALTER TABLE `admin_control` DISABLE KEYS */;
INSERT INTO `admin_control` VALUES (1);
/*!40000 ALTER TABLE `admin_control` ENABLE KEYS */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;
