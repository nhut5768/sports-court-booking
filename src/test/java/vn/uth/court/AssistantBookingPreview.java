package vn.uth.court;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;

/** Local H2 + mocked Gemini only; never packaged into the production application. */
public class AssistantBookingPreview {
 @TestConfiguration static class PreviewConfig {
  @Bean @Primary @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="app.preview.real-ai",havingValue="false",matchIfMissing=true)
  AiIntentClient previewAi(ObjectMapper json){
   var ai=mock(AiIntentClient.class);when(ai.available()).thenReturn(true);
   when(ai.status()).thenReturn(new AiIntentClient.Status(true,false,false,"LOCAL_MOCK","OK","Demo local: Gemini giả lập, không gọi API thật.",false));
   // Fixed protocol sequence for reproducible UI verification only. It does not interpret text.
   var sequence=new java.util.concurrent.atomic.AtomicInteger();
   when(ai.converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean())).thenAnswer(inv->{
    java.util.List<com.fasterxml.jackson.databind.JsonNode> content=inv.getArgument(0);
    if((boolean)inv.getArgument(2)){
     var args=json.createObjectNode();
     switch(sequence.getAndIncrement()){
      case 0->args.put("action","top_rated").put("sport","Cầu lông").put("area","Bình Thạnh");
      case 1->args.put("action","catalog").put("feature","car_parking");
      case 2->args.put("action","refine").put("area","Gò Vấp");
      case 3->args.put("action","catalog").put("allAreas",true);
      case 4->{args.put("action","availability").put("position",2).put("date",java.time.LocalDate.now(AppConstants.ZONE).plusDays(1).toString());args.putArray("hours").add(18).add(19);}
      case 5->args.put("action","refine").put("maxPrice",300000);
      case 6->args.put("action","quote");
      case 7->args.put("action","my_bookings");
      default->throw new AiUnavailableException(AiUnavailableException.Reason.QUOTA);
     }
     var call=json.valueToTree(java.util.Map.of("name","assistant_tool","args",args));
     return new AiIntentClient.ChatTurn(json.valueToTree(java.util.Map.of("role","model","parts",java.util.List.of(java.util.Map.of("functionCall",call)))),java.util.List.of(call),null,java.util.List.of(),10);
    }
    var data=content.getLast().at("/parts/0/functionResponse/response");return new AiIntentClient.ChatTurn(json.createObjectNode(),java.util.List.of(),"[MOCK giao thức, không phải AI thật] "+data.path("message").asText("Dữ liệu từ backend."),java.util.List.of(data.path("evidenceId").asText()),10);
   });return ai;
  }
 }
 public static void main(String[] args){
  var app=new SpringApplication(CourtApplication.class,PreviewConfig.class);app.setAdditionalProfiles("demo");
  app.setDefaultProperties(java.util.Map.of("app.demo.seed","false","app.hold-job.enabled","false","spring.datasource.url","jdbc:h2:mem:assistant-preview;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","server.port","18089"));
  var ctx=app.run(args);seed(ctx);
 }
 public static void seed(org.springframework.context.ConfigurableApplicationContext ctx){
  var accounts=ctx.getBean(AccountRepository.class);var encoder=ctx.getBean(org.springframework.security.crypto.password.PasswordEncoder.class);
  Account owner=new Account();owner.setName("Chủ sân demo AI");owner.setEmail("qa-owner@demo.invalid");owner.setRole("OWNER");owner.setPassword(encoder.encode("LocalDemo123!"));owner.setEmailVerified(true);TestOwnerTerms.accept(owner);owner.setBankCode("VCB");owner.setBankAccountNo("0000000000");owner.setBankAccountName("DEMO KHONG CHUYEN TIEN");accounts.saveAndFlush(owner);
  var guest=new Account();guest.setName("Khách demo AI");guest.setEmail("qa-customer@demo.invalid");guest.setRole("CUSTOMER");guest.setEmailVerified(true);guest.setPhone("0900000001");guest.setPassword(encoder.encode("LocalDemo123!"));accounts.saveAndFlush(guest);
  var courts=ctx.getBean(CourtRepository.class);
  for(int n=1;n<=4;n++){var c=new Court();c.setOwner(owner);c.setName("Sân con "+n);c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("Địa chỉ demo · Thủ Đức");c.setPrice(BigDecimal.valueOf(80000+n*20000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);courts.saveAndFlush(c);
   for(int i=0;i<(n==1?1:n==2?6:0);i++){
    var b=new Booking();b.setCourt(c);b.setCustomer(guest);b.setPlayDate(java.time.LocalDate.now(AppConstants.ZONE).minusDays(1));b.setStartHour(12);b.setAmount(BigDecimal.ZERO);b.setStatus("COMPLETED");b.setCreatedAt(java.time.LocalDateTime.now(AppConstants.ZONE).minusDays(1));ctx.getBean(BookingRepository.class).saveAndFlush(b);
    ctx.getBean(ReviewService.class).save(b.getId(),guest,n==1?5:4,n==1?"Sân đẹp.":i==0?"Sân sạch và rộng. Giá đắt.":"Nhân viên nhiệt tình.");
   }
  }
  for(int n=0;n<6;n++){
   String area=n<2?"Bình Thạnh":n<5?"Gò Vấp":"Đà Nẵng";int price=n<2?100000+n*20000:n<5?90000+(n-2)*10000:70000;
   var c=new Court();c.setOwner(owner);c.setName(area+" · Sân "+(n+1));c.setArea(area);c.setAddress("Địa chỉ test · "+area);c.setSport("Cầu lông");c.setAmenities("Có bãi đậu ô tô. Nước uống.");c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);c.setPrice(BigDecimal.valueOf(price));c.setMinPrice(c.getPrice());courts.saveAndFlush(c);
   if(n==2){var p=new PriceRule();p.setCourt(c);p.setStartHour(19);p.setEndHour(20);p.setPrice(BigDecimal.valueOf(150000));ctx.getBean(PriceRuleRepository.class).saveAndFlush(p);}
   for(int i=0;i<(n==0?6:n==1?1:0);i++){
    var b=new Booking();b.setCourt(c);b.setCustomer(guest);b.setPlayDate(java.time.LocalDate.now(AppConstants.ZONE).minusDays(1));b.setStartHour(12);b.setAmount(BigDecimal.ZERO);b.setStatus("COMPLETED");b.setCreatedAt(java.time.LocalDateTime.now(AppConstants.ZONE).minusDays(1));ctx.getBean(BookingRepository.class).saveAndFlush(b);
    ctx.getBean(ReviewService.class).save(b.getId(),guest,n==0?4:5,n==0?"Sân sạch và rộng. Giá đắt.":"Sân đẹp.");
   }
  }
  System.out.println("LOCAL_AI_PREVIEW_READY: disposable H2, realAi="+ctx.getEnvironment().getProperty("app.preview.real-ai","false")+", no payments.");
 }
}
