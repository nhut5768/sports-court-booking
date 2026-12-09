package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Kèo giao lưu: hosting from a deposited booking, joining, approval, group chat, privacy and the assistant tool. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:playmatch;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class PlayMatchIntegrationTest {
 @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingService booking;
 @Autowired PlayMatchService matches; @Autowired PlayMatchRepository matchRepo; @Autowired NotificationRepository notifications;
 @Autowired AssistantController assistant;
 @MockitoBean AiIntentClient ai;
 @MockitoSpyBean AssistantLanguageService language;
 Account owner,host,p1,p2;Court court;Booking slot;LocalDate tomorrow;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@match.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("09"+String.format("%08d",accounts.count()+11));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 @BeforeEach void setup(){
  for(String table:List.of("play_match_messages","play_match_members","play_matches","assistant_booking_quotes","admin_audit","email_otp","notifications","reviews","bookings","blocked_slots","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  org.springframework.test.util.ReflectionTestUtils.setField(assistant,"globalRequests",0);
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("VCB");owner.setBankAccountNo("1234567890");owner.setBankAccountName("QA OWNER");accounts.saveAndFlush(owner);
  host=account("CUSTOMER","host","Nguyễn Văn An");p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");
  var c=new Court();c.setOwner(owner);c.setName("Sân 1");c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);court=courts.saveAndFlush(c);
  tomorrow=booking.today().plusDays(1);
  slot=booking.bookHours(court.getId(),tomorrow,List.of(18,19),host,UUID.randomUUID().toString()).getFirst();
 }
 void deposit(){booking.commit(slot.getId(),host);booking.reportDeposit(slot.getId(),host);}
 long open(int slots)throws Exception{
  deposit();
  var location=mvc.perform(post("/matches").with(as(host)).with(csrf()).param("booking",slot.getId().toString()).param("level","INTERMEDIATE").param("slots",String.valueOf(slots)).param("cost","100000").param("note","Đánh đôi vui vẻ"))
   .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
  assertThat(location).matches("/matches/\\d+");
  return Long.parseLong(location.substring("/matches/".length()));
 }
 String page(String url,RequestPostProcessor... auth)throws Exception{
  var request=get(url);for(var a:auth)request.with(a);
  return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
 }
 List<String> notes(Account a){return notifications.recentFor(a.getId()).stream().map(n->n.getMessage()+" -> "+n.getLink()).toList();}

 @Test void onlyDepositedBookingsCanHostAndTheFormSuggestsAFairShare()throws Exception{
  assertThat(matches.hostProblem(slot,host)).contains("đã báo chuyển cọc");
  assertThat(page("/bookings/"+slot.getId(),as(host))).doesNotContain("Mở kèo giao lưu");
  mvc.perform(get("/matches/new").param("booking",slot.getId().toString()).with(as(host))).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/bookings/"+slot.getId()));
  deposit();
  assertThat(page("/bookings/"+slot.getId(),as(host))).contains("Mở kèo giao lưu");
  // 2 hours x 150.000 = 300.000 shared by the host and 1 new player.
  assertThat(page("/matches/new?booking="+slot.getId(),as(host))).contains("value=\"150000\"").contains("18h–20h");
  assertThat(matches.hostProblem(slot,p1)).contains("Chỉ khách đặt đơn");
  mvc.perform(get("/matches/new").param("booking",slot.getId().toString()).with(as(p1))).andExpect(status().isForbidden());
  mvc.perform(get("/matches/new").param("booking",slot.getId().toString())).andExpect(status().isUnauthorized());
 }
 @Test void createValidatesInputAndRejectsASecondOpenMatch()throws Exception{
  deposit();
  assertThatThrownBy(()->matches.create(slot.getId(),host,"PRO",1,BigDecimal.ZERO,null)).hasMessageContaining("Trình độ");
  assertThatThrownBy(()->matches.create(slot.getId(),host,"ANY",0,BigDecimal.ZERO,null)).hasMessageContaining("từ 1 đến 20");
  assertThatThrownBy(()->matches.create(slot.getId(),host,"ANY",21,BigDecimal.ZERO,null)).hasMessageContaining("từ 1 đến 20");
  assertThatThrownBy(()->matches.create(slot.getId(),host,"ANY",1,new BigDecimal("300001"),null)).hasMessageContaining("Chi phí");
  assertThatThrownBy(()->matches.create(slot.getId(),host,"ANY",1,new BigDecimal("-1"),null)).hasMessageContaining("Chi phí");
  assertThatThrownBy(()->matches.create(slot.getId(),host,"ANY",1,null,null)).hasMessageContaining("Chi phí");
  assertThatThrownBy(()->matches.create(slot.getId(),host,"ANY",1,BigDecimal.ZERO,"x".repeat(501))).hasMessageContaining("500");
  var m=matches.create(slot.getId(),host,"ANY",2,new BigDecimal("75000"),"  ");
  assertThat(m.getNote()).isNull();assertThat(m.getStatus()).isEqualTo("OPEN");
  assertThatThrownBy(()->matches.create(slot.getId(),host,"ANY",2,BigDecimal.ZERO,null)).hasMessageContaining("đã có kèo đang mở");
  mvc.perform(post("/matches").with(as(host)).with(csrf()).param("booking",slot.getId().toString()).param("slots","2").param("cost","0"))
   .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/matches/new?booking="+slot.getId())).andExpect(flash().attribute("error","Đơn này đã có kèo đang mở."));
  // The form of a booking with an open match goes straight to it; the second hour of the group shares the same match.
  var second=booking.group(slot).getLast();
  mvc.perform(get("/matches/new").param("booking",second.getId().toString()).with(as(host))).andExpect(redirectedUrl("/matches/"+m.getId()));
 }
 @Test void joinApproveChatAndLeaveWithNotificationsAndPrivacy()throws Exception{
  long id=open(1);
  var anonymous=page("/matches/"+id);
  assertThat(anonymous).contains("Đăng nhập để xin tham gia").contains("100.000đ/người").contains("Trung bình").contains("An").contains("Đánh đôi vui vẻ")
   .doesNotContain(host.getEmail(),host.getPhone(),"Nguyễn Văn An","Nhóm chat của kèo");
  assertThat(page("/matches")).contains("Sân 1").contains("Còn chỗ");
  mvc.perform(post("/matches/"+id+"/join").with(as(p1)).with(csrf()).param("message","Mình chơi trung bình")).andExpect(status().is3xxRedirection())
   .andExpect(flash().attribute("success","Đã gửi yêu cầu. Chủ kèo duyệt xong bạn sẽ nhận thông báo."));
  assertThat(notes(host)).anySatisfy(n->assertThat(n).contains("Bình xin tham gia kèo Sân 1").endsWith("-> /matches/"+id));
  assertThatThrownBy(()->matches.request(id,p1,null)).hasMessageContaining("đã gửi yêu cầu");
  assertThatThrownBy(()->matches.request(id,host,null)).hasMessageContaining("chủ kèo");
  var hostView=page("/matches/"+id,as(host));
  assertThat(hostView).contains("Mình chơi trung bình").contains("Nhận").contains("Nhóm chat của kèo").doesNotContain(p1.getEmail(),p1.getPhone());
  assertThat(page("/matches/"+id,as(p2))).doesNotContain("Mình chơi trung bình","Nhóm chat của kèo");
  long request=matches.members(matches.get(id)).getFirst().getId();
  // Only the host decides.
  mvc.perform(post("/matches/"+id+"/members/"+request+"/accept").with(as(p2)).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/matches/"+id+"/members/"+request+"/accept").with(as(host)).with(csrf())).andExpect(flash().attribute("success","Đã nhận người chơi vào kèo."));
  assertThatThrownBy(()->matches.decide(id,request,host,true)).hasMessageContaining("đã được xử lý");
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("Bạn đã được nhận vào kèo").endsWith("-> /matches/"+id));
  assertThat(page("/bookings",as(p1))).contains("href=\"/matches/"+id+"\"");
  // One seat: the match is now full and leaves the public list.
  assertThat(matches.view(matches.get(id)).stateLabel()).isEqualTo("Đã đủ người");
  assertThat(page("/matches")).doesNotContain("Xem kèo");
  mvc.perform(post("/matches/"+id+"/join").with(as(p2)).with(csrf())).andExpect(flash().attribute("error","Kèo không còn nhận người: Đã đủ người."));
  // The chat panel lists the match for the host and the accepted player only.
  var groups=json.readTree(mvc.perform(get("/api/matches/chats").with(as(p1))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("chats");
  assertThat(groups).hasSize(1);assertThat(groups.get(0).path("id").asLong()).isEqualTo(id);assertThat(groups.get(0).path("host").asBoolean()).isFalse();
  assertThat(groups.get(0).path("title").asText()).isEqualTo("Sân 1");assertThat(groups.get(0).path("when").asText()).contains("18h–20h");
  assertThat(matches.groups(host)).singleElement().satisfies(g->assertThat(g.host()).isTrue());
  assertThat(matches.groups(p2)).isEmpty();assertThat(matches.groups(null)).isEmpty();
  mvc.perform(get("/api/matches/chats")).andExpect(status().isUnauthorized());
  assertThat(page("/matches/"+id,as(p1))).contains("data-open-match-chat=\""+id+"\"");
  // Group chat: host and accepted player only.
  mvc.perform(post("/api/matches/"+id+"/messages").with(as(p1)).with(csrf()).contentType("application/json").content("{\"content\":\"  18h gặp nhau nhé  \"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.sender").value("Bình")).andExpect(jsonPath("$.content").value("18h gặp nhau nhé")).andExpect(jsonPath("$.mine").value(true));
  mvc.perform(post("/api/matches/"+id+"/messages").with(as(host)).with(csrf()).contentType("application/json").content("{\"content\":\"Ok, mình mang cầu\"}")).andExpect(status().isOk());
  var chat=json.readTree(mvc.perform(get("/api/matches/"+id+"/messages").with(as(host))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("messages");
  assertThat(chat).hasSize(2);assertThat(chat.get(0).path("sender").asText()).isEqualTo("Bình");assertThat(chat.get(0).path("mine").asBoolean()).isFalse();assertThat(chat.get(1).path("mine").asBoolean()).isTrue();
  long first=chat.get(0).path("id").asLong();
  assertThat(matches.chat(id,p1,first)).singleElement().satisfies(l->assertThat(l.content()).isEqualTo("Ok, mình mang cầu"));
  mvc.perform(get("/api/matches/"+id+"/messages").with(as(p2))).andExpect(status().isForbidden());
  mvc.perform(post("/api/matches/"+id+"/messages").with(as(p2)).with(csrf()).contentType("application/json").content("{\"content\":\"xin vào\"}")).andExpect(status().isForbidden());
  mvc.perform(post("/api/matches/"+id+"/messages").with(as(p1)).with(csrf()).contentType("application/json").content("{\"content\":\"   \"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Tin nhắn trống."));
  mvc.perform(post("/api/matches/"+id+"/messages").with(as(p1)).with(csrf()).contentType("application/json").content("{\"content\":\""+"x".repeat(1001)+"\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Tin nhắn tối đa 1000 ký tự."));
  assertThat(page("/matches/"+id,as(p1))).contains("Mở nhóm chat").doesNotContain("Nhắn cả nhóm");
  // Leaving frees the seat and tells the host.
  mvc.perform(post("/matches/"+id+"/leave").with(as(p1)).with(csrf())).andExpect(flash().attribute("success","Bạn đã rời kèo."));
  assertThat(matches.get(id).getAcceptedCount()).isZero();
  assertThat(notes(host)).anySatisfy(n->assertThat(n).contains("Bình đã rời kèo"));
  assertThatThrownBy(()->matches.leave(id,p1)).hasMessageContaining("chưa ở trong kèo");
  assertThat(matches.canChat(matches.get(id),p1)).isFalse();
  // A player who left may ask again.
  assertThat(matches.request(id,p1,null).getStatus()).isEqualTo("PENDING");
  assertThat(page("/matches",as(p1))).contains("Kèo của bạn");
 }
 @Test void rejectedPlayersCannotAskAgainAndOwnersCannotJoin()throws Exception{
  long id=open(2);
  var p=matches.request(id,p2,"cho mình vào");
  mvc.perform(post("/matches/"+id+"/members/"+p.getId()+"/reject").with(as(host)).with(csrf())).andExpect(flash().attribute("success","Đã từ chối yêu cầu."));
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("chưa nhận thêm bạn"));
  assertThatThrownBy(()->matches.request(id,p2,null)).hasMessageContaining("đã từ chối");
  mvc.perform(post("/matches/"+id+"/join").with(as(owner)).with(csrf())).andExpect(status().isForbidden());
  var locked=account("CUSTOMER","locked","Khách Khóa");locked.setEmailVerified(false);accounts.saveAndFlush(locked);
  assertThatThrownBy(()->matches.request(id,locked,null)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  assertThatThrownBy(()->matches.request(id,p1,"x".repeat(301))).hasMessageContaining("300");
  assertThatThrownBy(()->matches.get(987654L)).isInstanceOf(NotFoundException.class);
  mvc.perform(get("/matches/987654")).andExpect(status().isNotFound());
  assertThatThrownBy(()->matches.decide(id,987654L,host,true)).isInstanceOf(NotFoundException.class);
 }
 @Test void closingNotifiesPlayersAndCanBeReopened()throws Exception{
  long id=open(3);
  var p=matches.request(id,p1,null);matches.decide(id,p.getId(),host,true);matches.request(id,p2,null);
  mvc.perform(post("/matches/"+id+"/close").with(as(p1)).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/matches/"+id+"/close").with(as(host)).with(csrf())).andExpect(flash().attribute("success","Đã đóng kèo và báo cho người chơi."));
  matches.close(id,host);
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("Chủ kèo đã đóng kèo"));
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("Chủ kèo đã đóng kèo"));
  assertThat(matches.view(matches.get(id)).stateLabel()).isEqualTo("Chủ kèo đã đóng kèo");
  assertThat(page("/bookings/"+slot.getId(),as(host))).contains("Xem kèo đã đóng").contains("Mở kèo giao lưu");
  assertThat(page("/matches/"+id,as(host))).contains("Mở lại kèo");
  assertThatThrownBy(()->matches.request(id,owner,null)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  assertThatThrownBy(()->matches.create(slot.getId(),host,"ANY",0,BigDecimal.ZERO,null)).hasMessageContaining("từ 1 đến 20");
  var reopened=matches.create(slot.getId(),host,"BEGINNER",2,BigDecimal.ZERO,null);
  assertThat(reopened.getId()).isEqualTo(id);assertThat(reopened.getStatus()).isEqualTo("OPEN");assertThat(reopened.getAcceptedCount()).isEqualTo(1);
  matches.decide(id,matches.membership(reopened,p2).orElseThrow().getId(),host,true);
  matches.close(id,host);
  assertThatThrownBy(()->matches.create(slot.getId(),host,"ANY",1,BigDecimal.ZERO,null)).hasMessageContaining("số chỗ không được ít hơn");
 }
 @Test void cancelledBookingEndsTheMatchAndFiltersApply()throws Exception{
  long id=open(2);
  assertThat(page("/matches?sport=Cầu lông&area=Thủ Đức&date="+tomorrow+"&level=INTERMEDIATE")).contains("Sân 1");
  assertThat(page("/matches?level=BEGINNER")).doesNotContain("Xem kèo");
  assertThat(page("/matches?sport=Tennis")).contains("Chưa có kèo đang mở");
  assertThat(page("/matches?date="+tomorrow.plusDays(1))).doesNotContain("Xem kèo");
  assertThat(page("/matches?sport=Không có&area="+"x".repeat(101)+"&level=XYZ")).contains("Sân 1");
  booking.cancel(slot.getId(),host,BookingService.RefundAccount.of("VCB","0123456789","Host"));
  assertThat(matches.view(matches.get(id)).state()).isEqualTo("BOOKING_CANCELLED");
  assertThat(page("/matches")).doesNotContain("Xem kèo");
  assertThatThrownBy(()->matches.request(id,p1,null)).hasMessageContaining("Đơn sân không còn hiệu lực");
  assertThat(matches.hostProblem(slot,host)).isNotNull();
 }
 @Test void suggestedCostRoundsUpToThousands(){
  assertThat(PlayMatchService.suggestedCost(new BigDecimal("300000"),3)).isEqualByComparingTo("75000");
  assertThat(PlayMatchService.suggestedCost(new BigDecimal("100000"),2)).isEqualByComparingTo("34000");
  assertThat(PlayMatchService.suggestedCost(null,2)).isEqualByComparingTo("0");
  assertThat(PlayMatchService.suggestedCost(new BigDecimal("100000"),0)).isEqualByComparingTo("0");
  assertThat(PlayMatchService.displayName(null)).isEqualTo("Người chơi");
  var nameless=new Account();nameless.setName(" ");assertThat(PlayMatchService.displayName(nameless)).isEqualTo("Người chơi");
  assertThat(new PlayMatchMember(){{setStatus("X");}}.statusLabel()).isEqualTo("X");
 }
 @Test void assistantFindsOpenMatchesWithoutPlayerNames()throws Exception{
  long id=open(2);
  var intent=json.createObjectNode().put("action","matches").put("sport","Cầu lông").put("area","Thủ Đức").put("date",tomorrow.toString());
  when(ai.available()).thenReturn(true);
  when(ai.converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong())).thenAnswer(inv->{
   List<JsonNode> content=inv.getArgument(0);
   if((boolean)inv.getArgument(2)){
    var call=json.valueToTree(Map.of("name","assistant_tool","args",intent.deepCopy()));
    return new AiIntentClient.ChatTurn(json.valueToTree(Map.of("role","model","parts",List.of(Map.of("functionCall",call)))),List.of(call),null,List.of(),10);
   }
   var data=content.getLast().at("/parts/0/functionResponse/response");
   return new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(),data.path("message").asText(),List.of(data.path("evidenceId").asText()),10);
  });
  var session=new MockHttpSession();
  var answer=json.readTree(mvc.perform(post("/api/assistant/messages").session(session).with(csrf()).contentType("application/json")
   .content(json.writeValueAsString(Map.of("message","Mai có kèo cầu lông nào ở Thủ Đức không","requestId",UUID.randomUUID().toString()))))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  assertThat(answer.path("message").asText()).contains("Kèo giao lưu đang mở cho Cầu lông ở Thủ Đức ngày "+tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))).contains("lúc 18h–20h").contains("Trung bình").contains("còn 2 chỗ").contains("100.000 VNĐ/người")
   .doesNotContain("An,","Nguyễn",host.getEmail());
  assertThat(answer.at("/links/0/url").asText()).isEqualTo("/matches/"+id);
  // No match in another sport: the assistant says so and links the list.
  intent.put("sport","Tennis");
  var none=json.readTree(mvc.perform(post("/api/assistant/messages").session(session).with(csrf()).contentType("application/json")
   .content(json.writeValueAsString(Map.of("message","Còn kèo tennis không","requestId",UUID.randomUUID().toString()))))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  assertThat(none.path("message").asText()).contains("Hiện chưa có kèo giao lưu đang mở cho Tennis");
  assertThat(none.at("/links/0/url").asText()).isEqualTo("/matches");
  assertThat(matches.suggest("","",null).message()).contains("mọi môn");
 }
}
