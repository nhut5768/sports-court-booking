package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Bấm vào một thông báo là thông báo đó thành đã đọc, không cần bấm "Đánh dấu đã đọc tất cả". */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:notificationread;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class NotificationReadIntegrationTest {
 @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired NotificationRepository notifications;
 Account p1,p2;

 Account account(String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@notice.test");a.setRole("CUSTOMER");a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("04"+String.format("%08d",accounts.count()+81));return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 String page(String url,Account a)throws Exception{
  return mvc.perform(get(url).with(as(a))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
 }
 Notification notice(Account a,String message,String link){
  var n=new Notification();n.setAccount(a);n.setMessage(message);n.setLink(link);n.setCreatedAt(LocalDateTime.now());return notifications.saveAndFlush(n);
 }

 @BeforeEach void setup(){
  for(String table:List.of("notifications","accounts"))db.update("delete from "+table);
  p1=account("p1","Trần Thị Bình");p2=account("p2","Lê Minh Châu");
 }

 @Test void clickingOneNotificationMarksOnlyThatOneRead()throws Exception{
  var kèo=notice(p1,"Kèo giao lưu mới ở Sân 1","/matches/7");
  var team=notice(p1,"Châu xin ghép vào tin của bạn","/teammates/3");
  String before=page("/bookings",p1);
  // Link vẫn trỏ thẳng tới trang của thông báo, kèm đường đánh dấu đã đọc cho trình duyệt gọi khi bấm.
  assertThat(before).contains("href=\"/matches/7\"").contains("data-notification-read=\"/notifications/"+kèo.getId()+"/read\"")
    .contains("data-notification-read=\"/notifications/"+team.getId()+"/read\"");
  assertThat(notifications.countByAccountIdAndReadAtIsNull(p1.getId())).isEqualTo(2);

  mvc.perform(post("/notifications/"+kèo.getId()+"/read").with(as(p1)).with(csrf())).andExpect(status().isNoContent());
  assertThat(notifications.findById(kèo.getId()).orElseThrow().getReadAt()).isNotNull();
  assertThat(notifications.findById(team.getId()).orElseThrow().getReadAt()).isNull();
  assertThat(notifications.countByAccountIdAndReadAtIsNull(p1.getId())).isEqualTo(1);
  String after=page("/bookings",p1);
  assertThat(after).contains("href=\"/matches/7\"").doesNotContain("/notifications/"+kèo.getId()+"/read").contains("/notifications/"+team.getId()+"/read");

  // Bấm lại không lỗi; người khác không đánh dấu được thông báo của mình.
  mvc.perform(post("/notifications/"+kèo.getId()+"/read").with(as(p1)).with(csrf())).andExpect(status().isNoContent());
  mvc.perform(post("/notifications/"+team.getId()+"/read").with(as(p2)).with(csrf())).andExpect(status().isNoContent());
  assertThat(notifications.findById(team.getId()).orElseThrow().getReadAt()).isNull();
  // Cần đăng nhập và mã CSRF.
  mvc.perform(post("/notifications/"+team.getId()+"/read").with(as(p1))).andExpect(status().isForbidden());
  mvc.perform(post("/notifications/"+team.getId()+"/read").with(csrf())).andExpect(status().isUnauthorized());
  assertThat(notifications.findById(team.getId()).orElseThrow().getReadAt()).isNull();
 }
}
