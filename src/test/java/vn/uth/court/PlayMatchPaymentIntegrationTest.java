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
  assertThat(page("/matches/"+id,as(p1))).doesNotContain("Thanh toán phần tiền sân").contains("Rời kèo và nhận hoàn 135.000đ").contains("(90% số đã chuyển)");
  assertThat(page("/matches/"+id)).contains("Bình");
 }

 @Test void leavingThreeHoursAheadIsRefundedNinetyPercentAndBlocksRejoiningUntilSettled()throws Exception{
  long id=open(2);
  var seat=paidSeat(id,p1);
  at(tomorrow.atTime(15,0));
  assertThat(matches.refundableLeave(matches.view(matches.get(id)))).isTrue();
  // Like cancelling a paid booking, leaving early needs an account to receive the refund.
  mvc.perform(post("/matches/"+id+"/leave").with(as(p1)).with(csrf())).andExpect(flash().attribute("error","Nhập tài khoản ngân hàng để nhận hoàn 135.000 VNĐ."));
  mvc.perform(post("/matches/"+id+"/leave").with(as(p1)).with(csrf()).param("refundBank","XX").param("refundAccountNo","970412345678").param("refundAccountName","Binh"))
   .andExpect(flash().attribute("error","Chọn ngân hàng nhận hoàn tiền."));
  assertThat(member(id,p1).getStatus()).isEqualTo("ACCEPTED");
  mvc.perform(post("/matches/"+id+"/leave").with(as(p1)).with(csrf()).param("refundBank","MB").param("refundAccountNo","9704 1234 5678").param("refundAccountName","Tran Thi Binh"))
   .andExpect(flash().attribute("success","Đã rời kèo. Yêu cầu hoàn tiền đã gửi tới chủ kèo, chủ kèo hoàn trong vòng 48 giờ."));
  seat=member(id,p1);
  LocalDateTime due=tomorrow.plusDays(2).atTime(15,0);
  assertThat(seat.getStatus()).isEqualTo("LEFT");assertThat(seat.isForfeited()).isFalse();assertThat(seat.getRefundAmount()).isEqualByComparingTo("135000");
  assertThat(seat.getRefundStatus()).isEqualTo("REQUESTED");assertThat(seat.getRefundBankCode()).isEqualTo("MB");
  assertThat(seat.getRefundAccountNo()).isEqualTo("970412345678");assertThat(seat.getRefundAccountName()).isEqualTo("TRAN THI BINH");
  assertThat(seat.getRefundRequestedAt()).isEqualTo(tomorrow.atTime(15,0));assertThat(seat.getRefundDueAt()).isEqualTo(due);
  assertThat(seat.refundOverdue(due)).isFalse();assertThat(seat.refundOverdue(due.plusMinutes(1))).isTrue();
  assertThat(seat.refundStatusLabel(due.plusMinutes(1))).isEqualTo("Quá hạn hoàn tiền");
  assertThat(matches.refundDue(matches.view(matches.get(id)),seat)).isTrue();assertThat(matches.get(id).getAcceptedCount()).isZero();
  assertThat(matches.refundLabel(matches.view(matches.get(id)),seat)).isEqualTo("Chờ chủ kèo hoàn tiền");
  String dueText="15:00 "+due.toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình rời kèo").contains("yêu cầu hoàn 135.000 VNĐ").contains("trước "+dueText));
  assertThat(PlayMatchService.refundQr(matches.get(id),seat)).contains("img.vietqr.io").contains("970412345678");
  assertThat(page("/matches/"+id,as(owner))).contains("Chờ chủ kèo hoàn tiền · 135.000đ").contains("970412345678").contains("TRAN THI BINH")
   .contains("Hạn hoàn "+dueText).contains("img.vietqr.io").contains("Đã hoàn tiền").doesNotContain("Chưa nhận được tiền");
  assertThat(page("/matches/"+id,as(p1))).contains("Hạn hoàn tiền: "+dueText).contains("970412345678").doesNotContain("Giữ chỗ và thanh toán");
  assertThat(page("/owner/refunds",as(owner))).contains("Kèo giao lưu cần hoàn · 1 người chơi").contains("#"+id+" · Sân 1").contains("MB · 970412345678 · TRAN THI BINH")
   .contains("135.000 VNĐ").contains("/matches/"+id+"#members-title");
  assertThatThrownBy(()->matches.request(id,p1,null)).hasMessageContaining("chưa xong");
  assertThatThrownBy(()->matches.provideRefundAccount(id,p1,BookingService.RefundAccount.of("MB","123456789","X"))).hasMessageContaining("không có khoản hoàn tiền đang chờ");
  long mid=seat.getId();
  mvc.perform(post("/matches/"+id+"/members/"+mid+"/refunded").with(as(p2)).with(csrf())).andExpect(status().isForbidden());
  // The owner confirmed this payment, so "not received" is not an option.
  mvc.perform(post("/matches/"+id+"/members/"+mid+"/refund-not-received").with(as(owner)).with(csrf())).andExpect(flash().attribute("error","Bạn đã xác nhận nhận tiền của người chơi này nên cần hoàn tiền."));
  mvc.perform(post("/matches/"+id+"/members/"+mid+"/refunded").with(as(owner)).with(csrf())).andExpect(flash().attribute("success","Đã ghi nhận hoàn tiền và báo người chơi."));
  seat=member(id,p1);
  assertThat(seat.getRefundStatus()).isEqualTo("REFUNDED");assertThat(seat.getRefundedAt()).isEqualTo(tomorrow.atTime(15,0));
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã hoàn 135.000 VNĐ").contains("970412345678"));
  assertThat(page("/matches/"+id,as(p1))).contains("Chủ kèo đã hoàn tiền lúc 15:00");
  assertThat(page("/owner/refunds",as(owner))).contains("Kèo giao lưu cần hoàn · 0 người chơi").contains("Kèo #"+id+" · Sân 1").contains("Đã hoàn tiền");
  // Settling twice changes nothing, like a booking refund.
  matches.markRefunded(id,mid,owner);
  assertThat(member(id,p1).getRefundStatus()).isEqualTo("REFUNDED");
  // Refund settled: the player may hold a seat again, starting from a clean slate.
  var again=matches.request(id,p1,null);
  assertThat(again.getStatus()).isEqualTo("AWAITING_PAYMENT");assertThat(again.getRefundedAt()).isNull();assertThat(again.getRefundAmount()).isNull();assertThat(again.getPaymentReportedAt()).isNull();
  assertThat(again.getRefundStatus()).isNull();assertThat(again.getRefundAccountNo()).isNull();assertThat(again.getRefundDueAt()).isNull();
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
  assertThat(page("/matches/"+id,as(p3))).contains("Còn chưa tới 3 tiếng là đến giờ chơi").doesNotContain("Rời kèo và nhận hoàn");
  mvc.perform(post("/matches/"+id+"/leave").with(as(p3)).with(csrf())).andExpect(flash().attribute("success","Đã rời kèo. Rời trong vòng 3 tiếng trước giờ chơi nên không được hoàn tiền."));
  var seat=member(id,p3);
  assertThat(seat.isForfeited()).isTrue();assertThat(seat.getRefundAmount()).isNull();assertThat(seat.getRefundStatus()).isNull();assertThat(matches.refundDue(matches.view(matches.get(id)),seat)).isFalse();
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Dũng đã rời kèo").contains("không được hoàn tiền"));
  assertThat(page("/matches/"+id,as(p3))).contains("không được hoàn");
  assertThat(page("/matches/"+id,as(owner))).contains("rời sát giờ, không hoàn tiền");
  // A seat taken 15 minutes before play must be paid before it starts; giving it up unpaid costs nothing.
  at(tomorrow.atTime(17,45));
  matches.request(id,p2,null);
  assertThat(member(id,p2).getPaymentDueAt()).isEqualTo(tomorrow.atTime(18,0));
  mvc.perform(post("/matches/"+id+"/leave").with(as(p2)).with(csrf())).andExpect(flash().attribute("success","Bạn đã rời kèo."));
  assertThat(member(id,p2).isForfeited()).isFalse();
  at(tomorrow.atTime(18,0));
  assertThat(matches.view(matches.get(id)).state()).isEqualTo("ENDED");
  assertThatThrownBy(()->matches.request(id,p1,null)).hasMessageContaining("Đã tới giờ chơi");
 }

 @Test void closingRefundsPaidPlayersInFullAndReleasesTheHours()throws Exception{
  long id=open(3);
  var seat=paidSeat(id,p1);
  var unpaid=matches.request(id,p2,null);
  var reported=matches.request(id,p3,null);matches.reportPayment(id,p3);
  mvc.perform(post("/matches/"+id+"/close").with(as(p1)).with(csrf())).andExpect(status().isForbidden());
  matches.close(id,owner);
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("Bạn được hoàn 100.000 VNĐ").contains("nhập tài khoản nhận hoàn tiền").contains("48 giờ"));
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("Chủ kèo đã đóng kèo").doesNotContain("hoàn"));
  assertThat(member(id,p1).getRefundAmount()).isEqualByComparingTo("100000");assertThat(member(id,p1).getRefundStatus()).isEqualTo("WAITING_ACCOUNT");
  assertThat(member(id,p1).getRefundDueAt()).isNull();
  assertThat(matches.refundDue(matches.view(matches.get(id)),member(id,p1))).isTrue();
  assertThat(matches.refundDue(matches.view(matches.get(id)),member(id,p2))).isFalse();
  assertThat(matches.refundLabel(matches.view(matches.get(id)),member(id,p1))).isEqualTo("Chờ người chơi nhập tài khoản nhận hoàn tiền");
  // Until the player gives an account there is nothing to transfer to.
  assertThatThrownBy(()->matches.markRefunded(id,seat.getId(),owner)).hasMessageContaining("chưa nhập tài khoản");
  assertThat(page("/matches/"+id,as(p1))).contains("Gửi tài khoản nhận hoàn tiền").contains("Chờ người chơi nhập tài khoản nhận hoàn tiền · 100.000đ");
  assertThat(page("/owner/refunds",as(owner))).contains("Kèo giao lưu cần hoàn · 2 người chơi").contains("Người chơi chưa nhập").contains("Tính từ khi người chơi nhập tài khoản");
  assertThatThrownBy(()->matches.provideRefundAccount(id,p2,BookingService.RefundAccount.of("MB","123456789","Chau"))).hasMessageContaining("không có khoản hoàn tiền");
  assertThatThrownBy(()->matches.provideRefundAccount(id,p1,null)).hasMessageContaining("Nhập tài khoản");
  mvc.perform(post("/matches/"+id+"/refund-account").with(as(p1)).with(csrf()).param("refundBank","MB").param("refundAccountNo","12").param("refundAccountName","Binh"))
   .andExpect(flash().attribute("error","Số tài khoản nhận hoàn tiền gồm 6–30 chữ số."));
  mvc.perform(post("/matches/"+id+"/refund-account").with(as(p1)).with(csrf()).param("refundBank","MB").param("refundAccountNo","970412345678").param("refundAccountName","Tran Thi Binh"))
   .andExpect(flash().attribute("success","Đã gửi tài khoản nhận hoàn tiền. Chủ kèo hoàn trong vòng 48 giờ."));
  assertThat(member(id,p1).getRefundStatus()).isEqualTo("REQUESTED");assertThat(member(id,p1).getRefundDueAt()).isEqualTo(LocalDateTime.of(2026,12,12,10,0));
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình đã nhập tài khoản nhận hoàn 100.000 VNĐ").contains("trước 10:00 12/12/2026"));
  // The owner never got p3's transfer: like a booking, they may say so instead of refunding.
  mvc.perform(post("/matches/"+id+"/members/"+reported.getId()+"/refund-not-received").with(as(p1)).with(csrf())).andExpect(status().isForbidden());
  assertThat(page("/matches/"+id,as(owner))).contains("Chưa nhận được tiền");
  mvc.perform(post("/matches/"+id+"/members/"+reported.getId()+"/refund-not-received").with(as(owner)).with(csrf()))
   .andExpect(flash().attribute("success","Đã ghi nhận chưa nhận được tiền của người chơi và báo cho họ."));
  assertThat(member(id,p3).getRefundStatus()).isEqualTo("NOT_RECEIVED");assertThat(matches.refundDue(matches.view(matches.get(id)),member(id,p3))).isFalse();
  assertThat(notes(p3)).anySatisfy(n->assertThat(n).contains("chưa nhận được tiền bạn chuyển"));
  assertThat(page("/matches/"+id,as(p3))).contains("Chủ kèo báo chưa nhận được tiền bạn chuyển");
  assertThat(matches.view(matches.get(id)).stateLabel()).isEqualTo("Chủ kèo đã đóng kèo");
  assertThat(booking.slots(court,tomorrow).stream().filter(s->s.hour()==18||s.hour()==19).map(BookingService.Slot::state)).containsOnly("FREE");
  assertThatThrownBy(()->matches.request(id,p3,null)).hasMessageContaining("Chủ kèo đã đóng kèo");
  // Past the 48 hours the owner's list flags the refund.
  at(LocalDateTime.of(2026,12,12,10,1));
  assertThat(page("/owner/refunds",as(owner))).contains("table-danger").contains("Quá hạn hoàn tiền");
  assertThat(page("/matches/"+id,as(owner))).contains("Quá hạn hoàn tiền · 100.000đ");
  assertThat(page("/matches/"+id,as(p1))).contains("Đã quá hạn mà chưa nhận được tiền?");
  matches.markRefunded(id,seat.getId(),owner);
  assertThat(member(id,p1).getRefundedAt()).isNotNull();assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã hoàn 100.000 VNĐ"));
  assertThatThrownBy(()->matches.markRefunded(id,seat.getId(),p1)).isInstanceOf(AccessDeniedException.class);
  assertThat(unpaid.getId()).isNotNull();
 }

 @Test void aPlayerMayBringCompanionsWhoEachTakeASeatAndAShare()throws Exception{
  long id=open(4);
  assertThat(matches.get(id).getCostPerPerson()).isEqualByComparingTo("75000");
  assertThat(page("/matches/"+id,as(p1))).contains("Người đi cùng").contains("Chỉ mình tôi · 75.000đ").contains("Tôi và 3 người đi cùng (4 chỗ · 300.000đ)").doesNotContain("Tôi và 4 người");
  mvc.perform(post("/matches/"+id+"/join").with(as(p1)).with(csrf()).param("guests","6")).andExpect(flash().attribute("error","Mỗi người được dẫn tối đa 5 người đi cùng."));
  assertThatThrownBy(()->matches.request(id,p1,null,-1)).hasMessageContaining("tối đa 5");
  mvc.perform(post("/matches/"+id+"/join").with(as(p1)).with(csrf()).param("guests","4")).andExpect(flash().attribute("error","Kèo chỉ còn 4 chỗ, không đủ cho bạn và 4 người đi cùng."));
  mvc.perform(post("/matches/"+id+"/join").with(as(p1)).with(csrf()).param("guests","2"))
   .andExpect(flash().attribute("success","Đã giữ 3 chỗ (bạn và 2 người đi cùng). Chuyển 225.000 VNĐ trong 30 phút rồi bấm “Tôi đã chuyển tiền”."));
  var seat=member(id,p1);
  assertThat(seat.getGuests()).isEqualTo(2);assertThat(seat.seats()).isEqualTo(3);assertThat(seat.partyLabel()).isEqualTo("Bình +2");
  assertThat(matches.get(id).getAcceptedCount()).isEqualTo(3);
  assertThat(matches.payment(matches.get(id),seat).amount()).isEqualByComparingTo("225000");
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình (cùng 2 người đi cùng) giữ chỗ kèo").contains("225.000 VNĐ"));
  assertThat(page("/matches/"+id,as(p1))).contains("225.000đ").contains("bạn và 2 người đi cùng (3 chỗ)");
  // One seat left: p2 cannot bring anyone and the form offers no companions.
  assertThatThrownBy(()->matches.request(id,p2,null,1)).hasMessageContaining("Kèo chỉ còn 1 chỗ");
  assertThat(page("/matches/"+id,as(p2))).doesNotContain("Người đi cùng");
  matches.reportPayment(id,p1);
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình báo đã chuyển 225.000 VNĐ"));
  matches.confirmPayment(id,seat.getId(),owner,true);
  assertThat(page("/matches/"+id,as(owner))).contains("Bình +2").contains("3 chỗ");
  assertThat(page("/matches/"+id)).contains("Bình +2");
  // Leaving early refunds 90% of what the whole group paid and frees all three seats.
  assertThat(page("/matches/"+id,as(p1))).contains("Rời kèo và nhận hoàn 202.500đ");
  matches.leave(id,p1,BookingService.RefundAccount.of("MB","970412345678","Tran Thi Binh"));
  assertThat(member(id,p1).getRefundAmount()).isEqualByComparingTo("202500");assertThat(matches.get(id).getAcceptedCount()).isZero();
  assertThat(page("/owner/refunds",as(owner))).contains("Bình +2").contains("202.500 VNĐ");
  // An unpaid group gives all its seats back when the payment window passes.
  matches.request(id,p2,null,1);
  var group=matches.request(id,p3,null,1);
  assertThat(matches.view(matches.get(id)).state()).isEqualTo("FULL");
  matches.reportPayment(id,p3);matches.confirmPayment(id,group.getId(),owner,true);
  at(LocalDateTime.of(2026,12,10,10,31));
  assertThat(matches.expireOverdue()).isEqualTo(1);
  assertThat(matches.get(id).getAcceptedCount()).isEqualTo(2);
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Châu không chuyển tiền đúng hạn").contains("có lại 2 chỗ trống"));
  // Closing refunds the whole group's share.
  matches.close(id,owner);
  assertThat(member(id,p3).getRefundAmount()).isEqualByComparingTo("150000");
  assertThat(notes(p3)).anySatisfy(n->assertThat(n).contains("Bạn được hoàn 150.000 VNĐ"));
  assertThat(PlayMatchService.owed(matches.get(id),member(id,p3))).isEqualByComparingTo("150000");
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
