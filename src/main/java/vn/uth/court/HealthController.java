package vn.uth.court;

import java.sql.Connection;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
  private final DataSource dataSource;
  /** Commit đang chạy (12 ký tự, CI gắn vào image); bước kiểm tra sau triển khai so với bản vừa deploy. */
  private final String version;

  public HealthController(DataSource dataSource,
      @org.springframework.beans.factory.annotation.Value("${APP_REVISION:dev}") String version) {
    this.dataSource = dataSource;
    this.version = version.length() > 12 ? version.substring(0, 12) : version;
  }

  @GetMapping("/health")
  public ResponseEntity<Map<String, String>> health() {
    try (Connection connection = dataSource.getConnection()) {
      if (!connection.isValid(2)) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of("status", "DOWN", "version", version));
      }
      return ResponseEntity.ok(Map.of("status", "UP", "version", version));
    } catch (Exception e) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("status", "DOWN", "version", version));
    }
  }
}
