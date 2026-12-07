package vn.uth.court;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Reads a venue pin from what an owner pastes: plain coordinates ("10.776889, 106.700806")
 * or a Google Maps link (full or maps.app.goo.gl share link).
 */
@Component
public class MapLocationParser {
  private static final String NUM = "(-?\\d{1,3}(?:\\.\\d+)?)";
  // "10.776889, 106.700806", "10.776889;106.700806" or "10.776889 106.700806"
  private static final Pattern PLAIN = Pattern.compile("^" + NUM + "\\s*[,;\\s]\\s*" + NUM + "$");
  // Exact place pin: .../data=!3m1!4b1!4m6!3m5!...!3d10.7768!4d106.7008...
  private static final Pattern PLACE = Pattern.compile("!3d" + NUM + "!4d" + NUM);
  // Query parameters that hold "lat,lng".
  private static final Pattern QUERY = Pattern.compile("[?&](?:q|query|ll|destination|center|daddr)=(?:loc:)?" + NUM + ",\\s*" + NUM + "(?:[&#]|$)");
  // Map viewport: .../@10.7768,106.7008,17z
  private static final Pattern VIEWPORT = Pattern.compile("@" + NUM + "," + NUM);

  private final GoogleMapsLinkResolver resolver;

  public MapLocationParser(GoogleMapsLinkResolver resolver) {
    this.resolver = resolver;
  }

  /** Empty for blank input (no pin). Throws IllegalArgumentException with a message for the owner. */
  public Optional<GeoPoint> parse(String input) {
    if (input == null || input.isBlank()) return Optional.empty();
    String text = input.trim();
    if (text.length() > 2000) throw new IllegalArgumentException("Link Google Maps quá dài.");
    Matcher plain = PLAIN.matcher(text);
    if (plain.matches()) return Optional.of(GeoPoint.of(plain.group(1), plain.group(2)));
    if (!text.matches("(?i)^https?://\\S+$"))
      throw new IllegalArgumentException("Dán link Google Maps (bắt đầu bằng https://) hoặc tọa độ dạng 10.776889, 106.700806.");
    URI uri;
    try { uri = URI.create(text); } catch (IllegalArgumentException e) { throw new IllegalArgumentException("Link Google Maps không hợp lệ."); }
    if (!GoogleMapsLinkResolver.isGoogleHost(uri.getHost()))
      throw new IllegalArgumentException("Chỉ nhận link từ Google Maps.");
    String url = GoogleMapsLinkResolver.SHORT_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT)) ? resolver.expand(text) : text;
    return Optional.of(fromUrl(URLDecoder.decode(url.replace("+", "%2B"), StandardCharsets.UTF_8)));
  }

  static GeoPoint fromUrl(String url) {
    for (Pattern p : new Pattern[] {PLACE, QUERY, VIEWPORT}) {
      Matcher m = p.matcher(url);
      if (m.find()) return GeoPoint.of(m.group(1), m.group(2));
    }
    throw new IllegalArgumentException("Link này không chứa tọa độ. Trên Google Maps, nhấn giữ đúng vị trí sân rồi sao chép tọa độ hoặc dùng nút Chia sẻ của địa điểm.");
  }
}
