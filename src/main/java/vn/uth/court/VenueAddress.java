package vn.uth.court;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns what Google Maps or the geocoder says about a place into the venue form's fields:
 * an address line ("12 Võ Văn Ngân, Phường Linh Chiểu") and one of {@link AppConstants#AREAS}.
 */
final class VenueAddress {
  private VenueAddress() {}

  /** What a Google Maps place text gives: each part may be null. */
  record Guess(String name, String address, String area) {}

  private static final Pattern NUMBERED = Pattern.compile("(?iu)^(?:quận|q\\.?)\\s*(\\d{1,2})$");
  private static final Pattern DISTRICT_PREFIX = Pattern.compile("(?iu)^(?:quận|huyện|thành phố|tp\\.?|thị xã)\\s+");
  private static final Pattern WARD_PREFIX = Pattern.compile("(?iu)^(?:phường|xã|thị trấn|p\\.)\\s*");
  private static final Pattern COUNTRY = Pattern.compile("(?iu)^(?:việt nam|vietnam|viet nam)$");
  private static final Pattern POSTCODE = Pattern.compile("^\\d{5,6}$");
  private static final Pattern CITY = Pattern.compile("(?iu)^(?:thành phố\\s+|tp\\.?\\s*)?(?:hồ chí minh|ho chi minh(?: city)?|hcm)(?:\\s+\\d{5,6})?$");
  private static final Pattern STREETISH = Pattern.compile("(?iu)^(?:\\d|số\\s|đường\\s|hẻm\\s|ngõ\\s|kiệt\\s|lô\\s|kp\\.?\\s|khu phố\\s|ấp\\s|tổ\\s)");

  /** Old district centres of Ho Chi Minh City, for a pin whose address names no district (post-2025 addresses). */
  private static final Map<String, double[]> CENTRES = Map.ofEntries(
      Map.entry("Quận 1", new double[]{10.7756, 106.7004}), Map.entry("Quận 2", new double[]{10.7872, 106.7498}),
      Map.entry("Quận 3", new double[]{10.7843, 106.6844}), Map.entry("Quận 4", new double[]{10.7579, 106.7013}),
      Map.entry("Quận 5", new double[]{10.7540, 106.6634}), Map.entry("Quận 6", new double[]{10.7480, 106.6352}),
      Map.entry("Quận 7", new double[]{10.7340, 106.7218}), Map.entry("Quận 8", new double[]{10.7240, 106.6286}),
      Map.entry("Quận 9", new double[]{10.8428, 106.8287}), Map.entry("Quận 10", new double[]{10.7746, 106.6670}),
      Map.entry("Quận 11", new double[]{10.7629, 106.6501}), Map.entry("Quận 12", new double[]{10.8672, 106.6413}),
      Map.entry("Bình Thạnh", new double[]{10.8106, 106.7091}), Map.entry("Bình Tân", new double[]{10.7652, 106.6038}),
      Map.entry("Gò Vấp", new double[]{10.8387, 106.6653}), Map.entry("Phú Nhuận", new double[]{10.7992, 106.6803}),
      Map.entry("Tân Bình", new double[]{10.8015, 106.6527}), Map.entry("Tân Phú", new double[]{10.7918, 106.6278}),
      Map.entry("Thủ Đức", new double[]{10.8494, 106.7537}), Map.entry("Bình Chánh", new double[]{10.6875, 106.5938}),
      Map.entry("Cần Giờ", new double[]{10.4113, 106.9547}), Map.entry("Củ Chi", new double[]{10.9733, 106.4932}),
      Map.entry("Hóc Môn", new double[]{10.8892, 106.5950}), Map.entry("Nhà Bè", new double[]{10.6952, 106.7048}));

  static String clean(String value) {
    if (value == null) return "";
    return Normalizer.normalize(value, Normalizer.Form.NFC).replaceAll("\\s+", " ").trim();
  }

  /** "Quận 10", "Q.10", "Bình Thạnh", "Quận Bình Thạnh", "Thành phố Thủ Đức" → area; wards and the city → null. */
  static String area(String value) {
    String v = clean(value);
    if (v.isEmpty() || WARD_PREFIX.matcher(v).find()) return null;
    Matcher numbered = NUMBERED.matcher(v);
    if (numbered.matches()) {
      String a = "Quận " + Integer.parseInt(numbered.group(1));
      return AppConstants.AREAS.contains(a) ? a : null;
    }
    String name = DISTRICT_PREFIX.matcher(v).replaceFirst("");
    for (String a : AppConstants.AREAS)
      if (!a.startsWith("Quận ") && !"Khác".equals(a) && a.toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))) return a;
    return null;
  }

  /** First of the values that names a district. */
  static String firstArea(String... values) {
    for (String v : values) {
      String a = area(v);
      if (a != null) return a;
    }
    return null;
  }

  /** Inside Ho Chi Minh City: the district whose old centre is nearest; elsewhere "Khác". */
  static String nearestArea(GeoPoint p) {
    double lat = p.latitude().doubleValue(), lng = p.longitude().doubleValue();
    if (lat < 10.33 || lat > 11.17 || lng < 106.35 || lng > 107.05) return "Khác";
    String best = "Khác";
    double bestDistance = Double.MAX_VALUE;
    double scale = Math.cos(Math.toRadians(lat));
    for (var e : CENTRES.entrySet()) {
      double dLat = lat - e.getValue()[0], dLng = (lng - e.getValue()[1]) * scale;
      double d = dLat * dLat + dLng * dLng;
      if (d < bestDistance) { bestDistance = d; best = e.getKey(); }
    }
    return best;
  }

  /**
   * Google's place text: "Sân cầu lông Kỳ Hòa, 238 Đường 3 Tháng 2, Phường 12, Quận 10, Hồ Chí Minh 700000, Việt Nam",
   * a bare name ("Sân cầu lông Kỳ Hòa") or a bare address ("12 Nguyễn Huệ, Bến Nghé, Quận 1, Hồ Chí Minh").
   */
  static Guess fromPlaceText(String text) {
    String t = clean(text);
    if (t.isEmpty()) return new Guess(null, null, null);
    List<String> parts = new ArrayList<>();
    for (String p : t.split(",")) if (!clean(p).isEmpty()) parts.add(clean(p));
    if (parts.size() == 1) return STREETISH.matcher(parts.get(0)).find()
        ? new Guess(null, limit(parts.get(0)), null) : new Guess(limit(parts.get(0), 100), null, null);
    String name = STREETISH.matcher(parts.get(0)).find() ? null : parts.remove(0);
    while (!parts.isEmpty()) {
      String last = parts.get(parts.size() - 1);
      if (COUNTRY.matcher(last).matches() || POSTCODE.matcher(last).matches() || CITY.matcher(last).matches()) parts.remove(parts.size() - 1);
      else break;
    }
    String area = null;
    for (int i = parts.size() - 1; i >= 0 && area == null; i--) {
      area = area(parts.get(i));
      if (area != null && i > 0) parts.remove(i);
    }
    String address = parts.isEmpty() ? null : limit(String.join(", ", parts));
    return new Guess(name == null ? null : limit(name, 100), address, area);
  }

  /** Address line from a geocoder's structured address; null when it has nothing usable. */
  static String fromParts(String houseNumber, String road, String ward, String district) {
    List<String> parts = new ArrayList<>();
    String street = (clean(houseNumber) + " " + clean(road)).trim();
    if (!clean(road).isEmpty()) parts.add(street);
    if (!clean(ward).isEmpty()) parts.add(clean(ward));
    if (!clean(district).isEmpty() && area(district) == null) parts.add(clean(district));
    return parts.isEmpty() ? null : limit(String.join(", ", parts));
  }

  private static String limit(String s) { return limit(s, 250); }

  private static String limit(String s, int max) { return s.length() <= max ? s : s.substring(0, max).trim(); }
}
