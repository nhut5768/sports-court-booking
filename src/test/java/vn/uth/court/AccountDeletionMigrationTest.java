package vn.uth.court;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
class AccountDeletionMigrationTest {
 @Test void permanentDeletionMigrationDoesNotPurgeExistingAccounts(){
  var ds=new DriverManagerDataSource("jdbc:h2:mem:permanent_delete_migration;MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");var sql=new JdbcTemplate(ds);
  sql.execute("CREATE TABLE accounts(id BIGINT PRIMARY KEY,email VARCHAR(190),deleted_at TIMESTAMP)");
  sql.execute("CREATE TABLE admin_audit(id BIGINT PRIMARY KEY,target_id BIGINT NOT NULL REFERENCES accounts(id))");
  sql.execute("INSERT INTO accounts VALUES(42,'retained@test.vn',CURRENT_TIMESTAMP)");
  new ResourceDatabasePopulator(new ClassPathResource("db/migration/V24__permanent_account_deletion.sql")).execute(ds);
  assertThat(sql.queryForObject("SELECT COUNT(*) FROM accounts",Integer.class)).isEqualTo(1);
  assertThat(sql.queryForObject("SELECT COUNT(*) FROM account_file_cleanup",Integer.class)).isZero();
  sql.update("INSERT INTO admin_audit VALUES(1,NULL)");
 }
 @Test void migrationRetainsAccountsIdentityAndHistoricalReferences(){
  var ds=new DriverManagerDataSource("jdbc:h2:mem:account_delete_migration;MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");var sql=new JdbcTemplate(ds);
  sql.execute("CREATE TABLE accounts(id BIGINT PRIMARY KEY,email VARCHAR(190) UNIQUE,phone VARCHAR(20) UNIQUE)");
  sql.execute("INSERT INTO accounts VALUES(42,'reserved@test.vn','0901234567')");
  sql.execute("CREATE TABLE bookings(id BIGINT PRIMARY KEY,customer_id BIGINT REFERENCES accounts(id),amount DECIMAL(18,0))");
  sql.execute("INSERT INTO bookings VALUES(10,42,100000)");
  new ResourceDatabasePopulator(new ClassPathResource("db/migration/V23__account_soft_delete.sql")).execute(ds);
  assertThat(sql.queryForObject("SELECT COUNT(*) FROM accounts WHERE id=42 AND deleted_at IS NULL AND email='reserved@test.vn' AND phone='0901234567'",Integer.class)).isEqualTo(1);
  sql.update("UPDATE accounts SET deleted_at=CURRENT_TIMESTAMP,deleted_by=1,deletion_reason='Test' WHERE id=42");
  assertThat(sql.queryForObject("SELECT amount FROM bookings WHERE customer_id=42",Long.class)).isEqualTo(100000L);
  assertThatThrownBy(()->sql.update("INSERT INTO accounts(id,email) VALUES(43,'reserved@test.vn')")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  assertThatThrownBy(()->sql.update("INSERT INTO accounts(id,email,phone) VALUES(44,'other@test.vn','0901234567')")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
 }
}
