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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Dịch vụ chụp hình / quay video highlight trong kèo: chủ sân bật khi mở kèo, khách tích khi vào kèo và trả thêm 200.000đ. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:matchmedia;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class MatchMediaIntegrationTest {
 static class TestClock extends Clock {
  volatile Instant value;
  public ZoneId getZone(){return AppConstants.ZONE;}
  public Clock withZone(ZoneId zone){return Clock.fixed(value,zone);}
  public Instant instant(){return value;}
 }
 @TestConfiguration static class Config {@Bean @Primary TestClock mediaClock(){return new TestClock();}}
 @Autowired TestClock clock; @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingService booking;
 @Autowired PlayMatchService matches; @Autowired NotificationRepository notifications; @Autowired WorkspaceTasks tasks;
 Account owner,p1,p2;Court court;LocalDate tomorrow;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@media.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("07"+String.format("%08d",accounts.count()+41));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 void at(LocalDateTime local){clock.value=local.atZone(AppConstants.ZONE).toInstant();}
 String page(String url,RequestPostProcessor... auth)throws Exception{
  var request=get(url);for(var a:auth)request.with(a);
  return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
 }
 List<String> notes(Account a){return notifications.recentFor(a.getId()).stream().map(Notification::getMessage).toList();}
 PlayMatchMember member(long id,Account a){return matches.membership(matches.get(id),a).orElseThrow();}

 @BeforeEach void setup(){
  at(LocalDateTime.of(2026,12,10,10,0));
  for(String table:List.of("play_match_messages","play_match_members","blocked_slots","play_matches","notifications","reviews","bookings","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("MB");owner.setBankAccountNo("0123456789");owner.setBankAccountName("NGUYEN VAN AN");accounts.saveAndFlush(owner);
  p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");
  var c=new Court();c.setOwner(owner);c.setName("Sân 1");c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  court=courts.saveAndFlush(c);
  tomorrow=booking.today().plusDays(1);
 }

 /** 18h–20h ngày mai, 300.000đ chia cho 4 người = 75.000đ mỗi người. */
 long openWithMedia()throws Exception{
  mvc.perform(post("/owner/matches").with(as(owner)).with(csrf()).param("court",court.getId().toString()).param("date",tomorrow.toString())
    .param("startHour","18").param("endHour","20").param("players","4").param("media","true")).andExpect(status().is3xxRedirection());
  return db.queryForObject("select max(id) from play_matches",Long.class);
 }

 @Test void ownersOfferTheServiceAndOnlyPlayersWhoTickItPayTheFee()throws Exception{
  assertThat(page("/owner/matches",as(owner))).contains("Có dịch vụ chụp hình / quay video highlight (+200.000 VNĐ)");
  long id=openWithMedia();
  var m=matches.get(id);
  assertThat(m.offersMedia()).isTrue();assertThat(m.getMediaFee()).isEqualByComparingTo("200000");assertThat(m.getCostPerPerson()).isEqualByComparingTo("75000");
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("có quay/chụp highlight"));
  assertThat(page("/matches")).contains("có quay/chụp highlight (tùy chọn)");
  assertThat(page("/matches/"+id,as(p1))).contains("Có chụp hình / quay video highlight · +200.000đ").contains("name=\"media\"");

  // p1 dẫn thêm 1 người và tích quay/chụp: 2 phần tiền sân + 200.000đ một lần.
  mvc.perform(post("/matches/"+id+"/join").with(as(p1)).with(csrf()).param("guests","1").param("media","true"))
    .andExpect(flash().attribute("success","Đã giữ 2 chỗ (bạn và 1 người đi cùng). Chuyển 350.000 VNĐ trong 30 phút rồi bấm “Tôi đã chuyển tiền”."));
  var withMedia=member(id,p1);
  assertThat(withMedia.isMediaService()).isTrue();
  assertThat(PlayMatchService.due(m,withMedia)).isEqualByComparingTo("350000");
  assertThat(PlayMatchService.mediaCharge(m,withMedia)).isEqualByComparingTo("200000");
  assertThat(matches.payment(matches.get(id),withMedia).amount()).isEqualByComparingTo("350000");
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình (cùng 1 người đi cùng), có đặt chụp hình / quay highlight, giữ chỗ").contains("350.000 VNĐ"));
  assertThat(page("/matches/"+id,as(p1))).contains("Bạn đã đặt chụp hình / quay video highlight (200.000đ, đã gồm trong số tiền chuyển)");

  // p2 không tích: trả như bình thường.
  mvc.perform(post("/matches/"+id+"/join").with(as(p2)).with(csrf())).andExpect(flash().attributeExists("success"));
  var plain=member(id,p2);
  assertThat(plain.isMediaService()).isFalse();
  assertThat(PlayMatchService.due(m,plain)).isEqualByComparingTo("75000");
  assertThat(page("/matches/"+id,as(p2))).doesNotContain("Bạn đã đặt chụp hình");

  // Chủ sân thấy ai đã đặt quay/chụp.
  String hostView=page("/matches/"+id,as(owner));
  assertThat(hostView.split("Đặt quay/chụp highlight",-1)).hasSize(2);
  assertThat(page("/owner/matches",as(owner))).contains("có quay/chụp highlight");

  // Tự xác nhận tiền (SePay): chuyển thiếu phí dịch vụ thì chưa nhận, đủ thì vào kèo.
  assertThat(matches.autoPaid(owner.getId(),id,withMedia.getId(),BigDecimal.valueOf(150000)).outcome()).isEqualTo(PaymentTransaction.UNMATCHED);
  assertThat(matches.autoPaid(owner.getId(),id,withMedia.getId(),BigDecimal.valueOf(350000)).outcome()).isEqualTo(PaymentTransaction.MATCHED);
  assertThat(member(id,p1).getStatus()).isEqualTo("ACCEPTED");

  // Rời sớm: hoàn 90% của toàn bộ số đã chuyển, gồm cả phí dịch vụ.
  matches.leave(id,p1,BookingService.RefundAccount.of("MB","970412345678","Tran Thi Binh"));
  assertThat(member(id,p1).getRefundAmount()).isEqualByComparingTo("315000");
 }

 @Test void closingTheMatchRefundsTheFeeAndMatchesWithoutTheServiceRejectIt()throws Exception{
  long id=openWithMedia();
  var seat=matches.request(id,p1,null,0,true);
  matches.reportPayment(id,p1);matches.confirmPayment(id,seat.getId(),owner,true);
  matches.close(id,owner);
  assertThat(member(id,p1).getRefundAmount()).isEqualByComparingTo("275000");

  // Kèo không bật dịch vụ: không có ô tích, gửi lên vẫn bị từ chối.
  long plain=matches.createForOwner(owner,court.getId(),tomorrow.plusDays(1),18,20,"ANY",4,null).getId();
  assertThat(matches.get(plain).offersMedia()).isFalse();
  assertThat(page("/matches/"+plain,as(p2))).doesNotContain("name=\"media\"").doesNotContain("quay video highlight");
  mvc.perform(post("/matches/"+plain+"/join").with(as(p2)).with(csrf()).param("media","true"))
    .andExpect(flash().attribute("error","Kèo này không có dịch vụ chụp hình / quay video highlight."));
  assertThat(matches.membership(matches.get(plain),p2)).isEmpty();
 }

 @Test void ownersSendTheVideoLinkAfterPlayingAndLateDeliveryLetsPlayersClaimTheFeeBack()throws Exception{
  long id=openWithMedia();
  var first=matches.request(id,p1,null,0,true);
  assertThat(matches.autoPaid(owner.getId(),id,first.getId(),BigDecimal.valueOf(275000)).outcome()).isEqualTo(PaymentTransaction.MATCHED);
  var second=matches.request(id,p2,null,0,true);
  matches.reportPayment(id,p2);matches.confirmPayment(id,second.getId(),owner,true);
  var m=matches.get(id);
  assertThat(matches.mediaState(m,member(id,p1))).isEqualTo("PENDING");
  assertThat(PlayMatchService.mediaDeadline(m)).isEqualTo(tomorrow.plusDays(2).atTime(20,0));
  // Chưa tới giờ chơi: chưa gửi được, chưa thành việc cần làm.
  assertThatThrownBy(()->matches.sendMedia(id,first.getId(),owner,"https://drive.google.com/file/d/abc")).hasMessageContaining("chưa bắt đầu");
  assertThat(tasks.owner(owner).matchMedia()).isZero();
  assertThat(page("/matches/"+id,as(p1))).contains("Video / ảnh highlight").contains("trong vòng 48 giờ sau buổi chơi");

  // Đang chơi: chủ sân thấy việc cần làm và ô dán link cạnh từng người.
  at(tomorrow.atTime(18,30));
  assertThat(tasks.owner(owner).matchMedia()).isEqualTo(2);
  assertThat(page("/owner",as(owner))).contains("2 người chơi chờ nhận video/ảnh highlight");
  assertThat(page("/owner/matches",as(owner))).contains("📷 2 người chờ video/ảnh");
  assertThat(page("/matches/"+id,as(owner))).contains("Gửi link video/ảnh").contains("Gửi link video/ảnh trước 20:00 "+String.format("%02d/%02d",tomorrow.plusDays(2).getDayOfMonth(),tomorrow.plusDays(2).getMonthValue()));
  for(String bad:List.of("javascript:alert(1)","drive.google.com/abc","https://localhost/x",""))
   assertThatThrownBy(()->matches.sendMedia(id,first.getId(),owner,bad)).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->matches.sendMedia(id,first.getId(),p2,"https://drive.google.com/x")).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  mvc.perform(post("/matches/"+id+"/members/"+first.getId()+"/media").with(as(owner)).with(csrf()).param("link","https://drive.google.com/drive/folders/highlight-binh"))
    .andExpect(flash().attribute("success","Đã gửi link video/ảnh highlight và báo người chơi."));
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("Video/ảnh highlight kèo").contains("đã sẵn sàng"));
  assertThat(matches.mediaState(matches.get(id),member(id,p1))).isEqualTo("DELIVERED");
  assertThat(tasks.owner(owner).matchMedia()).isEqualTo(1);
  // Link chỉ người được gửi và chủ sân thấy.
  assertThat(page("/matches/"+id,as(p1))).contains("Mở video/ảnh highlight").contains("https://drive.google.com/drive/folders/highlight-binh");
  assertThat(page("/matches/"+id,as(owner))).contains("https://drive.google.com/drive/folders/highlight-binh").contains("Cập nhật link");
  assertThat(page("/matches/"+id,as(p2))).doesNotContain("highlight-binh");
  assertThat(page("/matches/"+id)).doesNotContain("highlight-binh");

  // p2 chưa có video: trước hạn chưa yêu cầu hoàn được; quá 48 giờ sau buổi chơi thì được.
  var account=BookingService.RefundAccount.of("MB","970412345678","Le Minh Chau");
  assertThatThrownBy(()->matches.claimMediaRefund(id,p2,account)).hasMessageContaining("có hạn tới 20:00");
  at(tomorrow.plusDays(2).atTime(20,1));
  assertThat(page("/matches/"+id,as(p2))).contains("Chưa nhận được video, yêu cầu hoàn phí");
  assertThatThrownBy(()->matches.claimMediaRefund(id,p1,account)).hasMessageContaining("đã gửi video");
  mvc.perform(post("/matches/"+id+"/media-refund").with(as(p2)).with(csrf()).param("refundBank","MB").param("refundAccountNo","970412345678").param("refundAccountName","Le Minh Chau"))
    .andExpect(flash().attribute("success","Đã gửi yêu cầu hoàn phí quay/chụp. Chủ sân hoàn trong vòng 48 giờ."));
  var claimed=member(id,p2);
  assertThat(claimed.getRefundAmount()).isEqualByComparingTo("200000");assertThat(claimed.getRefundStatus()).isEqualTo(Booking.REFUND_REQUESTED);
  assertThat(claimed.getStatus()).isEqualTo("ACCEPTED");
  assertThat(matches.mediaState(matches.get(id),claimed)).isEqualTo("CLAIMED");
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Châu chưa nhận được video/ảnh highlight").contains("200.000 VNĐ"));
  assertThat(tasks.owner(owner).matchMedia()).isZero();
  assertThat(tasks.owner(owner).matchRefunds()).isEqualTo(1);
  assertThat(page("/owner/refunds",as(owner))).contains("hoàn phí quay/chụp (chưa nhận video)").contains("200.000");
  assertThat(page("/matches/"+id,as(p2))).contains("Bạn đã yêu cầu hoàn phí quay/chụp");
  assertThatThrownBy(()->matches.claimMediaRefund(id,p2,account)).hasMessageContaining("đã yêu cầu hoàn");
  assertThatThrownBy(()->matches.sendMedia(id,claimed.getId(),owner,"https://drive.google.com/late")).hasMessageContaining("yêu cầu hoàn phí");
  // Chủ sân hoàn qua SePay với nội dung HOAN KEO: ghi nhận tự động.
  assertThat(matches.autoRefunded(owner.getId(),id,claimed.getId(),BigDecimal.valueOf(200000)).outcome()).isEqualTo(PaymentTransaction.MATCHED);
  assertThat(member(id,p2).getRefundStatus()).isEqualTo(Booking.REFUND_DONE);
 }
}
