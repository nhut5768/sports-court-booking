package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","app.storage.mode=database",
    "app.upload-dir=${java.io.tmpdir}/san-nha-owner-venue-tests",
    "spring.datasource.url=jdbc:h2:mem:owner_venues;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@AutoConfigureMockMvc @ActiveProfiles("demo") @Transactional
class OwnerVenueIntegrationTest {
  @Autowired MockMvc mvc; @Autowired BookingService service; @Autowired VenueService venueService;
  @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired VenueRepository venues;
  @Autowired BookingRepository bookings; @Autowired CourtImageRepository images;
  Account owner,other,guest;Court first,second,foreign;Venue venue,empty;LocalDate day;
  Account account(String role,String name){var a=new Account();a.setEmail(name+"@owner-venue.test");a.setName(name);a.setPhone("090000000"+(name.equals("owner")?"1":name.equals("other")?"2":"3"));a.setRole(role);a.setPassword("test-only");TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);}
  CourtForm form(String name,int count){var f=new CourtForm();f.setVenueName("Bình Minh");f.setName(name);f.setCourtCount(count);f.setSport("Cầu lông");f.setArea("Thủ Đức");f.setAddress("123 địa chỉ QA");f.setPrice(new BigDecimal("100000"));return f;}
  @BeforeEach void setup(){
    owner=account("OWNER","owner");other=account("OWNER","other");guest=account("CUSTOMER","guest");
    first=service.saveCourt(null,form(null,2),owner,List.of());venue=first.getVenue();
    second=courts.findByVenueIdOrderByIdAsc(venue.getId()).get(1);foreign=service.saveCourt(null,form("FOREIGN_SECRET",1),other,List.of());
    empty=venueService.create("Địa điểm trống","Địa chỉ trống","Quận 7",owner);day=service.today().plusDays(1);
  }
  String base(){return "/owner/venues/"+venue.getId();}
  MockHttpServletRequestBuilder asOwner(MockHttpServletRequestBuilder request){return request.with(user(owner.getEmail()).roles("OWNER")).with(csrf());}
  MockHttpServletRequestBuilder fields(MockHttpServletRequestBuilder request){return request.param("sport","Cầu lông").param("area","Thủ Đức").param("address","123 địa chỉ QA").param("openHour","6").param("closeHour","22").param("active","true").param("date",day.toString()).with(r->{if(r.getParameter("price")==null)r.setParameter("price","100000");if(r.getParameter("venueId")==null)r.setParameter("venueId",venue.getId().toString());return r;});}
  @Test void cardsAreUniqueOwnedAndIncludeEmptyVenues() throws Exception {
    var result=mvc.perform(asOwner(get("/owner/venues"))).andExpect(status().isOk()).andExpect(model().attribute("venueCards",org.hamcrest.Matchers.hasSize(2))).andReturn();
    String html=result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    assertThat(html).contains("2 sân con","0 sân con","Chưa có sân con","Thêm địa điểm").doesNotContain("FOREIGN_SECRET","owner-courts-table");
    assertThat(html.split("data-venue-id=\""+venue.getId()+"\"",-1)).hasSize(2);
    mvc.perform(asOwner(get("/owner").param("view","courts"))).andExpect(view().name("owner-venues"));
  }
  @SuppressWarnings("unchecked")
  @Test void selectingChildChangesPriceStatusAndCalendarWithoutChangingDay() throws Exception {
    var f=new CourtForm(service.loadDetails(second.getId()));f.setPrice(new BigDecimal("175000"));f.setPeakStart(18);f.setPeakEnd(20);f.setPeakPrice(new BigDecimal("230000"));service.saveCourt(second.getId(),f,owner,List.of());
    service.toggleBlock(first.getId(),day,10,owner);
    var a=mvc.perform(asOwner(get(base()).param("courtId",first.getId().toString()).param("date",day.toString()))).andExpect(status().isOk()).andExpect(model().attribute("scheduleDate",day)).andReturn();
    assertThat((List<BookingService.Slot>)a.getModelAndView().getModel().get("ownerSlots")).anyMatch(s->s.hour()==10&&s.state().equals("BLOCKED"));
    var b=mvc.perform(asOwner(get(base()).param("courtId",second.getId().toString()).param("date",day.toString()))).andExpect(status().isOk()).andExpect(model().attribute("scheduleDate",day)).andReturn();
    assertThat((List<BookingService.Slot>)b.getModelAndView().getModel().get("ownerSlots")).anyMatch(s->s.hour()==10&&s.state().equals("FREE")&&s.price().compareTo(new BigDecimal("175000"))==0).anyMatch(s->s.hour()==18&&s.price().compareTo(new BigDecimal("230000"))==0);
    f.setActive(false);service.saveCourt(second.getId(),f,owner,List.of());
    var closed=mvc.perform(asOwner(get(base()).param("courtId",second.getId().toString()).param("date",day.toString()))).andExpect(status().isOk()).andReturn();
    assertThat((List<BookingService.Slot>)closed.getModelAndView().getModel().get("ownerSlots")).allMatch(s->s.state().equals("CLOSED"));
  }
  @Test void panelsReuseFormAndSeparateVenueFields() throws Exception {
    for(String panel:List.of("add","edit","venue")){
      var r=mvc.perform(asOwner(get(base()).param("courtId",first.getId().toString()).param("date",day.toString()).param("panel",panel))).andExpect(status().isOk()).andReturn();
      assertThat(r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).contains("data-venue-dialog","venue-dialog-title","name=\"date\" value=\""+day+"\"");
    }
  }
  @Test void newVenueMayStartEmptyAndValidationStaysInPanel() throws Exception {
    mvc.perform(asOwner(post("/owner/venues")).param("name","Địa điểm mới").param("address","Địa chỉ mới").param("area","Quận 7"))
        .andExpect(status().is3xxRedirection()).andExpect(redirectedUrlPattern("/owner/venues/*?date=*"));
    Venue created=venues.findByOwnerIdOrderByIdDesc(owner.getId()).getFirst();
    assertThat(courts.findByVenueIdOrderByIdAsc(created.getId())).isEmpty();
    mvc.perform(asOwner(get("/owner/venues/"+created.getId()))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Địa điểm chưa có sân con")));
    mvc.perform(asOwner(post("/owner/venues")).param("name","").param("address","x").param("area","Quận 7"))
        .andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("venueForm","name")).andExpect(model().attribute("createVenue",true));
  }
  @Test void addUsesV26AndKeepsExistingSelectionAndDate() throws Exception {
    mvc.perform(asOwner(fields(post(base()+"/courts/save"))).param("courtCount","3").param("selectedCourtId",second.getId().toString()))
        .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl(base()+"?date="+day+"&courtId="+second.getId()));
    assertThat(courts.findByVenueIdOrderByIdAsc(venue.getId())).extracting(Court::getName)
        .containsExactly("Bình Minh - Sân 1","Bình Minh - Sân 2","Bình Minh - Sân 3","Bình Minh - Sân 4","Bình Minh - Sân 5");
    Long last=courts.findByVenueIdOrderByIdAsc(venue.getId()).getLast().getId();service.deleteCourt(last,owner);
    mvc.perform(asOwner(fields(post(base()+"/courts/save")))).andExpect(status().is3xxRedirection());
    assertThat(courts.findByVenueIdOrderByIdAsc(venue.getId()).getLast().getName()).isEqualTo("Bình Minh - Sân 6");
  }
  @Test void editingPriceAndNameKeepsBookingSnapshotAndShowsValidationInPanel() throws Exception {
    var booking=service.book(first.getId(),day,10,guest);
    mvc.perform(asOwner(fields(post(base()+"/courts/save"))).param("id",first.getId().toString()).param("selectedCourtId",first.getId().toString()).param("name","Sân VIP").param("price","190000").param("peakStart","18").param("peakEnd","20").param("peakPrice","250000"))
        .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl(base()+"?date="+day+"&courtId="+first.getId()));
    Court read=service.loadDetails(first.getId());assertThat(read.getName()).isEqualTo("Sân VIP");assertThat(read.getPrice()).isEqualByComparingTo("190000");
    assertThat(service.slots(read,day)).anyMatch(s->s.hour()==18&&s.price().compareTo(new BigDecimal("250000"))==0);
    assertThat(bookings.findById(booking.getId()).orElseThrow().getAmount()).isEqualByComparingTo("100000");
    mvc.perform(asOwner(fields(post(base()+"/courts/save"))).param("id",first.getId().toString()).param("name","").param("selectedCourtId",first.getId().toString()))
        .andExpect(status().isOk()).andExpect(model().attribute("panel","edit")).andExpect(model().attribute("scheduleDate",day)).andExpect(model().hasErrors());
    assertThat(service.loadDetails(first.getId()).getName()).isEqualTo("Sân VIP");
  }
  @Test void venueEditsSynchronizeAddressWithoutRenamingChildren() throws Exception {
    mvc.perform(asOwner(post(base()+"/settings")).param("name","Tên chung mới").param("address","Địa chỉ chung mới").param("area","Quận 7").param("selectedCourtId",second.getId().toString()).param("date",day.toString()))
        .andExpect(redirectedUrl(base()+"?date="+day+"&courtId="+second.getId()));
    assertThat(service.loadDetails(first.getId()).getAddress()).isEqualTo("Địa chỉ chung mới");assertThat(service.loadDetails(second.getId()).getArea()).isEqualTo("Quận 7");
    assertThat(service.loadDetails(first.getId()).getName()).isEqualTo("Bình Minh - Sân 1");
  }
  @Test void deleteBlocksActiveBookingsAndFallsBackToRemainingChildOrEmptyVenue() throws Exception {
    var b=service.book(first.getId(),day,10,guest);
    String route=base()+"/courts/"+first.getId()+"/delete";
    mvc.perform(asOwner(post(route)).param("selectedCourtId",first.getId().toString()).param("date",day.toString())).andExpect(flash().attributeExists("error"));
    assertThat(courts.findById(first.getId()).orElseThrow().isDeleted()).isFalse();
    service.cancel(b.getId(),guest);
    mvc.perform(asOwner(post(route)).param("selectedCourtId",first.getId().toString()).param("date",day.toString())).andExpect(redirectedUrl(base()+"?date="+day+"&courtId="+first.getId()));
    var remaining=mvc.perform(asOwner(get(base()).param("courtId",first.getId().toString()).param("date",day.toString()))).andExpect(model().attribute("scheduleDate",day)).andReturn();
    assertThat(((Court)remaining.getModelAndView().getModel().get("scheduleCourt")).getId()).isEqualTo(second.getId());
    mvc.perform(asOwner(post(base()+"/courts/"+second.getId()+"/delete")).param("date",day.toString())).andExpect(status().is3xxRedirection());
    mvc.perform(asOwner(get(base()).param("date",day.toString()))).andExpect(content().string(org.hamcrest.Matchers.containsString("Địa điểm chưa có sân con")));
    assertThat(bookings.findById(b.getId())).isPresent();assertThat(venues.findById(venue.getId())).isPresent();
  }
  @Test void blockAndUnblockUseExistingServiceAndKeepSelectedDay() throws Exception {
    String route=base()+"/courts/"+second.getId()+"/block";
    for(String expected:List.of("BLOCKED","FREE")){
      mvc.perform(asOwner(post(route)).param("hour","10").param("date",day.toString())).andExpect(redirectedUrl(base()+"?date="+day+"&courtId="+second.getId()));
      assertThat(service.slots(second,day)).anyMatch(s->s.hour()==10&&s.state().equals(expected));
    }
    service.book(second.getId(),day,10,guest);
    mvc.perform(asOwner(post(route)).param("hour","10").param("date",day.toString())).andExpect(flash().attributeExists("error"));
    assertThat(service.slots(second,day)).anyMatch(s->s.hour()==10&&s.state().equals("BOOKED"));
  }
  @Test void imageUploadAndRemovalStayScoped() throws Exception {
    var png=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(4,4,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",png);
    mvc.perform(asOwner(fields(multipart(base()+"/courts/save").file(new MockMultipartFile("photos","court.png","image/png",png.toByteArray())))).param("id",first.getId().toString()).param("name",first.getName()))
        .andExpect(status().is3xxRedirection());
    var savedImages=images.findByCourtIdOrderBySortOrderAsc(first.getId());assertThat(savedImages).hasSize(1);Long image=savedImages.getFirst().getId();
    mvc.perform(asOwner(get("/owner/venues"))).andExpect(content().string(org.hamcrest.Matchers.containsString("width=480")));
    mvc.perform(get("/media/courts/"+first.getId()+"/"+savedImages.getFirst().getStoredName()).param("width","480")).andExpect(status().isOk());
    // Ảnh gốc (tên UUID, không đổi) cũng được trình duyệt lưu, không tải lại vài MB mỗi lần xem.
    mvc.perform(get("/media/courts/"+first.getId()+"/"+savedImages.getFirst().getStoredName())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","public, max-age=86400"));
    mvc.perform(post(base()+"/courts/"+first.getId()+"/images/"+image+"/delete").param("date",day.toString()).with(user(other.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().isForbidden());
    assertThat(images.findById(image)).isPresent();
    mvc.perform(asOwner(post(base()+"/courts/"+first.getId()+"/images/"+image+"/delete")).param("date",day.toString()))
        .andExpect(redirectedUrl(base()+"?date="+day+"&courtId="+first.getId()+"&panel=edit"));
    assertThat(images.findById(image)).isEmpty();
  }
  @Test void foreignOwnerCustomerAndCsrfCannotMutateAnyVenueAction() throws Exception {
    List<String> routes=List.of(base()+"/settings",base()+"/courts/save",base()+"/courts/"+first.getId()+"/delete",base()+"/courts/"+first.getId()+"/block",base()+"/courts/"+first.getId()+"/images/999/delete");
    for(String route:routes){
      mvc.perform(fields(post(route)).param("hour","10").with(user(other.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().isForbidden());
      mvc.perform(fields(post(route)).param("hour","10").with(user(guest.getEmail()).roles("CUSTOMER")).with(csrf())).andExpect(status().isForbidden());
      mvc.perform(fields(post(route)).param("hour","10").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isForbidden());
    }
    mvc.perform(get(base()).with(user(other.getEmail()).roles("OWNER"))).andExpect(status().isForbidden());
    mvc.perform(get(base()).with(user(guest.getEmail()).roles("CUSTOMER"))).andExpect(status().isForbidden());
    mvc.perform(get(base())).andExpect(status().isUnauthorized());
    assertThat(courts.findById(first.getId()).orElseThrow().isDeleted()).isFalse();
  }
  @Test void idsCannotCrossVenueBoundariesEvenForSameOwner() throws Exception {
    mvc.perform(asOwner(get("/owner/venues/"+empty.getId()).param("courtId",first.getId().toString()))).andExpect(status().isForbidden());
    mvc.perform(asOwner(fields(post("/owner/venues/"+empty.getId()+"/courts/save"))).param("id",first.getId().toString())).andExpect(status().isForbidden());
    mvc.perform(asOwner(fields(post(base()+"/courts/save"))).param("venueId",foreign.getVenue().getId().toString())).andExpect(status().isForbidden());
    for(String suffix:List.of("/delete","/block","/images/999/delete"))
      mvc.perform(asOwner(post("/owner/venues/"+empty.getId()+"/courts/"+first.getId()+suffix)).param("hour","10").param("date",day.toString())).andExpect(status().isForbidden());
    mvc.perform(asOwner(post(base()+"/settings")).param("name","Fake").param("address","Fake").param("area","Quận 7").param("selectedCourtId",foreign.getId().toString()).param("date",day.toString())).andExpect(status().isForbidden());
  }
  @Test void invalidDatesAndDeletedEditCannotMutateAnotherChild() throws Exception {
    mvc.perform(asOwner(get(base()).param("date",service.today().plusDays(31).toString()))).andExpect(status().isBadRequest());
    mvc.perform(asOwner(fields(post(base()+"/courts/save"))).with(r->{r.setParameter("date",service.today().minusDays(1).toString());return r;})).andExpect(status().isBadRequest());
    service.deleteCourt(first.getId(),owner);
    mvc.perform(asOwner(get(base()).param("courtId",first.getId().toString()).param("panel","edit"))).andExpect(status().isNotFound());
    mvc.perform(asOwner(fields(post(base()+"/courts/save"))).param("id",first.getId().toString()).param("name","Do not overwrite sibling")).andExpect(status().isNotFound());
    assertThat(service.loadDetails(second.getId()).getName()).isEqualTo("Bình Minh - Sân 2");
  }
  @Test void ownerWithUnsettledOpeningFeeCannotAccessOrPost() throws Exception {
    owner.setOpeningFeeStatus("UNPAID");accounts.saveAndFlush(owner);
    mvc.perform(asOwner(get(base()))).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/owner/fees"));
    mvc.perform(asOwner(fields(post(base()+"/courts/save")))).andExpect(status().isForbidden());
  }
}
