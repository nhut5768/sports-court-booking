package vn.uth.court;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class AutoPaymentMigrationTest {
  @Test void oneKeyPerConnectionAndEachSePayTransactionIsStoredOnce() {
    var ds = new DriverManagerDataSource("jdbc:h2:mem:autopay_migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
    var jdbc = new JdbcTemplate(ds);
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V35__sepay_auto_payment.sql")).execute(ds);
    String hash = "a".repeat(64);
    jdbc.update("INSERT INTO payment_hooks(scope_key,owner_id,key_hash,key_hint,created_at) VALUES('OWNER:7',7,?,'abcd',NOW())", hash);
    assertThatThrownBy(() -> jdbc.update("INSERT INTO payment_hooks(scope_key,owner_id,key_hash,key_hint,created_at) VALUES('OWNER:7',7,?,'efgh',NOW())", "b".repeat(64)))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update("INSERT INTO payment_hooks(scope_key,key_hash,key_hint,created_at) VALUES('PLATFORM',?,'abcd',NOW())", hash))
        .isInstanceOf(DataIntegrityViolationException.class);
    String insert = "INSERT INTO payment_transactions(dedup_key,scope_key,provider_tx_id,direction,amount,outcome,received_at) VALUES(?,'OWNER:7','92704',?,150000,?,NOW())";
    jdbc.update(insert, "OWNER:7:92704", "IN", "MATCHED");
    assertThatThrownBy(() -> jdbc.update(insert, "OWNER:7:92704", "IN", "MATCHED")).isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update(insert, "OWNER:7:1", "SIDEWAYS", "MATCHED")).isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update(insert, "OWNER:7:2", "OUT", "MAYBE")).isInstanceOf(DataIntegrityViolationException.class);
  }
}
