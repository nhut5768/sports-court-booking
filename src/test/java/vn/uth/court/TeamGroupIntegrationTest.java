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
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Nhóm ghép đội: chat nhóm, đặt sân chia đều tiền sân, mỗi người chuyển phần mình cho chủ sân (SePay hoặc chủ sân xác nhận). */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:teamgroup;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class TeamGroupIntegrationTest {
 static class TestClock extends Clock {
  volatile Instant value;
  public ZoneId getZone(){return AppConstants.ZONE;}
  public Clock withZone(ZoneId zone){return Clock.fixed(value,zone);}
  public Instant instant(){return value;}
 }
 @TestConfiguration static class Config {@Bean @Primary TestClock groupClock(){return new TestClock();}}
 @Autowired TestClock clock; @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingService booking;
 @Autowired PlayMatchService matches; @Autowired NotificationRepository notifications; @Autowired TeamService teams;
 @Autowired AccountPurgeService purge;
 Account owner,p1,p2,p3,p4;Court court;LocalDate day;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@group.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("08"+String.format("%08d",accounts.count()+51));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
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
  for(String table:List.of("team_messages","player_ratings","team_invites","team_requests","player_profiles","play_match_messages","play_match_members",
    "blocked_slots","play_matches","notifications","reviews","bookings","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("MB");owner.setBankAccountNo("0123456789");owner.setBankAccountName("NGUYEN VAN AN");accounts.saveAndFlush(owner);
  p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");p3=account("CUSTOMER","p3","Phạm Gia Dũng");p4=account("CUSTOMER","p4","Võ Hải Đăng");
  var c=new Court();c.setOwner(owner);c.setName("Sân 1");c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  court=courts.saveAndFlush(c);
  day=booking.today().plusDays(2);
 }

 /** p1 đăng tin tìm đồng đội; p2 và p3 xin ghép và được đồng ý: nhóm 3 người. */
 long group(){
  long id=teams.create(p1,new TeamService.Draft("TEAMMATES","Cầu lông","ANY","Thủ Đức",day,"evening",2,null));
  for(var a:List.of(p2,p3)){
   teams.invite(id,a,p1.getId(),"Cho mình vào với");
   teams.decide(db.queryForObject("select id from team_invites where request_id=? and from_id=?",Long.class,id,a.getId()),p1,true);
  }
  return id;
 }
 /** 18h–20h: 300.000đ chia 3 người = 100.000đ mỗi người. */
 long book(long request)throws Exception{
  String target=mvc.perform(post("/teammates/"+request+"/book").with(as(p1)).with(csrf()).param("court",court.getId().toString()).param("startHour","18").param("hours","2"))
    .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
  long id=db.queryForObject("select max(id) from play_matches",Long.class);
  assertThat(target).isEqualTo("/matches/"+id);
  return id;
 }
 void payAll(long id){
  for(var a:List.of(p1,p2,p3)){var p=member(id,a);assertThat(matches.autoPaid(owner.getId(),id,p.getId(),PlayMatchService.due(matches.get(id),p)).outcome()).isEqualTo(PaymentTransaction.MATCHED);}
 }

 @Test void membersChatInTheirGroupAndOutsidersCannot()throws Exception{
  long id=group();
  assertThat(teams.members(teams.get(id))).extracting(TeamService.Member::name).containsExactly("Bình","Châu","Dũng");
  assertThat(page("/teammates/"+id,as(p2))).contains("Nhóm của bạn · 3 người").contains("Mở nhóm chat").contains("data-chat-base=\"team\"").contains("Đặt sân này cho nhóm");
  assertThat(page("/teammates/"+id,as(p4))).doesNotContain("Mở nhóm chat").doesNotContain("Đặt sân này cho nhóm");

  mvc.perform(post("/api/teams/"+id+"/messages").with(as(p2)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Chốt Sân 1 lúc 18h nhé\"}"))
    .andExpect(status().isOk()).andExpect(jsonPath("$.content").value("Chốt Sân 1 lúc 18h nhé")).andExpect(jsonPath("$.mine").value(true));
  mvc.perform(get("/api/teams/"+id+"/messages").with(as(p3))).andExpect(status().isOk())
    .andExpect(jsonPath("$.messages[0].content").value("Chốt Sân 1 lúc 18h nhé")).andExpect(jsonPath("$.messages[0].mine").value(false));
  mvc.perform(get("/api/teams/chats").with(as(p1))).andExpect(status().isOk()).andExpect(jsonPath("$.chats[0].id").value(id)).andExpect(jsonPath("$.chats[0].host").value(true));
  mvc.perform(post("/api/teams/"+id+"/messages").with(as(p2)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"  \"}"))
    .andExpect(status().isBadRequest());
  assertThatThrownBy(()->teams.messages(id,p4,0)).isInstanceOf(AccessDeniedException.class);
  assertThatThrownBy(()->teams.post(id,p4,"xin vào")).isInstanceOf(AccessDeniedException.class);
  assertThat(teams.chats(p4)).isEmpty();
  // Đóng tin vẫn chat được (nhóm đã thành), chỉ khóa sau ngày chơi một tuần.
  teams.close(id,p1);
  teams.post(id,p3,"Ok");
  at(day.plusDays(8).atTime(9,0));
  assertThatThrownBy(()->teams.post(id,p3,"Còn ai không")).isInstanceOf(IllegalArgumentException.class);
  assertThat(purge.preview(p2.getId())).containsEntry("team_messages",1L);
 }

 @Test void bookingForTheGroupSplitsTheCourtAndSettlesWhenEveryonePaid()throws Exception{
  long request=group();
  long id=book(request);
  var m=matches.get(id);
  assertThat(m.isPrivateGroup()).isTrue();assertThat(m.getTeamRequestId()).isEqualTo(request);
  assertThat(m.getTotalAmount()).isEqualByComparingTo("300000");assertThat(m.getCostPerPerson()).isEqualByComparingTo("100000");
  assertThat(teams.get(request).status()).isEqualTo("CLOSED");
  assertThat(teams.messages(request,p2,0)).anySatisfy(l->assertThat(l.content()).contains("Mình đã giữ Sân 1").contains("100.000 VNĐ/người"));
  assertThat(member(id,p1).isOrganizer()).isTrue();assertThat(member(id,p2).isOrganizer()).isFalse();
  assertThat(matches.payment(m,member(id,p2)).amount()).isEqualByComparingTo("100000");
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("100.000 VNĐ"));

  // Kèo riêng: không hiện công khai, người ngoài không xem, không vào và không chat như kèo thường.
  assertThat(page("/matches")).doesNotContain("/matches/"+id+"\"");
  mvc.perform(get("/matches/"+id).with(as(p4))).andExpect(status().isNotFound());
  assertThatThrownBy(()->matches.request(id,p4,null)).hasMessageContaining("đặt riêng của một nhóm");
  assertThatThrownBy(()->matches.leave(id,p2)).hasMessageContaining("không rời riêng");
  assertThat(matches.groups(p2)).isEmpty();
  // Giờ đã giữ: khách khác không đặt được.
  assertThatThrownBy(()->booking.book(court.getId(),day,18,p4)).isInstanceOf(RuntimeException.class);

  String mine=page("/matches/"+id,as(p2));
  assertThat(mine).contains("Đặt sân chia tiền cho nhóm").contains("Nhóm đang chuyển tiền: 0/3 người").doesNotContain("Rời kèo").doesNotContain("match-chat-cta");
  assertThat(page("/matches/"+id,as(p1))).contains("Chuyển thay 100.000đ").contains("Hủy đặt sân cho nhóm");
  assertThat(page("/matches/"+id,as(owner))).contains("Đã nhận tiền");

  // SePay tự xác nhận p1, p2; p3 báo chuyển và chủ sân xác nhận tay.
  for(var a:List.of(p1,p2))assertThat(matches.autoPaid(owner.getId(),id,member(id,a).getId(),BigDecimal.valueOf(100000)).outcome()).isEqualTo(PaymentTransaction.MATCHED);
  assertThat(matches.view(matches.get(id)).stateLabel()).isEqualTo("Nhóm đang chuyển tiền: 2/3 người");
  matches.reportPayment(id,p3);
  matches.confirmPayment(id,member(id,p3).getId(),owner,true);
  assertThat(matches.view(matches.get(id)).stateLabel()).isEqualTo("Đã chốt sân cho nhóm");
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("chốt"));
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("chốt"));
  assertThat(page("/teammates/"+request,as(p3))).contains("Đã chốt sân cho nhóm").contains("Trang đặt sân và chuyển tiền");
  // Đã có sân thì không đặt thêm sân khác cho nhóm.
  assertThatThrownBy(()->teams.bookForGroup(request,p2,court.getId(),20,1)).hasMessageContaining("đang có sân");
 }

 @Test void overdueMembersGiveTheOrganizerAGraceWindowThenTheHoldIsReleasedAndRefunded()throws Exception{
  long request=group();
  long id=book(request);
  matches.autoPaid(owner.getId(),id,member(id,p2).getId(),BigDecimal.valueOf(100000));
  // Quá 30 phút: chỗ chưa trả không bị nhả như kèo thường, trưởng nhóm được báo để chuyển thay.
  at(LocalDateTime.of(2026,12,10,10,31));
  matches.expireOverdue();
  assertThat(member(id,p3).getStatus()).isEqualTo("AWAITING_PAYMENT");
  assertThat(member(id,p3).getGraceNotifiedAt()).isNotNull();
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("chưa chuyển").contains("chuyển thay"));
  matches.expireOverdue();
  assertThat(notes(p1).stream().filter(n->n.contains("chuyển thay")).count()).isEqualTo(2); // p1 và p3 cùng quá hạn, mỗi người báo một lần

  // Trưởng nhóm chuyển thay phần của p3, chủ sân xác nhận.
  mvc.perform(post("/matches/"+id+"/members/"+member(id,p3).getId()+"/pay-for").with(as(p1)).with(csrf()))
    .andExpect(flash().attribute("success","Đã báo chuyển thay. Chủ sân kiểm tra tài khoản rồi xác nhận."));
  assertThat(member(id,p3).getStatus()).isEqualTo("PAYMENT_SENT");
  assertThatThrownBy(()->matches.reportPaymentFor(id,member(id,p1).getId(),p2)).isInstanceOf(AccessDeniedException.class);
  matches.confirmPayment(id,member(id,p3).getId(),owner,true);

  // p1 (trưởng nhóm) vẫn chưa chuyển phần mình: hết 15 phút thì hủy giữ sân, ai đã chuyển được hoàn đủ.
  at(LocalDateTime.of(2026,12,10,10,46));
  matches.expireOverdue();
  var m=matches.get(id);
  assertThat(m.getStatus()).isEqualTo("CLOSED");
  assertThat(matches.view(m).stateLabel()).isEqualTo("Đã hủy đặt sân");
  for(var a:List.of(p2,p3)){
   assertThat(member(id,a).getRefundAmount()).isEqualByComparingTo("100000");
   assertThat(member(id,a).getRefundStatus()).isEqualTo("WAITING_ACCOUNT");
  }
  assertThat(member(id,p1).getRefundAmount()).isNull();
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("bị hủy"));
  // Giờ sân được trả lại và nhóm đặt lại được.
  assertThat(booking.book(court.getId(),day,18,p4)).isNotNull();
  assertThat(teams.bookForGroup(request,p2,court.getId(),20,1)).isPositive();
 }

 @Test void organizersCancelWithTheUsualRefundRules()throws Exception{
  long request=group();
  // Chưa chốt: ai đã chuyển được hoàn đủ.
  long first=book(request);
  matches.autoPaid(owner.getId(),first,member(first,p2).getId(),BigDecimal.valueOf(100000));
  assertThatThrownBy(()->matches.cancelGroup(first,p2)).isInstanceOf(AccessDeniedException.class);
  mvc.perform(post("/matches/"+first+"/cancel-group").with(as(p1)).with(csrf())).andExpect(flash().attribute("success","Đã hủy đặt sân và báo cả nhóm."));
  assertThat(member(first,p2).getRefundAmount()).isEqualByComparingTo("100000");

  // Đã chốt và còn từ 3 tiếng trước giờ chơi: hoàn 90%.
  long second=teams.bookForGroup(request,p1,court.getId(),18,2);
  payAll(second);
  matches.cancelGroup(second,p1);
  for(var a:List.of(p1,p2,p3))assertThat(member(second,a).getRefundAmount()).isEqualByComparingTo("90000");

  // Đã chốt mà sát giờ: không hoàn.
  long third=teams.bookForGroup(request,p1,court.getId(),18,2);
  payAll(third);
  at(day.atTime(16,0));
  matches.cancelGroup(third,p1);
  assertThat(matches.get(third).getStatus()).isEqualTo("CLOSED");
  for(var a:List.of(p1,p2,p3)){assertThat(member(third,a).isForfeited()).isTrue();assertThat(member(third,a).getRefundAmount()).isNull();}
  // Đã tới giờ chơi thì không hủy được nữa.
  long fourth=teams.bookForGroup(request,p1,court.getId(),20,1);
  payAll(fourth);
  at(day.atTime(20,5));
  assertThatThrownBy(()->matches.cancelGroup(fourth,p1)).hasMessageContaining("không hủy được");
 }
}
