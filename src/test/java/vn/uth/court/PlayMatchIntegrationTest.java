package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Kèo giao lưu do chủ sân mở: giữ giờ sân, chia đều tiền, thông báo cho mọi khách, lọc kèo, vào kèo, chat, riêng tư, trợ lý và kèo cũ của khách. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:playmatch;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class PlayMatchIntegrationTest {
 @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingService booking;
 @Autowired PlayMatchService matches; @Autowired PlayMatchRepository matchRepo; @Autowired PlayMatchMemberRepository memberRepo;
 @Autowired NotificationRepository notifications; @Autowired AssistantController assistant;
 @MockitoBean AiIntentClient ai;
 @MockitoSpyBean AssistantLanguageService language;
 Account owner,p1,p2,p3;Court court;LocalDate tomorrow;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@match.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("09"+String.format("%08d",accounts.count()+11));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 Court court(Account o,String name,boolean active){
  var c=new Court();c.setOwner(o);c.setName(name);c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(active);
  return courts.saveAndFlush(c);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 @BeforeEach void setup(){
  for(String table:List.of("play_match_messages","play_match_members","blocked_slots","play_matches","assistant_booking_quotes","admin_audit","email_otp","notifications","reviews","bookings","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  org.springframework.test.util.ReflectionTestUtils.setField(assistant,"globalRequests",0);
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("VCB");owner.setBankAccountNo("1234567890");owner.setBankAccountName("QA OWNER");accounts.saveAndFlush(owner);
  p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");p3=account("CUSTOMER","p3","Phạm Gia Dũng");
  court=court(owner,"Sân 1",true);
  tomorrow=booking.today().plusDays(1);
 }
 /** The owner opens a match on Sân 1 tomorrow 18h–20h (2 × 150.000đ) for the given number of players. */
 long open(int players)throws Exception{
  var location=mvc.perform(post("/owner/matches").with(as(owner)).with(csrf()).param("court",court.getId().toString()).param("date",tomorrow.toString())
    .param("startHour","18").param("endHour","20").param("level","INTERMEDIATE").param("players",String.valueOf(players)).param("note","Đánh đôi vui vẻ"))
   .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
  assertThat(location).matches("/matches/\\d+");
  return Long.parseLong(location.substring("/matches/".length()));
 }
 String page(String url,RequestPostProcessor... auth)throws Exception{
  var request=get(url);for(var a:auth)request.with(a);
  return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
 }
 List<String> notes(Account a){return notifications.recentFor(a.getId()).stream().map(n->n.getMessage()+" -> "+n.getLink()).toList();}
 String slot(int hour){return booking.slots(court,tomorrow).stream().filter(s->s.hour()==hour).findFirst().orElseThrow().state();}

 @Test void onlyOwnersOpenMatchesThatHoldTheSlotsSplitTheCostAndNotifyEveryCustomer()throws Exception{
  // Customers have no way to open a match any more.
  mvc.perform(post("/matches").with(as(p1)).with(csrf()).param("booking","1")).andExpect(status().isMethodNotAllowed());
  mvc.perform(get("/matches/new").with(as(p1))).andExpect(status().is4xxClientError());
  mvc.perform(post("/owner/matches").with(as(p1)).with(csrf()).param("court",court.getId().toString())).andExpect(status().isForbidden());
  assertThat(page("/matches",as(p1))).doesNotContain("Mở kèo");
  assertThat(page("/owner/matches",as(owner))).contains("Mở kèo mới").contains("Sân 1").contains("Mở kèo và gửi thông báo");
  long id=open(4);
  var m=matches.get(id);
  assertThat(m.ownerHosted()).isTrue();assertThat(m.getHost().getId()).isEqualTo(owner.getId());
  assertThat(m.getTotalAmount()).isEqualByComparingTo("300000");assertThat(m.getCostPerPerson()).isEqualByComparingTo("75000");
  assertThat(m.getSlotsNeeded()).isEqualTo(4);assertThat(m.getAcceptedCount()).isZero();assertThat(m.getLevel()).isEqualTo("INTERMEDIATE");
  assertThat(m.getBankAccountNo()).isEqualTo("1234567890");assertThat(m.prepay()).isTrue();
  // The hours are held like blocked slots: nobody can book them and the owner cannot unblock them by hand.
  assertThat(slot(18)).isEqualTo("BLOCKED");assertThat(slot(19)).isEqualTo("BLOCKED");assertThat(slot(20)).isEqualTo("FREE");
  assertThatThrownBy(()->booking.bookHours(court.getId(),tomorrow,List.of(19),p3,UUID.randomUUID().toString())).hasMessageContaining("đã bị khóa");
  assertThatThrownBy(()->booking.toggleBlock(court.getId(),tomorrow,18,owner)).hasMessageContaining("đang giữ cho kèo giao lưu");
  // Every customer gets a suggestion that links to the match; the owner does not.
  String day=tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
  for(var c:List.of(p1,p2,p3))assertThat(notes(c)).anySatisfy(n->assertThat(n).isEqualTo("Kèo giao lưu mới: Cầu lông tại Sân 1, "+day+" 18h–20h, trình độ trung bình, cần 4 người, 75.000 VNĐ/người. Vào xem và tham gia! -> /matches/"+id));
  assertThat(notes(owner)).isEmpty();
  assertThat(page("/bookings",as(p1))).contains("Kèo giao lưu mới");
  // Public pages: the homepage suggests it, the detail explains the split, nothing private leaks.
  assertThat(page("/")).contains("KÈO GIAO LƯU ĐANG MỞ").contains("/matches/"+id).contains("75.000đ/người");
  var anonymous=page("/matches/"+id);
  assertThat(anonymous).contains("Đăng nhập để tham gia").contains("75.000đ").contains("Tiền sân 300.000đ chia đều cho 4 người").contains("Trung bình").contains("Chủ sân").contains("Đánh đôi vui vẻ")
   .contains("hoàn 90%").doesNotContain(owner.getEmail(),owner.getPhone(),"1234567890","Nhóm chat của kèo");
  assertThat(page("/owner/matches",as(owner))).contains("/matches/"+id).contains("0 / 4");
  assertThat(page("/matches/"+id,as(owner))).contains("Đóng kèo").contains("Kèo của tôi").doesNotContain("Xem đơn sân","Giữ chỗ và thanh toán");
  // Closing gives the hours back.
  mvc.perform(post("/matches/"+id+"/close").with(as(owner)).with(csrf())).andExpect(flash().attribute("success","Đã đóng kèo và báo cho người chơi."));
  assertThat(slot(18)).isEqualTo("FREE");assertThat(slot(19)).isEqualTo("FREE");
  assertThat(booking.bookHours(court.getId(),tomorrow,List.of(19),p3,UUID.randomUUID().toString())).hasSize(1);
  matches.close(id,owner);
  assertThat(page("/")).doesNotContain("KÈO GIAO LƯU ĐANG MỞ");
 }

 @Test void openingValidatesTheOwnerTheSlotsAndTheInput()throws Exception{
  assertThatThrownBy(()->matches.createForOwner(owner,court.getId(),tomorrow,18,20,"PRO",4,null)).hasMessageContaining("Trình độ");
  assertThatThrownBy(()->matches.createForOwner(owner,court.getId(),tomorrow,18,20,"ANY",1,null)).hasMessageContaining("từ 2 đến 20");
  assertThatThrownBy(()->matches.createForOwner(owner,court.getId(),tomorrow,18,20,"ANY",21,null)).hasMessageContaining("từ 2 đến 20");
  assertThatThrownBy(()->matches.createForOwner(owner,court.getId(),tomorrow,18,18,"ANY",4,null)).hasMessageContaining("khung giờ liền nhau");
  assertThatThrownBy(()->matches.createForOwner(owner,court.getId(),tomorrow,10,17,"ANY",4,null)).hasMessageContaining("từ 1 đến 6 tiếng");
  assertThatThrownBy(()->matches.createForOwner(owner,court.getId(),tomorrow,22,24,"ANY",4,null)).hasMessageContaining("ngoài giờ mở cửa");
  assertThatThrownBy(()->matches.createForOwner(owner,court.getId(),booking.today().minusDays(1),18,20,"ANY",4,null)).hasMessageContaining("30 ngày");
  assertThatThrownBy(()->matches.createForOwner(owner,court.getId(),tomorrow,18,20,"ANY",4,"x".repeat(501))).hasMessageContaining("500");
  assertThatThrownBy(()->matches.createForOwner(p1,court.getId(),tomorrow,18,20,"ANY",4,null)).isInstanceOf(AccessDeniedException.class);
  assertThatThrownBy(()->matches.createForOwner(null,court.getId(),tomorrow,18,20,"ANY",4,null)).isInstanceOf(AccessDeniedException.class);
  var other=account("OWNER","other","Chủ Khác");
  assertThatThrownBy(()->matches.createForOwner(other,court.getId(),tomorrow,18,20,"ANY",4,null)).isInstanceOf(AccessDeniedException.class);
  // An hour already booked by a customer cannot be taken; nothing is held or announced when opening fails.
  booking.bookHours(court.getId(),tomorrow,List.of(19),p3,UUID.randomUUID().toString());
  mvc.perform(post("/owner/matches").with(as(owner)).with(csrf()).param("court",court.getId().toString()).param("date",tomorrow.toString())
    .param("startHour","18").param("endHour","20").param("players","4"))
   .andExpect(redirectedUrl("/owner/matches")).andExpect(flash().attribute("error","Khung giờ vừa được đặt hoặc đã bị khóa. Vui lòng chọn giờ khác."));
  assertThat(matchRepo.count()).isZero();assertThat(slot(18)).isEqualTo("FREE");assertThat(notes(p1)).isEmpty();
  // Without a receiving account the owner is asked to add one first.
  owner.setBankCode(null);owner.setBankAccountNo(null);owner.setBankAccountName(null);accounts.saveAndFlush(owner);
  assertThatThrownBy(()->matches.createForOwner(owner,court.getId(),tomorrow,8,10,"ANY",4,null)).hasMessageContaining("tài khoản nhận tiền");
  assertThat(page("/owner/matches",as(owner))).contains("Bạn chưa có tài khoản nhận tiền").doesNotContain("Mở kèo và gửi thông báo");
  // Only active courts are offered.
  court(owner,"Sân nghỉ",false);
  assertThat(matches.hostableCourts(owner)).extracting(Court::getName).containsExactly("Sân 1");
  // Odd totals are rounded up to the next 1.000đ per player.
  owner.setBankCode("VCB");owner.setBankAccountNo("1234567890");owner.setBankAccountName("QA OWNER");accounts.saveAndFlush(owner);
  var three=matches.createForOwner(owner,court.getId(),tomorrow,8,9,"ANY",7,"  ");
  assertThat(three.getCostPerPerson()).isEqualByComparingTo("22000");assertThat(three.getNote()).isNull();
 }

 @Test void playersHoldASeatPayTheOwnerAndChatWhileOthersSeeNothingPrivate()throws Exception{
  long id=open(2);
  mvc.perform(post("/matches/"+id+"/join").with(as(p1)).with(csrf()).param("message","Mình chơi trung bình")).andExpect(status().is3xxRedirection())
   .andExpect(flash().attribute("success","Đã giữ chỗ. Chuyển 150.000 VNĐ trong 30 phút rồi bấm “Tôi đã chuyển tiền”."));
  var seat=matches.membership(matches.get(id),p1).orElseThrow();
  assertThat(seat.getStatus()).isEqualTo("AWAITING_PAYMENT");assertThat(matches.get(id).getAcceptedCount()).isEqualTo(1);
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình giữ chỗ kèo Sân 1").contains("150.000 VNĐ").endsWith("-> /matches/"+id));
  assertThatThrownBy(()->matches.request(id,p1,null)).hasMessageContaining("đã giữ chỗ");
  assertThatThrownBy(()->matches.request(id,owner,null)).isInstanceOf(AccessDeniedException.class);
  assertThat(page("/matches/"+id,as(p1))).contains("Thanh toán phần tiền sân").contains("1234567890").contains("QA OWNER").contains("SANNHA KEO "+id+" "+seat.getId())
   .contains("Đây là tài khoản của chủ sân").contains("Bỏ giữ chỗ");
  assertThat(page("/matches/"+id,as(p2))).contains("Giữ chỗ và thanh toán").doesNotContain("1234567890","Mình chơi trung bình");
  var ownerView=page("/matches/"+id,as(owner));
  assertThat(ownerView).contains("Mình chơi trung bình").contains("hạn chuyển").contains("Nhóm chat của kèo").doesNotContain(p1.getEmail(),p1.getPhone());
  mvc.perform(post("/matches/"+id+"/pay").with(as(p1)).with(csrf())).andExpect(flash().attribute("success","Đã báo chuyển tiền. Chủ kèo kiểm tra tài khoản rồi xác nhận."));
  mvc.perform(post("/matches/"+id+"/members/"+seat.getId()+"/received").with(as(p2)).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/matches/"+id+"/members/"+seat.getId()+"/received").with(as(owner)).with(csrf())).andExpect(flash().attribute("success","Đã xác nhận nhận tiền. Người chơi chính thức tham gia kèo."));
  assertThat(matches.membership(matches.get(id),p1).orElseThrow().getStatus()).isEqualTo("ACCEPTED");
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("Bạn chính thức tham gia kèo"));
  assertThat(page("/bookings",as(p1))).contains("href=\"/matches/"+id+"\"");
  // The second seat fills the match: it leaves the public list and the homepage.
  var second=matches.request(id,p2,null);matches.reportPayment(id,p2);matches.confirmPayment(id,second.getId(),owner,true);
  assertThat(matches.view(matches.get(id)).stateLabel()).isEqualTo("Đã đủ người");
  assertThat(page("/matches")).doesNotContain("Xem kèo");assertThat(page("/")).doesNotContain("/matches/"+id);
  mvc.perform(post("/matches/"+id+"/join").with(as(p3)).with(csrf())).andExpect(flash().attribute("error","Kèo không còn nhận người: Đã đủ người."));
  // Group chat: the owner and the players holding a seat only.
  var groups=json.readTree(mvc.perform(get("/api/matches/chats").with(as(p1))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("chats");
  assertThat(groups).hasSize(1);assertThat(groups.get(0).path("id").asLong()).isEqualTo(id);assertThat(groups.get(0).path("host").asBoolean()).isFalse();
  assertThat(groups.get(0).path("title").asText()).isEqualTo("Sân 1");assertThat(groups.get(0).path("when").asText()).contains("18h–20h");
  assertThat(matches.groups(owner)).singleElement().satisfies(g->assertThat(g.host()).isTrue());
  assertThat(matches.groups(p3)).isEmpty();assertThat(matches.groups(null)).isEmpty();
  mvc.perform(get("/api/matches/chats")).andExpect(status().isUnauthorized());
  mvc.perform(post("/api/matches/"+id+"/messages").with(as(p1)).with(csrf()).contentType("application/json").content("{\"content\":\"  18h gặp nhau nhé  \"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.sender").value("Bình")).andExpect(jsonPath("$.content").value("18h gặp nhau nhé")).andExpect(jsonPath("$.mine").value(true));
  mvc.perform(post("/api/matches/"+id+"/messages").with(as(owner)).with(csrf()).contentType("application/json").content("{\"content\":\"Sân đã sẵn cầu\"}")).andExpect(status().isOk());
  var chat=json.readTree(mvc.perform(get("/api/matches/"+id+"/messages").with(as(owner))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("messages");
  assertThat(chat).hasSize(2);assertThat(chat.get(0).path("mine").asBoolean()).isFalse();assertThat(chat.get(1).path("mine").asBoolean()).isTrue();
  assertThat(matches.chat(id,p1,chat.get(0).path("id").asLong())).singleElement().satisfies(l->assertThat(l.content()).isEqualTo("Sân đã sẵn cầu"));
  mvc.perform(get("/api/matches/"+id+"/messages").with(as(p3))).andExpect(status().isForbidden());
  mvc.perform(post("/api/matches/"+id+"/messages").with(as(p3)).with(csrf()).contentType("application/json").content("{\"content\":\"xin vào\"}")).andExpect(status().isForbidden());
  mvc.perform(post("/api/matches/"+id+"/messages").with(as(p1)).with(csrf()).contentType("application/json").content("{\"content\":\"   \"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Tin nhắn trống."));
  mvc.perform(post("/api/matches/"+id+"/messages").with(as(p1)).with(csrf()).contentType("application/json").content("{\"content\":\""+"x".repeat(1001)+"\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Tin nhắn tối đa 1000 ký tự."));
  // Leaving well before play works like cancelling a paid booking: the player gives an account and the owner owes 90% back.
  mvc.perform(post("/matches/"+id+"/leave").with(as(p1)).with(csrf())).andExpect(flash().attribute("error","Nhập tài khoản ngân hàng để nhận hoàn 135.000 VNĐ."));
  assertThat(matches.get(id).getAcceptedCount()).isEqualTo(2);
  mvc.perform(post("/matches/"+id+"/leave").with(as(p1)).with(csrf()).param("refundBank","MB").param("refundAccountNo","9704 1234 5678").param("refundAccountName","Tran Thi Binh"))
   .andExpect(flash().attribute("success","Đã rời kèo. Yêu cầu hoàn tiền đã gửi tới chủ kèo, chủ kèo hoàn trong vòng 48 giờ."));
  assertThat(matches.get(id).getAcceptedCount()).isEqualTo(1);assertThat(matches.canChat(matches.get(id),p1)).isFalse();
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("Bình rời kèo").contains("yêu cầu hoàn 135.000 VNĐ"));
  assertThat(page("/matches/"+id,as(owner))).contains("Chờ chủ kèo hoàn tiền · 135.000đ").contains("970412345678");
  assertThat(page("/matches/"+id,as(p1))).contains("Chờ chủ kèo hoàn tiền · 135.000đ").contains("Hạn hoàn tiền:");
  assertThatThrownBy(()->matches.leave(id,p1)).hasMessageContaining("chưa ở trong kèo");
  var locked=account("CUSTOMER","locked","Khách Khóa");locked.setEmailVerified(false);accounts.saveAndFlush(locked);
  assertThatThrownBy(()->matches.request(id,locked,null)).isInstanceOf(AccessDeniedException.class);
  assertThatThrownBy(()->matches.request(id,p3,"x".repeat(301))).hasMessageContaining("300");
  assertThatThrownBy(()->matches.get(987654L)).isInstanceOf(NotFoundException.class);
  mvc.perform(get("/matches/987654")).andExpect(status().isNotFound());
 }

 @Test void customersFilterMatchesByWhatTheyWant()throws Exception{
  long id=open(4);
  String hit="/matches/"+id;
  for(String query:List.of("sport=Cầu lông&area=Thủ Đức&date="+tomorrow+"&level=INTERMEDIATE","time=evening","maxCost=75000","maxCost=75.000","q=võ văn","q=SÂN 1","q=%","maxCost=abc",
    "sport=Không có&area="+"x".repeat(101)+"&level=XYZ&time=night"))
   assertThat(page("/matches?"+query)).as(query).contains(hit);
  for(String query:List.of("level=BEGINNER","sport=Tennis","date="+tomorrow.plusDays(1),"time=morning","time=afternoon","maxCost=74000","q=quận 9"))
   assertThat(page("/matches?"+query)).as(query).doesNotContain(hit);
  assertThat(page("/matches?sport=Tennis")).contains("Chưa có kèo đang mở").contains("Xóa lọc");
  assertThat(page("/matches")).doesNotContain("Xóa lọc");
  assertThat(page("/matches?time=evening")).contains("<option value=\"evening\" selected=\"selected\">Tối (từ 17h)</option>");
  assertThat(matches.open(new PlayMatchService.Filter(null,null,null,null,null,new BigDecimal("-1"),null))).hasSize(1);
  assertThat(matches.open(new PlayMatchService.Filter("","",null,"","",null,"x".repeat(80)))).isEmpty();
 }

 @Test void shareRoundsUpToThousandsAndLabelsStayReadable(){
  assertThat(PlayMatchService.share(new BigDecimal("300000"),4)).isEqualByComparingTo("75000");
  assertThat(PlayMatchService.share(new BigDecimal("100000"),3)).isEqualByComparingTo("34000");
  assertThat(PlayMatchService.share(null,2)).isEqualByComparingTo("0");
  assertThat(PlayMatchService.share(new BigDecimal("100000"),0)).isEqualByComparingTo("0");
  assertThat(PlayMatchService.displayName(null)).isEqualTo("Người chơi");
  var nameless=new Account();nameless.setName(" ");assertThat(PlayMatchService.displayName(nameless)).isEqualTo("Người chơi");
  assertThat(new PlayMatchMember(){{setStatus("X");}}.statusLabel()).isEqualTo("X");
 }

 /** An old match a customer opened from their booking before only owners could open matches. */
 PlayMatch legacy(Account host)throws Exception{
  var slot=booking.bookHours(court.getId(),tomorrow,List.of(21),host,UUID.randomUUID().toString()).getFirst();
  booking.commit(slot.getId(),host);booking.reportDeposit(slot.getId(),host);
  var m=new PlayMatch();m.setBooking(booking.group(slot).getFirst());m.setHost(host);m.setCourt(court);m.setPlayDate(tomorrow);m.setStartHour(21);m.setEndHour(22);
  m.setTotalAmount(new BigDecimal("150000"));m.setLevel("ANY");m.setSlotsNeeded(2);m.setCostPerPerson(new BigDecimal("75000"));m.setStatus("OPEN");
  m.setCreatedAt(booking.now());m.setUpdatedAt(booking.now());
  return matchRepo.saveAndFlush(m);
 }

 @Test void oldCustomerMatchesKeepWorkingUntilTheyEnd()throws Exception{
  var host=account("CUSTOMER","host","Nguyễn Văn An");
  var m=legacy(host);long id=m.getId();
  var pending=new PlayMatchMember();pending.setMatch(m);pending.setAccount(p2);pending.setStatus("PENDING");pending.setCreatedAt(booking.now());memberRepo.saveAndFlush(pending);
  assertThat(m.ownerHosted()).isFalse();assertThat(PlayMatchService.cutoffHours(m)).isEqualTo(AppConstants.CUSTOMER_CANCEL_HOURS);
  assertThat(page("/bookings/"+m.getBooking().getId(),as(host))).contains("Xem kèo giao lưu của đơn này").doesNotContain("Mở kèo giao lưu");
  assertThat(page("/matches/"+id,as(host))).contains("Xem đơn sân").contains("Nhận").doesNotContain("Mở lại kèo");
  assertThat(matches.view(m).hostName()).isEqualTo("An");
  // A pending request from before is still decided by the customer host.
  mvc.perform(post("/matches/"+id+"/members/"+pending.getId()+"/reject").with(as(host)).with(csrf())).andExpect(flash().attribute("success","Đã từ chối yêu cầu."));
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("chưa nhận thêm bạn"));
  assertThatThrownBy(()->matches.request(id,p2,null)).hasMessageContaining("đã từ chối");
  assertThatThrownBy(()->matches.decide(id,pending.getId(),host,true)).hasMessageContaining("đã được xử lý");
  assertThatThrownBy(()->matches.decide(id,987654L,host,true)).isInstanceOf(NotFoundException.class);
  mvc.perform(post("/matches/"+id+"/members/"+pending.getId()+"/accept").with(as(p1)).with(csrf())).andExpect(status().isForbidden());
  // Without a host account the match is not prepaid: joining takes the seat at once.
  mvc.perform(post("/matches/"+id+"/join").with(as(p1)).with(csrf())).andExpect(flash().attribute("success","Bạn đã vào kèo."));
  assertThat(matches.membership(m,p1).orElseThrow().getStatus()).isEqualTo("ACCEPTED");
  assertThat(notes(host)).anySatisfy(n->assertThat(n).contains("Bình đã vào kèo"));
  // A legacy PENDING request can still be accepted.
  var waiting=new PlayMatchMember();waiting.setMatch(matches.get(id));waiting.setAccount(p3);waiting.setStatus("PENDING");waiting.setCreatedAt(booking.now());memberRepo.saveAndFlush(waiting);
  matches.decide(id,waiting.getId(),host,true);
  assertThat(matches.membership(matches.get(id),p3).orElseThrow().getStatus()).isEqualTo("ACCEPTED");assertThat(notes(p3)).anySatisfy(n->assertThat(n).contains("Bạn đã được nhận vào kèo"));
  // Cancelling the booking ends the match.
  booking.cancel(m.getBooking().getId(),host,BookingService.RefundAccount.of("VCB","0123456789","Host"));
  assertThat(matches.view(matches.get(id)).state()).isEqualTo("BOOKING_CANCELLED");
  assertThat(page("/matches")).doesNotContain("/matches/"+id+"\"");
  assertThatThrownBy(()->matches.request(id,account("CUSTOMER","p4","Võ Hà"),null)).hasMessageContaining("Đơn sân không còn hiệu lực");
  assertThat(matches.forBooking(m.getBooking())).isPresent();
 }

 @Test void assistantFindsOpenMatchesWithoutPersonalData()throws Exception{
  long id=open(4);
  var intent=json.createObjectNode().put("action","matches").put("sport","Cầu lông").put("area","Thủ Đức").put("date",tomorrow.toString());
  when(ai.available()).thenReturn(true);
  when(ai.converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean())).thenAnswer(inv->{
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
  assertThat(answer.path("message").asText()).contains("Kèo giao lưu đang mở cho Cầu lông ở Thủ Đức ngày "+tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))).contains("lúc 18h–20h").contains("Trung bình").contains("còn 4 chỗ").contains("75.000 VNĐ/người")
   .doesNotContain("Chủ Sân",owner.getEmail(),"1234567890");
  assertThat(answer.at("/links/0/url").asText()).isEqualTo("/matches/"+id);
  intent.put("sport","Tennis");
  var none=json.readTree(mvc.perform(post("/api/assistant/messages").session(session).with(csrf()).contentType("application/json")
   .content(json.writeValueAsString(Map.of("message","Còn kèo tennis không","requestId",UUID.randomUUID().toString()))))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  assertThat(none.path("message").asText()).contains("Hiện chưa có kèo giao lưu đang mở cho Tennis").contains("Kèo do chủ sân mở");
  assertThat(none.at("/links/0/url").asText()).isEqualTo("/matches");
  assertThat(matches.suggest("","",null).message()).contains("mọi môn");
 }
}
