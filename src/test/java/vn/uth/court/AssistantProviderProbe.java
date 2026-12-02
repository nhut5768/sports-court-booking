package vn.uth.court;

import com.fasterxml.jackson.databind.*;
import java.nio.file.*;
import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Opt-in acceptance against a configured provider, never a paid JUnit test. Dedicated H2 only. */
public class AssistantProviderProbe {
 public static void main(String[] ignored)throws Exception{
  var app=new SpringApplication(CourtApplication.class,AssistantBookingPreview.PreviewConfig.class);
  try(var ctx=app.run("--spring.profiles.active=demo","--spring.datasource.url=jdbc:h2:mem:compatible-provider-qa;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","--app.preview.real-ai=true","--app.demo.seed=false","--app.hold-job.enabled=false","--server.address=127.0.0.1","--server.port=18094","--logging.level.root=WARN","--logging.level.org.springframework.web=WARN","--logging.level.org.hibernate.SQL=WARN")){
   var ai=ctx.getBean(AiIntentClient.class);var json=ctx.getBean(ObjectMapper.class);var report=new LinkedHashMap<String,Object>();var results=new ArrayList<Map<String,Object>>();
   report.put("provider",ai.providerName());report.put("mockAcceptedAsReal",false);report.put("productionTouched",false);report.put("database","isolated H2 RAM");report.put("maxProviderCalls",9);
   if(!ai.providerName().equals("openai-compatible")||org.mockito.Mockito.mockingDetails(ai).isMock())throw new IllegalStateException("Configured compatible provider required; refusing fallback/mock");
   if(ai.available()){
    AssistantBookingPreview.seed(ctx);var mvc=MockMvcBuilders.webAppContextSetup((org.springframework.web.context.WebApplicationContext)ctx).apply(springSecurity()).build();var session=new MockHttpSession();
    for(String text:List.of("Mình muốn đặt sân, bắt đầu sao nhỉ?","Mình thích cầu lông, tìm nơi có bãi ô tô tại Gò Vấp giúp mình, chưa cần xem ngày chơi.","Tiện ích và mức giá theo giờ của chỗ thứ hai vừa tìm thế nào?")){
     var r=mvc.perform(post("/api/assistant/messages").session(session).with(user("qa-customer@demo.invalid").roles("CUSTOMER")).with(csrf()).contentType("application/json").content(json.writeValueAsString(Map.of("message",text,"requestId",UUID.randomUUID().toString())))).andReturn().getResponse();
     var body=json.readTree(r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));var row=new LinkedHashMap<String,Object>();row.put("httpStatus",r.getStatus());row.put("message",body.path("message").asText());row.put("code",body.path("code").asText("OK"));row.put("provider",body.path("provider").asText());row.put("hasStep",body.hasNonNull("step"));row.put("hasQuote",body.has("quote"));row.put("hasReceipt",body.has("receipt"));row.put("publicCards",body.path("courts").size());row.put("providerAttempts",body.path("usage").path("aiCalls").asInt());results.add(row);
     if(r.getStatus()!=200||body.has("mocked")||!body.path("interpretedByAi").asBoolean()||body.hasNonNull("step"))break;
    }
   }
   boolean pass=results.size()==3&&results.stream().allMatch(r->Integer.valueOf(200).equals(r.get("httpStatus")))&&((Number)results.get(1).get("publicCards")).intValue()>0&&((Number)results.get(2).get("publicCards")).intValue()==1;
   report.put("status",pass?"PASS":"UNVERIFIED");report.put("results",results);report.put("diagnostics",ai.diagnostics());report.put("configurationCode",ai.status().configurationCode());
   Files.writeString(Path.of("target/assistant-compatible-real.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
   System.out.println("Configured provider acceptance: "+report.get("status")+". See target/assistant-compatible-real.json. No retries or production data.");
  }
 }
}
