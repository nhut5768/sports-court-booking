package vn.uth.court;

import static org.assertj.core.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MapLocationParserTest {
  final List<String> expanded = new ArrayList<>();
  final MapLocationParser parser = new MapLocationParser(new GoogleMapsLinkResolver() {
    @Override public String expand(String shortUrl) {
      expanded.add(shortUrl);
      return "https://www.google.com/maps/place/S%C3%A2n+B%C3%ACnh+Minh/@10.8500000,106.7700000,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d10.8512345!4d106.7712345";
    }
  });

  String text(String input) { return parser.parse(input).orElseThrow().text(); }

  @Test void blankMeansNoPin() {
    assertThat(parser.parse(null)).isEmpty();
    assertThat(parser.parse("   ")).isEmpty();
  }

  @Test void readsPlainCoordinatesInCommonForms() {
    assertThat(text("10.776889, 106.700806")).isEqualTo("10.776889,106.700806");
    assertThat(text("10.776889,106.700806")).isEqualTo("10.776889,106.700806");
    assertThat(text("10.776889 106.700806")).isEqualTo("10.776889,106.700806");
    assertThat(text(" 21.0285;105.8542 ")).isEqualTo("21.028500,105.854200");
    assertThat(text("10.12345678, 106.98765432")).isEqualTo("10.123457,106.987654");
  }

  @Test void prefersTheExactPlacePinOverTheViewportCentre() {
    assertThat(text("https://www.google.com/maps/place/San/@10.85,106.77,17z/data=!3m1!4b1!3d10.8512345!4d106.7712345"))
        .isEqualTo("10.851235,106.771235");
  }

  @Test void readsQueryAndViewportLinks() {
    assertThat(text("https://www.google.com/maps?q=10.7769,106.7009")).isEqualTo("10.776900,106.700900");
    assertThat(text("https://maps.google.com/?q=10.7769%2C106.7009&z=17")).isEqualTo("10.776900,106.700900");
    assertThat(text("https://www.google.com/maps/search/?api=1&query=21.0285,105.8542")).isEqualTo("21.028500,105.854200");
    assertThat(text("https://www.google.com.vn/maps/@16.0544,108.2022,15z")).isEqualTo("16.054400,108.202200");
  }

  @Test void expandsShareLinksOnlyForGoogleShortHosts() {
    assertThat(text("https://maps.app.goo.gl/AbCdEf123")).isEqualTo("10.851235,106.771235");
    assertThat(expanded).containsExactly("https://maps.app.goo.gl/AbCdEf123");
    assertThatThrownBy(() -> parser.parse("https://bit.ly/abc")).hasMessageContaining("Google Maps");
    assertThatThrownBy(() -> parser.parse("https://evil.example/maps?q=10.7,106.7")).hasMessageContaining("Google Maps");
    assertThatThrownBy(() -> parser.parse("https://google.com.evil.example/maps/@10.7,106.7")).hasMessageContaining("Google Maps");
    assertThat(expanded).hasSize(1);
  }

  @Test void rejectsLinksWithoutCoordinatesAndPlacesOutsideVietnam() {
    assertThatThrownBy(() -> parser.parse("https://www.google.com/maps/place/S%C3%A2n+B%C3%ACnh+Minh"))
        .hasMessageContaining("không chứa tọa độ");
    assertThatThrownBy(() -> parser.parse("48.8584, 2.2945")).hasMessageContaining("ngoài Việt Nam");
    assertThatThrownBy(() -> parser.parse("106.700806, 10.776889")).hasMessageContaining("đảo thứ tự");
    assertThatThrownBy(() -> parser.parse("Sân gần chợ Bến Thành")).hasMessageContaining("https://");
    assertThatThrownBy(() -> parser.parse("javascript:alert(1)")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test void googleHostCheckAcceptsOnlyGoogleDomains() {
    assertThat(GoogleMapsLinkResolver.isGoogleHost("www.google.com")).isTrue();
    assertThat(GoogleMapsLinkResolver.isGoogleHost("maps.google.com.vn")).isTrue();
    assertThat(GoogleMapsLinkResolver.isGoogleHost("maps.app.goo.gl")).isTrue();
    assertThat(GoogleMapsLinkResolver.isGoogleHost("google.com.evil.example")).isFalse();
    assertThat(GoogleMapsLinkResolver.isGoogleHost("notgoogle.com")).isFalse();
    assertThat(GoogleMapsLinkResolver.isGoogleHost(null)).isFalse();
  }

  @Test void shortLinkResolverRefusesNonGoogleRedirectTargetsWithoutNetwork() {
    assertThatThrownBy(() -> new GoogleMapsLinkResolver().expand("http://maps.app.goo.gl/x")).hasMessageContaining("Google Maps");
    assertThat(new GoogleMapsLinkResolver().expand("https://www.google.com/maps/@10.7,106.7,15z")).isEqualTo("https://www.google.com/maps/@10.7,106.7,15z");
  }

  @Test void mapLinksUsePinOrAddress() {
    var pinned = MapLinks.of(GeoPoint.of("10.776889", "106.700806"), "1 Lê Lợi");
    assertThat(pinned.pinned()).isTrue();
    assertThat(pinned.embedUrl()).isEqualTo("https://www.google.com/maps?q=10.776889%2C106.700806&z=17&hl=vi&output=embed");
    assertThat(pinned.directionsUrl()).isEqualTo("https://www.google.com/maps/dir/?api=1&destination=10.776889%2C106.700806");
    var byAddress = MapLinks.of(null, "1 Lê Lợi, Quận 1");
    assertThat(byAddress.pinned()).isFalse();
    assertThat(byAddress.embedUrl()).startsWith("https://www.google.com/maps?q=1+L%C3%AA+L%E1%BB%A3i%2C+Qu%E1%BA%ADn+1%2C+Vi%E1%BB%87t+Nam&hl=vi");
  }
}
