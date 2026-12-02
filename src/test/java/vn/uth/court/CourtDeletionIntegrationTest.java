package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:courtdeletion;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class CourtDeletionIntegrationTest {
  @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired VenueRepository venues;
  @Autowired BookingRepository bookings; @Autowired BookingService service; @Autowired MockMvc mvc;
  @Autowired ReviewRepository reviews; @Autowired ReviewService reviewService; @Autowired NotificationRepository notifications;
  @Autowired BlockedSlotRepository blocks; @Autowired CourtImageRepository images; @Autowired PriceRuleRepository prices;
  @Autowired FeeService fees;
  Account owner,foreignOwner,customer; Court first,second;LocalDate day;
  @BeforeEach void setup(){
    reviews.deleteAll();notifications.deleteAll();blocks.deleteAll();images.deleteAll();prices.deleteAll();bookings.deleteAll();courts.deleteAll();venues.deleteAll();accounts.deleteAll();
    owner=account("owner","OWNER");foreignOwner=account("foreign","OWNER");customer=account("customer","CUSTOMER");
    CourtForm f=new CourtForm();f.setName("Sân 1");f.setVenueName("Địa điểm kiểm thử xóa");f.setCourtCount(2);f.setSport("Cầu lông");f.setArea("Thủ Đức");f.setAddress("Địa chỉ kiểm thử");f.setPrice(new BigDecimal("120000"));f.setPeakStart(17);f.setPeakEnd(21);f.setPeakPrice(new BigDecimal("180000"));
    first=service.saveCourt(null,f,owner,List.of());second=courts.findByVenueIdOrderByIdAsc(first.getVenue().getId()).get(1);day=service.today().plusDays(1);
  }
  Account account(String name,String role){Account a=new Account();a.setName(name);a.setEmail(name+"@deletion.test");a.setPhone("090100"+name);a.setRole(role);a.setPassword("unchanged-hash");TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);}
  Court read(Court c){return courts.findById(c.getId()).orElseThrow();}
  Booking historic(String state){Booking b=new Booking();b.setCourt(first);b.setCustomer(customer);b.setPlayDate(YearMonth.from(service.today()).minusMonths(1).atDay(2));b.setStartHour(18);b.setAmount(new BigDecimal("180000"));b.setDepositAmount(new BigDecimal("90000"));b.setDepositConfirmedAt(service.now().minusDays(35));b.setStatus(state);b.setCreatedAt(service.now().minusDays(35));return bookings.saveAndFlush(b);}

  @Test void ownerSoftDeleteIsIdempotentAndDoesNotDeleteVenueOrSiblings()throws Exception {
    service.deleteCourt(first.getId(),owner);Court deleted=read(first);
    assertThat(deleted.isDeleted()).isTrue();assertThat(deleted.getActive()).isFalse();assertThat(deleted.getDeletedBy()).isEqualTo(owner.getId());
    var at=deleted.getDeletedAt();service.deleteCourt(first.getId(),owner);assertThat(read(first).getDeletedAt()).isEqualTo(at);
    assertThat(courts.count()).isEqualTo(2);assertThat(venues.count()).isEqualTo(1);assertThat(read(second).isDeleted()).isFalse();
    assertThat(service.siblings(second)).extracting(Court::getId).containsExactly(second.getId());
    assertThat(service.searchVenues("Sân 1","","",null,null,null,0)).isEmpty();
    mvc.perform(get("/courts/"+first.getId())).andExpect(status().isNotFound());
    mvc.perform(get("/owner").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isOk())
        .andExpect(model().attribute("courts",org.hamcrest.Matchers.hasSize(1)))
        .andExpect(model().attribute("courtFilters",org.hamcrest.Matchers.hasSize(2)));
  }
  @ParameterizedTest @ValueSource(strings={"PENDING_DEPOSIT","DEPOSIT_SENT","CONFIRMED"})
  void everyActiveBookingStatePreventsDeletion(String state){
    Booking b=service.book(first.getId(),day,18,customer);b.setStatus(state);bookings.saveAndFlush(b);
    assertThatThrownBy(()->service.deleteCourt(first.getId(),owner)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("đơn còn hiệu lực");
    assertThat(read(first).isDeleted()).isFalse();assertThat(read(first).getActive()).isTrue();assertThat(bookings.count()).isEqualTo(1);
  }
  @Test void ownershipRolesAndCsrfAreCheckedOnServer()throws Exception{
    assertThatThrownBy(()->service.deleteCourt(first.getId(),foreignOwner)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThatThrownBy(()->service.deleteCourt(first.getId(),customer)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    mvc.perform(post("/owner/courts/"+first.getId()+"/delete").with(user(foreignOwner.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().isForbidden());
    mvc.perform(post("/owner/courts/"+first.getId()+"/delete").with(user(customer.getEmail()).roles("CUSTOMER")).with(csrf())).andExpect(status().isForbidden());
    mvc.perform(post("/owner/courts/"+first.getId()+"/delete").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isForbidden());
    assertThat(read(first).isDeleted()).isFalse();
  }
  @Test void serverRejectsStaleOwnerWhoNoLongerMeetsManagementConditions(){
    Account actual=accounts.findById(owner.getId()).orElseThrow();actual.setLocked(true);accounts.saveAndFlush(actual);
    assertThatThrownBy(()->service.deleteCourt(first.getId(),owner)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThat(read(first).isDeleted()).isFalse();
  }
  @Test void historyPaymentsReviewsRevenueAndCommissionRemainReadable()throws Exception{
    Booking completed=historic("COMPLETED");Review review=reviewService.save(completed.getId(),customer,5,"Giữ nguyên lịch sử");
    String month=YearMonth.from(completed.getPlayDate()).toString();var before=fees.previewOwner(owner.getEmail(),month);
    service.deleteCourt(first.getId(),owner);
    Booking after=bookings.findById(completed.getId()).orElseThrow();assertThat(after.getCourt().getId()).isEqualTo(first.getId());
    assertThat(after.getAmount()).isEqualByComparingTo("180000");assertThat(after.getDepositAmount()).isEqualByComparingTo("90000");assertThat(after.getDepositConfirmedAt()).isNotNull();
    assertThat(reviews.findById(review.getId())).isPresent();assertThat(fees.previewOwner(owner.getEmail(),month)).isEqualTo(before);
    assertThat(service.revenueReport(owner.getId(),completed.getPlayDate(),completed.getPlayDate(),first.getId()).revenue()).isEqualByComparingTo("180000");
    mvc.perform(get("/bookings/"+completed.getId()).with(user(customer.getEmail()).roles("CUSTOMER"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Sân con đã xóa")));
    mvc.perform(get("/owner/bookings/"+completed.getId()).with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isOk());
    mvc.perform(get("/owner").with(user(owner.getEmail()).roles("OWNER")).param("courtId",first.getId().toString()).param("from",completed.getPlayDate().toString()).param("to",completed.getPlayDate().toString()))
        .andExpect(status().isOk()).andExpect(model().attribute("deletedCourtSelected",true)).andExpect(model().attribute("revenue",new BigDecimal("180000")));
  }
  @Test void deletedCourtCannotBeBookedEditedResurrectedOrBlocked(){
    CourtForm f=new CourtForm(service.loadDetails(first.getId()));f.setActive(true);
    service.deleteCourt(first.getId(),owner);
    assertThatThrownBy(()->service.book(first.getId(),day,18,customer)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(()->service.bookHours(first.getId(),day,List.of(18,19),customer,UUID.randomUUID().toString())).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(()->service.saveCourt(first.getId(),f,owner,List.of())).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(()->service.toggleBlock(first.getId(),day,18,owner)).isInstanceOf(IllegalArgumentException.class);
    assertThat(bookings.count()).isZero();assertThat(read(first).isDeleted()).isTrue();
  }
  @Test void deleteEndpointNamesCourtAndExplainsActiveBookingWithoutChangingIt()throws Exception{
    mvc.perform(get("/owner/venues/"+first.getVenue().getId()).with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("data-court-name=\"Sân 1\"")));
    service.book(first.getId(),day,18,customer);
    mvc.perform(post("/owner/courts/"+first.getId()+"/delete").with(user(owner.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().is3xxRedirection()).andExpect(flash().attribute("error",org.hamcrest.Matchers.containsString("đơn còn hiệu lực")));
    assertThat(read(first).isDeleted()).isFalse();
  }
  @Test void pricePanelPrecedesChildSelectorAndUsesSelectedChildPrices()throws Exception{
    CourtForm f=new CourtForm(service.loadDetails(second.getId()));f.setPrice(new BigDecimal("250000"));f.setPeakPrice(new BigDecimal("320000"));service.saveCourt(second.getId(),f,owner,List.of());
    String html=mvc.perform(get("/courts/"+second.getId()).param("date",day.toString())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html.indexOf("id=\"court-prices\"")).isGreaterThan(html.indexOf("class=\"court-detail-header\""));
    assertThat(html.indexOf("id=\"court-prices\"")).isLessThan(html.indexOf("id=\"subcourts\""));
    assertThat(html.substring(html.indexOf("id=\"court-prices\""),html.indexOf("class=\"court-message-action\""))).contains("250.000 VNĐ","320.000 VNĐ");
    Booking b=service.book(second.getId(),day,18,customer);assertThat(b.getAmount()).isEqualByComparingTo("320000");
  }
  @Test void ownerTemporaryPasswordEndpointIsRevokedAndCustomerCredentialsNeverChange()throws Exception{
    Booking b=historic("COMPLETED");String hash=accounts.findById(customer.getId()).orElseThrow().getPassword();
    for(Account actor:List.of(owner,foreignOwner)){
      mvc.perform(post("/owner/bookings/"+b.getId()+"/temp-password").with(user(actor.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().isForbidden());
    }
    assertThat(accounts.findById(customer.getId()).orElseThrow().getPassword()).isEqualTo(hash);
    assertThat(accounts.findById(customer.getId()).orElseThrow().getMustChangePassword()).isFalse();
    mvc.perform(get("/owner/bookings/"+b.getId()).with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("temp-password"))));
    mvc.perform(get("/password/forgot")).andExpect(status().isOk());
  }
  @Test void concurrentDeleteAndGroupBookingCannotBothSucceed()throws Exception{
    List<Boolean> results=race(()->{try{service.deleteCourt(first.getId(),owner);return true;}catch(IllegalArgumentException e){return false;}},()->{try{service.bookHours(first.getId(),day,List.of(18,19),customer,UUID.randomUUID().toString());return true;}catch(IllegalArgumentException e){return false;}});
    assertThat(results).containsExactlyInAnyOrder(true,false);
    if(read(first).isDeleted())assertThat(bookings.count()).isZero();else assertThat(bookings.count()).isEqualTo(2);
  }
  @Test void repeatedConcurrentDeletesKeepOriginalAudit()throws Exception{
    List<Boolean> results=race(()->{service.deleteCourt(first.getId(),owner);return true;},()->{service.deleteCourt(first.getId(),owner);return true;});
    assertThat(results).containsExactly(true,true);assertThat(read(first).getDeletedBy()).isEqualTo(owner.getId());assertThat(courts.count()).isEqualTo(2);
  }
  List<Boolean> race(Callable<Boolean> a,Callable<Boolean> b)throws Exception{
    var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
    try{var x=pool.submit(()->{start.await();return a.call();});var y=pool.submit(()->{start.await();return b.call();});start.countDown();return List.of(x.get(15,TimeUnit.SECONDS),y.get(15,TimeUnit.SECONDS));}finally{pool.shutdownNow();}
  }
}
