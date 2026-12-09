package vn.uth.court;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** robots.txt and sitemap.xml, so search engines find the public pages and skip the private ones. */
@RestController
public class SeoController {
 /** Public pages that are not courts. */
 static final java.util.List<String> PAGES = java.util.List.of("/", "/matches", "/app", "/policies/booking", "/terms/owners");

 private final BookingService service;
 private final String publicUrl;

 SeoController(BookingService service, @Value("${sannha.public-url:" + PageSeoAdvice.DEFAULT_PUBLIC_URL + "}") String publicUrl) {
  this.service = service;
  this.publicUrl = PageSeoAdvice.normalize(publicUrl);
 }

 @GetMapping(value = "/robots.txt", produces = MediaType.TEXT_PLAIN_VALUE)
 ResponseEntity<String> robots() {
  String body = String.join("\n",
      "User-agent: *",
      "Disallow: /account",
      "Disallow: /admin",
      "Disallow: /api/",
      "Disallow: /app/login/",
      "Disallow: /bookings",
      "Disallow: /email/",
      "Disallow: /login",
      "Disallow: /messages",
      "Disallow: /oauth2/",
      "Disallow: /owner",
      "Disallow: /password/",
      "",
      "Sitemap: " + publicUrl + "/sitemap.xml",
      "");
  return ResponseEntity.ok().header("Cache-Control", "public, max-age=86400").body(body);
 }

 @GetMapping(value = "/sitemap.xml", produces = MediaType.APPLICATION_XML_VALUE)
 ResponseEntity<String> sitemap() {
  var xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
      .append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
  for (String page : PAGES) url(xml, publicUrl + page);
  for (Court court : service.publicVenues()) url(xml, publicUrl + "/courts/" + court.getId());
  xml.append("</urlset>\n");
  return ResponseEntity.ok().header("Cache-Control", "public, max-age=3600").body(xml.toString());
 }

 private static void url(StringBuilder xml, String location) {
  // Locations are built from the configured address and numeric ids; escape anyway.
  String escaped = location.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  xml.append("  <url><loc>").append(escaped).append("</loc></url>\n");
 }
}
