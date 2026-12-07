package vn.uth.court;

import static org.assertj.core.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class VenueLocationMigrationTest {
  @Test void addsOptionalCoordinatesWithoutTouchingExistingVenues() {
    var ds = new DriverManagerDataSource("jdbc:h2:mem:venue_location_migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
    var jdbc = new JdbcTemplate(ds);
    jdbc.execute("CREATE TABLE venues(id BIGINT PRIMARY KEY,name VARCHAR(100) NOT NULL,address VARCHAR(250) NOT NULL)");
    jdbc.execute("INSERT INTO venues VALUES(7,'Bình Minh','12 Võ Văn Ngân')");
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V27__venue_location.sql")).execute(ds);
    assertThat(jdbc.queryForObject("SELECT latitude FROM venues WHERE id=7", BigDecimal.class)).isNull();
    assertThat(jdbc.queryForObject("SELECT name FROM venues WHERE id=7", String.class)).isEqualTo("Bình Minh");
    jdbc.update("UPDATE venues SET latitude=10.851235, longitude=106.771235 WHERE id=7");
    assertThat(jdbc.queryForObject("SELECT longitude FROM venues WHERE id=7", BigDecimal.class)).isEqualByComparingTo("106.771235");
  }
}
