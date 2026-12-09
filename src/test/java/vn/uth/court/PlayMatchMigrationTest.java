package vn.uth.court;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class PlayMatchMigrationTest {
  @Test void createsMatchTablesAndKeepsExistingNotifications() {
    var ds = new DriverManagerDataSource("jdbc:h2:mem:play_match_migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
    var jdbc = new JdbcTemplate(ds);
    jdbc.execute("CREATE TABLE accounts(id BIGINT PRIMARY KEY)");
    jdbc.execute("CREATE TABLE bookings(id BIGINT PRIMARY KEY)");
    jdbc.execute("CREATE TABLE notifications(id BIGINT PRIMARY KEY,message VARCHAR(300) NOT NULL)");
    jdbc.execute("INSERT INTO accounts VALUES(1),(2)");
    jdbc.execute("INSERT INTO bookings VALUES(5)");
    jdbc.execute("INSERT INTO notifications VALUES(9,'cũ')");
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V28__play_matches.sql")).execute(ds);
    assertThat(jdbc.queryForObject("SELECT link FROM notifications WHERE id=9", String.class)).isNull();
    jdbc.update("INSERT INTO play_matches(id,booking_id,host_id,level,slots_needed,cost_per_person,status,created_at,updated_at) VALUES(1,5,1,'ANY',2,50000,'OPEN',NOW(),NOW())");
    assertThat(jdbc.queryForObject("SELECT accepted_count FROM play_matches WHERE id=1", Integer.class)).isZero();
    // One match per booking, one request per player, seats never overfilled.
    assertThatThrownBy(() -> jdbc.update("INSERT INTO play_matches(booking_id,host_id,level,slots_needed,cost_per_person,status,created_at,updated_at) VALUES(5,1,'ANY',2,0,'OPEN',NOW(),NOW())")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    jdbc.update("INSERT INTO play_match_members(match_id,account_id,status,created_at) VALUES(1,2,'PENDING',NOW())");
    assertThatThrownBy(() -> jdbc.update("INSERT INTO play_match_members(match_id,account_id,status,created_at) VALUES(1,2,'PENDING',NOW())")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update("UPDATE play_matches SET accepted_count=3 WHERE id=1")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    jdbc.update("INSERT INTO play_match_messages(match_id,sender_id,content,sent_at) VALUES(1,2,'chào',NOW())");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM play_match_messages", Integer.class)).isEqualTo(1);
  }

  @Test void ownerHostedMatchesCarryTheirOwnCourtAndHoursAndOldMatchesAreBackfilled() {
    var ds = new DriverManagerDataSource("jdbc:h2:mem:owner_match_migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
    var jdbc = new JdbcTemplate(ds);
    jdbc.execute("CREATE TABLE accounts(id BIGINT PRIMARY KEY)");
    jdbc.execute("CREATE TABLE courts(id BIGINT PRIMARY KEY)");
    jdbc.execute("CREATE TABLE bookings(id BIGINT PRIMARY KEY,court_id BIGINT NOT NULL,play_date DATE NOT NULL,start_hour INT NOT NULL,amount DECIMAL(12,0) NOT NULL,group_key VARCHAR(36))");
    jdbc.execute("CREATE TABLE notifications(id BIGINT PRIMARY KEY,message VARCHAR(300) NOT NULL)");
    jdbc.execute("CREATE TABLE blocked_slots(id BIGINT AUTO_INCREMENT PRIMARY KEY,court_id BIGINT NOT NULL,play_date DATE NOT NULL,start_hour INT NOT NULL,slot_key VARCHAR(80) NOT NULL UNIQUE)");
    jdbc.execute("INSERT INTO accounts VALUES(1),(2)");
    jdbc.execute("INSERT INTO courts VALUES(7)");
    // A two-hour group (18h–20h) and a single hour (9h–10h).
    jdbc.execute("INSERT INTO bookings VALUES(5,7,DATE '2026-12-20',18,150000,'g1'),(6,7,DATE '2026-12-20',19,160000,'g1'),(8,7,DATE '2026-12-21',9,90000,NULL)");
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V28__play_matches.sql")).execute(ds);
    jdbc.update("INSERT INTO play_matches(id,booking_id,host_id,level,slots_needed,cost_per_person,status,created_at,updated_at) VALUES(1,5,1,'ANY',2,50000,'OPEN',NOW(),NOW()),(2,8,1,'ANY',1,0,'OPEN',NOW(),NOW())");
    jdbc.update("INSERT INTO play_match_members(match_id,account_id,status,created_at) VALUES(1,2,'ACCEPTED',NOW())");
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V32__owner_hosted_matches.sql")).execute(ds);
    var grouped = jdbc.queryForMap("SELECT court_id,play_date,start_hour,end_hour,total_amount FROM play_matches WHERE id=1");
    assertThat(grouped.get("court_id")).isEqualTo(7L);assertThat(grouped.get("play_date").toString()).isEqualTo("2026-12-20");
    assertThat(grouped.get("start_hour")).isEqualTo(18);assertThat(grouped.get("end_hour")).isEqualTo(20);
    assertThat(new java.math.BigDecimal(grouped.get("total_amount").toString())).isEqualByComparingTo("310000");
    var single = jdbc.queryForMap("SELECT start_hour,end_hour,total_amount FROM play_matches WHERE id=2");
    assertThat(single.get("start_hour")).isEqualTo(9);assertThat(single.get("end_hour")).isEqualTo(10);
    assertThat(new java.math.BigDecimal(single.get("total_amount").toString())).isEqualByComparingTo("90000");
    // An owner match needs no booking; its hours are held by blocked slots that point back to it.
    jdbc.update("INSERT INTO play_matches(id,booking_id,court_id,play_date,start_hour,end_hour,total_amount,host_id,level,slots_needed,cost_per_person,status,created_at,updated_at) VALUES(3,NULL,7,DATE '2026-12-22',18,20,300000,1,'ANY',4,75000,'OPEN',NOW(),NOW())");
    jdbc.update("INSERT INTO blocked_slots(court_id,play_date,start_hour,slot_key,match_id) VALUES(7,DATE '2026-12-22',18,'7:2026-12-22:18',3)");
    assertThatThrownBy(() -> jdbc.update("INSERT INTO blocked_slots(court_id,play_date,start_hour,slot_key,match_id) VALUES(7,DATE '2026-12-22',19,'7:2026-12-22:19',99)")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update("INSERT INTO play_matches(booking_id,court_id,play_date,start_hour,end_hour,total_amount,host_id,level,slots_needed,cost_per_person,status,created_at,updated_at) VALUES(NULL,7,DATE '2026-12-22',20,20,0,1,'ANY',2,0,'OPEN',NOW(),NOW())")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update("INSERT INTO play_matches(booking_id,court_id,play_date,start_hour,end_hour,total_amount,host_id,level,slots_needed,cost_per_person,status,created_at,updated_at) VALUES(NULL,NULL,DATE '2026-12-22',18,20,0,1,'ANY',2,0,'OPEN',NOW(),NOW())")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    jdbc.update("UPDATE play_match_members SET refund_amount=45000 WHERE match_id=1");
    assertThat(jdbc.queryForObject("SELECT refund_amount FROM play_match_members WHERE match_id=1", Integer.class)).isEqualTo(45000);
    // Players' refunds follow the booking flow: account, 48-hour deadline, outcome.
    jdbc.update("UPDATE play_match_members SET refund_status='REQUESTED',refund_bank_code='MB',refund_account_no='970412345678',refund_account_name='TRAN THI BINH',refund_requested_at=TIMESTAMP '2026-12-10 10:00:00',refund_due_at=TIMESTAMP '2026-12-12 10:00:00' WHERE match_id=1");
    var refund = jdbc.queryForMap("SELECT refund_status,refund_account_no,refund_due_at FROM play_match_members WHERE match_id=1");
    assertThat(refund.get("refund_status")).isEqualTo("REQUESTED");assertThat(refund.get("refund_account_no")).isEqualTo("970412345678");
    assertThat(refund.get("refund_due_at").toString()).startsWith("2026-12-12 10:00");
    // V33: existing players bring no companions; a player may bring up to 19.
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V33__match_companions.sql")).execute(ds);
    assertThat(jdbc.queryForObject("SELECT guests FROM play_match_members WHERE match_id=1", Integer.class)).isZero();
    jdbc.update("UPDATE play_match_members SET guests=2 WHERE match_id=1");
    assertThatThrownBy(() -> jdbc.update("UPDATE play_match_members SET guests=-1 WHERE match_id=1")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update("UPDATE play_match_members SET guests=20 WHERE match_id=1")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  }
}
