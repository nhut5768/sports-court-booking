package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","app.storage.mode=database",
    "app.upload-dir=${java.io.tmpdir}/san-nha-venue-location-tests",
    "spring.datasource.url=jdbc:h2:mem:venue_location;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@AutoConfigureMockMvc @ActiveProfiles("demo") @Transactional
class VenueLocationIntegrationTest {
  @Autowired MockMvc mvc; @Autowired BookingService service; @Autowired VenueService venueService;
  @Autowired AccountRepository accounts; @Autowired VenueRepository venues;
  @MockitoBean VenueGeocoder geocoder;
  Account owner,other;Court court;Venue venue;

  Account account(String role,String name,String phone){var a=new Account();a.setEmail(name+"@venue-location.test");a.setName(name);a.setPhone(phone);a.setRole(role);a.setPassword("test-only");TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);}
  @BeforeEach void setup(){
    owner=account("OWNER","owner","0900000011");other=account("OWNER","other","0900000012");
    var f=new CourtForm();f.setVenueName("Bình Minh");f.setCourtCount(1);f.setSport("Cầu lông");f.setArea("Thủ Đức");f.setAddress("12 Võ Văn Ngân");f.setPrice(new BigDecimal("100000"));
    court=service.saveCourt(null,f,owner,List.of());venue=court.getVenue();
  }
  MockHttpServletRequestBuilder as(Account a,MockHttpServletRequestBuilder r){return r.with(user(a.getEmail()).roles("OWNER")).with(csrf());}
  Venue reload(){return venues.findById(venue.getId()).orElseThrow();}
  MockHttpServletRequestBuilder settings(String map){
    return as(owner,post("/owner/venues/"+venue.getId()+"/settings")).param("name","Bình Minh").param("address","12 Võ Văn Ngân").param("area","Thủ Đức").param("mapLocation",map);
  }

  @Test void ownerCreatesVenueWithGoogleMapsLinkAndSeesItPinned() throws Exception {
    mvc.perform(as(owner,post("/owner/venues")).param("name","Sân mới").param("address","1 Lê Lợi").param("area","Quận 7")
        .param("mapLocation","https://www.google.com/maps/place/San/@10.70,106.72,17z/data=!3d10.7012345!4d106.7254321"))
      .andExpect(status().is3xxRedirection());
    Venue created=venues.findByOwnerIdOrderByIdDesc(owner.getId()).get(0);
    assertThat(created.getName()).isEqualTo("Sân mới");
    assertThat(created.getLocation().text()).isEqualTo("10.701235,106.725432");
    mvc.perform(as(owner,get("/owner/venues/"+created.getId())))
      .andExpect(content().string(containsString("Xem vị trí trên Google Maps")))
      .andExpect(content().string(containsString("query=10.701235%2C106.725432")));
  }

  @Test void ownerPinsUpdatesAndRemovesLocation() throws Exception {
    mvc.perform(settings("10.850000, 106.770000")).andExpect(status().is3xxRedirection());
    assertThat(reload().getLocation().text()).isEqualTo("10.850000,106.770000");
    mvc.perform(as(owner,get("/owner/venues/"+venue.getId()).param("panel","venue")))
      .andExpect(content().string(containsString("value=\"10.850000, 106.770000\"")))
      .andExpect(content().string(containsString("q=10.850000%2C106.770000&amp;z=17&amp;hl=vi&amp;output=embed")));
    mvc.perform(settings("")).andExpect(status().is3xxRedirection());
    assertThat(reload().hasLocation()).isFalse();
  }

  @Test void invalidLinkKeepsTheOldPinAndExplainsTheProblem() throws Exception {
    mvc.perform(settings("10.85, 106.77")).andExpect(status().is3xxRedirection());
    mvc.perform(settings("https://evil.example/@10.1,106.1")).andExpect(status().isOk())
      .andExpect(content().string(containsString("Chỉ nhận link từ Google Maps.")));
    mvc.perform(settings("48.8584, 2.2945")).andExpect(status().isOk())
      .andExpect(content().string(containsString("ngoài Việt Nam")));
    assertThat(reload().getLocation().text()).isEqualTo("10.850000,106.770000");
  }

  @Test void pastingALinkReturnsPinAddressAndAreaForTheForm() throws Exception {
    when(geocoder.reverse(any())).thenReturn(Optional.of(new VenueGeocoder.Place("5 Lê Lợi, Phường Bến Nghé", "Quận 1")));
    mvc.perform(as(owner,get("/owner/venues/locate")).param("link","https://www.google.com/maps/place/S%C3%A2n+L%C3%AA+L%E1%BB%A3i/@10.77,106.70,17z/data=!3d10.776889!4d106.700806"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.mapLocation").value("10.776889, 106.700806"))
      .andExpect(jsonPath("$.name").value("Sân Lê Lợi"))
      .andExpect(jsonPath("$.address").value("5 Lê Lợi, Phường Bến Nghé"))
      .andExpect(jsonPath("$.area").value("Quận 1"))
      .andExpect(jsonPath("$.approximate").value(false))
      .andExpect(jsonPath("$.embedUrl").value("https://www.google.com/maps?q=10.776889%2C106.700806&z=17&hl=vi&output=embed"));
    mvc.perform(as(owner,get("/owner/venues/locate")).param("link","https://evil.example/@10.1,106.1"))
      .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Chỉ nhận link từ Google Maps."));
    mvc.perform(get("/owner/venues/locate").param("link","10.85, 106.77")).andExpect(status().isUnauthorized());
  }

  @Test void savingWithOnlyTheLinkFillsAddressAndArea() throws Exception {
    when(geocoder.reverse(any())).thenReturn(Optional.of(new VenueGeocoder.Place("5 Lê Lợi, Phường Bến Nghé", null)));
    mvc.perform(as(owner,post("/owner/venues")).param("name","Sân dán link").param("address","").param("area","").param("mapLocation","10.776889, 106.700806"))
      .andExpect(status().is3xxRedirection());
    Venue created=venues.findByOwnerIdOrderByIdDesc(owner.getId()).get(0);
    assertThat(created.getAddress()).isEqualTo("5 Lê Lợi, Phường Bến Nghé");
    assertThat(created.getArea()).isEqualTo("Quận 1");
    assertThat(created.getLocation().text()).isEqualTo("10.776889,106.700806");
    mvc.perform(as(owner,post("/owner/venues")).param("name","Sân thiếu").param("address","").param("area","").param("mapLocation",""))
      .andExpect(status().isOk())
      .andExpect(model().attributeHasFieldErrors("venueForm","address","area"))
      .andExpect(content().string(containsString("dán link Google Maps để hệ thống tự điền")));
  }

  @Test void addressTheOwnerTypedIsKeptWithoutALookup() throws Exception {
    mvc.perform(settings("10.850000, 106.770000")).andExpect(status().is3xxRedirection());
    assertThat(reload().getAddress()).isEqualTo("12 Võ Văn Ngân");
    verify(geocoder,never()).reverse(any());
    verify(geocoder,never()).search(any());
  }

  @Test void venueFormsCarryTheDraggablePinMap() throws Exception {
    for(var page:List.of(get("/owner/venues").param("create","true"),get("/owner/venues/"+venue.getId()).param("panel","venue")))
      mvc.perform(as(owner,page)).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-pin-map")))
        .andExpect(content().string(containsString("/vendor/leaflet/leaflet.js")))
        .andExpect(content().string(containsString("/vendor/leaflet/leaflet.css")));
    // Leaflet đoán đường dẫn icon ghim từ tên file trong CSS: không được gắn mã băm, nếu không ghim không hiện.
    mvc.perform(get("/vendor/leaflet/leaflet.css")).andExpect(status().isOk()).andExpect(content().string(containsString("marker-icon.png)"))).andExpect(content().string(org.hamcrest.Matchers.not(containsString("marker-icon-"))));
    mvc.perform(get("/vendor/leaflet/leaflet.js")).andExpect(status().isOk());
    mvc.perform(get("/vendor/leaflet/images/marker-icon.png")).andExpect(status().isOk());
  }

  @Test void legacyUpdateKeepsThePin() {
    venueService.update(venue.getId(),"Bình Minh","12 Võ Văn Ngân","Thủ Đức",GeoPoint.of("10.85","106.77"),owner);
    venueService.update(venue.getId(),"Bình Minh 2","12 Võ Văn Ngân","Thủ Đức",owner);
    assertThat(reload().getName()).isEqualTo("Bình Minh 2");
    assertThat(reload().getLocation().text()).isEqualTo("10.850000,106.770000");
  }

  @Test void otherOwnerCannotChangeThePin() throws Exception {
    mvc.perform(as(other,post("/owner/venues/"+venue.getId()+"/settings")).param("name","x").param("address","y").param("area","Thủ Đức").param("mapLocation","10.9, 106.8"))
      .andExpect(status().isForbidden());
    assertThat(reload().hasLocation()).isFalse();
  }

  @Test void customerCourtPageShowsPinnedMapAndDirections() throws Exception {
    venueService.update(venue.getId(),"Bình Minh","12 Võ Văn Ngân","Thủ Đức",GeoPoint.of("10.850000","106.770000"),owner);
    mvc.perform(get("/courts/"+court.getId())).andExpect(status().isOk())
      .andExpect(content().string(containsString("id=\"court-location\"")))
      .andExpect(content().string(containsString("src=\"https://www.google.com/maps?q=10.850000%2C106.770000&amp;z=17&amp;hl=vi&amp;output=embed\"")))
      .andExpect(content().string(containsString("https://www.google.com/maps/dir/?api=1&amp;destination=10.850000%2C106.770000")))
      .andExpect(content().string(not(containsString("Vị trí ước tính theo địa chỉ"))));
  }

  @Test void customerCourtPageFallsBackToAddressWhenNotPinned() throws Exception {
    mvc.perform(get("/courts/"+court.getId())).andExpect(status().isOk())
      .andExpect(content().string(containsString("Vị trí ước tính theo địa chỉ")))
      .andExpect(content().string(containsString("q=12+V%C3%B5+V%C4%83n+Ng%C3%A2n")));
  }
}
