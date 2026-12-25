package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Trang Kèo giao lưu là nơi chung: ba tab Ghép người, Kèo đấu đội, Tìm đồng đội; menu trên cùng không còn mục Ghép đội riêng. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:matcheshub;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class MatchesHubIntegrationTest {
 @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingService booking;
 @Autowired PlayMatchService matches; @Autowired TeamService teams;
 Account owner,p1,p2;Court court;LocalDate day;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@hub.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("05"+String.format("%08d",accounts.count()+71));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 String page(String url,RequestPostProcessor... auth)throws Exception{
  var request=get(url);for(var a:auth)request.with(a);
  return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
 }

 @BeforeEach void setup(){
  for(String table:List.of("team_messages","player_ratings","team_invites","team_requests","player_profiles","play_match_messages","play_match_members",
    "blocked_slots","play_matches","notifications","reviews","bookings","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("MB");owner.setBankAccountNo("0123456789");owner.setBankAccountName("NGUYEN VAN AN");accounts.saveAndFlush(owner);
  p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");
  var c=new Court();c.setOwner(owner);c.setName("Sân 1");c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  court=courts.saveAndFlush(c);
  day=booking.today().plusDays(2);
 }

 @Test void oneMenuEntryWithThreeTabsAndTheViewersTeamActivity()throws Exception{
  long plain=matches.createForOwner(owner,court.getId(),day,18,20,"ANY",4,null).getId();
  long mates=teams.create(p1,new TeamService.Draft("TEAMMATES","Cầu lông","ANY","Thủ Đức",day,"evening",2,null));
  long setKeo=teams.create(p2,new TeamService.Draft("OPPONENT","Cầu lông","ANY","Thủ Đức",day,"evening",4,null));

  // Menu trên cùng không còn "Ghép đội"; hồ sơ người chơi và tin ghép đội nằm trong menu Tài khoản.
  String home=page("/",as(p1));
  assertThat(home).doesNotContain(">Ghép đội</a>").contains("href=\"/teammates/profile\"").contains("Hồ sơ người chơi").contains("Tin ghép đội, lời mời và đánh giá");

  // Ba tab, mỗi tab chỉ hiện đúng loại của nó.
  String players=page("/matches");
  assertThat(players).contains(">Ghép người</a>").contains(">Kèo đấu đội</a>").contains(">Tìm đồng đội</a>")
    .contains("+ Tìm đồng đội").contains("+ Set kèo đấu đội")
    .contains("/matches/"+plain+"\"").doesNotContain("/teammates/"+mates+"\"").doesNotContain("/teammates/"+setKeo+"\"");
  String matesTab=page("/matches?tab=mates");
  assertThat(matesTab).contains("/teammates/"+mates+"\"").contains("Cần thêm 2 người").contains("Xem và xin ghép")
    .doesNotContain("/matches/"+plain+"\"").doesNotContain("/teammates/"+setKeo+"\"").contains("name=\"tab\" value=\"mates\"");
  assertThat(page("/matches?tab=teams")).contains("/teammates/"+setKeo+"\"").doesNotContain("/teammates/"+mates+"\"");
  assertThat(page("/matches?tab=mates&sport=Tennis")).contains("Chưa có tin tìm đồng đội khớp bộ lọc").contains("href=\"/matches?tab=mates\"");
  // Chủ sân không thấy nút đăng tin của khách.
  assertThat(page("/matches",as(owner))).contains("+ Mở kèo trên sân của bạn").doesNotContain("+ Tìm đồng đội");

  // "Kèo của bạn" gộp tin đã đăng và lời mời đang chờ.
  assertThat(page("/matches",as(p1))).contains("Kèo của bạn").contains("/teammates/"+mates+"\"").contains("Tin đang mở");
  teams.invite(mates,p2,p1.getId(),"Cho mình vào");
  assertThat(page("/matches",as(p1))).contains("1 lời mời hoặc lời thách đấu đang chờ bạn trả lời");

  // Trang tin quay về đúng tab.
  assertThat(page("/teammates/"+mates,as(p1))).contains("← Tìm đồng đội").contains("href=\"/matches?tab=mates\"");
  assertThat(page("/teammates/"+setKeo,as(p2))).contains("← Kèo đấu đội").contains("href=\"/matches?tab=teams\"");
  // Đường dẫn cũ vẫn mở được.
  assertThat(page("/teammates",as(p1))).contains("Tìm người chơi cùng");
 }
 @Test void tabFiltersApplyToTeamRequests()throws Exception{
  long evening=teams.create(p1,new TeamService.Draft("TEAMMATES","Cầu lông","ADVANCED","Thủ Đức",day,"evening",2,null));
  long morning=teams.create(p1,new TeamService.Draft("TEAMMATES","Cầu lông","ANY","Thủ Đức",day,"morning",1,null));
  long setKeo=teams.create(p2,new TeamService.Draft("OPPONENT","Cầu lông","BEGINNER","Thủ Đức",day,"evening",4,null));
  // Buổi: chỉ tin đúng buổi.
  assertThat(page("/matches?tab=mates&time=evening")).contains("/teammates/"+evening+"\"").doesNotContain("/teammates/"+morning+"\"");
  // Trình độ: tin "mọi trình độ" luôn hiện, tin khác trình độ thì ẩn.
  assertThat(page("/matches?tab=mates&level=BEGINNER")).contains("/teammates/"+morning+"\"").doesNotContain("/teammates/"+evening+"\"");
  assertThat(page("/matches?tab=mates&level=ADVANCED&time=evening")).contains("/teammates/"+evening+"\"").contains("Xóa lọc");
  assertThat(page("/matches?tab=teams&level=BEGINNER&time=evening")).contains("/teammates/"+setKeo+"\"");
  assertThat(page("/matches?tab=teams&level=EXPERT")).doesNotContain("/teammates/"+setKeo+"\"");
  assertThat(page("/matches?tab=teams&time=morning")).doesNotContain("/teammates/"+setKeo+"\"").contains("Chưa có kèo đấu đội hay tin set kèo khớp bộ lọc");
  // Tab lạ thì về tab Ghép người.
  assertThat(page("/matches?tab=abc")).contains("Chưa có kèo đang mở khớp bộ lọc").doesNotContain("/teammates/"+evening+"\"");
 }
}
