package vn.uth.court;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** robots.txt, sitemap.xml and the search/link-preview tags in the page head, on the demo courts. */
@SpringBootTest(properties = {"app.demo.seed=true",
  "spring.datasource.url=jdbc:h2:mem:seo;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo")
@AutoConfigureMockMvc
@Transactional
class SeoIntegrationTest {
 @Autowired MockMvc mvc;
 @Autowired CourtRepository courts;

 Court court(String name) {
  return courts.findAll().stream().filter(c -> c.getName().equals(name)).findFirst().orElseThrow();
 }

 @Test void robotsKeepsPrivatePagesOutAndPointsAtTheSitemap() throws Exception {
  mvc.perform(get("/robots.txt"))
      .andExpect(status().isOk())
      .andExpect(header().string("Content-Type", containsString("text/plain")))
      .andExpect(content().string(containsString("Disallow: /owner\n")))
      .andExpect(content().string(containsString("Disallow: /account\n")))
      .andExpect(content().string(containsString("Disallow: /api/\n")))
      .andExpect(content().string(containsString("Sitemap: https://sannha.site/sitemap.xml")))
      .andExpect(content().string(not(containsString("Disallow: /courts"))));
 }

 @Test void sitemapListsPublicPagesAndBookableVenuesOnly() throws Exception {
  var closed = court("Bóng rổ Central");
  closed.setActive(false);
  courts.saveAndFlush(closed);

  String xml = mvc.perform(get("/sitemap.xml"))
      .andExpect(status().isOk())
      .andExpect(header().string("Content-Type", containsString("xml")))
      .andReturn().getResponse().getContentAsString();

  assertThat(xml).startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
      .contains("<loc>https://sannha.site/</loc>", "<loc>https://sannha.site/matches</loc>", "<loc>https://sannha.site/app</loc>")
      .contains("<loc>https://sannha.site/courts/" + court("Cầu lông Bình Minh").getId() + "</loc>")
      .contains("<loc>https://sannha.site/courts/" + court("Tennis Riverside").getId() + "</loc>")
      .doesNotContain("/courts/" + closed.getId() + "<")
      .doesNotContain("sannha.site/owner", "sannha.site/account", "sannha.site/admin");
 }

 @Test void everyPageHasADescriptionCanonicalAddressAndLinkPreview() throws Exception {
  mvc.perform(get("/").param("sport", "Tennis"))
      .andExpect(status().isOk())
      .andExpect(content().string(containsString("<meta name=\"description\" content=\"Sân Nhà – đặt sân thể thao theo giờ tại TP.HCM")))
      .andExpect(content().string(containsString("<link rel=\"canonical\" href=\"https://sannha.site/\">")))
      .andExpect(content().string(containsString("<meta property=\"og:url\" content=\"https://sannha.site/\">")))
      .andExpect(content().string(containsString("<meta property=\"og:image\" content=\"https://sannha.site/images/social/sannha-share.jpg\">")))
      .andExpect(content().string(containsString("<meta name=\"twitter:card\" content=\"summary_large_image\">")));
  mvc.perform(get("/images/social/sannha-share.jpg"))
      .andExpect(status().isOk())
      .andExpect(header().string("Content-Type", "image/jpeg"));
 }

 @Test void courtPagesHaveTheirOwnTitleAndDescription() throws Exception {
  var badminton = court("Cầu lông Bình Minh");
  mvc.perform(get("/courts/" + badminton.getId()).param("date", java.time.LocalDate.now(AppConstants.ZONE).toString()))
      .andExpect(status().isOk())
      .andExpect(content().string(containsString("<title>Cầu lông Bình Minh · Cầu lông, Bình Thạnh | Sân Nhà</title>")))
      .andExpect(content().string(containsString(
          "<meta name=\"description\" content=\"Cầu lông Bình Minh: sân cầu lông tại Bình Thạnh, TP. Hồ Chí Minh. Giá từ 120.000đ/giờ. Xem lịch trống và đặt sân online trên Sân Nhà.\">")))
      .andExpect(content().string(containsString("<link rel=\"canonical\" href=\"https://sannha.site/courts/" + badminton.getId() + "\">")));
 }

 @Test void descriptionNamesTheAreaOnceAndTheLowestPrice() {
  Court a = new Court();
  a.setName("Sân A");
  a.setSport("Pickleball");
  a.setArea("Quận 7");
  a.setAddress("12 Nguyễn Thị Thập");
  a.setMinPrice(new BigDecimal("250000"));
  Court b = new Court();
  b.setMinPrice(new BigDecimal("1200000"));
  assertThat(HomeController.describe(a, List.of(a, b)))
      .isEqualTo("Sân A: sân pickleball tại 12 Nguyễn Thị Thập, Quận 7. 2 sân con. Giá từ 250.000đ/giờ. Xem lịch trống và đặt sân online trên Sân Nhà.");
  assertThat(PageSeoAdvice.normalize(" https://example.test/ ")).isEqualTo("https://example.test");
  assertThat(PageSeoAdvice.normalize("")).isEqualTo("https://sannha.site");
 }
}
