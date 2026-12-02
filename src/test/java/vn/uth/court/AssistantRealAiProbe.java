package vn.uth.court;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Explicit opt-in main, never a paid JUnit test. H2 only; at most twelve real provider calls, no retries. */
public class AssistantRealAiProbe {
 public static void main(String[] ignored)throws Exception{
  var app=new SpringApplication(CourtApplication.class,AssistantBookingPreview.PreviewConfig.class);
  try(var ctx=app.run("--spring.profiles.active=demo","--spring.datasource.url=jdbc:h2:mem:assistant-real-probe;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","--app.preview.real-ai=true","--app.demo.seed=false","--app.hold-job.enabled=false","--server.address=127.0.0.1","--server.port=18090","--logging.level.root=WARN","--logging.level.org.springframework=WARN","--logging.level.org.hibernate=WARN")){
   AssistantBookingPreview.seed(ctx);var ai=ctx.getBean(AiIntentClient.class);var json=ctx.getBean(ObjectMapper.class);
   var results=new ArrayList<Map<String,Object>>();var report=new LinkedHashMap<String,Object>();
   report.put("database","isolated H2 in RAM");report.put("productionTouched",false);report.put("mocked",org.mockito.Mockito.mockingDetails(ai).isMock());
   if(org.mockito.Mockito.mockingDetails(ai).isMock())throw new IllegalStateException("Real probe refuses mock provider");
   if(ai.available()){
    var mvc=MockMvcBuilders.webAppContextSetup((org.springframework.web.context.WebApplicationContext)ctx).apply(springSecurity()).build();var session=new MockHttpSession();int previous=0;
    for(String text:List.of("Mình đang cân nhắc chơi cầu lông bên Bình Thạnh, chỗ nào có nhiều người khen hơn? Nhớ cân nhắc số người chấm nhé.","Hai chỗ vừa rồi khác nhau về giá và tiện nghi ra sao?", "Thôi chuyển qua Gò Vấp, vẫn môn cũ, cần nơi gửi được ô tô.","Chỗ thứ hai ngày mai mình chơi buổi tối được chứ?")){
     var response=mvc.perform(post("/api/assistant/messages").session(session).with(user("qa-customer@demo.invalid").roles("CUSTOMER")).with(csrf()).contentType("application/json").content(json.writeValueAsString(Map.of("message",text,"requestId",UUID.randomUUID().toString())))).andReturn().getResponse();
     var body=json.readTree(response.getContentAsString());int calls=body.path("usage").path("aiCalls").asInt();
     boolean data=body.path("courts").size()>0||body.path("reviewOptions").size()>0||body.path("kind").asText().equals("clarification")||body.path("message").asText().contains("giờ");
     var item=new LinkedHashMap<String,Object>();item.put("prompt",text);item.put("answer",body.path("message").asText());item.put("response",body);item.put("httpStatus",response.getStatus());item.put("aiCalls",calls-previous);item.put("code",body.path("code").asText("OK"));item.put("dataReturned",data);item.put("status",response.getStatus()==200&&calls>previous&&calls<=previous+3&&body.path("interpretedByGemini").asBoolean()&&data?"PASS":"UNVERIFIED");results.add(item);previous=calls;
     if(!"PASS".equals(item.get("status")))break; // No automatic retries after provider/intent failure.
    }
   }
   report.put("results",results);report.put("status",results.size()==4&&results.stream().allMatch(r->"PASS".equals(r.get("status")))?"PASS":"UNVERIFIED");report.put("configurationCode",ai.status().configurationCode());report.put("lastCallCode",ai.status().lastCallCode());report.put("maxProviderCalls",12);
   var file=Path.of("target/assistant-conversation-real-ai.json");Files.createDirectories(file.getParent());Files.writeString(file,json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
   System.out.println("REAL_AI_PROBE="+report.get("status")+"; report="+file+"; no production database or payment used");
  }
 }
}
