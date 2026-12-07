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
}
