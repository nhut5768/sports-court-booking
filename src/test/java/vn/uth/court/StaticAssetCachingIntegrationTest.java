package vn.uth.court;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** CSS/JS/ảnh tĩnh: URL gắn mã băm nội dung nên được lưu lâu mà vẫn nhận bản mới sau mỗi lần deploy. */
@SpringBootTest(properties={"app.demo.seed=false","spring.datasource.url=jdbc:h2:mem:staticcache;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class StaticAssetCachingIntegrationTest {
  @Autowired MockMvc mvc;

  private String first(String html, String regex) {
    var m = Pattern.compile(regex).matcher(html);
    assertThat(m.find()).as("không thấy " + regex).isTrue();
    return m.group();
  }

  @Test void pagesLinkVersionedAssetsThatBrowsersMayCache() throws Exception {
    String html = mvc.perform(get("/login")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    String css = first(html, "/css/platform-[0-9a-f]{32}\\.css");
    String icon = first(html, "/images/icon-96-[0-9a-f]{32}\\.png");
    assertThat(html).doesNotContain("href=\"/css/platform.css\"");
    for (String asset : new String[] {css, icon}) {
      String cache = mvc.perform(get(asset)).andExpect(status().isOk()).andReturn().getResponse().getHeader("Cache-Control");
      assertThat(cache).contains("max-age=604800").contains("public").doesNotContain("no-store");
    }
    // url() trong CSS cũng được gắn mã băm, nên font và ảnh nền đổi nội dung thì trình duyệt tải bản mới.
    String fonts = first(html, "/css/fonts-[0-9a-f]{32}\\.css");
    String body = mvc.perform(get(fonts)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(body).containsPattern("barlow-condensed-600-vietnamese-[0-9a-f]{32}\\.woff2");
  }

  @Test void theFaviconIsPublic() throws Exception {
    mvc.perform(get("/favicon.ico")).andExpect(status().isOk());
  }
}
