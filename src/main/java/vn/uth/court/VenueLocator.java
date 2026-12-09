package vn.uth.court;

import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * From a pasted Google Maps link (or "lat, lng") to everything the venue form needs: the pin, the address line,
 * the district and, when Google names the place, its name. Google's own place text wins; the geocoder fills gaps.
 */
@Service
public class VenueLocator {
  /** approximate: the link had no coordinates, so the pin comes from searching its address. */
  public record Located(GeoPoint point, String name, String address, String area, boolean approximate) {}

  private final MapLocationParser parser;
  private final VenueGeocoder geocoder;

  public VenueLocator(MapLocationParser parser, VenueGeocoder geocoder) {
    this.parser = parser;
    this.geocoder = geocoder;
  }

  /**
   * Empty for blank input. withAddress=false only needs the pin and skips the address lookup.
   * Throws IllegalArgumentException with a message for the owner when no pin can be found.
   */
  public Optional<Located> locate(String input, boolean withAddress) {
    MapLocationParser.Link link = parser.read(input);
    if (link == null) return Optional.empty();
    GeoPoint point = link.point();
    boolean approximate = false;
    if (point == null) {
      point = geocoder.search(link.placeText()).orElseThrow(() -> new IllegalArgumentException(MapLocationParser.NO_COORDINATES));
      approximate = true;
    }
    VenueAddress.Guess google = VenueAddress.fromPlaceText(link.placeText());
    if (!withAddress) return Optional.of(new Located(point, google.name(), google.address(), google.area(), approximate));
    String address = google.address(), area = google.area();
    if (address == null || area == null) {
      Optional<VenueGeocoder.Place> found = geocoder.reverse(point);
      if (address == null) address = found.map(VenueGeocoder.Place::address).orElse(null);
      if (area == null) area = found.map(VenueGeocoder.Place::area).orElse(null);
    }
    if (area == null) area = VenueAddress.nearestArea(point);
    return Optional.of(new Located(point, google.name(), address, area, approximate));
  }
}
