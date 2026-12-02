package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

class OtpConfigurationTest {
  @Test void missingSmtpAndDisabledStartTlsAreRejectedWithoutConnecting() {
    var env = new MockEnvironment();
    assertThatThrownBy(() -> new GmailOtpMailer(env).checkReady())
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("chưa sẵn sàng");
    env.withProperty("spring.mail.host", "smtp.gmail.com")
        .withProperty("spring.mail.port", "587")
        .withProperty("spring.mail.username", "nhut0868103349@gmail.com")
        .withProperty("spring.mail.password", "test-only-placeholder")
        .withProperty("spring.mail.properties.mail.smtp.auth", "true")
        .withProperty("spring.mail.properties.mail.smtp.starttls.enable", "false");
    assertThatThrownBy(() -> new GmailOtpMailer(env).checkReady()).isInstanceOf(IllegalArgumentException.class);
    env.withProperty("spring.mail.properties.mail.smtp.starttls.enable", "true");
    assertThatCode(() -> new GmailOtpMailer(env).checkReady()).doesNotThrowAnyException();
  }

  @Test void migrationPreservesLegacyVerificationStateOnH2MysqlMode() {
    var ds = new DriverManagerDataSource("jdbc:h2:mem:otp_migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE", "sa", "");
    // Keep a connection open because this database is intentionally isolated from the application.
    try (var connection = ds.getConnection()) {
      var jdbc = new JdbcTemplate(ds);
      jdbc.execute("CREATE TABLE accounts(id BIGINT PRIMARY KEY,role VARCHAR(20) DEFAULT 'OWNER',created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
      jdbc.execute("INSERT INTO accounts(id) VALUES(1)");
      new ResourceDatabasePopulator(new ClassPathResource("db/migration/V16__email_otp.sql"),
          new ClassPathResource("db/migration/V17__san_nha_otp_identity.sql"),
          new ClassPathResource("db/migration/V18__owner_approval.sql"),
          new ClassPathResource("db/migration/V19__owner_terms_consent.sql"),
          new ClassPathResource("db/migration/V20__platform_fees.sql")).execute(ds);
      assertThat(jdbc.queryForObject("SELECT email_verified FROM accounts WHERE id=1", Boolean.class)).isFalse();
      assertThat(jdbc.queryForObject("SELECT email_verification_required FROM accounts WHERE id=1", Boolean.class)).isFalse();
      assertThat(jdbc.queryForObject("SELECT otp_verified_email FROM accounts WHERE id=1", String.class)).isNull();
      assertThat(jdbc.queryForObject("SELECT owner_approval_status FROM accounts WHERE id=1", String.class)).isEqualTo("APPROVED");
      assertThat(jdbc.queryForObject("SELECT owner_approval_required FROM accounts WHERE id=1", Boolean.class)).isFalse();
      assertThat(jdbc.queryForObject("SELECT owner_terms_version FROM accounts WHERE id=1", String.class)).isNull();
      assertThat(jdbc.queryForObject("SELECT owner_terms_accepted_at FROM accounts WHERE id=1", java.sql.Timestamp.class)).isNull();
      assertThat(jdbc.queryForObject("SELECT opening_fee_status FROM accounts WHERE id=1", String.class)).isEqualTo("EXEMPT_LEGACY");
      assertThat(jdbc.queryForObject("SELECT opening_amount FROM fee_settings WHERE id=1", java.math.BigDecimal.class)).isEqualByComparingTo("0");
      assertThat(jdbc.queryForObject("SELECT commission_rate FROM fee_settings WHERE id=1", java.math.BigDecimal.class)).isEqualByComparingTo("5");
      assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM otp_rate", Integer.class)).isEqualTo(1024);
    } catch (java.sql.SQLException ex) {
      throw new AssertionError(ex);
    }
  }
}
