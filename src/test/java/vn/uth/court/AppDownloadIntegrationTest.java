package vn.uth.court;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"app.demo.seed=false",
  "spring.datasource.url=jdbc:h2:mem:appdownload;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo")
@AutoConfigureMockMvc
class AppDownloadIntegrationTest {
 @Autowired MockMvc mvc;

 @Test void downloadPageIsPublicAndPointsAtTheLatestRelease() throws Exception {
  mvc.perform(get("/app"))
    .andExpect(status().isOk())
    .andExpect(view().name("app-download"))
    .andExpect(content().string(containsString("href=\"" + AppDownloadController.DEFAULT_APK_URL + "\"")))
    .andExpect(content().string(org.hamcrest.Matchers.matchesPattern("(?s).*/images/app/qr-app-[0-9a-f]{32}\\.svg.*")))
    .andExpect(content().string(containsString("Android 7.0")));
 }

 @Test void apkAddressCanBeConfiguredAndFallsBackWhenEmpty() {
  var model = new org.springframework.ui.ExtendedModelMap();
  new AppDownloadController("  https://cdn.example/san-nha.apk  ").download(model);
  org.assertj.core.api.Assertions.assertThat(model.get("apkUrl")).isEqualTo("https://cdn.example/san-nha.apk");
  for (String empty : new String[] {null, "", "   "}) {
   var fallback = new org.springframework.ui.ExtendedModelMap();
   new AppDownloadController(empty).download(fallback);
   org.assertj.core.api.Assertions.assertThat(fallback.get("apkUrl")).isEqualTo(AppDownloadController.DEFAULT_APK_URL);
  }
 }

 @Test void qrCodeImageIsPublic() throws Exception {
  mvc.perform(get("/images/app/qr-app.svg"))
    .andExpect(status().isOk())
    .andExpect(content().string(containsString("<svg")));
 }

 @Test void otherPagesLinkToTheDownloadPage() throws Exception {
  mvc.perform(get("/policies/booking"))
    .andExpect(status().isOk())
    .andExpect(content().string(containsString("href=\"/app\"")))
    .andExpect(content().string(not(containsString("data-app-download"))));
 }
}
