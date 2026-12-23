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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Kèo đấu đội của chủ sân (2 đội, mỗi đội trưởng trả nửa tiền sân), set kèo đấu đội nhận đúng một đội, tìm đồng đội nhận đúng số người cần. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:teammatch;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class TeamMatchIntegrationTest {
 @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingService booking;
 @Autowired PlayMatchService matches; @Autowired NotificationRepository notifications; @Autowired TeamService teams;
 Account owner,p1,p2,p3,p4;Court court;LocalDate day;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@teammatch.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("06"+String.format("%08d",accounts.count()+61));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 String page(String url,RequestPostProcessor... auth)throws Exception{
  var request=get(url);for(var a:auth)request.with(a);
  return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
 }
 List<String> notes(Account a){return notifications.recentFor(a.getId()).stream().map(Notification::getMessage).toList();}
 PlayMatchMember member(long id,Account a){return matches.membership(matches.get(id),a).orElseThrow();}
 String inviteStatus(long request,Account from){return db.queryForObject("select status from team_invites where request_id=? and from_id=?",String.class,request,from.getId());}
 long inviteId(long request,Account from){return db.queryForObject("select id from team_invites where request_id=? and from_id=?",Long.class,request,from.getId());}

 @BeforeEach void setup(){
  for(String table:List.of("team_messages","player_ratings","team_invites","team_requests","player_profiles","play_match_messages","play_match_members",
    "blocked_slots","play_matches","notifications","reviews","bookings","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("MB");owner.setBankAccountNo("0123456789");owner.setBankAccountName("NGUYEN VAN AN");accounts.saveAndFlush(owner);
  p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");p3=account("CUSTOMER","p3","Phạm Gia Dũng");p4=account("CUSTOMER","p4","Võ Hải Đăng");
  var c=new Court();c.setOwner(owner);c.setName("Sân 1");c.setSport("Bóng đá");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(300000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  court=courts.saveAndFlush(c);
  day=booking.today().plusDays(2);
 }

 @Test void ownersOpenTeamMatchesAndTwoCaptainsEachPayHalf()throws Exception{
  assertThat(page("/owner/matches",as(owner))).contains("Đấu đội").contains("name=\"type\"");
  // 18h–20h: 600.000đ, kèo đấu đội 5 người mỗi đội → 2 chỗ, 300.000đ mỗi đội.
  mvc.perform(post("/owner/matches").with(as(owner)).with(csrf()).param("court",court.getId().toString()).param("date",day.toString())
    .param("startHour","18").param("endHour","20").param("players","5").param("type","TEAMS")).andExpect(status().is3xxRedirection());
  long id=db.queryForObject("select max(id) from play_matches",Long.class);
  var m=matches.get(id);
  assertThat(m.isTeamMatch()).isTrue();assertThat(m.getTeamSize()).isEqualTo(5);assertThat(m.getSlotsNeeded()).isEqualTo(2);
  assertThat(m.getCostPerPerson()).isEqualByComparingTo("300000");
  assertThat(matches.view(m).stateLabel()).isEqualTo("Còn 2 chỗ đội");
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).startsWith("Kèo đấu đội mới").contains("tìm 2 đội 5 người").contains("300.000 VNĐ/đội"));

  // Tab "Ghép người" không lẫn kèo đấu đội; tab "Kèo đấu đội" có.
  assertThat(page("/matches")).doesNotContain("/matches/"+id+"\"");
  assertThat(page("/matches?tab=teams")).contains("/matches/"+id+"\"").contains("2 / 2 đội · 5 người/đội").contains("Xem và nhận kèo");
  assertThat(page("/matches/"+id,as(p1))).contains("Đấu đội · 5 người mỗi đội").contains("Nhận kèo cho đội").contains("name=\"teamPlayers\"").doesNotContain("name=\"guests\"");

  // Đội trưởng nhận chỗ cho cả đội, không kèm người đi cùng, phải khai số người.
  assertThatThrownBy(()->matches.request(id,p1,null,2,false,"FC Bình",5)).hasMessageContaining("tính theo đội");
  assertThatThrownBy(()->matches.request(id,p1,null,0,false,"FC Bình",null)).hasMessageContaining("số người của đội");
  mvc.perform(post("/matches/"+id+"/join").with(as(p1)).with(csrf()).param("teamName","FC Bình").param("teamPlayers","5"))
    .andExpect(flash().attribute("success","Đã giữ chỗ cho đội. Chuyển 300.000 VNĐ trong 30 phút rồi bấm “Tôi đã chuyển tiền”."));
  var first=member(id,p1);
  assertThat(first.getTeamName()).isEqualTo("FC Bình");assertThat(first.getTeamPlayers()).isEqualTo(5);
  assertThat(first.partyLabel()).isEqualTo("FC Bình · 5 người (đội trưởng Bình)");
  assertThat(PlayMatchService.due(m,first)).isEqualByComparingTo("300000");
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("FC Bình · 5 người").contains("300.000 VNĐ"));

  // SePay xác nhận đội 1; đội 2 báo chuyển, chủ sân xác nhận tay → đủ 2 đội.
  assertThat(matches.autoPaid(owner.getId(),id,first.getId(),BigDecimal.valueOf(300000)).outcome()).isEqualTo(PaymentTransaction.MATCHED);
  var second=matches.request(id,p2,null,0,false,null,4);
  assertThat(second.partyLabel()).isEqualTo("Đội của Châu · 4 người");
  matches.reportPayment(id,p2);
  matches.confirmPayment(id,second.getId(),owner,true);
  assertThat(matches.view(matches.get(id)).stateLabel()).isEqualTo("Đã đủ 2 đội");
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã đủ 2 đội").contains("FC Bình · 5 người").contains("Đội của Châu · 4 người"));
  assertThat(notes(owner)).anySatisfy(n->assertThat(n).contains("đã đủ 2 đội và đã nhận đủ tiền"));
  assertThatThrownBy(()->matches.request(id,p3,null,0,false,null,5)).hasMessageContaining("không còn nhận");
  assertThat(page("/matches?tab=teams")).doesNotContain("/matches/"+id+"\"");
  assertThat(page("/matches/"+id,as(owner))).contains("FC Bình · 5 người (đội trưởng Bình)");

  // Đội rút sớm: hoàn 90% phần của đội, kèo mở lại chờ đội khác.
  matches.leave(id,p2,BookingService.RefundAccount.of("MB","970412345678","Le Minh Chau"));
  assertThat(member(id,p2).getRefundAmount()).isEqualByComparingTo("270000");
  assertThat(matches.view(matches.get(id)).stateLabel()).isEqualTo("Còn 1 chỗ đội");
  // Kèo ghép người vẫn như cũ.
  long plain=matches.createForOwner(owner,court.getId(),day.plusDays(1),18,20,"ANY",4,null).getId();
  assertThat(matches.get(plain).isTeamMatch()).isFalse();
  assertThat(matches.view(matches.get(plain)).stateLabel()).isEqualTo("Còn 4 chỗ");
  assertThat(page("/matches")).contains("/matches/"+plain+"\"");
 }

 @Test void setKeoAcceptsOneTeamAndClosesBothTeamsRequests()throws Exception{
  long mine=teams.create(p1,new TeamService.Draft("OPPONENT","Bóng đá","ANY","Thủ Đức",day,"evening",5,null));
  long theirs=teams.create(p2,new TeamService.Draft("OPPONENT","Bóng đá","ANY","Thủ Đức",day,"evening",5,null));
  long other=teams.create(p3,new TeamService.Draft("OPPONENT","Bóng đá","ANY","Thủ Đức",day,"evening",7,null));
  assertThat(teams.get(mine).kindLabel()).isEqualTo("Set kèo đấu đội");
  // Đội mới đăng được báo cho các đội đang set kèo hợp.
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("set kèo đấu đội Bóng đá hợp với đội bạn"));
  // Cùng quân số được xếp trước và ghi lý do.
  var related=teams.relatedRequests(teams.get(mine));
  assertThat(related.get(0).request().id()).isEqualTo(theirs);
  assertThat(related.get(0).fit().reasons()).contains("Cùng quân số 5 người");
  String mineView=page("/teammates/"+mine,as(p1));
  assertThat(mineView).contains("Thách đấu").doesNotContain("Người chơi hợp với tin của bạn");
  // Người đăng set kèo không mời từng người chơi.
  assertThatThrownBy(()->teams.invite(mine,p1,p4.getId(),null)).hasMessageContaining("chỉ gặp một đội khác");

  // p1 thách đấu đội p2 (số người lấy từ tin của p1); p3 cũng thách đấu đội p2.
  mvc.perform(post("/teammates/"+theirs+"/join").with(as(p1)).with(csrf()).param("players","5"))
    .andExpect(flash().attribute("success","Đã gửi lời thách đấu. Khi đội kia nhận kèo, hai đội trưởng vào chung nhóm chat để chốt sân."));
  teams.invite(theirs,p3,p2.getId(),"Đội mình 7 người");
  assertThat(teams.invites(teams.get(theirs),p2)).extracting(TeamService.Invite::teamPlayers).containsExactly(5,7);
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).contains("(đội 5 người) thách đấu tin set kèo"));
  assertThat(page("/teammates/"+theirs,as(p2))).contains("đội 5 người").contains("đội 7 người");

  // p2 nhận p1: tin của p2 và tin của p1 cùng đóng, đội p3 tự bị từ chối và được báo.
  teams.decide(inviteId(theirs,p1),p2,true);
  assertThat(teams.get(theirs).status()).isEqualTo("CLOSED");
  assertThat(teams.get(mine).status()).isEqualTo("CLOSED");
  assertThat(teams.get(other).status()).isEqualTo("OPEN");
  assertThat(inviteStatus(theirs,p3)).isEqualTo("DECLINED");
  assertThat(notes(p3)).anySatisfy(n->assertThat(n).contains("đã có đội đối thủ"));
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).contains("đã nhận kèo đấu đội"));
  assertThatThrownBy(()->teams.decide(inviteId(theirs,p3),p2,true)).isInstanceOf(IllegalArgumentException.class);

  // Hai đội trưởng thành nhóm: chat, đặt sân chia đôi.
  assertThat(teams.members(teams.get(theirs))).extracting(TeamService.Member::accountId).containsExactly(p2.getId(),p1.getId());
  assertThat(page("/teammates/"+theirs,as(p1))).contains("Kèo đấu đội của bạn · 2 đội trưởng").contains("Đã có đội đối thủ").contains("Đặt sân này cho nhóm");
  long booked=teams.bookForGroup(theirs,p2,court.getId(),18,2);
  assertThat(matches.get(booked).getCostPerPerson()).isEqualByComparingTo("300000");

  // Tab Kèo đấu đội liệt kê tin set kèo còn mở (của p3), không còn tin đã có đối thủ.
  String tab=page("/matches?tab=teams");
  assertThat(tab).contains("Đội đang set kèo").contains("/teammates/"+other+"\"").doesNotContain("/teammates/"+theirs+"\"").doesNotContain("/teammates/"+mine+"\"");
 }

 @Test void teammateRequestsTakeExactlyTheNeededPlayers(){
  long id=teams.create(p1,new TeamService.Draft("TEAMMATES","Bóng đá","ANY","Thủ Đức",day,"evening",2,null));
  for(var a:List.of(p2,p3,p4))teams.invite(id,a,p1.getId(),"Cho mình vào");
  assertThat(teams.invites(teams.get(id),p2)).singleElement().satisfies(i->assertThat(i.teamPlayers()).isNull());
  teams.decide(inviteId(id,p2),p1,true);
  assertThat(teams.get(id).status()).isEqualTo("OPEN");
  teams.decide(inviteId(id,p3),p1,true);
  // Đủ 2 người: tin tự đóng, người còn chờ được báo và không nhận thêm được nữa.
  assertThat(teams.get(id).status()).isEqualTo("CLOSED");
  assertThat(inviteStatus(id,p4)).isEqualTo("DECLINED");
  assertThat(notes(p4)).anySatisfy(n->assertThat(n).contains("đã đủ người"));
  assertThatThrownBy(()->teams.decide(inviteId(id,p4),p1,true)).isInstanceOf(IllegalArgumentException.class);
  assertThat(teams.members(teams.get(id))).hasSize(3);
 }
}
