package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Khách đã đăng nhập dùng cột menu bên trái như chủ sân trên các trang của mình; khung chat có gợi ý hỏi nhanh. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:customerside;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class CustomerSidebarIntegrationTest {
 @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db; @Autowired AccountRepository accounts;
 @Autowired NotificationRepository notifications;
 Account customer,owner;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@side.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("09"+String.format("%08d",accounts.count()+71));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 String page(String url,RequestPostProcessor... auth)throws Exception{
  var request=get(url);for(var a:auth)request.with(a);
  return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
 }

 @BeforeEach void setup(){
  for(String table:List.of("notifications","accounts"))db.update("delete from "+table);
  customer=account("CUSTOMER","guest","Trần Thị Bình");owner=account("OWNER","owner","Chủ Sân");
 }

 @Test void customersGetTheSideMenuOnTheirPagesOnly()throws Exception{
  for(String url:List.of("/matches","/bookings","/community","/teammates","/teammates/profile","/account","/messages"))
   assertThat(page(url,as(customer))).as(url).contains("workspace-nav is-customer").contains("Không gian người chơi")
    .contains("Đơn đặt của tôi").contains("Kèo giao lưu").contains("Tin tìm đội &amp; lời mời").contains("Hồ sơ người chơi")
    .contains("Điều hướng người chơi").doesNotContain("Không gian chủ sân</small>");
  // Trang chủ tìm sân giữ giao diện công khai; khách vãng lai và chủ sân ở trang kèo không có menu khách.
  assertThat(page("/",as(customer))).doesNotContain("workspace-nav");
  assertThat(page("/matches")).doesNotContain("workspace-nav");
  assertThat(page("/matches",as(owner))).doesNotContain("is-customer");
  assertThat(page("/owner/matches",as(owner))).contains("workspace-nav").doesNotContain("is-customer").contains("Không gian chủ sân");
 }

 @Test void theSideMenuShowsUnreadNotificationsAndTheChatOffersQuickQuestions()throws Exception{
  assertThat(page("/matches",as(customer))).contains("Tìm sân trống và đặt giờ chơi mới →").doesNotContain("thông báo chưa đọc. Xem ngay");
  for(int i=0;i<2;i++){var n=new Notification();n.setAccount(customer);n.setMessage("Tin "+i);n.setCreatedAt(java.time.LocalDateTime.now());notifications.save(n);}
  var html=page("/matches",as(customer));
  assertThat(html).contains("2 thông báo chưa đọc. Xem ngay →").contains("aria-label=\"2 thông báo chưa đọc\"");
  // Khung chat: avatar và trạng thái, gợi ý hỏi nhanh, nút gửi dạng icon, dòng thống kê AI ẩn đi.
  assertThat(html).contains("sn-chat-avatar").contains("Trợ lý trực tuyến").contains("data-chat-quick=\"Tìm sân cầu lông còn trống tối nay\"")
   .contains("sn-chat-send-text").contains("data-assistant-usage hidden").contains("/css/chat-pro");
 }
}
