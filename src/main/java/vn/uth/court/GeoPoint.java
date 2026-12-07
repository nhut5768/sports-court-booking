package vn.uth.court;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** A venue pin in WGS84 degrees, rounded to 6 decimals (about 0.1 m). */
public record GeoPoint(BigDecimal latitude, BigDecimal longitude) {
  // Mainland Vietnam and its islands, with a margin; catches swapped or foreign coordinates.
  static final double MIN_LAT = 6.0, MAX_LAT = 24.0, MIN_LNG = 102.0, MAX_LNG = 118.0;

  public static GeoPoint of(String latitude, String longitude) {
    BigDecimal lat, lng;
    try {
      lat = new BigDecimal(latitude).setScale(6, RoundingMode.HALF_UP);
      lng = new BigDecimal(longitude).setScale(6, RoundingMode.HALF_UP);
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Tọa độ không hợp lệ.");
    }
    double a = lat.doubleValue(), b = lng.doubleValue();
    if (a >= MIN_LNG && a <= MAX_LNG && b >= MIN_LAT && b <= MAX_LAT)
      throw new IllegalArgumentException("Tọa độ bị đảo thứ tự: nhập vĩ độ trước (khoảng 8–23), kinh độ sau (khoảng 102–110).");
    if (a < MIN_LAT || a > MAX_LAT || b < MIN_LNG || b > MAX_LNG)
      throw new IllegalArgumentException("Vị trí nằm ngoài Việt Nam. Kiểm tra lại link hoặc tọa độ của sân.");
    return new GeoPoint(lat, lng);
  }

  /** "10.776889,106.700806": the form Google Maps accepts in search and directions. */
  public String text() {
    return latitude.toPlainString() + "," + longitude.toPlainString();
  }
}
