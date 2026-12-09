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
  private static final String NUM = "(-?\\d{1,3}(?:\\.\\d{1,15})?)";
  private static final Pattern NUMBER = Pattern.compile(NUM);
  // Exact place pin: .../data=!3m1!4b1!4m6!3m5!...!3d10.7768!4d106.7008...
  private static final Pattern PLACE = Pattern.compile("!3d" + NUM + "!4d" + NUM);
  // Map viewport: .../@10.7768,106.7008,17z
  private static final Pattern VIEWPORT = Pattern.compile("@" + NUM + "," + NUM);
  // Query parameters that hold "lat,lng".
  private static final java.util.Set<String> QUERY_KEYS = java.util.Set.of("q", "query", "ll", "destination", "center", "daddr");

  private final GoogleMapsLinkResolver resolver;

  public MapLocationParser(GoogleMapsLinkResolver resolver) {
    this.resolver = resolver;
  }

  /** A pasted location: its pin (null when the link has none) and Google's name and address text for the place. */
  public record Link(GeoPoint point, String placeText) {}

  static final String NO_COORDINATES = "Link này không chứa tọa độ. Trên Google Maps, nhấn giữ đúng vị trí sân rồi sao chép tọa độ hoặc dùng nút Chia sẻ của địa điểm.";
  private static final Pattern PLACE_PATH = Pattern.compile("/maps/place/([^/?#@]+)");
  private static final java.util.Set<String> TEXT_KEYS = java.util.Set.of("q", "query", "destination", "daddr");

  /** Empty for blank input (no pin). Throws IllegalArgumentException with a message for the owner. */
  public Optional<GeoPoint> parse(String input) {
    Link link = read(input);
    if (link == null) return Optional.empty();
    if (link.point() == null) throw new IllegalArgumentException(NO_COORDINATES);
    return Optional.of(link.point());
  }

  /** Null for blank input. Like {@link #parse} but a Google link without coordinates still gives its place text. */
  public Link read(String input) {
    if (input == null || input.isBlank()) return null;
    String text = input.trim();
    if (text.length() > 2000) throw new IllegalArgumentException("Link Google Maps quá dài.");
    GeoPoint plain = pair(text);
    if (plain != null) return new Link(plain, null);
    if (!text.matches("(?i)^https?://\\S+$"))
      throw new IllegalArgumentException("Dán link Google Maps (bắt đầu bằng https://) hoặc tọa độ dạng 10.776889, 106.700806.");
    URI uri;
    try { uri = URI.create(text); } catch (IllegalArgumentException e) { throw new IllegalArgumentException("Link Google Maps không hợp lệ."); }
    if (!GoogleMapsLinkResolver.isGoogleHost(uri.getHost()))
      throw new IllegalArgumentException("Chỉ nhận link từ Google Maps.");
    String url = GoogleMapsLinkResolver.SHORT_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT)) ? resolver.expand(text) : text;
    String decoded = decode(url.replace("+", "%2B"));
    GeoPoint point;
    try { point = fromUrl(decoded); } catch (IllegalArgumentException e) {
      if (!NO_COORDINATES.equals(e.getMessage())) throw e;
      point = null;
    }
    return new Link(point, placeText(url));
  }

  private static String decode(String s) {
    try { return URLDecoder.decode(s, StandardCharsets.UTF_8); } catch (IllegalArgumentException e) { return s; }
  }

  /** "Name, address…" from ?q= (share links from the phone app) or the /maps/place/ path; null when neither is text. */
  static String placeText(String url) {
    int q = url.indexOf('?');
    if (q >= 0) {
      for (String param : url.substring(q + 1).split("[&#]")) {
        int eq = param.indexOf('=');
        if (eq <= 0 || !TEXT_KEYS.contains(param.substring(0, eq))) continue;
        String value = VenueAddress.clean(decode(param.substring(eq + 1)));
        if (!value.isEmpty() && pair(value) == null && !value.startsWith("loc:")) return value;
      }
    }
    Matcher place = PLACE_PATH.matcher(url);
    if (place.find()) {
      String value = VenueAddress.clean(decode(place.group(1)));
      if (!value.isEmpty() && pair(value) == null) return value;
    }
    return null;
  }

  /** "10.776889, 106.700806", "10.776889;106.700806" or "10.776889 106.700806"; null when not two numbers. */
  static GeoPoint pair(String text) {
    String[] parts = text.trim().split("[,;\\s]+");
    if (parts.length != 2 || !NUMBER.matcher(parts[0]).matches() || !NUMBER.matcher(parts[1]).matches()) return null;
    return GeoPoint.of(parts[0], parts[1]);
  }

  static GeoPoint fromUrl(String url) {
    Matcher place = PLACE.matcher(url);
    if (place.find()) return GeoPoint.of(place.group(1), place.group(2));
    int q = url.indexOf('?');
    if (q >= 0) {
      for (String param : url.substring(q + 1).split("[&#]")) {
        int eq = param.indexOf('=');
        if (eq <= 0 || !QUERY_KEYS.contains(param.substring(0, eq))) continue;
        String value = param.substring(eq + 1);
        GeoPoint p = pair(value.startsWith("loc:") ? value.substring(4) : value);
        if (p != null) return p;
      }
    }
    Matcher viewport = VIEWPORT.matcher(url);
    if (viewport.find()) return GeoPoint.of(viewport.group(1), viewport.group(2));
    throw new IllegalArgumentException(NO_COORDINATES);
  }
}
