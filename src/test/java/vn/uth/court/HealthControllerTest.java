package vn.uth.court;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/** /health cho biết bản đang chạy kể cả khi cơ sở dữ liệu lỗi, để kiểm tra sau triển khai so đúng commit. */
class HealthControllerTest {
  @Test void reportsTheRunningCommitWhetherTheDatabaseIsUpOrDown() throws Exception {
    DataSource up = mock(DataSource.class);
    Connection ok = mock(Connection.class);
    when(up.getConnection()).thenReturn(ok);
    when(ok.isValid(2)).thenReturn(true);
    var healthy = new HealthController(up, "0123456789abcdef0123").health();
    assertThat(healthy.getStatusCode().value()).isEqualTo(200);
    assertThat(healthy.getBody()).containsEntry("status", "UP").containsEntry("version", "0123456789ab");

    when(ok.isValid(2)).thenReturn(false);
    var invalid = new HealthController(up, "dev").health();
    assertThat(invalid.getStatusCode().value()).isEqualTo(503);
    assertThat(invalid.getBody()).containsEntry("status", "DOWN").containsEntry("version", "dev");

    DataSource down = mock(DataSource.class);
    when(down.getConnection()).thenThrow(new SQLException("down"));
    var unreachable = new HealthController(down, "abc").health();
    assertThat(unreachable.getStatusCode().value()).isEqualTo(503);
    assertThat(unreachable.getBody()).containsEntry("status", "DOWN").containsEntry("version", "abc");
  }
}
