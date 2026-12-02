package vn.uth.court;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
class AssistantBookingMigrationTest {
 @Test void createsQuoteStorageWithoutTouchingExistingAccountsOrBookings(){
  var ds=new DriverManagerDataSource("jdbc:h2:mem:assistant_migration;MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");var db=new JdbcTemplate(ds);
  db.execute("CREATE TABLE accounts(id BIGINT PRIMARY KEY)");db.execute("CREATE TABLE bookings(id BIGINT PRIMARY KEY)");db.update("INSERT INTO accounts VALUES(41)");db.update("INSERT INTO bookings VALUES(70)");
  new ResourceDatabasePopulator(new ClassPathResource("db/migration/V25__assistant_booking_quotes.sql")).execute(ds);
  db.update("INSERT INTO assistant_booking_quotes(id,customer_id,court_id,snapshot,expires_at,state) VALUES ('test-uuid',41,10,'{}',CURRENT_TIMESTAMP,'OPEN')");
  assertThat(db.queryForObject("SELECT COUNT(*) FROM accounts",Integer.class)).isEqualTo(1);assertThat(db.queryForObject("SELECT COUNT(*) FROM bookings",Integer.class)).isEqualTo(1);assertThat(db.queryForObject("SELECT state FROM assistant_booking_quotes WHERE id='test-uuid'",String.class)).isEqualTo("OPEN");
 }
}
