package vn.uth.court;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.util.*;
import org.junit.jupiter.api.AfterEach;

/** Same real backend conversation/quote/cancel/security cases, through a mock OpenAI wire endpoint. */
class AssistantOpenAiProtocolIntegrationTest extends AssistantConversationIntegrationTest {
 private HttpServer wire;
 @Override void protocol(){
  super.protocol();when(ai.providerName()).thenReturn("openai-compatible");
  try{
   wire=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
   wire.createContext("/v1/chat/completions",exchange->{
    var request=json.readTree(exchange.getRequestBody());var last=request.path("messages").get(request.path("messages").size()-1);
    String name;JsonNode args;
    if(last.path("role").asText().equals("tool")){
     var data=json.readTree(last.path("content").asText());name="respond_customer";
     args=json.valueToTree(Map.of("answer",data.path("message").asText("Dữ liệu đã tra."),"evidenceIds",List.of(data.path("evidenceId").asText())));
    }else{name="assistant_tool";args=next.deepCopy();}
    var function=Map.of("name",name,"arguments",args.toString());
    var call=Map.of("id","call_"+UUID.randomUUID(),"type","function","function",function);
    var message=Map.of("role","assistant","tool_calls",List.of(call),"reasoning_content","signature-preserved");
    byte[] bytes=json.writeValueAsBytes(Map.of("choices",List.of(Map.of("finish_reason","tool_calls","message",message)),"usage",Map.of("total_tokens",40)));
    exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
   });wire.start();
   var realClient=new AiIntentClient(json,new OpenAiCompatibleChatProvider("fixture-key","mock-model","http://127.0.0.1:"+wire.getAddress().getPort()+"/v1","json_object","max_tokens"));
   doAnswer(inv->{List<JsonNode> contents=inv.getArgument(0);sent.add(new ArrayList<>(contents));return realClient.converse(contents,inv.getArgument(1),inv.getArgument(2),inv.getArgument(3),inv.getArgument(4));})
       .when(ai).converse(anyList(),anyString(),anyBoolean(),anyBoolean(),anyLong(),anyBoolean());
  }catch(Exception ex){throw new IllegalStateException("Mock protocol server failed",ex);}
 }
 @AfterEach void stopWire(){if(wire!=null)wire.stop(0);}
}
