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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:multicourt;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class MultiCourtIntegrationTest {
  static class TestClock extends Clock {
    volatile Instant instant=Instant.parse("2026-11-14T00:00:00Z");
    public ZoneId getZone(){return AppConstants.ZONE;}
    public Clock withZone(ZoneId zone){return Clock.fixed(instant,zone);}
    public Instant instant(){return instant;}
  }
  @TestConfiguration static class TimeConfig {@Bean @Primary TestClock testClock(){return new TestClock();}}
  @Autowired TestClock clock;
  @Autowired AccountRepository accounts;@Autowired CourtRepository courts;@Autowired VenueRepository venues;
  @Autowired BookingRepository bookings;@Autowired BookingService service;@Autowired VenueService venueService;
  @Autowired NotificationRepository notifications;@Autowired BlockedSlotRepository blocks;@Autowired PriceRuleRepository prices;
  @Autowired MockMvc mvc;
  Account owner,guest,otherOwner,other;Court first,second;LocalDate day;
  @BeforeEach void setup(){
    notifications.deleteAll();blocks.deleteAll();prices.deleteAll();bookings.deleteAll();courts.deleteAll();venues.deleteAll();accounts.deleteAll();
    clock.instant=Instant.parse("2026-11-14T00:00:00Z");
    owner=account("owner","OWNER");guest=account("guest","CUSTOMER");otherOwner=account("owner2","OWNER");other=account("guest2","CUSTOMER");
    first=service.saveCourt(null,form("Sân 1",2),owner,List.of());second=courts.findByVenueIdOrderByIdAsc(first.getVenue().getId()).get(1);day=service.today().plusDays(1);
  }
  Account account(String name,String role){Account a=new Account();a.setName(name);a.setEmail(name+"@multi.vn");a.setPhone("090"+name);a.setPassword("unused");a.setRole(role);TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);}
  CourtForm form(String name,int count){CourtForm f=new CourtForm();f.setName(name);f.setVenueName("Địa điểm Bình Minh");f.setCourtCount(count);f.setSport("Cầu lông");f.setArea("Thủ Đức");f.setAddress("123 địa chỉ kiểm thử");f.setPrice(new BigDecimal("101000"));return f;}
  String token(){return UUID.randomUUID().toString();}
  List<Booking> book(List<Integer> hours){return service.bookHours(first.getId(),day,hours,guest,token());}
  Booking read(Booking b){return bookings.findById(b.getId()).orElseThrow();}
  void bank(){owner.setBankCode("VCB");owner.setBankAccountNo("0123456789");owner.setBankAccountName("TEST OWNER");accounts.saveAndFlush(owner);}

  @Test void defaultNamesContinueAfterDeletionAndConcurrentAdds() throws Exception {
    Court created=service.saveCourt(null,form(null,3),owner,List.of());
    Long venueId=created.getVenue().getId();
    assertThat(courts.findByVenueIdOrderByIdAsc(venueId)).extracting(Court::getName)
        .containsExactly("Địa điểm Bình Minh - Sân 1","Địa điểm Bình Minh - Sân 2","Địa điểm Bình Minh - Sân 3");
    for(String path:List.of("/owner/venues/"+venueId,"/owner?view=calendar&courtId="+created.getId(),
        "/courts/"+created.getId(),"/bookings/confirm?courtId="+created.getId()+"&date="+day+"&hours=10")) {
      mvc.perform(get(path).with(user(owner.getEmail()).roles("OWNER")))
          .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString(created.getName())));
    }
    Booking reservation=service.book(created.getId(),day,10,guest);
    mvc.perform(get("/bookings/"+reservation.getId()).with(user(guest.getEmail()).roles("CUSTOMER")))
        .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString(created.getName())));
    Court last=courts.findByVenueIdOrderByIdAsc(venueId).get(2);
    service.deleteCourt(last.getId(),owner);
    var names=race(()->{var f=form(null,1);f.setVenueId(venueId);return service.saveCourt(null,f,owner,List.of()).getName();},
        ()->{var f=form(null,1);f.setVenueId(venueId);return service.saveCourt(null,f,owner,List.of()).getName();});
    assertThat(names).containsExactlyInAnyOrder("Địa điểm Bình Minh - Sân 4","Địa điểm Bình Minh - Sân 5");
    CourtForm edit=new CourtForm(service.loadDetails(created.getId()));edit.setName("Sân VIP");
    service.saveCourt(created.getId(),edit,owner,List.of());
    venueService.update(venueId,"Tên mới","Địa chỉ mới","Thủ Đức",owner);
    assertThat(courts.findById(created.getId()).orElseThrow().getName()).isEqualTo("Sân VIP");
    var f=form(null,1);f.setVenueId(venueId);
    assertThat(service.saveCourt(null,f,owner,List.of()).getName()).isEqualTo("Tên mới - Sân 6");
    assertThat(courts.findById(first.getId()).orElseThrow().getName()).isEqualTo("Sân 1");
  }
  @Test void legacyHighestNumberAndSingleDefaultAreRespected(){
    CourtForm edit=new CourtForm(service.loadDetails(second.getId()));edit.setName("Sân 17");
    service.saveCourt(second.getId(),edit,owner,List.of());
    var f=form(null,1);f.setVenueId(first.getVenue().getId());
    assertThat(service.saveCourt(null,f,owner,List.of()).getName()).isEqualTo("Địa điểm Bình Minh - Sân 18");
    assertThat(service.saveCourt(null,form(null,1),owner,List.of()).getName()).isEqualTo("Địa điểm Bình Minh - Sân 1");
  }
  @Test void venueChildrenAndSearchAvailabilityAreRealAndIndependent(){
    assertThat(venues.count()).isEqualTo(1);assertThat(courts.count()).isEqualTo(2);
    var page=service.searchVenues("Bình Minh","","",null,null,day,0);assertThat(page.getTotalElements()).isEqualTo(1);
    service.book(first.getId(),day,10,guest);service.book(second.getId(),day,10,other);
    assertThat(service.slots(first,day)).filteredOn(s -> s.state().equals("FREE")).hasSize(15);
    assertThat(service.slots(second,day)).filteredOn(s -> s.state().equals("FREE")).hasSize(15);
    service.toggleBlock(second.getId(),day,11,owner);
    assertThat(service.slots(first,day).get(5).state()).isEqualTo("FREE");
    assertThat(service.slots(second,day).get(5).state()).isEqualTo("BLOCKED");
  }
  @Test void suspensionAndFullDayDoNotHideOtherChild(){
    CourtForm f=new CourtForm(service.loadDetails(second.getId()));f.setActive(false);service.saveCourt(second.getId(),f,owner,List.of());
    assertThatThrownBy(()->service.book(second.getId(),day,10,guest)).isInstanceOf(IllegalArgumentException.class);
    book(java.util.stream.IntStream.range(6,22).boxed().toList());
    assertThat(service.searchVenues("","","",null,null,day,0)).isEmpty();
    assertThat(service.searchVenues("","","",null,null,null,0).getTotalElements()).isEqualTo(1);
  }
  @Test void multiHourMoneySnapshotsAndIdempotency(){
    PriceRule r=new PriceRule();r.setCourt(first);r.setStartHour(18);r.setEndHour(20);r.setPrice(new BigDecimal("185000"));prices.saveAndFlush(r);
    String key=token();var rows=service.bookHours(first.getId(),day,List.of(18,10),guest,key);
    assertThat(rows).extracting(Booking::getStartHour).containsExactly(10,18);
    assertThat(service.groupAmount(rows)).isEqualByComparingTo("286000");assertThat(service.groupDeposit(rows)).isEqualByComparingTo("286000");
    assertThat(rows.get(0).getHoldUntil()).isEqualTo(service.now().plusMinutes(10));assertThat(rows.get(1).getHoldUntil()).isEqualTo(rows.get(0).getHoldUntil());
    assertThat(service.bookHours(first.getId(),day,List.of(10,18),guest,key)).extracting(Booking::getId).containsExactlyElementsOf(rows.stream().map(Booking::getId).toList());
    assertThat(bookings.count()).isEqualTo(2);
    assertThatThrownBy(()->service.bookHours(first.getId(),day,List.of(11),guest,key)).isInstanceOf(IllegalArgumentException.class);
  }
  @Test void anyConflictRollsBackWholeGroupAndValidationIsServerSide(){
    service.book(first.getId(),day,11,other);
    assertThatThrownBy(()->book(List.of(10,11,12))).isInstanceOf(IllegalArgumentException.class);
    assertThat(bookings.count()).isEqualTo(1);
    assertThatThrownBy(()->book(List.of(10,10))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(()->book(List.of())).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(()->book(List.of(0,10))).isInstanceOf(IllegalArgumentException.class);
    service.toggleBlock(first.getId(),day,12,owner);
    assertThatThrownBy(()->book(List.of(10,12))).isInstanceOf(IllegalArgumentException.class);
    assertThat(bookings.count()).isEqualTo(1);
  }
  @Test void reportedGroupDoesNotExpireAndPaymentIsAtomicAndRepeatedSafe(){
    bank();var rows=book(List.of(10,11));long id=rows.get(1).getId();
    service.commit(id,guest);service.reportDeposit(id,guest);service.reportDeposit(id,guest);
    clock.instant=clock.instant.plusSeconds(601);assertThat(service.expireHolds()).isZero();
    assertThat(service.group(read(rows.get(0)))).allMatch(b -> b.getStatus().equals("DEPOSIT_SENT"));
    service.confirmDeposit(id,owner);var confirmed=read(rows.get(0)).getDepositConfirmedAt();service.confirmDeposit(id,owner);
    assertThat(read(rows.get(0)).getDepositConfirmedAt()).isEqualTo(confirmed);
    assertThat(service.group(read(rows.get(0)))).allMatch(b -> b.getStatus().equals("CONFIRMED"));
    assertThat(service.groupQr(read(rows.get(0)),rows)).contains("amount=202000");
  }
  @Test void expiryReleasesWholeGroupWithoutPageVisitAndRetryDoesNotRenew(){
    var rows=book(List.of(10,11,12));service.commit(rows.get(0).getId(),guest);
    clock.instant=clock.instant.plusSeconds(600);
    assertThatThrownBy(()->service.reportDeposit(rows.get(0).getId(),guest)).isInstanceOf(IllegalArgumentException.class);
    assertThat(service.expireHolds()).isEqualTo(3);
    assertThat(service.group(read(rows.get(0)))).allMatch(b -> b.getStatus().equals("CANCELLED") && b.getActiveSlotKey()==null);
    assertThat(service.expireHolds()).isZero();assertThat(book(List.of(10,11,12))).hasSize(3);
  }
  @Test void lazyExpiryDuringNewBookingReleasesEntirePreviousGroup(){
    var old=book(List.of(10,11));clock.instant=clock.instant.plusSeconds(600);
    service.book(first.getId(),day,10,other);
    assertThat(service.group(read(old.get(0)))).allMatch(b -> b.getStatus().equals("CANCELLED"));
    assertThat(service.slots(first,day).get(5).state()).isEqualTo("FREE");
  }
  @Test void completeAndCancelApplyToWholeGroupAndRevenueDoesNotDoubleCount(){
    bank();var rows=book(List.of(10,11));long id=rows.get(0).getId();service.commit(id,guest);service.reportDeposit(id,guest);service.confirmDeposit(id,owner);
    clock.instant=day.atTime(11,30).atZone(AppConstants.ZONE).toInstant();
    assertThatThrownBy(()->service.complete(id,owner)).isInstanceOf(IllegalArgumentException.class);assertThat(read(rows.get(0)).getStatus()).isEqualTo("CONFIRMED");
    clock.instant=day.atTime(12,1).atZone(AppConstants.ZONE).toInstant();service.complete(id,owner);service.complete(id,owner);
    var report=service.revenueReport(owner.getId(),day,day,first.getId());assertThat(report.revenue()).isEqualByComparingTo("202000");assertThat(report.heldDeposits()).isZero();assertThat(report.completedCount()).isEqualTo(2);
  }
  @Test void groupCancelAndRejectAreConsistent(){
    bank();var rows=book(List.of(10,11));long id=rows.get(0).getId();service.commit(id,guest);service.reportDeposit(id,guest);service.rejectDeposit(id,owner);
    assertThat(service.group(read(rows.get(0)))).allMatch(b -> b.getStatus().equals("PENDING_DEPOSIT") && b.getDepositSentAt()==null);
    service.cancel(id,guest);service.cancel(id,guest);assertThat(service.group(read(rows.get(0)))).allMatch(b -> b.getStatus().equals("CANCELLED"));
  }
  @Test void concurrentSameRequestReturnsSameGroup()throws Exception {
    String key=token();var results=race(()->service.bookHours(first.getId(),day,List.of(10,11),guest,key).get(0).getId(),()->service.bookHours(first.getId(),day,List.of(10,11),guest,key).get(0).getId());
    assertThat(results.get(0)).isEqualTo(results.get(1));assertThat(bookings.count()).isEqualTo(2);
  }
  @Test void concurrentOverlappingRequestsHaveOneWinner()throws Exception {
    var results=race(()->attempt(List.of(10,11),guest),()->attempt(List.of(11,12),other));
    assertThat(results).containsExactlyInAnyOrder(true,false);assertThat(bookings.count()).isEqualTo(2);
  }
  boolean attempt(List<Integer> h,Account a){try{service.bookHours(first.getId(),day,h,a,token());return true;}catch(IllegalArgumentException e){return false;}}
  <T> List<T> race(Callable<T> a,Callable<T> b)throws Exception{var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);try{var x=pool.submit(()->{start.await();return a.call();});var y=pool.submit(()->{start.await();return b.call();});start.countDown();return List.of(x.get(15,TimeUnit.SECONDS),y.get(15,TimeUnit.SECONDS));}finally{pool.shutdownNow();}}
  @Test void reportVersusExpiryNeverSplitsGroup()throws Exception{
    bank();var rows=book(List.of(10,11));long id=rows.get(0).getId();service.commit(id,guest);clock.instant=clock.instant.plusSeconds(600);
    race(()->{try{service.reportDeposit(id,guest);}catch(IllegalArgumentException ignored){}return true;},()->{service.expireHolds();return true;});
    assertThat(service.group(read(rows.get(0)))).allMatch(b -> b.getStatus().equals("CANCELLED") && b.getDepositSentAt()==null);
  }
  @Test void serverOwnershipOtpAndCsrfCannotBeBypassed()throws Exception{
    var f=form("Foreign",1);f.setVenueId(first.getVenue().getId());assertThatThrownBy(()->service.saveCourt(null,f,otherOwner,List.of())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThatThrownBy(()->venueService.update(first.getVenue().getId(),"Fake","Fake","Thủ Đức",otherOwner)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    var rows=book(List.of(10,11));assertThatThrownBy(()->service.commit(rows.get(0).getId(),other)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    guest.setEmailVerificationRequired(true);accounts.saveAndFlush(guest);assertThatThrownBy(()->book(List.of(12))).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    mvc.perform(post("/bookings").with(user(other.getEmail()).roles("CUSTOMER")).param("courtId",first.getId().toString()).param("date",day.toString()).param("hours","12").param("requestToken",token())).andExpect(status().isForbidden());
    mvc.perform(get("/owner").with(user(otherOwner.getEmail()).roles("OWNER")).param("venueId",first.getVenue().getId().toString())).andExpect(status().isForbidden());
  }
  @Test void desktopMobileMarkupAndMultiHourHttpFlowRender()throws Exception {
    mvc.perform(get("/courts/"+first.getId()).param("date",day.toString()).with(user(guest.getEmail()).roles("CUSTOMER"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Chọn sân con"))).andExpect(content().string(org.hamcrest.Matchers.containsString("multi-hours")));
    mvc.perform(get("/bookings/confirm").with(user(guest.getEmail()).roles("CUSTOMER")).param("courtId",first.getId().toString()).param("date",day.toString()).param("hours","10","11")).andExpect(status().isOk()).andExpect(model().attribute("price",new BigDecimal("202000")));
    String key=token();mvc.perform(post("/bookings").with(user(guest.getEmail()).roles("CUSTOMER")).with(csrf()).param("courtId",first.getId().toString()).param("date",day.toString()).param("hours","10","11").param("requestToken",key).param("amount","1")).andExpect(status().is3xxRedirection());
    Booking b=bookings.findByRequestKey(guest.getId()+":"+key).orElseThrow();
    mvc.perform(get("/bookings/"+b.getId()).with(user(guest.getEmail()).roles("CUSTOMER"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("202.000"))).andExpect(content().string(org.hamcrest.Matchers.containsString("data-hold-until")));
    mvc.perform(get("/owner").with(user(owner.getEmail()).roles("OWNER")).param("venueId",first.getVenue().getId().toString()).param("from",day.toString()).param("to",day.toString())).andExpect(status().isOk()).andExpect(model().attribute("groupCount",1L)).andExpect(model().attribute("slotCount",2));
  }
  @Test void twentyChildrenHaveFiveCourtGroupsAndSelectedCourtDeterminesPage()throws Exception {
    Court large=service.saveCourt(null,form("Sân 1",20),owner,List.of());
    var children=courts.findByVenueIdOrderByIdAsc(large.getVenue().getId());assertThat(children).hasSize(20);
    mvc.perform(get("/courts/"+children.get(17).getId()).param("date",day.toString()))
        .andExpect(status().isOk()).andExpect(model().attribute("childCount",20)).andExpect(model().attribute("childGroup",3))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Sân 16–20")));
  }
  @Test void venueEditKeepsHistoryAndSynchronizesAddressesAndPricesRemainIndependent(){
    service.book(first.getId(),day,10,guest);
    venueService.update(first.getVenue().getId(),"Tên địa điểm mới","Địa chỉ mới","Quận 7",owner);
    assertThat(courts.findById(first.getId()).orElseThrow().getAddress()).isEqualTo("Địa chỉ mới");
    assertThat(courts.findById(second.getId()).orElseThrow().getAddress()).isEqualTo("Địa chỉ mới");
    CourtForm f=new CourtForm(service.loadDetails(second.getId()));f.setPrice(new BigDecimal("99000"));f.setName("Sân VIP");service.saveCourt(second.getId(),f,owner,List.of());
    assertThat(service.book(second.getId(),day,10,other).getAmount()).isEqualByComparingTo("99000");
    assertThat(bookings.findByCourtIdAndPlayDate(first.getId(),day).get(0).getAmount()).isEqualByComparingTo("101000");
  }
  @Test void dashboardFiltersDoNotCombineVenuesOrAddHeldDepositTwice()throws Exception{
    bank();var rows=book(List.of(10,11));service.commit(rows.get(0).getId(),guest);service.reportDeposit(rows.get(0).getId(),guest);service.confirmDeposit(rows.get(0).getId(),owner);
    var report=service.revenueReport(owner.getId(),day,day,null,first.getVenue().getId(),"CONFIRMED");assertThat(report.revenue()).isZero();assertThat(report.heldDeposits()).isEqualByComparingTo("202000");
    Court elsewhere=service.saveCourt(null,form("Sân khác",1),owner,List.of());
    assertThat(service.revenueReport(owner.getId(),day,day,null,elsewhere.getVenue().getId(),"").received()).isZero();
    mvc.perform(get("/owner").with(user(owner.getEmail()).roles("OWNER")).param("venueId",elsewhere.getVenue().getId().toString()).param("courtId",first.getId().toString())).andExpect(status().isBadRequest());
  }
  @Test void ownerCalendarUsesChosenChildAndRejectsForeignCalendar()throws Exception {
    service.toggleBlock(first.getId(),day,10,owner);
    mvc.perform(get("/owner").with(user(owner.getEmail()).roles("OWNER")).param("venueId",first.getVenue().getId().toString()).param("courtId",first.getId().toString()).param("scheduleDate",day.toString()))
        .andExpect(status().isOk()).andExpect(model().attributeExists("ownerSlots")).andExpect(content().string(org.hamcrest.Matchers.containsString("Đã khóa")));
    mvc.perform(get("/owner").with(user(otherOwner.getEmail()).roles("OWNER")).param("courtId",first.getId().toString()).param("scheduleDate",day.toString())).andExpect(status().isForbidden());
  }
}
