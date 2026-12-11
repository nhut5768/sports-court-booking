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
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Context the chat AI receives (page court, customer, Sân Nhà knowledge) and the schedule/alternative answers. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:aicontext;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class AssistantContextIntegrationTest {
 static class TestClock extends Clock {
  volatile Instant value=Instant.parse("2026-11-23T17:30:00Z");
  public ZoneId getZone(){return AppConstants.ZONE;}
  public Clock withZone(ZoneId zone){return Clock.fixed(value,zone);}
  public Instant instant(){return value;}
 }
 @TestConfiguration static class Config {@Bean @Primary TestClock assistantClock(){return new TestClock();}}
 @Autowired TestClock clock; @Autowired MockMvc mvc; @Autowired ObjectMapper json;
 @Autowired AssistantController controller; @Autowired AssistantSearchService search;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired VenueRepository venues;
 @Autowired BookingService booking; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @MockitoBean AiIntentClient ai;
 @MockitoSpyBean AssistantLanguageService language;
 Account owner,guest,other;Court court,second;MockHttpSession session;ObjectNode intent;String tomorrow;
 /** Text of the first provider request of the last message: backend context plus the customer's words. */
 String sentContext;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@context.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("09"+String.format("%08d",accounts.count()+1));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 Court court(String name,int open,int close){
  var c=new Court();c.setOwner(owner);c.setName(name);c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");
  c.setPrice(BigDecimal.valueOf(100000));c.setMinPrice(c.getPrice());c.setOpenHour(open);c.setCloseHour(close);c.setActive(true);return courts.saveAndFlush(c);
 }
 @BeforeEach void setup(){
  doReturn(Optional.empty()).when(language).parse(anyString());
  org.springframework.test.util.ReflectionTestUtils.setField(controller,"globalRequests",0);
  for(String table:List.of("assistant_booking_quotes","admin_audit","email_otp","notifications","reviews","bookings","blocked_slots","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  clock.value=Instant.parse("2026-11-23T17:30:00Z");session=new MockHttpSession();sentContext=null;
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("VCB");owner.setBankAccountNo("1234567890");owner.setBankAccountName("QA OWNER");accounts.saveAndFlush(owner);
  guest=account("CUSTOMER","guest","Nguyễn Văn An");other=account("CUSTOMER","other","Trần Thị Bình");
  court=court("Sân con 1",6,23);second=court("Sân con 2",6,23);
  tomorrow=booking.today().plusDays(1).toString();intent=json.createObjectNode();
  when(ai.available()).thenReturn(true);
  when(ai.converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean())).thenAnswer(inv->{
   List<JsonNode> content=inv.getArgument(0);
   if((boolean)inv.getArgument(2)){
    sentContext=content.getLast().at("/parts/0/text").asText();
    var call=json.valueToTree(Map.of("name","assistant_tool","args",intent.deepCopy()));
    return new AiIntentClient.ChatTurn(json.valueToTree(Map.of("role","model","parts",List.of(Map.of("functionCall",call)))),List.of(call),null,List.of(),10);
   }
   var data=content.getLast().at("/parts/0/functionResponse/response");
   return new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(),data.path("message").asText("Kết quả backend"),List.of(data.path("evidenceId").asText()),10);
  });
 }
 JsonNode send(String text,Long pageCourt,RequestPostProcessor... auth)throws Exception{
  var payload=new HashMap<String,Object>(Map.of("message",text,"requestId",UUID.randomUUID().toString()));if(pageCourt!=null)payload.put("pageCourtId",pageCourt);
  var request=post("/api/assistant/messages").session(session).with(csrf()).contentType("application/json").content(json.writeValueAsString(payload));
  for(var a:auth)request.with(a);
  return json.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
 }

 @Test void courtPageGivesContextAndDirections()throws Exception{
  var venue=new Venue();venue.setOwner(owner);venue.setName("Bình Minh");venue.setAddress("12 Võ Văn Ngân");venue.setArea("Thủ Đức");venue.setLocation(GeoPoint.of("10.85","106.77"));venues.saveAndFlush(venue);
  second.setVenue(venue);courts.saveAndFlush(second);
  intent.put("action","court_details").put("currentCourt",true);
  var answer=send("Sân này ở đâu, chỉ đường giúp mình",second.getId());
  assertThat(sentContext).contains("\"currentPageCourt\"").contains("\"courtId\":"+second.getId()).contains("Sân con 2 · Bình Minh · Cầu lông · Thủ Đức");
  assertThat(answer.at("/courts/0/courtId").asLong()).isEqualTo(second.getId());
  assertThat(answer.path("message").asText()).contains("12 Võ Văn Ngân").contains("đã ghim vị trí");
  assertThat(answer.at("/links/0/url").asText()).isEqualTo("https://www.google.com/maps/dir/?api=1&destination=10.850000%2C106.770000");
  assertThat(answer.at("/links/1/url").asText()).isEqualTo("/courts/"+second.getId()+"#court-location");
  // Without a pin the directions search the address instead.
  var plain=send("Còn sân kia ở đâu",court.getId());
  assertThat(plain.path("message").asText()).contains("chưa ghim vị trí");
  assertThat(plain.at("/links/0/url").asText()).startsWith("https://www.google.com/maps/dir/?api=1&destination=12+V");
 }
 @Test void unknownOrHiddenPageCourtIsIgnored()throws Exception{
  court.setActive(false);courts.saveAndFlush(court);
  intent.put("action","policy");
  send("Chính sách cọc thế nào",court.getId());
  assertThat(sentContext).doesNotContain("currentPageCourt");
  send("Chính sách hủy thế nào",987654L);
  assertThat(sentContext).doesNotContain("currentPageCourt");
 }
 @Test void signedInCustomerContextHasNameAndLatestOrderButNoContactData()throws Exception{
  booking.book(court.getId(),LocalDate.parse(tomorrow),18,guest);
  intent.put("action","policy");
  send("Đơn gần nhất của mình thế nào",null,user(guest.getEmail()).roles("CUSTOMER"));
  assertThat(sentContext).contains("\"signedIn\":true").contains("\"givenName\":\"An\"").contains("Sân con 1 · "+tomorrow+" · 18h · Chờ thanh toán")
   .doesNotContain(guest.getEmail(),guest.getPhone(),"Nguyễn Văn An","bookingId","100000");
  session=new MockHttpSession();send("Còn chính sách hủy",null);
  assertThat(sentContext).contains("\"signedIn\":false").doesNotContain("givenName");
 }
 @Test void policyCoversBookingDepositHoldCancelOwnerAndSupport()throws Exception{
  intent.put("action","policy");
  var text=send("Đặt cọc bằng QR và hủy thì hoàn cọc ra sao",null).path("message").asText();
  assertThat(text).contains("Cách đặt").contains("mã QR").contains("Thanh toán trước 100% tiền sân").contains("Tôi đã chuyển khoản").contains(AppConstants.DEPOSIT_HOLD_MINUTES+" phút")
   .contains("trước giờ chơi từ 3 tiếng","hoàn 90%","trong 48 giờ","hủy muộn hơn thì không hoàn").contains("Chủ sân hủy đơn thì hoàn toàn bộ").contains("Đăng ký chủ sân").contains("Nhắn chủ sân");
 }
 @Test void wholeDayScheduleShowsFreeAndTakenHoursForOneCourtOrAll()throws Exception{
  booking.book(court.getId(),LocalDate.parse(tomorrow),18,other);
  intent.put("action","availability").put("courtId",court.getId()).put("date",tomorrow).putArray("hours");
  var one=send("Ngày mai sân 1 còn giờ nào trống",null);
  assertThat(one.path("message").asText()).contains("Lịch sân Sân con 1: còn trống 6h–18h, 19h–23h; đã có người đặt/khóa 18h–19h").contains("chưa giữ chỗ");
  assertThat(one.at("/links/0/url").asText()).isEqualTo("/courts/"+court.getId()+"?date="+tomorrow);
  intent.removeAll();intent.put("action","availability").put("sport","Cầu lông").put("date",tomorrow).putArray("hours");
  session=new MockHttpSession();
  var all=send("Ngày mai cầu lông còn sân nào trống giờ nào",null);
  assertThat(all.path("message").asText()).contains("Lịch ngày "+tomorrow+", môn Cầu lông").contains("- Sân con 2: còn trống 6h–23h").contains("- Sân con 1: còn trống 6h–18h, 19h–23h");
 }
 @Test void fullyBookedCourtPointsToTheNextFreeDay()throws Exception{
  var small=court("Sân nhỏ",6,8);var day=LocalDate.parse(tomorrow);
  booking.book(small.getId(),day,6,other);booking.book(small.getId(),day,7,guest);
  intent.put("action","availability").put("courtId",small.getId()).put("date",tomorrow).putArray("hours");
  var text=send("Sân nhỏ ngày mai còn giờ nào",null).path("message").asText();
  assertThat(text).contains("Sân nhỏ: hết giờ trống").contains("Ngày gần nhất còn trống: "+day.plusDays(1)+" (6h–8h)");
 }
 @Test void takenCourtSuggestsItsOtherHoursAndOtherFreeCourts()throws Exception{
  booking.book(court.getId(),LocalDate.parse(tomorrow),18,other);
  intent.put("action","availability").put("courtId",court.getId()).put("date",tomorrow).putArray("hours").add(18).add(19);
  var answer=send("Sân 1 mai 18h đến 20h còn không",null);
  assertThat(answer.path("message").asText()).contains("đã kín giờ 18h–19h").contains("Giờ khác còn trống ở sân Sân con 1 ngày "+tomorrow+": 6h–18h, 19h–23h").contains("Sân khác còn trống đúng khung 18h–20h");
  assertThat(answer.at("/options/0/courtId").asLong()).isEqualTo(second.getId());
  // The suggested court can be picked straight away.
  mvc.perform(post("/api/assistant/select").session(session).with(user(guest.getEmail()).roles("CUSTOMER")).with(csrf()).contentType("application/json").content("{\"courtId\":"+second.getId()+"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.quote.token").exists());
 }
 @Test void takenEverywhereSaysSoAndOffersOtherHours()throws Exception{
  booking.book(court.getId(),LocalDate.parse(tomorrow),18,other);booking.book(second.getId(),LocalDate.parse(tomorrow),19,other);
  intent.put("action","availability").put("courtId",court.getId()).put("date",tomorrow).putArray("hours").add(18).add(19);
  var chosen=send("Sân 1 mai 18h đến 20h",null).path("message").asText();
  assertThat(chosen).contains("Chưa có sân Cầu lông khác còn trống đúng khung 18h–20h");
  intent.removeAll();intent.put("action","search").put("sport","Cầu lông").put("allAreas",true).put("unlimited",true).put("date",tomorrow).putArray("hours").add(18).add(19);
  session=new MockHttpSession();
  var general=send("Tìm sân cầu lông mai 18h đến 20h",null).path("message").asText();
  assertThat(general).contains("Không có sân phù hợp").contains("Khung khác còn trống ngày "+tomorrow+": ").contains("Sân con 1 6h–18h, 19h–23h").contains("Sân con 2 6h–19h, 20h–23h");
 }
 @Test void helpersFormatRangesAndNames(){
  assertThat(AssistantSearchService.ranges(List.of())).isEmpty();
  assertThat(AssistantSearchService.ranges(List.of(6,7,8,14,20,21))).isEqualTo("6h–9h, 14h–15h, 20h–22h");
  assertThat(AssistantSearchService.longestRun(List.of(6,7,9,10,11))).isEqualTo(3);
  assertThat(AssistantSearchService.longestRun(List.of())).isZero();
  assertThat(AssistantLookupService.givenName("  Nguyễn  Văn An ")).isEqualTo("An");
  assertThat(AssistantLookupService.givenName(" ")).isNull();
  assertThat(AssistantLookupService.givenName(null)).isNull();
  var c=json.createObjectNode();assertThat(AssistantSearchService.wantsSchedule(c)).isFalse();
  c.put("date",tomorrow);assertThat(AssistantSearchService.wantsSchedule(c)).isTrue();
  c.putArray("hours");assertThat(AssistantSearchService.wantsSchedule(c)).isTrue();
  ((com.fasterxml.jackson.databind.node.ArrayNode)c.get("hours")).add(18);assertThat(AssistantSearchService.wantsSchedule(c)).isFalse();
  assertThat(AssistantSearchService.wantsSchedule(null)).isFalse();
 }
 @Test void scheduleAndAlternativesRejectBadInput(){
  var bad=json.createObjectNode().put("date","2026-13-40");
  assertThat(search.schedule(bad,court.getId()).message()).contains("Ngày chưa hợp lệ");
  var noSport=json.createObjectNode().put("date",tomorrow);
  assertThat(search.schedule(noSport,null).message()).contains("môn thể thao");
  var closed=json.createObjectNode().put("date",tomorrow);court.setActive(false);courts.saveAndFlush(court);
  assertThat(search.schedule(closed,court.getId()).message()).contains("không nhận đặt online");
  var free=json.createObjectNode().put("sport","Cầu lông").put("allAreas",true).put("date",tomorrow);free.putArray("hours").add(18);
  assertThat(search.alternatives(free,second.getId())).isNull();
  assertThat(search.alternatives(bad,second.getId())).isNull();
  assertThat(search.otherHours(bad)).isEmpty();
  var tennis=json.createObjectNode().put("sport","Tennis").put("allAreas",true).put("date",tomorrow);tennis.putArray("hours").add(18);
  tennis.remove("hours");assertThat(search.schedule(tennis,null).message()).contains("Chưa có sân môn Tennis nhận đặt online");
 }
}
