package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Chủ sân xác nhận tiền kèo ngay trên trang Kèo giao lưu của sân (mục Cần xử lý), và nguồn thông báo nổi. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:ownertodo;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class OwnerMatchTodoIntegrationTest {
 @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingService booking;
 @Autowired PlayMatchMemberRepository members; @Autowired NotificationRepository notifications;
 Account owner,p1,p2;Court court;LocalDate tomorrow;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@todo.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("09"+String.format("%08d",accounts.count()+31));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 String page(String url,Account a)throws Exception{return mvc.perform(get(url).with(as(a))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();}
 JsonNode feed(Account a,Long after)throws Exception{
  var request=get("/api/notifications/feed").with(as(a));if(after!=null)request.param("after",after.toString());
  var response=mvc.perform(request).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse();
  return json.readTree(response.getContentAsString());
 }

 @BeforeEach void setup(){
  for(String table:List.of("play_match_messages","play_match_members","blocked_slots","play_matches","notifications","bookings","courts","venues","accounts"))db.update("delete from "+table);
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("VCB");owner.setBankAccountNo("1234567890");owner.setBankAccountName("QA OWNER");accounts.saveAndFlush(owner);
  p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");
  var c=new Court();c.setOwner(owner);c.setName("Sân 1");c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  court=courts.saveAndFlush(c);
  tomorrow=booking.today().plusDays(1);
 }

 long open()throws Exception{
  var location=mvc.perform(post("/owner/matches").with(as(owner)).with(csrf()).param("court",court.getId().toString()).param("date",tomorrow.toString())
    .param("startHour","18").param("endHour","20").param("level","ANY").param("players","4"))
   .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
  return Long.parseLong(location.substring("/matches/".length()));
 }
 long joinAndPay(long id,Account a)throws Exception{
  mvc.perform(post("/matches/"+id+"/join").with(as(a)).with(csrf())).andExpect(status().is3xxRedirection());
  mvc.perform(post("/matches/"+id+"/pay").with(as(a)).with(csrf())).andExpect(status().is3xxRedirection());
  return members.findByMatchIdAndAccountId(id,a.getId()).orElseThrow().getId();
 }

 @Test void theOwnerConfirmsPaymentsFromTheMatchesPageWithoutOpeningEachMatch()throws Exception{
  long id=open();
  assertThat(page("/owner/matches",owner)).contains("Cần xử lý").contains("Đã xong hết").contains("Không có việc nào đang chờ bạn")
   .contains("data-live-refresh").doesNotContain("khoản chờ xác nhận");
  long m1=joinAndPay(id,p1),m2=joinAndPay(id,p2);
  var html=page("/owner/matches",owner);
  assertThat(html).contains("2 việc").contains("Xác nhận tiền chuyển khoản (2)").contains("2 khoản chờ xác nhận")
   .contains("Bình").contains("Châu").contains("75.000").contains("SANNHA KEO "+id+" "+m1).contains("SANNHA KEO "+id+" "+m2)
   .contains("/matches/"+id+"/members/"+m1+"/received").contains("/matches/"+id+"/members/"+m2+"/not-received")
   .contains("name=\"back\" value=\"owner\"").doesNotContain("Đã xong hết")
   .contains("Xác nhận tiền →").contains("/matches/"+id+"#xac-nhan-tien");
  // Thông báo dẫn tới trang kèo: hộp Chờ bạn xác nhận tiền ở đầu trang, có sẵn nút.
  var detail=page("/matches/"+id,owner);
  assertThat(detail).contains("id=\"xac-nhan-tien\"").contains("Chờ bạn xác nhận tiền").contains("2 khoản").contains("SANNHA KEO "+id+" "+m1);
  assertThat(detail.indexOf("Chờ bạn xác nhận tiền")).isLessThan(detail.indexOf("match-summary"));
  assertThat(page("/matches/"+id,p1)).doesNotContain("Chờ bạn xác nhận tiền","xac-nhan-tien");
  // Bấm ngay trên trang: xong quay lại đúng mục Cần xử lý, không phải mở trang kèo.
  mvc.perform(post("/matches/"+id+"/members/"+m1+"/received").with(as(owner)).with(csrf()).param("back","owner"))
   .andExpect(redirectedUrl("/owner/matches#can-xu-ly")).andExpect(flash().attribute("success","Đã xác nhận nhận tiền. Người chơi chính thức tham gia kèo."));
  mvc.perform(post("/matches/"+id+"/members/"+m2+"/not-received").with(as(owner)).with(csrf()).param("back","owner"))
   .andExpect(redirectedUrl("/owner/matches#can-xu-ly")).andExpect(flash().attribute("success","Đã báo người chơi kiểm tra lại giao dịch."));
  assertThat(members.findById(m1).orElseThrow().getStatus()).isEqualTo("ACCEPTED");
  assertThat(members.findById(m2).orElseThrow().getStatus()).isEqualTo("AWAITING_PAYMENT");
  // Lỗi (đã xác nhận rồi) cũng quay lại trang chủ sân và báo rõ.
  mvc.perform(post("/matches/"+id+"/members/"+m1+"/received").with(as(owner)).with(csrf()).param("back","owner"))
   .andExpect(redirectedUrl("/owner/matches#can-xu-ly")).andExpect(flash().attribute("error","Người chơi chưa báo chuyển tiền."));
  assertThat(page("/owner/matches",owner)).contains("Đã xong hết").doesNotContain("Xác nhận tiền chuyển khoản","Xác nhận tiền →");
  assertThat(page("/matches/"+id,owner)).contains("id=\"xac-nhan-tien\"").doesNotContain("Chờ bạn xác nhận tiền");
  // Không có back thì vẫn về trang kèo như trước.
  mvc.perform(post("/matches/"+id+"/pay").with(as(p2)).with(csrf())).andExpect(status().is3xxRedirection());
  mvc.perform(post("/matches/"+id+"/members/"+m2+"/received").with(as(owner)).with(csrf())).andExpect(redirectedUrl("/matches/"+id));
 }

 @Test void theFeedOnlyReturnsNotificationsThatArriveAfterThePageOpened()throws Exception{
  long id=open();
  // Lần đầu mở trang: chỉ lấy mốc, không bung lại thông báo cũ (gợi ý kèo mới đã có sẵn).
  var first=feed(p1,null);
  assertThat(first.get("items")).isEmpty();assertThat(first.get("unread").asLong()).isEqualTo(1);
  long cursor=first.get("latest").asLong();assertThat(cursor).isPositive();
  assertThat(feed(p1,cursor).get("items")).isEmpty();
  long ownerCursor=feed(owner,null).get("latest").asLong();
  long m1=joinAndPay(id,p1);
  // Chủ sân nhận thông báo nổi khi người chơi báo đã chuyển.
  var ownerFeed=feed(owner,ownerCursor);
  assertThat(ownerFeed.get("items")).hasSize(2); // giữ chỗ, rồi báo đã chuyển (mới nhất trước)
  assertThat(ownerFeed.get("items").get(0).get("message").asText()).contains("báo đã chuyển 75.000");
  assertThat(ownerFeed.get("items").get(0).get("link").asText()).isEqualTo("/matches/"+id+"#xac-nhan-tien"); // mở thẳng hộp xác nhận
  assertThat(ownerFeed.get("items").get(0).get("time").asText()).matches("\\d{2}:\\d{2} \\d{2}/\\d{2}");
  mvc.perform(post("/matches/"+id+"/members/"+m1+"/received").with(as(owner)).with(csrf()).param("back","owner"));
  var later=feed(p1,cursor);
  assertThat(later.get("items")).extracting(n->n.get("message").asText()).anySatisfy(m->assertThat(m).contains("Chủ kèo đã nhận tiền"));
  long newest=later.get("items").get(0).get("id").asLong();
  assertThat(later.get("latest").asLong()).isEqualTo(newest);
  // Đã đọc rồi (bấm trên trang khác) thì không nổi lên nữa; người khác không xem được.
  mvc.perform(post("/notifications/"+newest+"/read").with(as(p1)).with(csrf())).andExpect(status().isNoContent());
  assertThat(feed(p1,cursor).get("items")).extracting(n->n.get("id").asLong()).doesNotContain(newest);
  assertThat(feed(p2,cursor).get("items")).extracting(n->n.get("id").asLong()).doesNotContain(newest);
  assertThat(mvc.perform(get("/api/notifications/feed")).andReturn().getResponse().getStatus()).isIn(302,401);
  // Trang có sẵn script và mốc cho người đã đăng nhập; khách vãng lai thì không.
  assertThat(page("/matches",p1)).contains("name=\"sn-notify-feed\"").contains("data-account=\""+p1.getId()+"\"").contains("/vendor/san-nha-notify");
  assertThat(mvc.perform(get("/matches")).andReturn().getResponse().getContentAsString()).doesNotContain("sn-notify-feed","san-nha-notify");
 }

 @Test void bookingNotificationsOpenTheRightPageForTheOwnerAndTheCustomer(){
  var b=new Booking();b.setCourt(court);org.springframework.test.util.ReflectionTestUtils.setField(b,"id",5L);
  var n=new Notification();n.setBooking(b);
  assertThat(BookingService.notificationLink(n,owner)).isEqualTo("/owner/bookings/5");
  assertThat(BookingService.notificationLink(n,p1)).isEqualTo("/bookings/5");
  assertThat(BookingService.notificationLink(new Notification(),p1)).isEqualTo("/bookings");
  n.setLink("/matches/9");
  assertThat(BookingService.notificationLink(n,owner)).isEqualTo("/matches/9");
 }
}
