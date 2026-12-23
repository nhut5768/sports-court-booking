package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Tự lấp sân bị hủy, độ uy tín người chơi, ghép đội và tìm đối thủ, dự báo nhu cầu cho chủ sân. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:teams;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class TeamIntegrationTest {
 @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingService booking;
 @Autowired BookingRepository bookings; @Autowired NotificationRepository notifications;
 @Autowired SlotRefillService refill; @Autowired ReputationService reputation; @Autowired TeamService teams;
 @Autowired DemandForecastService demand; @Autowired AccountPurgeService purge; @Autowired ReviewService reviews;
 Account owner,p1,p2,p3,p4;Court court;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@teams.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("09"+String.format("%08d",accounts.count()+31));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 Court court(Account o,String name,String sport,String area){
  var c=new Court();c.setOwner(o);c.setName(name);c.setSport(sport);c.setArea(area);c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  return courts.saveAndFlush(c);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 String page(String url,RequestPostProcessor... auth)throws Exception{
  var request=get(url);for(var a:auth)request.with(a);
  return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
 }
 List<String> notes(Account a){return notifications.recentFor(a.getId()).stream().map(n->n.getMessage()+" -> "+n.getLink()).toList();}
 long count(String sql,Object... args){return db.queryForObject(sql,Long.class,args);}
 /** Một đơn của khách lưu thẳng, để dựng lịch sử (đã chơi, hủy sát giờ...). */
 Booking history(Account customer,Court c,LocalDate date,int hour,String status){
  var b=new Booking();b.setCourt(c);b.setCustomer(customer);b.setPlayDate(date);b.setStartHour(hour);b.setAmount(BigDecimal.valueOf(150000));
  b.setStatus(status);b.setCreatedAt(LocalDateTime.of(date.minusDays(1),java.time.LocalTime.NOON));
  if(!"CANCELLED".equals(status))b.setActiveSlotKey(BookingService.key(c.getId(),date,hour));
  return bookings.saveAndFlush(b);
 }
 TeamService.ProfileForm profile(String level,String area,String... times){
  return new TeamService.ProfileForm(List.of("Cầu lông"),level,area,List.of(times),null,true,true);
 }

 @BeforeEach void setup(){
  for(String table:List.of("player_ratings","team_invites","team_requests","player_profiles","slot_watches","freed_slots",
    "play_match_messages","play_match_members","blocked_slots","play_matches","notifications","reviews","bookings","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  owner=account("OWNER","owner","Chủ Sân");
  p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");p3=account("CUSTOMER","p3","Phạm Gia Dũng");p4=account("CUSTOMER","p4","Võ Hải Đăng");
  court=court(owner,"Sân 1","Cầu lông","Thủ Đức");
 }

 @Test void cancellingASlotTellsWatchersFirstThenMatchingPlayersAndListsItAsFreed()throws Exception{
  LocalDate day=booking.today().plusDays(2);
  Booking held=booking.book(court.getId(),day,20,p1);
  // Giờ còn trống thì không cần chờ; giờ đã có người đặt thì khách khác bấm "Báo tôi khi trống".
  assertThatThrownBy(()->refill.watch(p2,court.getId(),day,19)).hasMessageContaining("đã có người đặt");
  String detail=page("/courts/"+court.getId()+"?date="+day,as(p2));
  assertThat(detail).contains("Báo tôi khi trống");
  mvc.perform(post("/slot-alerts").with(as(p2)).with(csrf()).param("courtId",court.getId().toString()).param("date",day.toString()).param("hour","20"))
    .andExpect(status().is3xxRedirection()).andExpect(flash().attributeExists("success"));
  assertThat(page("/courts/"+court.getId()+"?date="+day,as(p2))).contains("Đang chờ, sẽ báo khi trống");
  refill.watch(p2,court.getId(),day,20); // bấm lại không tạo bản ghi trùng
  assertThat(count("select count(*) from slot_watches where account_id=?",p2.getId())).isEqualTo(1);
  // p3 có hồ sơ hợp lịch (cầu lông, Thủ Đức, buổi tối, bật báo sân trống); p4 rảnh buổi sáng nên không hợp.
  teams.saveProfile(p3,profile("INTERMEDIATE","Thủ Đức","evening"));
  teams.saveProfile(p4,profile("INTERMEDIATE","Thủ Đức","morning"));

  booking.cancel(held.getId(),p1);

  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("Sân vừa trống").contains("20:00–21:00").contains("/courts/"+court.getId()+"?date="+day));
  assertThat(notes(p3)).anySatisfy(n->assertThat(n).contains("Sân vừa trống"));
  assertThat(notes(p4)).noneSatisfy(n->assertThat(n).contains("Sân vừa trống"));
  assertThat(notes(p1)).noneSatisfy(n->assertThat(n).contains("Sân vừa trống")); // người hủy không bị báo lại
  assertThat(notes(owner)).noneSatisfy(n->assertThat(n).contains("Sân vừa trống"));
  assertThat(count("select count(*) from slot_watches where account_id=? and notified_at is not null",p2.getId())).isEqualTo(1);
  assertThat(refill.recentlyFreed("",10)).anySatisfy(f->{assertThat(f.courtId()).isEqualTo(court.getId());assertThat(f.hour()).isEqualTo(20);});
  assertThat(page("/teammates",as(p2))).contains("Sân vừa trống").contains("20:00–21:00");

  // Có người đặt lại thì khung giờ không còn trong mục "Sân vừa trống".
  booking.book(court.getId(),day,20,p2);
  assertThat(refill.recentlyFreed("",10)).noneSatisfy(f->assertThat(f.hour()).isEqualTo(20));
 }

 @Test void freedSlotsRankWatchersByReputationAndSkipPastOrRebookedSlots(){
  LocalDate day=booking.today().plusDays(3);
  Booking held=booking.book(court.getId(),day,9,p1);
  refill.watch(p2,court.getId(),day,9);refill.watch(p3,court.getId(),day,9);
  // p3 uy tín cao hơn (đã chơi xong 6 trận), p2 từng bị báo không đến.
  for(int i=1;i<=6;i++)history(p3,court,booking.today().minusDays(i),7,"COMPLETED");
  var noShow=history(p2,court,booking.today().minusDays(2),8,"COMPLETED");noShow.setNoShow(true);bookings.saveAndFlush(noShow);
  booking.cancel(held.getId(),p1);
  var p2Note=notifications.recentFor(p2.getId()).stream().filter(n->n.getMessage().contains("Sân vừa trống")).findFirst().orElseThrow();
  var p3Note=notifications.recentFor(p3.getId()).stream().filter(n->n.getMessage().contains("Sân vừa trống")).findFirst().orElseThrow();
  assertThat(p3Note.getId()).isLessThan(p2Note.getId()); // người uy tín hơn được báo trước
  // Giờ đã qua hoặc đã có người khác giữ thì không báo ai.
  assertThat(refill.refill(court.getId(),booking.today().minusDays(1),9,null)).isZero();
  booking.book(court.getId(),day,10,p4);
  assertThat(refill.refill(court.getId(),day,10,null)).isZero();
 }

 @Test void reputationCountsPlayedLateCancelsNoShowsAndRatings()throws Exception{
  assertThat(reputation.of(p1.getId()).tier()).isEqualTo("NEW");
  for(int i=1;i<=5;i++)history(p1,court,booking.today().minusDays(i),18,"COMPLETED");
  var s=reputation.of(p1.getId());
  assertThat(s.completed()).isEqualTo(5);assertThat(s.value()).isEqualTo(80);assertThat(s.label()).isEqualTo("Uy tín");
  // Hủy sát giờ: đã trả tiền, không được hoàn.
  var late=history(p1,court,booking.today().minusDays(6),18,"CANCELLED");late.setDepositAmount(BigDecimal.valueOf(150000));late.setDepositForfeited(true);bookings.saveAndFlush(late);
  assertThat(reputation.of(p1.getId()).value()).isEqualTo(74);
  // Chủ sân báo không đến: đơn đã thanh toán, khung giờ đã qua.
  var missed=history(p1,court,booking.today().minusDays(1),20,"CONFIRMED");missed.setDepositAmount(BigDecimal.valueOf(150000));bookings.saveAndFlush(missed);
  var upcoming=history(p1,court,booking.today().plusDays(1),20,"CONFIRMED");
  assertThatThrownBy(()->booking.markNoShow(upcoming.getId(),owner)).hasMessageContaining("sau khi khung giờ kết thúc");
  assertThatThrownBy(()->booking.markNoShow(missed.getId(),p2)).isInstanceOf(AccessDeniedException.class);
  mvc.perform(post("/owner/bookings/"+missed.getId()+"/no-show").with(as(owner)).with(csrf())).andExpect(status().is3xxRedirection());
  var after=bookings.findById(missed.getId()).orElseThrow();
  assertThat(after.isNoShow()).isTrue();assertThat(after.getStatus()).isEqualTo("COMPLETED");
  assertThat(reputation.of(p1.getId()).noShows()).isEqualTo(1);
  assertThat(reputation.of(p1.getId()).value()).isEqualTo(59);
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("không đến sân"));
  // Lượt không đến không được tính là đã chơi: không đánh giá sân được.
  assertThatThrownBy(()->reviews.save(missed.getId(),p1,5,"Tốt")).hasMessageContaining("không đến");
  // Trang hồ sơ chỉ người đó thấy điểm chi tiết.
  assertThat(page("/teammates/profile",as(p1))).contains("59/100").contains("Chủ sân báo không đến");
  assertThat(ReputationService.value(0,0,0,0,0)).isEqualTo(70);
  assertThat(ReputationService.value(30,0,0,20,0)).isEqualTo(100);
  assertThat(ReputationService.value(0,5,0,0,0)).isZero();
 }

 @Test void requestsSuggestTheBestFittingPlayersAndInvitesRevealPhonesOnlyAfterAccepting()throws Exception{
  // p2: cùng trình độ, cùng khu, rảnh tối, đã chơi 6 trận → hợp nhất. p3: lệch trình độ, khác khu. p4: không bật nhận gợi ý.
  teams.saveProfile(p2,profile("INTERMEDIATE","Thủ Đức","evening"));
  teams.saveProfile(p3,profile("EXPERT","Quận 7","morning"));
  teams.saveProfile(p4,new TeamService.ProfileForm(List.of("Cầu lông"),"INTERMEDIATE","Thủ Đức",List.of("evening"),null,false,false));
  for(int i=1;i<=6;i++)history(p2,court,booking.today().minusDays(i),7,"COMPLETED");
  LocalDate day=booking.today().plusDays(1);
  long id=teams.create(p1,new TeamService.Draft("TEAMMATES","Cầu lông","INTERMEDIATE","Thủ Đức",day,"evening",2,"Đánh đôi, chia tiền sân"));
  var r=teams.get(id);
  var players=teams.suggestPlayers(r,p1);
  assertThat(players).extracting(TeamService.Player::accountId).containsExactly(p2.getId(),p3.getId());
  assertThat(players.get(0).fit().percent()).isEqualTo(94); // 30+25+20 + 10 (Uy tín) = 85/90
  assertThat(players.get(0).fit().reasons()).contains("Cùng trình độ","Cùng khu Thủ Đức","Rảnh tối (từ 17h)","Uy tín");
  assertThat(players.get(1).fit().percent()).isLessThan(TeamService.AUTO_SUGGEST_PERCENT);
  // Tin mới tự gợi ý cho người hợp từ 60% trở lên.
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("tìm đồng đội Cầu lông hợp với bạn").contains("/teammates/"+id));
  assertThat(notes(p3)).isEmpty();
  // Sân còn trống buổi tối hôm đó được gợi ý kèm.
  assertThat(teams.freeCourts(r)).anySatisfy(c->assertThat(c.courtId()).isEqualTo(court.getId()));

  String authorView=page("/teammates/"+id,as(p1));
  assertThat(authorView).contains("Người chơi hợp với tin của bạn").contains("94%").contains("Mời ghép");
  mvc.perform(post("/teammates/"+id+"/invite").with(as(p1)).with(csrf()).param("to",p2.getId().toString()))
    .andExpect(flash().attributeExists("success"));
  assertThatThrownBy(()->teams.invite(id,p1,p2.getId(),null)).hasMessageContaining("đã có lời mời");
  assertThatThrownBy(()->teams.invite(id,p1,p4.getId(),null)).hasMessageContaining("không nhận lời mời");
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("mời bạn ghép đội"));
  // Chưa đồng ý thì chưa thấy số điện thoại.
  assertThat(page("/teammates/"+id,as(p2))).contains("Đồng ý").doesNotContain(p1.getPhone());
  long invite=count("select id from team_invites where request_id=? and to_id=?",id,p2.getId());
  assertThatThrownBy(()->teams.decide(invite,p1,true)).isInstanceOf(AccessDeniedException.class);
  mvc.perform(post("/team-invites/"+invite+"/accept").with(as(p2)).with(csrf()).param("request",String.valueOf(id)))
    .andExpect(flash().attributeExists("success"));
  assertThat(page("/teammates/"+id,as(p2))).contains(p1.getPhone());
  assertThat(page("/teammates/"+id,as(p1))).contains(p2.getPhone());
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã đồng ý ghép đội"));

  // Người khác xin ghép; chủ tin từ chối; người ngoài không thấy số của ai.
  teams.invite(id,p3,p1.getId(),"Cho mình vào với");
  long ask=count("select id from team_invites where request_id=? and from_id=?",id,p3.getId());
  teams.decide(ask,p1,false);
  assertThat(page("/teammates/"+id,as(p3))).contains("Đã từ chối").doesNotContain(p1.getPhone()).doesNotContain(p2.getPhone());
  assertThat(page("/teammates/"+id,as(p4))).contains("Xin ghép").doesNotContain(p1.getPhone());
  assertThat(page("/teammates",as(p4))).contains("Cần thêm 2 người");

  // Sau ngày chơi, hai người đã đồng ý đánh giá nhau một lần.
  db.update("update team_requests set play_date=? where id=?",Date.valueOf(booking.today().minusDays(1)),id);
  assertThat(teams.pendingRatings(p2)).singleElement().satisfies(g->assertThat(g.ratedId()).isEqualTo(p1.getId()));
  assertThat(teams.pendingRatings(p3)).isEmpty();
  mvc.perform(post("/teammates/rate").with(as(p2)).with(csrf()).param("source","invite").param("ref",String.valueOf(invite))
    .param("rated",p1.getId().toString()).param("positive","true")).andExpect(flash().attributeExists("success"));
  assertThatThrownBy(()->teams.rate(p2,"invite",invite,p1.getId(),true)).hasMessageContaining("mỗi người một lần");
  assertThatThrownBy(()->teams.rate(p3,"invite",invite,p1.getId(),false)).hasMessageContaining("đã chơi cùng");
  assertThat(reputation.of(p1.getId()).thumbsUp()).isEqualTo(1);
 }

 @Test void opponentsMeetOtherTeamsAndPlayersInTheSameMatchRateEachOther(){
  LocalDate day=booking.today().plusDays(2);
  long mine=teams.create(p1,new TeamService.Draft("OPPONENT","Cầu lông","ADVANCED","Thủ Đức",day,"evening",2,null));
  long theirs=teams.create(p2,new TeamService.Draft("OPPONENT","Cầu lông","ADVANCED","Thủ Đức",day,"evening",2,null));
  teams.create(p3,new TeamService.Draft("TEAMMATES","Cầu lông","ADVANCED","Thủ Đức",day,"evening",2,null));
  var related=teams.relatedRequests(teams.get(mine));
  assertThat(related).extracting(x->x.request().id()).containsExactly(theirs); // chỉ đội cũng đang tìm đối thủ
  assertThat(related.get(0).fit().percent()).isGreaterThanOrEqualTo(80);
  // Giới hạn và kiểm tra dữ liệu.
  assertThatThrownBy(()->teams.create(p1,new TeamService.Draft("OPPONENT","Cờ vua","ANY","",day,"evening",2,null))).hasMessageContaining("môn");
  assertThatThrownBy(()->teams.create(p1,new TeamService.Draft("OPPONENT","Cầu lông","ANY","",booking.today().minusDays(1),"evening",2,null))).hasMessageContaining("ngày chơi");
  assertThatThrownBy(()->teams.create(owner,new TeamService.Draft("OPPONENT","Cầu lông","ANY","",day,"evening",2,null))).isInstanceOf(AccessDeniedException.class);
  for(int i=0;i<4;i++)teams.create(p4,new TeamService.Draft("TEAMMATES","Cầu lông","ANY","",day,"morning",1,null));
  teams.create(p4,new TeamService.Draft("TEAMMATES","Cầu lông","ANY","",day,"morning",1,null));
  assertThatThrownBy(()->teams.create(p4,new TeamService.Draft("TEAMMATES","Cầu lông","ANY","",day,"morning",1,null))).hasMessageContaining("5 tin mở");
  teams.close(mine,p1);
  assertThatThrownBy(()->teams.invite(mine,p2,p1.getId(),null)).hasMessageContaining("đã đóng");
  assertThatThrownBy(()->teams.close(theirs,p1)).isInstanceOf(AccessDeniedException.class);

  // Kèo giao lưu đã chơi xong hôm qua: p1 và p2 đều được xác nhận chỗ nên đánh giá được nhau.
  LocalDate yesterday=booking.today().minusDays(1);
  db.update("insert into play_matches(court_id,play_date,start_hour,end_hour,total_amount,host_id,level,slots_needed,accepted_count,cost_per_person,status,created_at,updated_at)"
    +" values (?,?,18,20,300000,?,'ANY',4,2,75000,'OPEN',?,?)",court.getId(),Date.valueOf(yesterday),owner.getId(),LocalDateTime.now(),LocalDateTime.now());
  long match=count("select max(id) from play_matches");
  for(Account a:List.of(p1,p2))db.update("insert into play_match_members(match_id,account_id,status,created_at,forfeited,guests) values (?,?,'ACCEPTED',?,false,0)",match,a.getId(),LocalDateTime.now());
  db.update("insert into play_match_members(match_id,account_id,status,created_at,forfeited,guests) values (?,?,'AWAITING_PAYMENT',?,false,0)",match,p3.getId(),LocalDateTime.now());
  assertThat(teams.pendingRatings(p1)).extracting(TeamService.PendingRating::ratedId).containsExactly(p2.getId());
  assertThat(teams.pendingRatings(p3)).isEmpty();
  teams.rate(p1,"match",match,p2.getId(),false);
  assertThat(teams.pendingRatings(p1)).isEmpty();
  assertThat(reputation.of(p2.getId()).thumbsDown()).isEqualTo(1);
 }

 @Test void ownersSeeAWeightedForecastOfTheirOwnCourts()throws Exception{
  Court second=court(owner,"Sân 2","Cầu lông","Thủ Đức");
  Court foreign=court(account("OWNER","other","Chủ Khác"),"Sân Khác","Cầu lông","Thủ Đức");
  LocalDate today=booking.today();
  // Cùng thứ với ngày mai, 19h và 20h: cả 3 tuần qua đều kín cả hai sân → 100%. 7h cùng thứ: chỉ tuần gần nhất, một sân.
  LocalDate tomorrow=today.plusDays(1);
  for(int w=1;w<=3;w++){
   LocalDate d=tomorrow.minusWeeks(w);
   history(p1,court,d,19,"COMPLETED");history(p2,second,d,19,"COMPLETED");
   history(p1,court,d,20,"COMPLETED");history(p2,second,d,20,"COMPLETED");
  }
  history(p3,court,tomorrow.minusWeeks(1),7,"COMPLETED");
  history(p3,court,tomorrow.minusWeeks(2),8,"CANCELLED"); // đơn hủy không tính
  history(p3,court,tomorrow.minusWeeks(4),7,"COMPLETED"); // quá 3 tuần, không tính
  history(p4,foreign,tomorrow.minusWeeks(1),19,"COMPLETED"); // sân của người khác không tính
  var f=demand.forecast(owner,null);
  assertThat(f.enoughData()).isTrue();
  assertThat(f.historyBookings()).isEqualTo(13);
  int weekday=tomorrow.getDayOfWeek().getValue()-1;
  assertThat(f.heatmap().stream().filter(r->r.hour()==19).findFirst().orElseThrow().cells().get(weekday).percent()).isEqualTo(100);
  // 7h: trọng số tuần gần nhất 3/6, chia cho 2 sân → 25%.
  assertThat(f.heatmap().stream().filter(r->r.hour()==7).findFirst().orElseThrow().cells().get(weekday).percent()).isEqualTo(25);
  var next=f.days().stream().filter(d->d.date().equals(tomorrow)).findFirst().orElseThrow();
  assertThat(next.busy()).anySatisfy(h->assertThat(h.hour()).isEqualTo(19));
  assertThat(f.tips()).anySatisfy(t->assertThat(t).contains("Khung đông nhất"));
  assertThat(demand.forecast(owner,second.getId()).historyBookings()).isEqualTo(6);
  assertThat(page("/owner/demand",as(owner))).contains("Dự báo nhu cầu đặt sân").contains("100%").contains("Dễ kín");
  assertThat(page("/owner",as(owner))).contains("href=\"/owner/demand\"");
  mvc.perform(get("/owner/demand").with(as(p1))).andExpect(status().isForbidden());
  // Ít dữ liệu thì nói rõ là chưa đủ để dự báo.
  assertThat(demand.forecast(account("OWNER","new","Chủ Mới"),null).enoughData()).isFalse();
 }

 @Test void deletingAnAccountRemovesItsProfileRequestsInvitesRatingsAndWatches(){
  teams.saveProfile(p2,profile("INTERMEDIATE","Thủ Đức","evening"));
  LocalDate day=booking.today().plusDays(1);
  long id=teams.create(p1,new TeamService.Draft("TEAMMATES","Cầu lông","INTERMEDIATE","Thủ Đức",day,"evening",2,null));
  teams.invite(id,p1,p2.getId(),null);
  long invite=count("select id from team_invites where request_id=?",id);
  teams.decide(invite,p2,true);
  db.update("update team_requests set play_date=? where id=?",Date.valueOf(booking.today().minusDays(1)),id);
  teams.rate(p2,"invite",invite,p1.getId(),true);
  booking.book(court.getId(),day.plusDays(1),20,p3);
  refill.watch(p1,court.getId(),day.plusDays(1),20);
  assertThat(purge.preview(p1.getId())).containsEntry("team_requests",1L).containsEntry("team_invites",1L).containsEntry("player_ratings",1L).containsEntry("slot_watches",1L);
  purge.delete(p1,owner.getId());
  assertThat(count("select count(*) from team_requests")).isZero();
  assertThat(count("select count(*) from team_invites")).isZero();
  assertThat(count("select count(*) from player_ratings")).isZero();
  assertThat(count("select count(*) from slot_watches")).isZero();
  assertThat(count("select count(*) from player_profiles where account_id=?",p2.getId())).isEqualTo(1);
 }

 @Test void pagesNeedTheRightAccount()throws Exception{
  mvc.perform(get("/teammates").accept(org.springframework.http.MediaType.TEXT_HTML)).andExpect(status().is3xxRedirection());
  assertThat(page("/teammates",as(p1))).contains("Tìm người chơi cùng").contains("Tạo hồ sơ người chơi");
  assertThat(page("/",as(p1))).contains("href=\"/teammates\"");
  assertThat(page("/teammates/new?kind=OPPONENT",as(p1))).contains("Tìm đội đối thủ");
  mvc.perform(post("/teammates/profile").with(as(p1)).with(csrf()).param("sports","Cầu lông").param("level","BEGINNER").param("times","evening")
    .param("openToMatch","true")).andExpect(flash().attributeExists("success"));
  assertThat(teams.profile(p1.getId())).hasValueSatisfying(p->{assertThat(p.level()).isEqualTo("BEGINNER");assertThat(p.slotAlerts()).isFalse();});
  mvc.perform(post("/teammates/profile").with(as(p1)).with(csrf()).param("level","BEGINNER").param("times","evening"))
    .andExpect(flash().attribute("error","Chọn ít nhất một môn bạn chơi."));
  mvc.perform(post("/teammates").with(as(p1)).with(csrf()).param("kind","TEAMMATES").param("sport","Cầu lông").param("date",booking.today().plusDays(1).toString())
    .param("timeSlot","evening").param("players","3")).andExpect(status().is3xxRedirection()).andExpect(flash().attributeExists("success"));
  mvc.perform(post("/slot-alerts").with(as(owner)).with(csrf()).param("courtId",court.getId().toString()).param("date",booking.today().plusDays(1).toString()).param("hour","20"))
    .andExpect(flash().attributeExists("error"));
 }
}
