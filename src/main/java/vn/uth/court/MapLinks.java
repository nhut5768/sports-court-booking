package vn.uth.court;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Google Maps URLs for a venue. Uses the public Maps URLs (no API key): the embed shows the pin, or a search for
 * the address when the owner has not pinned the venue yet.
 */
public record MapLinks(String embedUrl, String openUrl, String directionsUrl, boolean pinned) {
  public static MapLinks of(GeoPoint pin, String address) {
    boolean pinned = pin != null;
    String q = enc(pinned ? pin.text() : address == null ? "" : address + ", Việt Nam");
    return new MapLinks(
        "https://www.google.com/maps?q=" + q + (pinned ? "&z=17" : "") + "&hl=vi&output=embed",
        "https://www.google.com/maps/search/?api=1&query=" + q,
        "https://www.google.com/maps/dir/?api=1&destination=" + q,
        pinned);
  }

  private static String enc(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
