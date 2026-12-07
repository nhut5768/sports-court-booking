package vn.uth.court;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Expands a Google Maps share link (maps.app.goo.gl/...) into the full link that carries the coordinates.
 * Only Google hosts are contacted, redirects are followed by hand and each hop must stay on a Google host,
 * so an owner-supplied link cannot make the server call anything else.
 */
@Component
public class GoogleMapsLinkResolver {
  static final Set<String> SHORT_HOSTS = Set.of("maps.app.goo.gl", "goo.gl");
  private static final int MAX_HOPS = 5;
  private final HttpClient http = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(4)).followRedirects(HttpClient.Redirect.NEVER).build();

  static boolean isGoogleHost(String host) {
    if (host == null) return false;
    String h = host.toLowerCase(Locale.ROOT);
    if (SHORT_HOSTS.contains(h)) return true;
    // google.com, google.com.vn, google.vn and their subdomains (www., maps.)
    for (String base : GOOGLE_DOMAINS) if (h.equals(base) || h.endsWith("." + base)) return true;
    return false;
  }
  private static final Set<String> GOOGLE_DOMAINS = Set.of("google.com", "google.vn", "google.com.vn");

  /** Returns the final URL of a short link; throws IllegalArgumentException when it cannot be expanded. */
  public String expand(String shortUrl) {
    URI current = URI.create(shortUrl);
    for (int hop = 0; hop < MAX_HOPS; hop++) {
      if (!"https".equalsIgnoreCase(current.getScheme()) || !isGoogleHost(current.getHost()))
        throw new IllegalArgumentException("Link rút gọn không dẫn tới Google Maps.");
      if (!SHORT_HOSTS.contains(current.getHost().toLowerCase(Locale.ROOT))) return current.toString();
      String location = redirectTarget(current);
      if (location == null) throw new IllegalArgumentException("Link Google Maps rút gọn không còn hiệu lực.");
      current = current.resolve(location);
    }
    throw new IllegalArgumentException("Link Google Maps rút gọn chuyển hướng quá nhiều lần.");
  }

  /** One GET to a short link: its redirect Location, or null when it does not redirect. Replaced in tests. */
  String redirectTarget(URI shortLink) {
    try {
      HttpResponse<Void> response = http.send(HttpRequest.newBuilder(shortLink).timeout(Duration.ofSeconds(5))
          .header("User-Agent", "Mozilla/5.0 (SanNha location check)").GET().build(), HttpResponse.BodyHandlers.discarding());
      return response.statusCode() / 100 == 3 ? response.headers().firstValue("Location").orElse(null) : null;
    } catch (IOException e) {
      throw new IllegalArgumentException("Không mở được link Google Maps rút gọn. Thử dán link đầy đủ hoặc tọa độ.");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalArgumentException("Không mở được link Google Maps rút gọn.");
    }
  }
}
