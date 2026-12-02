package vn.uth.court;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
class CourtDeletionMigrationTest {
 @Test void migrationKeepsExistingCourtsUndeletedAndReferencesUntouched(){
  var ds=new DriverManagerDataSource("jdbc:h2:mem:delete_migration;MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");var sql=new JdbcTemplate(ds);
  sql.execute("CREATE TABLE courts(id BIGINT PRIMARY KEY,owner_id BIGINT,active BOOLEAN)");sql.execute("INSERT INTO courts VALUES(42,9,TRUE)");
  sql.execute("CREATE TABLE bookings(id BIGINT PRIMARY KEY,court_id BIGINT REFERENCES courts(id))");sql.execute("INSERT INTO bookings VALUES(10,42)");
  new ResourceDatabasePopulator(new ClassPathResource("db/migration/V22__court_soft_delete.sql")).execute(ds);
  assertThat(sql.queryForObject("SELECT COUNT(*) FROM courts WHERE id=42 AND deleted_at IS NULL AND active=TRUE",Integer.class)).isEqualTo(1);
  assertThat(sql.queryForObject("SELECT court_id FROM bookings WHERE id=10",Long.class)).isEqualTo(42L);
 }
}
