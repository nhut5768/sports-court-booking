package vn.uth.court;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Trang "sân đang tạm nghỉ": mở công khai, service worker giữ sẵn, Caddy dùng đúng bản sao khi app không trả lời. */
@SpringBootTest(properties={"app.demo.seed=false","spring.datasource.url=jdbc:h2:mem:offlinepage;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class OfflinePageTest {
  @Autowired MockMvc mvc;

  @Test void offlinePageAndServiceWorkerArePublic() throws Exception {
    String page = mvc.perform(get("/offline.html")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    assertThat(page).contains("Sân đang tạm nghỉ").contains("/health");
    // Self-contained: it must render when nothing else on the server answers.
    assertThat(page).doesNotContain("<link ").doesNotContain("<script src");
    String worker = mvc.perform(get("/sw.js")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(worker).contains("'/offline.html'").contains("request.mode !== 'navigate'");
  }

  @Test void pagesRegisterTheServiceWorker() throws Exception {
    String html = mvc.perform(get("/login")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html).containsPattern("/vendor/san-nha-offline-[0-9a-f]{32}\\.js");
  }

  @Test void caddyServesAByteCopyWhenTheAppIsDown() throws Exception {
    assertThat(Files.readAllBytes(Path.of("deploy/maintenance.html")))
        .as("deploy/maintenance.html phải giống hệt src/main/resources/static/offline.html")
        .isEqualTo(Files.readAllBytes(Path.of("src/main/resources/static/offline.html")));
    String caddy = Files.readString(Path.of("deploy/Caddyfile"));
    assertThat(caddy).contains("handle_errors 502 503 504").contains("rewrite * /maintenance.html").contains("status 503");
    assertThat(Files.readString(Path.of("deploy/compose.yaml"))).contains("./maintenance.html:/srv/maintenance/maintenance.html:ro");
  }

  @Test void missingCourtShowsTheOutOfBoundsScene() throws Exception {
    String html = mvc.perform(get("/courts/987654"))
        .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
    assertThat(html).contains("err-stage err-out").contains("/css/error-pages");
  }
}
