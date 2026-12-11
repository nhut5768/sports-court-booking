package vn.uth.court;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Address lookups for venue pins through a Nominatim (OpenStreetMap) server; no API key.
 * Calls are spaced at least a second apart and cached, as the public server's usage policy asks.
 * Lookups only fill form fields, so any failure is an empty result, never an error for the owner.
 */
@Component
public class VenueGeocoder {
  private static final Logger log = LoggerFactory.getLogger(VenueGeocoder.class);
  private static final long MIN_GAP_MS = 1100;

  /** Address line and district of a pin; either may be null. */
  public record Place(String address, String area) {}

  private final String baseUrl;
  private final String userAgent;
  private final ObjectMapper json;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
  private final ReentrantLock pace = new ReentrantLock();
  private long lastCall;
  private final Map<String, Object> cache = Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<String, Object> eldest) { return size() > 500; }
  });

  public VenueGeocoder(@Value("${app.geocoder.url:https://nominatim.openstreetmap.org}") String baseUrl,
      @Value("${app.geocoder.user-agent:SanNha/1.0 (+https://sannha.site)}") String userAgent, ObjectMapper json) {
    this.baseUrl = baseUrl == null ? "" : Texts.stripTrailing(baseUrl.trim(), "/");
    this.userAgent = userAgent;
    this.json = json;
  }

  public boolean enabled() { return !baseUrl.isEmpty(); }

  /** The street address and district at a pin. */
  public Optional<Place> reverse(GeoPoint p) {
    if (!enabled()) return Optional.empty();
    return cached("r:" + p.text(), Place.class, () -> lookup("/reverse?format=jsonv2&zoom=18&addressdetails=1&accept-language=vi"
        + "&lat=" + p.latitude().toPlainString() + "&lon=" + p.longitude().toPlainString()).map(VenueGeocoder::place));
  }

  /** A pin for a place text when a Google link carries no coordinates; first match in Vietnam. */
  public Optional<GeoPoint> search(String text) {
    String q = VenueAddress.clean(text);
    if (!enabled() || q.isEmpty()) return Optional.empty();
    return cached("s:" + q, GeoPoint.class, () -> lookup("/search?format=jsonv2&limit=1&countrycodes=vn&accept-language=vi&q="
        + URLEncoder.encode(q, StandardCharsets.UTF_8)).flatMap(VenueGeocoder::point));
  }

  /** Found answers are kept; a miss or a failure is asked again next time. */
  private <T> Optional<T> cached(String key, Class<T> type, java.util.function.Supplier<Optional<T>> load) {
    Object hit = cache.get(key);
    if (type.isInstance(hit)) return Optional.of(type.cast(hit));
    Optional<T> found = load.get();
    found.ifPresent(v -> cache.put(key, v));
    return found;
  }

  static Place place(JsonNode body) {
    JsonNode a = body.path("address");
    String ward = first(a, "suburb", "quarter", "village", "town", "hamlet");
    String district = first(a, "city_district", "district", "county", "municipality");
    String address = VenueAddress.fromParts(a.path("house_number").asText(""), first(a, "road", "pedestrian", "footway"), ward, district);
    if (address == null && !body.path("name").asText("").isBlank())
      address = VenueAddress.fromParts("", body.path("name").asText(), ward, district);
    String area = VenueAddress.firstArea(district, a.path("city").asText(""), a.path("town").asText(""));
    return new Place(address, area);
  }

  static Optional<GeoPoint> point(JsonNode body) {
    JsonNode hit = body.isArray() ? body.path(0) : body;
    if (!hit.hasNonNull("lat") || !hit.hasNonNull("lon")) return Optional.empty();
    try {
      return Optional.of(GeoPoint.of(hit.get("lat").asText(), hit.get("lon").asText()));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  private static String first(JsonNode address, String... keys) {
    for (String k : keys) {
      String v = address.path(k).asText("");
      if (!v.isBlank()) return v;
    }
    return "";
  }

  private Optional<JsonNode> lookup(String pathAndQuery) {
    try {
      String body = get(URI.create(baseUrl + pathAndQuery));
      return body == null ? Optional.empty() : Optional.of(json.readTree(body));
    } catch (IOException | RuntimeException e) {
      log.warn("Address lookup failed: {}", e.toString());
      return Optional.empty();
    }
  }

  /** One GET, spaced from the previous one; the body, or null for a non-200 answer. Replaced in tests. */
  String get(URI uri) throws IOException {
    pace.lock();
    try {
      long wait = lastCall + MIN_GAP_MS - System.currentTimeMillis();
      if (wait > 0) Thread.sleep(wait);
      lastCall = System.currentTimeMillis();
      HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(6))
          .header("User-Agent", userAgent).header("Accept", "application/json").GET().build(),
          HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return response.statusCode() == 200 ? response.body() : null;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    } finally {
      pace.unlock();
    }
  }
}
