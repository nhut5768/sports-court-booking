package vn.uth.court;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class VenueAddressTest {
  @Test void recognisesDistrictsButNotWardsOrTheCity() {
    assertThat(VenueAddress.area("Quận 10")).isEqualTo("Quận 10");
    assertThat(VenueAddress.area("Q.7")).isEqualTo("Quận 7");
    assertThat(VenueAddress.area("quận 1")).isEqualTo("Quận 1");
    assertThat(VenueAddress.area("Bình Thạnh")).isEqualTo("Bình Thạnh");
    assertThat(VenueAddress.area("Quận Bình Thạnh")).isEqualTo("Bình Thạnh");
    assertThat(VenueAddress.area("Thành phố Thủ Đức")).isEqualTo("Thủ Đức");
    assertThat(VenueAddress.area("Huyện Củ Chi")).isEqualTo("Củ Chi");
    assertThat(VenueAddress.area("Phường 1")).isNull();
    assertThat(VenueAddress.area("Phường Tân Phú")).isNull();
    assertThat(VenueAddress.area("Quận 13")).isNull();
    assertThat(VenueAddress.area("Thành phố Hồ Chí Minh")).isNull();
    assertThat(VenueAddress.area("Khác")).isNull();
    assertThat(VenueAddress.area(null)).isNull();
  }

  @Test void splitsGooglePlaceTextIntoNameAddressAndArea() {
    var g = VenueAddress.fromPlaceText("Sân cầu lông Kỳ Hòa, 238 Đường 3 Tháng 2, Phường 12, Quận 10, Hồ Chí Minh 700000, Việt Nam");
    assertThat(g.name()).isEqualTo("Sân cầu lông Kỳ Hòa");
    assertThat(g.address()).isEqualTo("238 Đường 3 Tháng 2, Phường 12");
    assertThat(g.area()).isEqualTo("Quận 10");

    var bare = VenueAddress.fromPlaceText("12 Võ Văn Ngân, Linh Chiểu, Thủ Đức, Thành phố Hồ Chí Minh, Vietnam");
    assertThat(bare.name()).isNull();
    assertThat(bare.address()).isEqualTo("12 Võ Văn Ngân, Linh Chiểu");
    assertThat(bare.area()).isEqualTo("Thủ Đức");

    var newStyle = VenueAddress.fromPlaceText("Sân Bình Minh, 5 Lê Lợi, Phường Sài Gòn, Thành phố Hồ Chí Minh");
    assertThat(newStyle.address()).isEqualTo("5 Lê Lợi, Phường Sài Gòn");
    assertThat(newStyle.area()).isNull();

    assertThat(VenueAddress.fromPlaceText("Sân Bình Minh")).isEqualTo(new VenueAddress.Guess("Sân Bình Minh", null, null));
    assertThat(VenueAddress.fromPlaceText(null)).isEqualTo(new VenueAddress.Guess(null, null, null));
  }

  @Test void nearestDistrictForPinsWithoutOneAndKhacOutsideTheCity() {
    assertThat(VenueAddress.nearestArea(GeoPoint.of("10.7760", "106.7010"))).isEqualTo("Quận 1");
    assertThat(VenueAddress.nearestArea(GeoPoint.of("10.8110", "106.7090"))).isEqualTo("Bình Thạnh");
    assertThat(VenueAddress.nearestArea(GeoPoint.of("10.9740", "106.4930"))).isEqualTo("Củ Chi");
    assertThat(VenueAddress.nearestArea(GeoPoint.of("21.0285", "105.8542"))).isEqualTo("Khác");
  }

  @Test void buildsAnAddressLineFromGeocoderParts() {
    assertThat(VenueAddress.fromParts("12", "Võ Văn Ngân", "Phường Linh Chiểu", "Thành phố Thủ Đức")).isEqualTo("12 Võ Văn Ngân, Phường Linh Chiểu");
    assertThat(VenueAddress.fromParts("", "Lê Lợi", "Phường Sài Gòn", "")).isEqualTo("Lê Lợi, Phường Sài Gòn");
    assertThat(VenueAddress.fromParts("", "", "", "")).isNull();
  }

  static final String REVERSE = """
      {"lat":"10.8501","lon":"106.7712","name":"","display_name":"12, Võ Văn Ngân, Phường Linh Chiểu, Thành phố Thủ Đức, Thành phố Hồ Chí Minh, 71308, Việt Nam",
       "address":{"house_number":"12","road":"Võ Văn Ngân","suburb":"Phường Linh Chiểu","city":"Thành phố Thủ Đức",
                  "state":"Thành phố Hồ Chí Minh","postcode":"71308","country":"Việt Nam","country_code":"vn"}}""";

  @Test void geocoderReadsNominatimAnswersAndCachesHits() {
    List<URI> calls = new ArrayList<>();
    VenueGeocoder geocoder = new VenueGeocoder("https://geo.example/", "test-agent", new ObjectMapper()) {
      @Override String get(URI uri) {
        calls.add(uri);
        if (uri.getPath().equals("/reverse")) return REVERSE;
        return uri.getQuery().contains("Kỳ") ? "[{\"lat\":\"10.7790\",\"lon\":\"106.6660\"}]" : "[]";
      }
    };
    GeoPoint pin = GeoPoint.of("10.8501", "106.7712");
    assertThat(geocoder.reverse(pin)).contains(new VenueGeocoder.Place("12 Võ Văn Ngân, Phường Linh Chiểu", "Thủ Đức"));
    assertThat(geocoder.reverse(pin)).isPresent();
    assertThat(calls).hasSize(1);
    assertThat(calls.get(0).toString()).startsWith("https://geo.example/reverse?").contains("lat=10.850100", "lon=106.771200", "accept-language=vi");
    assertThat(geocoder.search("Sân Kỳ Hòa, Quận 10").map(GeoPoint::text)).contains("10.779000,106.666000");
    assertThat(geocoder.search("không có")).isEmpty();
    assertThat(geocoder.search("không có")).isEmpty();
    assertThat(calls).hasSize(4);
  }

  @Test void geocoderFailuresAreEmptyAndBlankUrlDisablesIt() {
    VenueGeocoder failing = new VenueGeocoder("https://geo.example", "test-agent", new ObjectMapper()) {
      @Override String get(URI uri) { return "not json"; }
    };
    assertThat(failing.reverse(GeoPoint.of("10.85", "106.77"))).isEmpty();
    VenueGeocoder off = new VenueGeocoder(" ", "test-agent", new ObjectMapper()) {
      @Override String get(URI uri) { throw new AssertionError("must not call"); }
    };
    assertThat(off.enabled()).isFalse();
    assertThat(off.reverse(GeoPoint.of("10.85", "106.77"))).isEmpty();
    assertThat(off.search("Sân")).isEmpty();
  }

  @Test void locatorPrefersGoogleTextAndFillsGapsFromTheGeocoder() {
    var parser = new MapLocationParser(new GoogleMapsLinkResolver() {
      @Override public String expand(String shortUrl) {
        return shortUrl.endsWith("/withText")
            ? "https://maps.google.com/?q=S%C3%A2n+K%E1%BB%B3+H%C3%B2a,+238+%C4%90%C6%B0%E1%BB%9Dng+3+Th%C3%A1ng+2,+Ph%C6%B0%E1%BB%9Dng+12,+Qu%E1%BA%ADn+10,+H%E1%BB%93+Ch%C3%AD+Minh&ftid=0x0:0x1"
            : "https://www.google.com/maps/place/S%C3%A2n+B%C3%ACnh+Minh/@10.85,106.77,17z/data=!3d10.8501!4d106.7712";
      }
    });
    List<String> asked = new ArrayList<>();
    var geocoder = new VenueGeocoder("https://geo.example", "test-agent", new ObjectMapper()) {
      @Override public Optional<Place> reverse(GeoPoint p) { asked.add("reverse " + p.text()); return Optional.of(new Place("12 Võ Văn Ngân, Phường Linh Chiểu", null)); }
      @Override public Optional<GeoPoint> search(String text) { asked.add("search " + text); return Optional.of(GeoPoint.of("10.7790", "106.6660")); }
    };
    var locator = new VenueLocator(parser, geocoder);

    var pinned = locator.locate("https://maps.app.goo.gl/pinned", true).orElseThrow();
    assertThat(pinned.point().text()).isEqualTo("10.850100,106.771200");
    assertThat(pinned.name()).isEqualTo("Sân Bình Minh");
    assertThat(pinned.address()).isEqualTo("12 Võ Văn Ngân, Phường Linh Chiểu");
    assertThat(pinned.area()).isEqualTo("Thủ Đức");
    assertThat(pinned.approximate()).isFalse();

    var fromText = locator.locate("https://maps.app.goo.gl/withText", true).orElseThrow();
    assertThat(fromText.approximate()).isTrue();
    assertThat(fromText.point().text()).isEqualTo("10.779000,106.666000");
    assertThat(fromText.name()).isEqualTo("Sân Kỳ Hòa");
    assertThat(fromText.address()).isEqualTo("238 Đường 3 Tháng 2, Phường 12");
    assertThat(fromText.area()).isEqualTo("Quận 10");
    assertThat(asked).containsExactly("reverse 10.850100,106.771200", "search Sân Kỳ Hòa, 238 Đường 3 Tháng 2, Phường 12, Quận 10, Hồ Chí Minh");

    asked.clear();
    assertThat(locator.locate("10.85, 106.77", false).orElseThrow().address()).isNull();
    assertThat(asked).isEmpty();
    assertThat(locator.locate(" ", true)).isEmpty();
  }

  @Test void locatorExplainsWhenNothingCanBeFound() {
    var parser = new MapLocationParser(new GoogleMapsLinkResolver());
    var geocoder = new VenueGeocoder("", "test-agent", new ObjectMapper());
    var locator = new VenueLocator(parser, geocoder);
    assertThatThrownBy(() -> locator.locate("https://www.google.com/maps/place/S%C3%A2n+B%C3%ACnh+Minh", true))
        .hasMessageContaining("không chứa tọa độ");
    assertThatThrownBy(() -> locator.locate("https://evil.example/maps?q=10.7,106.7", true)).hasMessageContaining("Google Maps");
  }
}
