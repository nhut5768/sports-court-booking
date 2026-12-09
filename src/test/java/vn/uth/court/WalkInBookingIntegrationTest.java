package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Chủ sân ghi đơn cho khách đặt ngoài app: giữ giờ như đơn thường, vào doanh thu tháng, không đụng tới tài khoản khách. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:walkin;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class WalkInBookingIntegrationTest {
 static class TestClock extends Clock {
  volatile Instant value;
  public ZoneId getZone(){return AppConstants.ZONE;}
  public Clock withZone(ZoneId zone){return Clock.fixed(value,zone);}
  public Instant instant(){return value;}
 }
 @TestConfiguration static class Config {@Bean @Primary TestClock walkInClock(){return new TestClock();}}
 @Autowired TestClock clock; @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingRepository bookings; @Autowired BookingService booking;
 @Autowired NotificationRepository notifications; @Autowired ReviewService reviews;
 Account owner,other,guest;Court court;LocalDate today,tomorrow;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@walkin.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("07"+String.format("%08d",accounts.count()+51));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 void at(LocalDateTime local){clock.value=local.atZone(AppConstants.ZONE).toInstant();}
 String body(MockHttpServletRequestBuilder req)throws Exception{return mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);}
 MockHttpServletRequestBuilder walkIn(Account a,LocalDate date,String paid,String total,String name,int... hours){
  var req=post("/owner/bookings/new").with(as(a)).with(csrf()).param("courtId",court.getId().toString()).param("date",date.toString())
    .param("guestName",name).param("guestPhone","0901 234 567").param("guestNote","Gọi điện đặt").param("paid",paid).param("total",total);
  for(int h:hours)req.param("hours",String.valueOf(h));
  return req;
 }
 List<Booking> walkIns(){return bookings.findAll().stream().filter(Booking::walkIn).sorted(java.util.Comparator.comparing(Booking::getId)).toList();}

 @BeforeEach void setup(){
  at(LocalDateTime.of(2026,12,10,10,0));
  for(String table:List.of("play_match_messages","play_match_members","blocked_slots","play_matches","fee_events","fee_charge_items","fee_charges","assistant_booking_quotes","admin_audit","email_otp","notifications","reviews","bookings","price_rules","court_images","courts","venues","owner_documents","accounts"))db.update("delete from "+table);
  owner=account("OWNER","owner","Chủ Sân");other=account("OWNER","other","Chủ Khác");guest=account("CUSTOMER","guest","Trần Thị Bình");
  var c=new Court();c.setOwner(owner);c.setName("Sân 1");c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  court=courts.saveAndFlush(c);today=booking.today();tomorrow=today.plusDays(1);
 }

 @Test void anUpcomingWalkInHoldsTheHoursAndCountsAsRevenueOnceCompleted()throws Exception{
  assertThat(body(get("/owner/bookings/new").param("courtId",court.getId().toString()).param("date",tomorrow.toString()).param("hour","18").with(as(owner))))
    .contains("Ghi đơn khách ngoài").contains("value=\"18\" data-price=\"150000\" checked");
  String target=mvc.perform(walkIn(owner,tomorrow,"true","","Anh Tuấn",18,19)).andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
  var made=walkIns();
  assertThat(made).hasSize(2).allSatisfy(b -> {
   assertThat(b.getStatus()).isEqualTo("CONFIRMED");assertThat(b.getCustomer().getId()).isEqualTo(owner.getId());
   assertThat(b.getAmount()).isEqualByComparingTo("150000");assertThat(b.paidInFull()).isTrue();assertThat(b.getGroupKey()).isNotNull();
   assertThat(b.customerName()).isEqualTo("Anh Tuấn");assertThat(b.customerPhone()).isEqualTo("0901234567");assertThat(b.statusLabel()).isEqualTo("Đã thu tiền");
  });
  assertThat(target).isEqualTo("/owner/bookings/"+made.get(0).getId());
  // The hours are taken for customers on the app, and nobody is notified about a walk-in.
  assertThatThrownBy(() -> booking.bookHours(court.getId(),tomorrow,List.of(19),guest,UUID.randomUUID().toString())).isInstanceOf(IllegalArgumentException.class);
  assertThat(booking.slots(court,tomorrow)).filteredOn(s -> s.hour()==18).extracting(BookingService.Slot::state).containsExactly("BOOKED");
  assertThat(notifications.count()).isZero();
  assertThat(body(get(target).with(as(owner)))).contains("Anh Tuấn").contains("Khách ngoài · bạn tự ghi").contains("Gọi điện đặt").contains("Hủy đơn khách ngoài");
  assertThat(body(get("/owner").param("view","bookings").param("to",tomorrow.toString()).with(as(owner)))).contains("Anh Tuấn").contains("walk-in-badge").contains("+ Khách đặt ngoài app");
  // Revenue follows the usual rule: counted after the play ends and the owner marks it completed.
  LocalDate first=today.withDayOfMonth(1),last=today.withDayOfMonth(today.lengthOfMonth());
  assertThat(booking.revenueReport(owner.getId(),first,last,null).revenue()).isZero();
  at(LocalDateTime.of(2026,12,11,21,0));
  booking.complete(made.get(0).getId(),owner);
  var report=booking.revenueReport(owner.getId(),first,last,null);
  assertThat(report.revenue()).isEqualByComparingTo("300000");assertThat(report.walkInRentals()).isEqualByComparingTo("300000");
  assertThat(report.walkInCount()).isEqualTo(2);assertThat(report.onlineRentals()).isZero();
  assertThat(body(get("/owner").param("view","revenue").with(as(owner)))).contains("Khách ngoài · 2 đơn").contains("300.000đ");
  assertThat(notifications.count()).isZero();
 }

 @Test void aPastWalkInAlreadyPaidIsCompletedAtOnceWithTheOwnersOwnPrice()throws Exception{
  LocalDate played=today.minusDays(5);
  mvc.perform(walkIn(owner,played,"true","400.000","Đội FC Quận 7",8,9,10)).andExpect(status().is3xxRedirection());
  var made=walkIns();
  assertThat(made).extracting(Booking::getStatus).containsOnly("COMPLETED");
  assertThat(made).extracting(Booking::getAmount).usingElementComparator(BigDecimal::compareTo)
    .containsExactly(new BigDecimal("133333"),new BigDecimal("133333"),new BigDecimal("133334"));
  var report=booking.revenueReport(owner.getId(),today.withDayOfMonth(1),today,null);
  assertThat(report.walkInRentals()).isEqualByComparingTo("400000");assertThat(report.revenue()).isEqualByComparingTo("400000");
  // Not yet paid: kept confirmed until the owner collects the money and completes it.
  mvc.perform(walkIn(owner,played,"false","","Khách lẻ",11)).andExpect(status().is3xxRedirection());
  var unpaid=walkIns().get(3);
  assertThat(unpaid.getStatus()).isEqualTo("CONFIRMED");assertThat(unpaid.getDepositAmount()).isNull();assertThat(unpaid.statusLabel()).isEqualTo("Thu tại sân");
  booking.complete(unpaid.getId(),owner);
  assertThat(booking.revenueReport(owner.getId(),today.withDayOfMonth(1),today,null).walkInRentals()).isEqualByComparingTo("550000");
 }

 @Test void takenHoursBadInputAndOtherAccountsAreRefused()throws Exception{
  booking.bookHours(court.getId(),tomorrow,List.of(18),guest,UUID.randomUUID().toString());
  assertThat(body(walkIn(owner,tomorrow,"true","","Anh Tuấn",17,18))).contains("Khung 18:00 đã có đơn hoặc đang khóa").contains("value=\"Anh Tuấn\"");
  assertThat(body(walkIn(owner,today.minusDays(AppConstants.WALK_IN_PAST_DAYS+1),"true","","Anh Tuấn",8))).contains("Chỉ ghi đơn khách ngoài trong 31 ngày qua");
  assertThat(body(walkIn(owner,tomorrow,"true","","   ",8))).contains("Nhập tên khách");
  assertThat(body(walkIn(owner,tomorrow,"true","abc","Anh Tuấn",8))).contains("Tổng tiền là số đồng");
  assertThat(body(walkIn(owner,tomorrow,"true","","Anh Tuấn",5))).contains("ngoài giờ mở cửa");
  assertThat(body(walkIn(owner,tomorrow,"true","","Anh Tuấn"))).contains("Chọn ít nhất một khung giờ");
  mvc.perform(walkIn(other,tomorrow,"true","","Anh Tuấn",8)).andExpect(status().isForbidden());
  mvc.perform(walkIn(guest,tomorrow,"true","","Anh Tuấn",8)).andExpect(status().isForbidden());
  assertThat(walkIns()).isEmpty();
 }

 @Test void theOwnerCanCancelAMistakenWalkInAndItStaysOutOfCustomerScreens()throws Exception{
  LocalDate played=today.minusDays(2);
  mvc.perform(walkIn(owner,played,"true","","Anh Tuấn",8)).andExpect(status().is3xxRedirection());
  var b=walkIns().get(0);
  assertThat(b.getStatus()).isEqualTo("COMPLETED");
  // Only the owner's screen shows it; the owner's own customer pages and reviews leave it out.
  mvc.perform(get("/bookings/"+b.getId()).with(as(owner))).andExpect(redirectedUrl("/owner/bookings/"+b.getId()));
  mvc.perform(get("/bookings/"+b.getId()).with(as(guest))).andExpect(status().isForbidden());
  assertThat(bookings.findByCustomerIdAndSourceOrderByCreatedAtDesc(owner.getId(),Booking.SOURCE_ONLINE,org.springframework.data.domain.PageRequest.of(0,10))).isEmpty();
  assertThatThrownBy(() -> reviews.save(b.getId(),owner,5,"tốt")).isInstanceOf(AccessDeniedException.class);
  mvc.perform(post("/owner/bookings/"+b.getId()+"/cancel").with(as(owner)).with(csrf())).andExpect(status().is3xxRedirection())
    .andExpect(flash().attribute("success","Đã hủy đơn khách ngoài. Khung giờ được trả lại và đơn không còn tính vào doanh thu."));
  var cancelled=bookings.findById(b.getId()).orElseThrow();
  assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");assertThat(cancelled.getActiveSlotKey()).isNull();assertThat(cancelled.getRefundStatus()).isNull();
  assertThat(booking.revenueReport(owner.getId(),today.withDayOfMonth(1),today,null).revenue()).isZero();
  // The freed hour can be recorded again.
  mvc.perform(walkIn(owner,played,"true","","Anh Tuấn",8)).andExpect(status().is3xxRedirection());
  assertThat(notifications.count()).isZero();
 }
}
