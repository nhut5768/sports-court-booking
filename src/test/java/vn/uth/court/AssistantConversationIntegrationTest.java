package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:aiconversation;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc @Import(AssistantBookingIntegrationTest.Config.class)
class AssistantConversationIntegrationTest {
 @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired AccountRepository accounts;@Autowired CourtRepository courts;
 @MockitoSpyBean BookingRepository bookings;@Autowired ReviewService reviews;@Autowired BookingService booking;@Autowired AssistantOrderService orders;
 @Autowired PriceRuleRepository prices;@Autowired AssistantBookingIntegrationTest.TestClock clock;@Autowired AssistantController controller;
 @Autowired org.springframework.jdbc.core.JdbcTemplate db;@MockitoBean AiIntentClient ai;
 @jakarta.persistence.PersistenceContext jakarta.persistence.EntityManager em;
 Account owner,guest,other;Court bt1,bt2,gv1;MockHttpSession session;
 Account account(String role,String label){var a=new Account();a.setName(label);a.setRole(role);a.setEmail(label+"@conversation.test");a.setPassword("unused");a.setEmailVerified(true);a.setPhone("09"+String.format("%08d",accounts.count()+1));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);}
 Court court(String name,String area,int price,boolean parking){var c=new Court();c.setName(name);c.setOwner(owner);c.setArea(area);c.setAddress("Địa chỉ fixture · "+area);c.setSport("Cầu lông");c.setPrice(BigDecimal.valueOf(price));c.setMinPrice(c.getPrice());c.setAmenities(parking?"Có bãi đậu ô tô. Sân sạch.":"Không có chỗ đậu ô tô.");c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);return courts.saveAndFlush(c);}
 void review(Court c,int rating,String text){var b=new Booking();b.setCourt(c);b.setCustomer(guest);b.setPlayDate(booking.today().minusDays(1));b.setStartHour(12);b.setAmount(BigDecimal.ZERO);b.setStatus("COMPLETED");b.setCreatedAt(booking.now().minusDays(1));bookings.saveAndFlush(b);reviews.save(b.getId(),guest,rating,text);}
 @BeforeEach void setup(){
  for(String table:List.of("assistant_booking_quotes","admin_audit","notifications","reviews","bookings","blocked_slots","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  clock.value=Instant.parse("2026-11-23T17:30:00Z");session=new MockHttpSession();
  org.springframework.test.util.ReflectionTestUtils.setField(controller,"globalRequests",0);
  owner=account("OWNER","owner");owner.setBankCode("VCB");owner.setBankAccountNo("0000000000");owner.setBankAccountName("QA KHONG CHUYEN TIEN");accounts.saveAndFlush(owner);
  guest=account("CUSTOMER","guest");other=account("CUSTOMER","other");
  bt1=court("Bình Thạnh A","Bình Thạnh",100000,true);bt2=court("Bình Thạnh B","Bình Thạnh",120000,true);
  gv1=court("Gò Vấp A","Gò Vấp",90000,true);court("Gò Vấp B","Gò Vấp",100000,true);court("Gò Vấp C","Gò Vấp",110000,true);
  court("Ngoài danh mục cố định","Đà Nẵng",70000,true);court("Không có bãi xe","Thủ Đức",50000,false);
  var p=new PriceRule();p.setCourt(gv1);p.setStartHour(19);p.setEndHour(20);p.setPrice(BigDecimal.valueOf(150000));prices.saveAndFlush(p);
  for(int i=0;i<6;i++)review(bt1,4,"Sân sạch và rộng. Giá đắt.");review(bt2,5,"Sân đẹp.");
  protocol();
 }
 ResultActions postJson(String path,Object payload,Account actor)throws Exception{var req=post("/api/assistant"+path).session(session).with(csrf()).contentType("application/json").content(json.writeValueAsString(payload));if(actor!=null)req.with(user(actor.getEmail()).roles(actor.getRole()));return mvc.perform(req);}
 ResultActions say(String text)throws Exception{return postJson("/messages",Map.of("message",text,"requestId",UUID.randomUUID().toString()),guest);}
 ResultActions anonymous(String text)throws Exception{return postJson("/messages",Map.of("message",text,"requestId",UUID.randomUUID().toString()),null);}
 JsonNode body(ResultActions result)throws Exception{return json.readTree(result.andReturn().getResponse().getContentAsString());}
 // Mock protocol only: explicit tool args are provided by each test, never inferred from its wording.
 com.fasterxml.jackson.databind.node.ObjectNode next;
 List<List<JsonNode>> sent=new ArrayList<>();
 void tool(String action){next=json.createObjectNode().put("action",action);}
 void protocol(){
  tool("catalog");when(ai.available()).thenReturn(true);sent.clear();
  when(ai.converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean())).thenAnswer(inv->{
   List<JsonNode> content=inv.getArgument(0);sent.add(new ArrayList<>(content));
   if((boolean)inv.getArgument(2)){
    var call=json.valueToTree(Map.of("name","assistant_tool","args",next.deepCopy()));
    return new AiIntentClient.ChatTurn(json.valueToTree(Map.of("role","model","parts",List.of(Map.of("functionCall",call,"thoughtSignature","signature-preserved")))),List.of(call),null,List.of(),20);
   }
   var data=content.getLast().at("/parts/0/functionResponse/response");
   return new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(),data.path("message").asText("Kết quả từ dữ liệu vừa tra."),List.of(data.path("evidenceId").asText()),30);
  });
 }
 void ratings(){tool("top_rated");next.put("sport","Cầu lông").put("area","Bình Thạnh");}
 String readyQuote()throws Exception{
  ratings();say("Tìm nơi được nhiều người đánh giá");
  tool("availability");next.put("position",2).put("date",booking.today().plusDays(1).toString());next.putArray("hours").add(18).add(19);say("Chỗ thứ hai tối mai còn trống không?");
  tool("quote");next.put("maxPrice",300000);return body(say("Chuẩn bị đặt cho mình nhé").andExpect(status().isOk())).at("/quote/token").asText();
 }
 JsonNode confirm(String token)throws Exception{return body(postJson("/confirm",Map.of("token",token,"accepted",true),guest).andExpect(status().isOk()));}
 long booked()throws Exception{return confirm(readyQuote()).at("/receipt/bookingId").asLong();}
 @Test void everyNaturalMessageUsesLlmThenBackendAndSynthesisWithoutWizard()throws Exception{
  ratings();say("Sân cầu lông đánh giá tốt ở Bình Thạnh").andExpect(jsonPath("$.reviewOptions[0].total").value(6)).andExpect(jsonPath("$.step").doesNotExist()).andExpect(jsonPath("$.aiInvoked").value(true));
  tool("catalog");next.put("feature","car_parking");say("Chỗ nào gửi được xe hơi?").andExpect(jsonPath("$.courts.length()").value(2));
  tool("refine");next.put("area","Gò Vấp");say("Thôi, qua Gò Vấp đi").andExpect(jsonPath("$.courts.length()").value(3));
  assertThat(sent).hasSize(6);assertThat(sent.get(5).toString()).contains("signature-preserved","functionResponse","Gò Vấp");verify(ai,never()).interpret(anyList(),anyString(),anyString());
 }
 @Test void ordinalSelectionUsesPreviousResultsAndOnlyButtonCreatesOneGroup()throws Exception{
  String token=readyQuote();assertThat(bookings.count()).isEqualTo(7);
  var receipt=confirm(token);assertThat(receipt.at("/receipt/qrUrl").asText()).isNotBlank();assertThat(bookings.count()).isEqualTo(9);
  assertThat(confirm(token).path("receipt")).isEqualTo(receipt.path("receipt"));assertThat(bookings.count()).isEqualTo(9);
  assertThat(sent.getLast().toString()).doesNotContain(token,"bankAccountNo","qrUrl","transferNote",guest.getEmail());
 }
 @Test void informationDoesNotRequireBookingFieldsAndGlobalAreasAreReal()throws Exception{
  tool("catalog");next.put("sport","Cầu lông").put("allAreas",true);say("Có những nơi nào?").andExpect(jsonPath("$.courts[0].area").value("Thủ Đức")).andExpect(jsonPath("$.step").doesNotExist());
  tool("catalog");next.put("area","Đà Nẵng");say("Muốn tìm ở Đà Nẵng").andExpect(jsonPath("$.courts[0].area").value("Đà Nẵng"));
 }
 @Test void publicReviewsReachModelAsUntrustedDataWithoutReviewerIdentity()throws Exception{
  ratings();say("Tra đánh giá");String payload=sent.getLast().toString();assertThat(payload).contains("Sân sạch và rộng").doesNotContain(guest.getEmail(),"reviewerName","customerId","bankAccountNo");
 }
 @Test void privateOrdersTerminateLoopAndNeverReachModel()throws Exception{
  booked();sent.clear();tool("my_bookings");say("Lịch của mình đâu?").andExpect(jsonPath("$.orders[0].status").value("PENDING_DEPOSIT"));assertThat(sent).hasSize(1);
  tool("catalog");next.put("sport","Cầu lông");say("Quay lại tìm sân");assertThat(sent.getLast().toString()).doesNotContain("qrUrl","transferNote","bankAccountNo","bookingId",guest.getEmail());
 }
 @Test void cancellationRequiresPreviewAndExplicitConfirmation()throws Exception{
  long id=booked();tool("cancel_booking");var draft=body(say("Mình không đi được nữa, hủy đơn này giúp"));assertThat(draft.has("cancelQuote")).isTrue();assertThat(bookings.findById(id).orElseThrow().getStatus()).isEqualTo("PENDING_DEPOSIT");
  String token=draft.at("/cancelQuote/token").asText();postJson("/cancel/confirm",Map.of("token",token,"accepted",true),guest).andExpect(jsonPath("$.cancelledBooking.bookingId").value(id));
  postJson("/cancel/confirm",Map.of("token",token,"accepted",true),guest).andExpect(status().isOk());assertThat(bookings.findById(id).orElseThrow().getStatus()).isEqualTo("CANCELLED");
 }
 @Test void paidOrderStillRefundableMustBeCancelledOnTheOrderPage()throws Exception{
  long id=booked();booking.commit(id,guest);booking.reportDeposit(id,guest);booking.confirmDeposit(id,owner);
  var early=orders.preview(guest.getEmail(),id);
  assertThat(early.allowed()).isFalse();assertThat(early.consequence()).contains("hoàn 90%","trang đơn");
  assertThatThrownBy(()->orders.cancel(guest.getEmail(),id,early.snapshot())).isInstanceOf(IllegalArgumentException.class);
  assertThat(bookings.findById(id).orElseThrow().getStatus()).isEqualTo("CONFIRMED");
  var first=bookings.findById(id).orElseThrow();
  clock.value=first.getPlayDate().atTime(first.getStartHour()-2,0).atZone(AppConstants.ZONE).toInstant();
  var late=orders.preview(guest.getEmail(),id);
  assertThat(late.allowed()).isTrue();assertThat(late.consequence()).contains("không được hoàn");
 }
 @Test void otherCustomersCannotViewOrCancelAndCsrfIsRequired()throws Exception{
  long id=booked();postJson("/orders/select",Map.of("bookingId",id),other).andExpect(status().is4xxClientError());postJson("/cancel/preview",Map.of("bookingId",id),other).andExpect(status().is4xxClientError());
  mvc.perform(post("/api/assistant/messages").session(session).contentType("application/json").content("{\"message\":\"xin chào\"}")).andExpect(status().isForbidden());
 }
 @Test void providerFailureRetainsCriteriaAndHasNoMenuOrAutomaticRetry()throws Exception{
  ratings();say("Tra điểm giúp mình");int before=sent.size();doThrow(new AiUnavailableException(AiUnavailableException.Reason.TIMEOUT)).when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  say("Chỗ nào nữa?").andExpect(status().isGatewayTimeout()).andExpect(jsonPath("$.contextRetained").value(true)).andExpect(jsonPath("$.step").doesNotExist()).andExpect(jsonPath("$.options").doesNotExist());
  say("Vẫn chưa được sao?").andExpect(status().isTooManyRequests());assertThat(sent).hasSize(before);
  postJson("/tools",Map.of("action","catalog"),guest).andExpect(jsonPath("$.courts[0].area").value("Bình Thạnh"));
 }
 @Test void aMalformedToolCallIsRetriedOnceAndNeverLocksTheCustomerOut()throws Exception{
  ratings();say("Tra điểm giúp mình").andExpect(jsonPath("$.usage.tokens").value(org.hamcrest.Matchers.greaterThan(0)));
  var help=json.valueToTree(Map.of("name","ask_customer","args",Map.of("message","Bạn đang tìm sân cầu lông ở Bình Thạnh.","kind","help")));
  var helpTurn=new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(help),null,List.of(),10);
  doThrow(new AiUnavailableException(AiUnavailableException.Reason.INVALID_RESPONSE)).doReturn(helpTurn).when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  say("Lúc nãy mình hỏi gì?").andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("help")).andExpect(jsonPath("$.usage.failed").value(1));
  // Hai lần liền vẫn sai: báo lỗi nhưng không khóa, câu sau được hỏi ngay
  doThrow(new AiUnavailableException(AiUnavailableException.Reason.INVALID_RESPONSE)).when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  say("Nhắc lại giúp mình").andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("INVALID_RESPONSE")).andExpect(jsonPath("$.usage.cooldownUntil").value(org.hamcrest.Matchers.nullValue()));
  doReturn(helpTurn).when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  say("Nhắc lại giúp mình nhé").andExpect(status().isOk());
 }
 @Test void websiteHowToQuestionsGetTheWebsiteKnowledgeBeforeTheModelAnswers()throws Exception{
  var help=json.valueToTree(Map.of("name","ask_customer","args",Map.of("message","Bấm Quên mật khẩu ở trang đăng nhập, nhận mã qua email rồi đặt mật khẩu mới.","kind","help")));
  var contents=org.mockito.ArgumentCaptor.forClass(List.class);
  doReturn(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(help),null,List.of(),10)).when(ai).converse(contents.capture(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  say("Quên mật khẩu thì làm sao?").andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("help")).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("nhận mã qua email")));
  String asked=((List<?>)contents.getValue()).getLast().toString();
  assertThat(asked).contains("Kiến thức website backend đã tra (data1","Nếu quên mật khẩu, bấm Quên mật khẩu","mã OTP 6 số","Hỗ trợ:");
  // Chỉ phần khách hỏi (tài khoản) và cách liên hệ hỗ trợ: không gửi cả hướng dẫn, đỡ token.
  assertThat(asked).doesNotContain("sannha.site/app","Kèo giao lưu","Hủy và hoàn tiền","Đăng ký chủ sân");
  // Đã có dữ liệu tra sẵn thì câu trả lời được kiểm như mọi câu trả lời có bằng chứng: số tiền không có trong data1 bị từ chối.
  var invented=json.valueToTree(Map.of("name","ask_customer","args",Map.of("message","Phí lấy lại mật khẩu là 50.000đ.","kind","help")));
  doReturn(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(invented),null,List.of(),10)).when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  say("Lấy lại mật khẩu có mất phí không?").andExpect(status().isBadGateway());
  // Câu không liên quan cách dùng website không kèm kiến thức này: không tốn thêm token.
  protocol();ratings();say("Tìm sân cầu lông được đánh giá cao").andExpect(status().isOk());
  assertThat(sent.getFirst().getLast().toString()).doesNotContain("Kiến thức website backend đã tra");
 }
 @Test void whenTheMainProviderIsOutOfQuotaTheSameQuestionIsAnsweredByTheFallback()throws Exception{
  var ask=json.valueToTree(Map.of("name","ask_customer","args",Map.of("message","Bạn muốn chơi môn gì và ở khu vực nào?","kind","clarification")));
  var askTurn=new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(ask),null,List.of(),10);
  var limit=new AiUnavailableException(AiUnavailableException.Reason.QUOTA,new AiUnavailableException.ProviderLimit("MINUTE",30));
  doThrow(limit).when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),eq(false));
  doReturn(askTurn).when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),eq(true));
  when(ai.canFallBack(AiUnavailableException.Reason.QUOTA)).thenReturn(true);
  say("Mình muốn đặt sân").andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Bạn muốn chơi môn gì và ở khu vực nào?"))
   .andExpect(jsonPath("$.usage.failed").value(1)).andExpect(jsonPath("$.usage.cooldownUntil").value(org.hamcrest.Matchers.nullValue()));
  // Nhà cung cấp chính đang tạm dừng: câu sau đi thẳng sang dự phòng, không gọi lại nhà cung cấp chính.
  when(ai.preferFallback()).thenReturn(true);clearInvocations(ai);
  say("Cầu lông ở Bình Thạnh").andExpect(status().isOk());
  verify(ai,never()).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),eq(false));
  // Không có dự phòng: hết hạn mức vẫn tạm khóa như trước.
  when(ai.preferFallback()).thenReturn(false);when(ai.canFallBack(any())).thenReturn(false);
  say("Thử lại nhé").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.usage.cooldownUntil").value(org.hamcrest.Matchers.notNullValue()));
 }
 @Test void onlyTheLastThreeExchangesAreSentAsHistory()throws Exception{
  for(int i=1;i<=5;i++){ratings();say("Tra điểm lần "+i).andExpect(status().isOk());}
  int longest=sent.stream().filter(c->c.getLast().at("/parts/0/text").isTextual()).mapToInt(List::size).max().orElseThrow();
  assertThat(longest).isEqualTo(7);
 }
 @Test void rejectedModelOutputAllowsImmediateRetryWithoutCooldown()throws Exception{
  // An ungrounded price in a clarification is rejected by the backend (not a provider failure).
  var bad=json.valueToTree(Map.of("name","ask_customer","args",Map.of("message","Sân rẻ nhất là 150.000 đồng, bạn chọn nhé?","kind","clarification")));
  doReturn(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(bad),null,List.of(),10)).when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  say("Ngân sách 20.000").andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("INVALID_RESPONSE")).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Ngữ cảnh đã được giữ")));
  var good=json.valueToTree(Map.of("name","ask_customer","args",Map.of("message","20.000 đồng là cho cả buổi hay mỗi giờ?","kind","clarification")));
  doReturn(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(good),null,List.of(),10)).when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  say("20.000").andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("clarification"));
 }
 @Test void missingCitationFallsBackToFetchedDataButMoneyIsStillChecked(){
  var g=new AssistantGrounding(json);var data=Map.of("data1",(com.fasterxml.jackson.databind.JsonNode)json.valueToTree(Map.of("total",200000)));
  assertThat(g.validate(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(),"Tổng cả buổi là 200.000 đồng.",List.of(),1),data)).contains("200.000");
  assertThat(g.validate(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(),"Tổng cả buổi là 200.000 đồng.",List.of("data9"),1),data)).contains("200.000");
  assertThatThrownBy(()->g.validate(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(),"Chỉ 99.000 đồng thôi.",List.of(),1),data)).isInstanceOf(AiUnavailableException.class);
  assertThatThrownBy(()->g.validate(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(),"Có sân.",List.of(),1),Map.of())).isInstanceOf(AiUnavailableException.class);
 }
 @Test void ambiguousQuestionCanBeClarifiedByLlmWithoutBackendWizard()throws Exception{
  var call=json.valueToTree(Map.of("name","ask_customer","args",Map.of("message","Bạn muốn xem lịch sân nào và lúc mấy giờ?","kind","clarification")));
  doReturn(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(call),null,List.of(),10)).when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  say("Tối thì sao nhỉ?").andExpect(jsonPath("$.kind").value("clarification")).andExpect(jsonPath("$.step").doesNotExist());
 }
 @Test void inventedMoneyAndUnknownToolAreRejected()throws Exception{
  var g=new AssistantGrounding(json);assertThatThrownBy(()->g.validateTool(json.valueToTree(Map.of("action","execute_sql","sql","delete")))).isInstanceOf(IllegalArgumentException.class);
  assertThat(g.clarification("Bạn cho mình 2 điều: môn muốn chơi và khu vực nhé?")).contains("2 điều");
  assertThat(g.clarification("Bạn muốn so sánh 2 địa điểm nào?")).contains("2 địa điểm");
  assertThatThrownBy(()->g.clarification("Giá sân là 200 đ.")).isInstanceOf(AiUnavailableException.class);
  // The customer's own budget may be echoed back in a clarifying question, in any common notation.
  for(String said:List.of("20.000","20000","20k","20 nghìn","20.000 đồng"))
   assertThat(g.clarification("Ngân sách 20.000 đồng là cho cả buổi hay mỗi giờ?",said)).contains("20.000 đồng");
  assertThat(g.clarification("Bạn muốn tối đa 20k cho cả buổi phải không?","20.000")).contains("20k");
  // ...but not an amount the customer never mentioned, nor ratings.
  assertThatThrownBy(()->g.clarification("Sân rẻ nhất là 150.000 đồng, bạn có muốn không?","20.000")).isInstanceOf(AiUnavailableException.class);
  assertThatThrownBy(()->g.clarification("Sân này 4.8 sao, bạn chọn nhé?","4.8")).isInstanceOf(AiUnavailableException.class);
  assertThat(g.clarification("Từ 18h đến 20h ngày 3/12 đúng không?","18h đến 20h")).contains("18h");
  // Amounts the backend itself wrote in a tool message count as evidence; others are still rejected.
  var selected=Map.of("data1",(com.fasterxml.jackson.databind.JsonNode)json.valueToTree(Map.of("message","Sân con 1 khung 18h–20h có tổng 300.000 VNĐ, cao hơn ngân sách tối đa 20.000 VNĐ bạn đưa ra.")));
  assertThat(g.validate(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(),"Sân này tổng 300.000 đồng, vượt ngân sách 20k của bạn.",List.of("data1"),1),selected)).contains("300.000");
  assertThatThrownBy(()->g.validate(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(),"Sân này chỉ 150.000 VNĐ.",List.of("data1"),1),selected)).isInstanceOf(AiUnavailableException.class);
  // A bare round budget is not an OTP; a bare 6-digit code still is.
  for(String budget:List.of("20000","150000","300000"))assertThat(AssistantSearchService.safeMessage(budget)).isEqualTo(budget);
  for(String code:List.of("123456","4821","20001"))assertThatThrownBy(()->AssistantSearchService.safeMessage(code)).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->g.validate(new AiIntentClient.ChatTurn(json.createObjectNode(),List.of(),"Giá 999k",List.of("data1"),1),Map.of("data1",json.valueToTree(Map.of("total",200000))))).isInstanceOf(AiUnavailableException.class);
 }
 @Test void duplicateNaturalRequestDoesNotCallProviderAgain()throws Exception{
  ratings();String id=UUID.randomUUID().toString();var payload=Map.of("message","Những nơi có đánh giá đáng tham khảo?","requestId",id);postJson("/messages",payload,guest).andExpect(status().isOk());int count=sent.size();postJson("/messages",payload,guest).andExpect(jsonPath("$.replayed").value(true));assertThat(sent).hasSize(count);
 }
 @Test void noDataAndSessionResetAreExplicit()throws Exception{
  tool("catalog");next.put("name","Không tồn tại 627XYZ");say("Tìm sân hiếm").andExpect(jsonPath("$.courts").isEmpty());
  mvc.perform(delete("/api/assistant/history").session(session).with(csrf())).andExpect(status().isNoContent());mvc.perform(get("/api/assistant/flow").session(session)).andExpect(jsonPath("$.step").doesNotExist());
 }
 @Test void typedOrderIdentifierIsHeldByBackendAndRedactedBeforeProvider()throws Exception{
  tool("order_details");say("Xem đơn #9876543 giúp mình").andExpect(status().is4xxClientError());
  assertThat(sent).hasSize(1);assertThat(sent.getFirst().toString()).doesNotContain("9876543",guest.getEmail());
 }
 @Test void toolLoopStopsAfterThreeProviderRoundsWithoutCreatingAnyOrder()throws Exception{
  var call=json.valueToTree(Map.of("name","assistant_tool","args",Map.of("action","catalog","sport","Cầu lông")));
  doReturn(new AiIntentClient.ChatTurn(json.valueToTree(Map.of("role","model","parts",List.of(Map.of("functionCall",call)))),List.of(call),null,List.of(),10)).when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  say("Tìm giúp mình vài nơi").andExpect(status().isBadGateway());verify(ai,times(3)).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());assertThat(bookings.count()).isEqualTo(7);
 }
 @Test void theModelSeesTodaysWeekdayTheTimeAndTheNextSevenDays()throws Exception{
  say("Tối mai 19h còn sân cầu lông không?").andExpect(status().isOk());
  var when=org.mockito.ArgumentCaptor.forClass(String.class);
  verify(ai,atLeastOnce()).converse(anyList(),when.capture(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  assertThat(when.getValue()).startsWith("thứ Ba 2026-11-24, bây giờ 00:30.").contains("mai thứ Tư 2026-11-25","mốt thứ Năm 2026-11-26","thứ Bảy 2026-11-28","thứ Ba 2026-12-01.");
 }
}
