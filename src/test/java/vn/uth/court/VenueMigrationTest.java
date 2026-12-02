package vn.uth.court;
import static org.assertj.core.api.Assertions.*;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;

class VenueMigrationTest {
  @Test void migrationKeepsIdsAndReportedDepositsAndMovesExistingCourtsUnderVenues(){
    var ds=new DriverManagerDataSource("jdbc:h2:mem:venue_migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","sa","");
    var jdbc=new JdbcTemplate(ds);
    jdbc.execute("CREATE TABLE accounts(id BIGINT PRIMARY KEY)");jdbc.execute("INSERT INTO accounts VALUES(9)");
    jdbc.execute("CREATE TABLE courts(id BIGINT PRIMARY KEY,owner_id BIGINT,name VARCHAR(100),address VARCHAR(250),area VARCHAR(100),description VARCHAR(2000))");
    jdbc.execute("INSERT INTO courts VALUES(42,9,'Sân cũ','Địa chỉ cũ','Thủ Đức','Mô tả cũ')");
    jdbc.execute("CREATE TABLE bookings(id BIGINT PRIMARY KEY,court_id BIGINT,created_at DATETIME,status VARCHAR(20),hold_until DATETIME,deposit_sent_at DATETIME)");
    jdbc.execute("INSERT INTO bookings VALUES(1,42,'2026-11-14 07:00:00','PENDING_DEPOSIT','2026-11-14 07:30:00',NULL),(2,42,'2026-11-14 07:00:00','DEPOSIT_SENT','2026-11-14 07:30:00','2026-11-14 07:03:00'),(3,42,'2026-11-14 07:00:00','CONFIRMED',NULL,'2026-11-14 07:03:00')");
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V21__venues_booking_groups.sql")).execute(ds);
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V26__venue_court_number.sql")).execute(ds);
    assertThat(jdbc.queryForObject("SELECT last_court_number FROM venues WHERE id=42",Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT name FROM courts WHERE id=42",String.class)).isEqualTo("Sân cũ");
    assertThat(jdbc.queryForObject("SELECT venue_id FROM courts WHERE id=42",Long.class)).isEqualTo(42L);
    assertThat(jdbc.queryForObject("SELECT name FROM venues WHERE id=42",String.class)).isEqualTo("Sân cũ");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE court_id=42",Integer.class)).isEqualTo(3);
    assertThat(jdbc.queryForObject("SELECT hold_until FROM bookings WHERE id=1",LocalDateTime.class)).isEqualTo(LocalDateTime.parse("2026-11-14T07:10:00"));
    assertThat(jdbc.queryForObject("SELECT hold_until FROM bookings WHERE id=2",LocalDateTime.class)).isEqualTo(LocalDateTime.parse("2026-11-14T07:30:00"));
    assertThat(jdbc.queryForObject("SELECT status FROM bookings WHERE id=3",String.class)).isEqualTo("CONFIRMED");
  }
}
