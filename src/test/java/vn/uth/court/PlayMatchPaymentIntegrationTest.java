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

/** Kèo giao lưu with prepaid shares: payment window, host confirmation, refunds when leaving early, forfeits when leaving late. */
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
 Account owner,host,p1,p2;Booking slot;LocalDate tomorrow;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@pay.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("08"+String.format("%08d",accounts.count()+21));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 /** Moves the test clock to a local (Vietnam) time. */
 void at(LocalDateTime local){clock.value=local.atZone(AppConstants.ZONE).toInstant();}
 @BeforeEach void setup(){
  at(LocalDateTime.of(2026,12,10,10,0));
  for(String table:List.of("play_match_messages","play_match_members","play_matches","assistant_booking_quotes","admin_audit","email_otp","notifications","reviews","bookings","blocked_slots","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("VCB");owner.setBankAccountNo("1234567890");owner.setBankAccountName("QA OWNER");accounts.saveAndFlush(owner);
  host=account("CUSTOMER","host","Nguyễn Văn An");p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");
  var c=new Court();c.setOwner(owner);c.setName("Sân 1");c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  var court=courts.saveAndFlush(c);
  tomorrow=booking.today().plusDays(1);
  slot=booking.bookHours(court.getId(),tomorrow,List.of(18,19),host,UUID.randomUUID().toString()).getFirst();
  booking.commit(slot.getId(),host);booking.reportDeposit(slot.getId(),host);
 }
 long openPrepaid(int slots)throws Exception{
  var location=mvc.perform(post("/matches").with(as(host)).with(csrf()).param("booking",slot.getId().toString()).param("level","ANY").param("slots",String.valueOf(slots)).param("cost","100000")
    .param("bankCode","MB").param("bankAccountNo","0123 456 789").param("bankAccountName","  Nguyễn  Văn   An "))
   .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
  assertThat(location).matches("/matches/\\d+");
  return Long.parseLong(location.substring("/matches/".length()));
 }
 String page(String url,RequestPostProcessor... auth)throws Exception{
  var request=get(url);for(var a:auth)request.with(a);
  return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
 }
 List<String> notes(Account a){return notifications.recentFor(a.getId()).stream().map(Notification::getMessage).toList();}
 PlayMatchMember member(long id,Account a){return matches.membership(matches.get(id),a).orElseThrow();}
 /** p joins, is accepted, reports the transfer and the host confirms it. */
 PlayMatchMember paidSeat(long id,Account p){
  var m=matches.request(id,p,null);matches.decide(id,m.getId(),host,true);matches.reportPayment(id,p);matches.confirmPayment(id,m.getId(),host,true);
  return member(id,p);
 }

 @Test void acceptedPlayerPaysTheHostAndTheHostConfirms()throws Exception{
  long id=openPrepaid(2);
  var match=matches.get(id);
  assertThat(match.prepay()).isTrue();assertThat(match.getBankAccountNo()).isEqualTo("0123456789");assertThat(match.getBankAccountName()).isEqualTo("NGUYEN VAN AN");
  assertThat(page("/matches/"+id)).contains("Chuyển trước cho chủ kèo khi được nhận").doesNotContain("0123456789");
  long request=matches.request(id,p1,"cho mình vào").getId();
  assertThat(page("/matches/"+id,as(p1))).contains("số tài khoản và mã QR của chủ kèo sẽ hiện ngay tại đây").doesNotContain("0123456789");
  mvc.perform(post("/matches/"+id+"/members/"+request+"/accept").with(as(host)).with(csrf())).andExpect(flash().attribute("success","Đã nhận người chơi vào kèo."));
  var seat=member(id,p1);
  assertThat(seat.getStatus()).isEqualTo("AWAITING_PAYMENT");assertThat(seat.getPaymentDueAt()).isEqualTo(LocalDateTime.of(2026,12,10,10,30));
  assertThat(matches.get(id).getAcceptedCount()).isEqualTo(1);
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã nhận bạn").contains("100.000 VNĐ").contains("30 phút"));
  assertThat(matches.canChat(matches.get(id),p1)).isTrue();
  // Only the accepted player sees the host's account, with a QR and a unique transfer note.
  var payPage=page("/matches/"+id,as(p1));
  assertThat(payPage).contains("Chuyển tiền giữ chỗ").contains("0123456789").contains("NGUYEN VAN AN").contains("SANNHA KEO "+id+" "+request).contains("10:30 10/12/2026").contains("Tôi đã chuyển tiền").contains("img.vietqr.io");
  assertThat(page("/matches/"+id,as(p2))).doesNotContain("0123456789");
  assertThat(page("/matches/"+id,as(host))).contains("hạn chuyển 10:30 10/12");
  assertThatThrownBy(()->matches.confirmPayment(id,request,host,true)).hasMessageContaining("chưa báo chuyển");
  mvc.perform(post("/matches/"+id+"/pay").with(as(p1)).with(csrf())).andExpect(flash().attribute("success","Đã báo chuyển tiền. Chủ kèo kiểm tra tài khoản rồi xác nhận."));
  assertThat(member(id,p1).getStatus()).isEqualTo("PAYMENT_SENT");
  assertThat(notes(host)).anySatisfy(n->assertThat(n).contains("Bình báo đã chuyển 100.000 VNĐ"));
  assertThat(page("/matches/"+id,as(p1))).contains("Chờ chủ kèo kiểm tra").doesNotContain("Tôi đã chuyển tiền");
  assertThat(page("/matches/"+id,as(host))).contains("Đã nhận tiền").contains("Chưa nhận được");
  mvc.perform(post("/matches/"+id+"/pay").with(as(p1)).with(csrf())).andExpect(flash().attribute("error","Không có khoản cần chuyển cho kèo này."));
  // Nothing arrived: the player gets a fresh window.
  at(LocalDateTime.of(2026,12,10,11,0));
  mvc.perform(post("/matches/"+id+"/members/"+request+"/received").with(as(p2)).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/matches/"+id+"/members/"+request+"/not-received").with(as(host)).with(csrf())).andExpect(flash().attribute("success","Đã báo người chơi kiểm tra lại giao dịch."));
  seat=member(id,p1);
  assertThat(seat.getStatus()).isEqualTo("AWAITING_PAYMENT");assertThat(seat.getPaymentReportedAt()).isNull();assertThat(seat.getPaymentDueAt()).isEqualTo(LocalDateTime.of(2026,12,10,11,30));
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("chưa nhận được tiền"));
  matches.reportPayment(id,p1);
  mvc.perform(post("/matches/"+id+"/members/"+request+"/received").with(as(host)).with(csrf())).andExpect(flash().attribute("success","Đã xác nhận nhận tiền. Người chơi chính thức tham gia kèo."));
  seat=member(id,p1);
  assertThat(seat.getStatus()).isEqualTo("ACCEPTED");assertThat(seat.getPaidAt()).isNotNull();assertThat(seat.statusLabel()).isEqualTo("Đã tham gia");
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã nhận tiền của bạn"));
  assertThat(matches.payment(matches.get(id),seat)).isNull();
  assertThat(page("/matches/"+id,as(p1))).doesNotContain("Chuyển tiền giữ chỗ").contains("chủ kèo phải hoàn lại tiền cho bạn");
  assertThat(page("/matches/"+id)).contains("Bình");
 }

 @Test void leavingEarlyIsRefundedAndBlocksRejoiningUntilTheHostConfirms()throws Exception{
  long id=openPrepaid(1);
  var seat=paidSeat(id,p1);
  mvc.perform(post("/matches/"+id+"/leave").with(as(p1)).with(csrf())).andExpect(flash().attribute("success","Bạn đã rời kèo."));
  seat=member(id,p1);
  assertThat(seat.getStatus()).isEqualTo("LEFT");assertThat(seat.isForfeited()).isFalse();
  var view=matches.view(matches.get(id));
  assertThat(matches.refundDue(view,seat)).isTrue();assertThat(matches.get(id).getAcceptedCount()).isZero();
  assertThat(notes(host)).anySatisfy(n->assertThat(n).contains("Bình đã rời kèo").contains("Bạn cần hoàn 100.000 VNĐ"));
  assertThat(page("/matches/"+id,as(host))).contains("Cần hoàn 100.000đ").contains("Đã hoàn tiền");
  assertThat(page("/matches/"+id,as(p1))).contains("Chủ kèo cần hoàn lại 100.000đ cho bạn");
  assertThatThrownBy(()->matches.request(id,p1,null)).hasMessageContaining("chưa xác nhận hoàn tiền");
  long mid=seat.getId();
  mvc.perform(post("/matches/"+id+"/members/"+mid+"/refunded").with(as(p2)).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/matches/"+id+"/members/"+mid+"/refunded").with(as(host)).with(csrf())).andExpect(flash().attribute("success","Đã ghi nhận hoàn tiền và báo người chơi."));
  assertThat(member(id,p1).getRefundedAt()).isNotNull();
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã hoàn 100.000 VNĐ"));
  mvc.perform(post("/matches/"+id+"/members/"+mid+"/refunded").with(as(host)).with(csrf())).andExpect(flash().attribute("error","Không có khoản cần hoàn cho người này."));
  // Refund settled: the player may ask again, starting from a clean slate.
  var again=matches.request(id,p1,null);
  assertThat(again.getStatus()).isEqualTo("PENDING");assertThat(again.getRefundedAt()).isNull();assertThat(again.getPaymentReportedAt()).isNull();
 }

 @Test void unpaidSeatsExpireAndLateLeaversLoseTheirShare()throws Exception{
  long id=openPrepaid(1);
  var request=matches.request(id,p1,null);matches.decide(id,request.getId(),host,true);
  assertThatThrownBy(()->matches.request(id,p2,null)).hasMessageContaining("Đã đủ người");
  // 31 minutes later any page view releases the seat.
  at(LocalDateTime.of(2026,12,10,10,31));
  assertThat(page("/matches")).contains("Sân 1");
  assertThat(member(id,p1).getStatus()).isEqualTo("EXPIRED");assertThat(member(id,p1).statusLabel()).isEqualTo("Hết hạn chuyển tiền");
  assertThat(matches.get(id).getAcceptedCount()).isZero();
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã được trả lại"));
  assertThat(notes(host)).anySatisfy(n->assertThat(n).contains("Bình không chuyển tiền đúng hạn"));
  assertThat(matches.expireOverdue()).isZero();
  assertThatThrownBy(()->matches.reportPayment(id,p1)).hasMessageContaining("Không có khoản");
  assertThat(page("/matches/"+id,as(p1))).contains("Xin tham gia");
  // p2 takes the seat and pays; the day after, 1 hour before play, leaving forfeits the money.
  var seat=paidSeat(id,p2);
  at(tomorrow.atTime(17,0));
  assertThat(matches.refundableLeave(matches.view(matches.get(id)))).isFalse();
  assertThat(page("/matches/"+id,as(p2))).contains("nếu rời kèo bây giờ bạn sẽ mất số tiền đã chuyển");
  matches.leave(id,p2);
  seat=member(id,p2);
  assertThat(seat.isForfeited()).isTrue();assertThat(matches.refundDue(matches.view(matches.get(id)),seat)).isFalse();
  assertThat(notes(host)).anySatisfy(n->assertThat(n).contains("Châu đã rời kèo").contains("không được hoàn tiền"));
  assertThat(page("/matches/"+id,as(p2))).contains("không được hoàn");
  assertThat(page("/matches/"+id,as(host))).contains("rời sát giờ, không hoàn tiền");
  // A player accepted 15 minutes before play must pay before it starts.
  at(tomorrow.atTime(17,45));
  var late=matches.request(id,p1,null);matches.decide(id,late.getId(),host,true);
  assertThat(member(id,p1).getPaymentDueAt()).isEqualTo(tomorrow.atTime(18,0));
  // An unpaid seat that is given up never forfeits anything.
  matches.leave(id,p1);
  assertThat(member(id,p1).isForfeited()).isFalse();
 }

 @Test void closingOrCancellingOwesPaidPlayersARefund()throws Exception{
  long id=openPrepaid(2);
  var seat=paidSeat(id,p1);
  var pending=matches.request(id,p2,null);
  matches.close(id,host);
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("Chủ kèo sẽ hoàn 100.000 VNĐ cho bạn"));
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("Chủ kèo đã đóng kèo").doesNotContain("hoàn"));
  assertThat(matches.refundDue(matches.view(matches.get(id)),member(id,p1))).isTrue();
  assertThat(matches.refundDue(matches.view(matches.get(id)),pending)).isFalse();
  // The reopen form keeps the host's account.
  assertThat(page("/matches/new?booking="+slot.getId(),as(host))).contains("value=\"0123456789\"").contains("value=\"NGUYEN VAN AN\"").contains("<option value=\"MB\" selected=\"selected\">");
  matches.create(slot.getId(),host,"ANY",2,new BigDecimal("100000"),null,PlayMatchService.bank("MB","0123456789","NGUYEN VAN AN"));
  assertThat(matches.refundDue(matches.view(matches.get(id)),member(id,p1))).isFalse();
  booking.cancel(slot.getId(),host,BookingService.RefundAccount.of("MB","0123456789","NGUYEN VAN AN"));
  assertThat(matches.view(matches.get(id)).state()).isEqualTo("BOOKING_CANCELLED");
  matches.markRefunded(id,seat.getId(),host);
  assertThat(member(id,p1).getRefundedAt()).isNotNull();
  assertThatThrownBy(()->matches.markRefunded(id,seat.getId(),p1)).isInstanceOf(AccessDeniedException.class);
 }

 @Test void hostAccountIsValidatedAndOptional()throws Exception{
  assertThat(PlayMatchService.bank(null,null,null)).isNull();
  assertThat(PlayMatchService.bank(" "," "," ")).isNull();
  assertThatThrownBy(()->PlayMatchService.bank("XYZ","123456","AN")).hasMessageContaining("ngân hàng hợp lệ");
  assertThatThrownBy(()->PlayMatchService.bank("VCB","12a45","AN")).hasMessageContaining("6–19 chữ số");
  assertThatThrownBy(()->PlayMatchService.bank("VCB","123456","AN 2")).hasMessageContaining("tên chủ tài khoản");
  assertThat(PlayMatchService.bank("VCB","123 456","Đặng Đức")).isEqualTo(new PlayMatchService.Bank("VCB","123456","DANG DUC"));
  mvc.perform(post("/matches").with(as(host)).with(csrf()).param("booking",slot.getId().toString()).param("slots","1").param("cost","100000").param("bankCode","VCB"))
   .andExpect(redirectedUrl("/matches/new?booking="+slot.getId())).andExpect(flash().attribute("error","Số tài khoản gồm 6–19 chữ số."));
  // A free match with an account, or a paid one without, keeps the old flow: accepted at once.
  var free=matches.create(slot.getId(),host,"ANY",1,BigDecimal.ZERO,null,PlayMatchService.bank("VCB","123456","AN"));
  assertThat(free.prepay()).isFalse();
  long id=free.getId();
  var m=matches.request(id,p1,null);matches.decide(id,m.getId(),host,true);
  assertThat(member(id,p1).getStatus()).isEqualTo("ACCEPTED");
  assertThat(matches.payment(matches.get(id),member(id,p1))).isNull();assertThat(matches.payment(matches.get(id),null)).isNull();
 }
}
