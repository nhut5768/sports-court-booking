package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Kèo của chủ sân: trả phần tiền sân trước khi vào kèo, hạn chuyển, chủ sân xác nhận, hoàn 90% khi rời từ 3 tiếng trước, mất tiền khi rời muộn, hoàn đủ khi đóng kèo. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:playmatchpay;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class PlayMatchPaymentIntegrationTest {
 static class TestClock extends Clock {
  volatile Instant value;
  public ZoneId getZone(){return AppConstants.ZONE;}
  public Clock withZone(ZoneId zone){return Clock.fixed(value,zone);}
  public Instant instant(){return value;}
 }
 @TestConfiguration static class Config {@Bean @Primary TestClock matchClock(){return new TestClock();}}
 @Autowired TestClock clock; @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingService booking;
 @Autowired PlayMatchService matches; @Autowired NotificationRepository notifications;
 Account owner,p1,p2,p3;Court court;LocalDate tomorrow;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@pay.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("08"+String.format("%08d",accounts.count()+21));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 Court court(String name,long price){
  var c=new Court();c.setOwner(owner);c.setName(name);c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(price));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  return courts.saveAndFlush(c);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 /** Moves the test clock to a local (Vietnam) time. */
 void at(LocalDateTime local){clock.value=local.atZone(AppConstants.ZONE).toInstant();}
 @BeforeEach void setup(){
  at(LocalDateTime.of(2026,12,10,10,0));
  for(String table:List.of("play_match_messages","play_match_members","blocked_slots","play_matches","assistant_booking_quotes","admin_audit","email_otp","notifications","reviews","bookings","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("MB");owner.setBankAccountNo("0123456789");owner.setBankAccountName("NGUYEN VAN AN");accounts.saveAndFlush(owner);
  p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");p3=account("CUSTOMER","p3","Phạm Gia Dũng");
  court=court("Sân 1",150000);
  tomorrow=booking.today().plusDays(1);
 }
 /** 18h–20h tomorrow, 300.000đ shared by the given number of players. */
 long open(int players){return matches.createForOwner(owner,court.getId(),tomorrow,18,20,"ANY",players,null).getId();}
 String page(String url,RequestPostProcessor... auth)throws Exception{
  var request=get(url);for(var a:auth)request.with(a);
  return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
 }
 List<String> notes(Account a){return notifications.recentFor(a.getId()).stream().map(Notification::getMessage).toList();}
 PlayMatchMember member(long id,Account a){return matches.membership(matches.get(id),a).orElseThrow();}
 /** p holds a seat, reports the transfer and the owner confirms it. */
 PlayMatchMember paidSeat(long id,Account p){
  var m=matches.request(id,p,null);matches.reportPayment(id,p);matches.confirmPayment(id,m.getId(),owner,true);
  return member(id,p);
 }

 @Test void aSeatIsHeldUntilThePlayerPaysAndTheOwnerConfirms()throws Exception{
  long id=open(2);
  assertThat(matches.get(id).getCostPerPerson()).isEqualByComparingTo("150000");
  assertThat(page("/matches/"+id)).contains("Chuyển trước cho chủ sân trong 30 phút").doesNotContain("0123456789");
  mvc.perform(post("/matches/"+id+"/join").with(as(p1)).with(csrf())).andExpect(status().is3xxRedirection());
  var seat=member(id,p1);long request=seat.getId();
  assertThat(seat.getStatus()).isEqualTo("AWAITING_PAYMENT");assertThat(seat.getPaymentDueAt()).isEqualTo(LocalDateTime.of(2026,12,10,10,30));
  assertThat(seat.statusLabel()).isEqualTo("Đang giữ chỗ, chờ chuyển tiền");
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình giữ chỗ kèo").contains("150.000 VNĐ").contains("30 phút"));
  var payPage=page("/matches/"+id,as(p1));
  assertThat(payPage).contains("Thanh toán phần tiền sân").contains("0123456789").contains("NGUYEN VAN AN").contains("SANNHA KEO "+id+" "+request).contains("10:30 10/12/2026").contains("Tôi đã chuyển tiền").contains("img.vietqr.io");
  assertThat(page("/matches/"+id,as(owner))).contains("hạn chuyển 10:30 10/12");
  assertThatThrownBy(()->matches.confirmPayment(id,request,owner,true)).hasMessageContaining("chưa báo chuyển");
  mvc.perform(post("/matches/"+id+"/pay").with(as(p1)).with(csrf())).andExpect(flash().attribute("success","Đã báo chuyển tiền. Chủ kèo kiểm tra tài khoản rồi xác nhận."));
  assertThat(member(id,p1).getStatus()).isEqualTo("PAYMENT_SENT");
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình báo đã chuyển 150.000 VNĐ"));
  assertThat(page("/matches/"+id,as(p1))).contains("Chờ chủ kèo kiểm tra").doesNotContain("Tôi đã chuyển tiền");
  assertThat(page("/matches/"+id,as(owner))).contains("Đã nhận tiền").contains("Chưa nhận được");
  mvc.perform(post("/matches/"+id+"/pay").with(as(p1)).with(csrf())).andExpect(flash().attribute("error","Không có khoản cần chuyển cho kèo này."));
  // Nothing arrived: the player gets a fresh window.
  at(LocalDateTime.of(2026,12,10,11,0));
  mvc.perform(post("/matches/"+id+"/members/"+request+"/not-received").with(as(p2)).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/matches/"+id+"/members/"+request+"/not-received").with(as(owner)).with(csrf())).andExpect(flash().attribute("success","Đã báo người chơi kiểm tra lại giao dịch."));
  seat=member(id,p1);
  assertThat(seat.getStatus()).isEqualTo("AWAITING_PAYMENT");assertThat(seat.getPaymentReportedAt()).isNull();assertThat(seat.getPaymentDueAt()).isEqualTo(LocalDateTime.of(2026,12,10,11,30));
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("chưa nhận được tiền"));
  matches.reportPayment(id,p1);
  mvc.perform(post("/matches/"+id+"/members/"+request+"/received").with(as(owner)).with(csrf())).andExpect(flash().attribute("success","Đã xác nhận nhận tiền. Người chơi chính thức tham gia kèo."));
  seat=member(id,p1);
  assertThat(seat.getStatus()).isEqualTo("ACCEPTED");assertThat(seat.getPaidAt()).isNotNull();assertThat(seat.statusLabel()).isEqualTo("Đã tham gia");
  assertThat(matches.payment(matches.get(id),seat)).isNull();assertThat(matches.payment(matches.get(id),null)).isNull();
  assertThat(page("/matches/"+id,as(p1))).doesNotContain("Thanh toán phần tiền sân").contains("Rời kèo bây giờ thì chủ kèo phải hoàn lại 135.000đ cho bạn");
  assertThat(page("/matches/"+id)).contains("Bình");
 }

 @Test void leavingThreeHoursAheadIsRefundedNinetyPercentAndBlocksRejoiningUntilSettled()throws Exception{
  long id=open(2);
  var seat=paidSeat(id,p1);
  at(tomorrow.atTime(15,0));
  assertThat(matches.refundableLeave(matches.view(matches.get(id)))).isTrue();
  mvc.perform(post("/matches/"+id+"/leave").with(as(p1)).with(csrf())).andExpect(flash().attribute("success","Bạn đã rời kèo."));
  seat=member(id,p1);
  assertThat(seat.getStatus()).isEqualTo("LEFT");assertThat(seat.isForfeited()).isFalse();assertThat(seat.getRefundAmount()).isEqualByComparingTo("135000");
  assertThat(matches.refundDue(matches.view(matches.get(id)),seat)).isTrue();assertThat(matches.get(id).getAcceptedCount()).isZero();
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình đã rời kèo").contains("trước giờ chơi từ 3 tiếng").contains("Bạn cần hoàn 135.000 VNĐ"));
  assertThat(page("/matches/"+id,as(owner))).contains("Cần hoàn 135.000đ").contains("Đã hoàn tiền");
  assertThatThrownBy(()->matches.request(id,p1,null)).hasMessageContaining("chưa xác nhận hoàn tiền");
  long mid=seat.getId();
  mvc.perform(post("/matches/"+id+"/members/"+mid+"/refunded").with(as(p2)).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/matches/"+id+"/members/"+mid+"/refunded").with(as(owner)).with(csrf())).andExpect(flash().attribute("success","Đã ghi nhận hoàn tiền và báo người chơi."));
  assertThat(member(id,p1).getRefundedAt()).isNotNull();
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã hoàn 135.000 VNĐ"));
  mvc.perform(post("/matches/"+id+"/members/"+mid+"/refunded").with(as(owner)).with(csrf())).andExpect(flash().attribute("error","Không có khoản cần hoàn cho người này."));
  // Refund settled: the player may hold a seat again, starting from a clean slate.
  var again=matches.request(id,p1,null);
  assertThat(again.getStatus()).isEqualTo("AWAITING_PAYMENT");assertThat(again.getRefundedAt()).isNull();assertThat(again.getRefundAmount()).isNull();assertThat(again.getPaymentReportedAt()).isNull();
  // An old customer match still refunds the whole share.
  var old=new PlayMatch();old.setBooking(new Booking());old.setCostPerPerson(new BigDecimal("100000"));
  assertThat(PlayMatchService.leaveRefund(old)).isEqualByComparingTo("100000");assertThat(PlayMatchService.leaveRefund(matches.get(id))).isEqualByComparingTo("135000");
 }

 @Test void unpaidSeatsExpireAndLateLeaversLoseTheirShare()throws Exception{
  long id=open(2);
  matches.request(id,p1,null);matches.request(id,p2,null);
  assertThatThrownBy(()->matches.request(id,p3,null)).hasMessageContaining("Đã đủ người");
  // 31 minutes later any page view releases both unpaid seats.
  at(LocalDateTime.of(2026,12,10,10,31));
  assertThat(page("/matches")).contains("Sân 1");
  assertThat(member(id,p1).getStatus()).isEqualTo("EXPIRED");assertThat(member(id,p1).statusLabel()).isEqualTo("Hết hạn chuyển tiền");
  assertThat(matches.get(id).getAcceptedCount()).isZero();
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã được trả lại"));
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình không chuyển tiền đúng hạn"));
  assertThat(matches.expireOverdue()).isZero();
  assertThatThrownBy(()->matches.reportPayment(id,p1)).hasMessageContaining("Không có khoản");
  assertThat(page("/matches/"+id,as(p1))).contains("Giữ chỗ và thanh toán");
  // p3 pays; one minute inside the 3-hour limit, leaving forfeits the money.
  paidSeat(id,p3);
  at(tomorrow.atTime(15,1));
  assertThat(matches.refundableLeave(matches.view(matches.get(id)))).isFalse();
  assertThat(page("/matches/"+id,as(p3))).contains("Còn chưa tới 3 tiếng là đến giờ chơi");
  matches.leave(id,p3);
  var seat=member(id,p3);
  assertThat(seat.isForfeited()).isTrue();assertThat(seat.getRefundAmount()).isNull();assertThat(matches.refundDue(matches.view(matches.get(id)),seat)).isFalse();
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Dũng đã rời kèo").contains("không được hoàn tiền"));
  assertThat(page("/matches/"+id,as(p3))).contains("không được hoàn");
  assertThat(page("/matches/"+id,as(owner))).contains("rời sát giờ, không hoàn tiền");
  // A seat taken 15 minutes before play must be paid before it starts; giving it up unpaid costs nothing.
  at(tomorrow.atTime(17,45));
  matches.request(id,p2,null);
  assertThat(member(id,p2).getPaymentDueAt()).isEqualTo(tomorrow.atTime(18,0));
  matches.leave(id,p2);
  assertThat(member(id,p2).isForfeited()).isFalse();
  at(tomorrow.atTime(18,0));
  assertThat(matches.view(matches.get(id)).state()).isEqualTo("ENDED");
  assertThatThrownBy(()->matches.request(id,p1,null)).hasMessageContaining("Đã tới giờ chơi");
 }

 @Test void closingRefundsPaidPlayersInFullAndReleasesTheHours()throws Exception{
  long id=open(3);
  var seat=paidSeat(id,p1);
  var unpaid=matches.request(id,p2,null);
  mvc.perform(post("/matches/"+id+"/close").with(as(p1)).with(csrf())).andExpect(status().isForbidden());
  matches.close(id,owner);
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("Chủ kèo sẽ hoàn 100.000 VNĐ cho bạn"));
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("Chủ kèo đã đóng kèo").doesNotContain("hoàn"));
  assertThat(member(id,p1).getRefundAmount()).isEqualByComparingTo("100000");
  assertThat(matches.refundDue(matches.view(matches.get(id)),member(id,p1))).isTrue();
  assertThat(matches.refundDue(matches.view(matches.get(id)),member(id,p2))).isFalse();
  assertThat(matches.view(matches.get(id)).stateLabel()).isEqualTo("Chủ kèo đã đóng kèo");
  assertThat(booking.slots(court,tomorrow).stream().filter(s->s.hour()==18||s.hour()==19).map(BookingService.Slot::state)).containsOnly("FREE");
  assertThatThrownBy(()->matches.request(id,p3,null)).hasMessageContaining("Chủ kèo đã đóng kèo");
  matches.markRefunded(id,seat.getId(),owner);
  assertThat(member(id,p1).getRefundedAt()).isNotNull();assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã hoàn 100.000 VNĐ"));
  assertThatThrownBy(()->matches.markRefunded(id,seat.getId(),p1)).isInstanceOf(AccessDeniedException.class);
  assertThat(unpaid.getId()).isNotNull();
 }

 @Test void aFreeCourtNeedsNoPayment(){
  var free=court("Sân miễn phí",0);
  var m=matches.createForOwner(owner,free.getId(),tomorrow,8,10,"BEGINNER",4,null);
  assertThat(m.getCostPerPerson()).isEqualByComparingTo("0");assertThat(m.prepay()).isFalse();
  matches.request(m.getId(),p1,null);
  assertThat(member(m.getId(),p1).getStatus()).isEqualTo("ACCEPTED");
  assertThat(matches.payment(matches.get(m.getId()),member(m.getId(),p1))).isNull();
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình đã vào kèo"));
 }
}
