package vn.uth.court;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class WalkInBookingMigrationTest {
  @Test void existingBookingsStayOnlineAndWalkInsKeepTheirGuestContact() {
    var ds = new DriverManagerDataSource("jdbc:h2:mem:walk_in_migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
    var jdbc = new JdbcTemplate(ds);
    jdbc.execute("CREATE TABLE bookings(id BIGINT PRIMARY KEY,status VARCHAR(20) NOT NULL)");
    jdbc.execute("INSERT INTO bookings VALUES(1,'COMPLETED')");
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V34__walk_in_bookings.sql")).execute(ds);
    assertThat(jdbc.queryForObject("SELECT source FROM bookings WHERE id=1", String.class)).isEqualTo("ONLINE");
    jdbc.update("INSERT INTO bookings(id,status,source,walk_in_name,walk_in_phone,walk_in_note) VALUES(2,'CONFIRMED','WALK_IN','Anh Tuấn','0901234567','Gọi điện đặt')");
    var walkIn = jdbc.queryForMap("SELECT source,walk_in_name,walk_in_phone,walk_in_note FROM bookings WHERE id=2");
    assertThat(walkIn.get("walk_in_name")).isEqualTo("Anh Tuấn");
    assertThat(walkIn.get("walk_in_phone")).isEqualTo("0901234567");
    assertThatThrownBy(() -> jdbc.update("INSERT INTO bookings(id,status,source) VALUES(3,'CONFIRMED','PHONE')")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  }
}
