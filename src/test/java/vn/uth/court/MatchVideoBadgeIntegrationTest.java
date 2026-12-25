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

/** Nhãn video/ảnh highlight trên danh sách Kèo của bạn: chờ video, đã có video (mở thẳng link), quá hạn. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:matchvideo;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class MatchVideoBadgeIntegrationTest {
 static class TestClock extends Clock {
  volatile Instant value;
  public ZoneId getZone(){return AppConstants.ZONE;}
  public Clock withZone(ZoneId zone){return Clock.fixed(value,zone);}
  public Instant instant(){return value;}
 }
 @TestConfiguration static class Config {@Bean @Primary TestClock videoClock(){return new TestClock();}}
 @Autowired TestClock clock; @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingService booking;
 @Autowired PlayMatchService matches;
 Account owner,p1,p2,p3;Court court;LocalDate tomorrow;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@video.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("08"+String.format("%08d",accounts.count()+61));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 void at(LocalDateTime local){clock.value=local.atZone(AppConstants.ZONE).toInstant();}
 String mine(Account a)throws Exception{
  String html=mvc.perform(get("/matches").with(as(a))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  int start=html.indexOf("id=\"mine-title\"");
  return start<0?"":html.substring(start,html.indexOf("</section>",start));
 }

 @BeforeEach void setup(){
  at(LocalDateTime.of(2026,12,10,10,0));
  for(String table:List.of("play_match_messages","play_match_members","blocked_slots","play_matches","notifications","reviews","bookings","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("MB");owner.setBankAccountNo("0123456789");owner.setBankAccountName("NGUYEN VAN AN");accounts.saveAndFlush(owner);
  p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");p3=account("CUSTOMER","p3","Phạm Gia Dũng");
  var c=new Court();c.setOwner(owner);c.setName("Sân 1");c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  court=courts.saveAndFlush(c);
  tomorrow=booking.today().plusDays(1);
 }

 @Test void playersSeeWhetherTheirHighlightVideoIsReadyFromTheirMatchList()throws Exception{
  var m=matches.createForOwner(owner,court.getId(),tomorrow,18,20,"ANY",4,null,true);
  long id=m.getId();
  var first=matches.request(id,p1,null,0,true);matches.reportPayment(id,p1);matches.confirmPayment(id,first.getId(),owner,true);
  var second=matches.request(id,p2,null,0,true);matches.reportPayment(id,p2);matches.confirmPayment(id,second.getId(),owner,true);
  var plain=matches.request(id,p3,null,0,false);matches.reportPayment(id,p3);matches.confirmPayment(id,plain.getId(),owner,true);

  // Trước và trong buổi chơi: người đặt quay/chụp thấy đang chờ; người không đặt không có nhãn.
  assertThat(mine(p1)).contains("Sân 1").contains("📷 Chờ video highlight").doesNotContain("Đã có video");
  assertThat(mine(p3)).contains("Sân 1").doesNotContain("📷");

  // Chủ sân gửi link cho Bình: nhãn đổi thành Đã có video, bấm là mở thẳng link (tab mới).
  at(tomorrow.atTime(20,30));
  matches.sendMedia(id,first.getId(),owner,"https://drive.google.com/drive/folders/highlight-binh");
  assertThat(mine(p1)).contains("📷 Đã có video · Xem").contains("href=\"https://drive.google.com/drive/folders/highlight-binh\"")
   .contains("target=\"_blank\"").contains("rel=\"noopener noreferrer nofollow\"").doesNotContain("Chờ video highlight");
  assertThat(mine(p2)).contains("📷 Chờ video highlight").doesNotContain("highlight-binh");

  // Quá 48 giờ mà Châu chưa có link: nhãn dẫn tới mục yêu cầu hoàn phí trên trang kèo.
  at(tomorrow.plusDays(2).atTime(21,0));
  assertThat(mine(p2)).contains("📷 Quá hạn video · yêu cầu hoàn phí").contains("/matches/"+id+"#media");
  assertThat(mine(p1)).contains("📷 Đã có video · Xem");

  // Đã yêu cầu hoàn phí thì thôi gắn nhãn (trạng thái hoàn tiền xem trong trang kèo).
  matches.claimMediaRefund(id,p2,new BookingService.RefundAccount("MB","0987654321","LE MINH CHAU"));
  assertThat(mine(p2)).contains("Sân 1").doesNotContain("📷");
  assertThat(matches.mediaBadges(List.of(),null)).isEmpty();
 }
}
