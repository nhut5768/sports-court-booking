package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;

class OpenAiCompatibleProviderTest {
 final ObjectMapper json=new ObjectMapper();HttpServer server;String base;final List<JsonNode> requests=new ArrayList<>();
 @BeforeEach void start()throws Exception{server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);base="http://127.0.0.1:"+server.getAddress().getPort()+"/v1";}
 @AfterEach void stop(){server.stop(0);}
 AiIntentClient client(){return new AiIntentClient(json,new OpenAiCompatibleChatProvider("private-fixture-key","test/model",base,"json_object","max_tokens"));}
 @Test void groqBaseAndFullEndpointNeverDuplicateChatCompletions(){
  String expected="https://api.groq.com/openai/v1/chat/completions";
  for(String value:List.of("https://api.groq.com/openai/v1","https://api.groq.com/openai/v1/",expected,expected+"/"))assertThat(OpenAiCompatibleChatProvider.endpoint(value).toString()).isEqualTo(expected);
 }
 @Test void groqStructuredFinalDoesNotForceAnArtificialTool(){
  var provider=new OpenAiCompatibleChatProvider("fixture-key","openai/gpt-oss-120b","https://api.groq.com/openai/v1","json_object","max_completion_tokens");
  var plan=json.createObjectNode();plan.putArray("contents").add(text("user","Data is ready; return JSON."));plan.putObject("toolConfig").putObject("functionCallingConfig").put("mode","NONE");plan.putObject("generationConfig").put("maxOutputTokens",2048);
  var wire=provider.encode(plan,json);assertThat(provider.structuredFinalAfterTool()).isTrue();assertThat(wire.has("tools")).isFalse();assertThat(wire.has("parallel_tool_calls")).isFalse();assertThat(wire.path("tool_choice").asText()).isEqualTo("none");assertThat(wire.at("/response_format/type").asText()).isEqualTo("json_object");
  var error=json.valueToTree(Map.of("error",Map.of("message","Do not log fixture-key or gsk_leakedsecret1234567890123456789")));assertThat(provider.errorSummary(error)).doesNotContain("fixture-key","gsk_");
 }
 JsonNode text(String role,String value){return json.valueToTree(Map.of("role",role,"parts",List.of(Map.of("text",value))));}
 @Test void groqFinalRendererKeepsQuestionAndEvidenceWithoutRpcInstructions()throws Exception{
  var provider=new OpenAiCompatibleChatProvider("fixture-key","openai/gpt-oss-120b","https://api.groq.com/openai/v1","json_object","max_completion_tokens");
  var plan=json.createObjectNode();plan.putObject("systemInstruction").putArray("parts").addObject().put("text","Call respond_customer after tools.");
  var history=plan.putArray("contents");history.add(text("user","Compare the second court"));
  history.add(json.valueToTree(Map.of("role","model","parts",List.of(Map.of("functionCall",Map.of("id","call_1","name","assistant_tool","args",Map.of("action","compare")))))));
  history.add(json.valueToTree(Map.of("role","user","parts",List.of(Map.of("functionResponse",Map.of("id","call_1","name","assistant_tool","response",Map.of("evidenceId","data1","publicValue",123)))))));
  plan.putObject("toolConfig").putObject("functionCallingConfig").put("mode","NONE");
  var wire=provider.encode(plan,json);assertThat(wire.path("messages")).hasSize(2);assertThat(wire.toString()).doesNotContain("respond_customer","tool_call_id","call_1");
  var data=json.readTree(wire.at("/messages/1/content").asText());assertThat(data.path("question").asText()).isEqualTo("Compare the second court");assertThat(data.at("/toolResults/0/evidenceId").asText()).isEqualTo("data1");assertThat(data.at("/toolResults/0/publicValue").asInt()).isEqualTo(123);
 }
 Object reply(String finish,Object message){return Map.of("choices",List.of(Map.of("finish_reason",finish,"message",message)),"usage",Map.of("prompt_tokens",30,"completion_tokens",20,"total_tokens",50));}
 Object call(String id,String name,String args){return Map.of("id",id,"type","function","function",Map.of("name",name,"arguments",args));}
 void respond(int status,java.util.function.Function<JsonNode,Object> answer){server.createContext("/v1/chat/completions",exchange->{
  assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer private-fixture-key");assertThat(exchange.getRequestHeaders().getFirst("x-goog-api-key")).isNull();
  var request=json.readTree(exchange.getRequestBody());requests.add(request);assertThat(request.toString()).doesNotContain("private-fixture-key");
  byte[] body=json.writeValueAsBytes(answer.apply(request));exchange.sendResponseHeaders(status,body.length);exchange.getResponseBody().write(body);exchange.close();
 });server.start();}
 @Test @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
 void fullToolRoundTripUsesIdsStringArgumentsToolRolesAndOpaqueReasoningState(org.springframework.boot.test.system.CapturedOutput output)throws Exception{
  respond(200,request->{if(requests.size()==1)return reply("tool_calls",Map.of("role","assistant","tool_calls",List.of(call("call_public_1","assistant_tool","{\"action\":\"catalog\",\"sport\":\"Cầu lông\"}")),"reasoning_content","opaque-state"));return reply("tool_calls",Map.of("role","assistant","tool_calls",List.of(call("call_final_2","respond_customer","{\"answer\":\"Hai sân có dữ liệu công khai.\",\"evidenceIds\":[\"data1\"]}"))));});
  var client=client();var history=new ArrayList<JsonNode>();history.add(text("user","Mình muốn tìm hiểu sân cầu lông"));
  var first=client.converse(history,"2026-12-01",true,false,10000);assertThat(first.calls()).hasSize(1);assertThat(first.calls().getFirst().path("id").asText()).isEqualTo("call_public_1");
  history.add(first.content());history.add(json.valueToTree(Map.of("role","user","parts",List.of(Map.of("functionResponse",Map.of("id","call_public_1","name","assistant_tool","response",Map.of("evidenceId","data1","courts",List.of())))))));
  var last=client.converse(history,"2026-12-01",false,false,10000);assertThat(last.calls()).isEmpty();assertThat(last.answer()).contains("Hai sân");assertThat(last.evidenceIds()).containsExactly("data1");
  var request=requests.getLast();assertThat(request.path("model").asText()).isEqualTo("test/model");assertThat(request.path("max_tokens").asInt()).isEqualTo(2048);assertThat(request.path("parallel_tool_calls").asBoolean()).isFalse();assertThat(request.path("tool_choice").asText()).isEqualTo("required");
  assertThat(request.at("/messages/0/role").asText()).isEqualTo("system");assertThat(request.at("/messages/2/role").asText()).isEqualTo("assistant");assertThat(request.at("/messages/2/tool_calls/0/function/arguments").isTextual()).isTrue();
  assertThat(request.at("/messages/2/reasoning_content").asText()).isEqualTo("opaque-state");assertThat(request.at("/messages/3/role").asText()).isEqualTo("tool");assertThat(request.at("/messages/3/tool_call_id").asText()).isEqualTo("call_public_1");assertThat(request.at("/messages/3/content").asText()).contains("data1");
  assertThat(requests.getFirst().path("tools")).hasSize(2);assertThat(request.path("tools")).hasSize(3);assertThat(request.has("contents")).isFalse();assertThat(request.has("generationConfig")).isFalse();
  assertThat(output.getAll()).doesNotContain("private-fixture-key","opaque-state");
 }
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"json_object","json_schema","none"})
 void finalRoundAndTokenParameterUseConfiguredCapabilities(String format)throws Exception{
  respond(200,r->reply("stop",Map.of("role","assistant","content","{\"answer\":\"Dữ liệu đã tra.\",\"evidenceIds\":[\"data1\"]}")));
  var client=new AiIntentClient(json,new OpenAiCompatibleChatProvider("private-fixture-key","test/model",base,format,"max_completion_tokens"));
  var result=client.converse(List.of(text("user","data1")),"2026-12-01",false,true,10000);assertThat(result.answer()).contains("Dữ liệu");
  var request=requests.getFirst();assertThat(request.path("tool_choice").asText()).isEqualTo("none");assertThat(request.path("max_completion_tokens").asInt()).isEqualTo(2048);assertThat(request.has("max_tokens")).isFalse();
  if(format.equals("none"))assertThat(request.has("response_format")).isFalse();else assertThat(request.at("/response_format/type").asText()).isEqualTo(format);
  if(format.equals("json_schema"))assertThat(request.at("/response_format/json_schema/schema/required")).hasSize(2);
 }
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"arguments","id","name","parallel","refusal","missing"})
 void malformedOrUnauthorizedResponsesFailClosed(String kind){
  respond(200,r->{if(kind.equals("missing"))return Map.of("choices",List.of());if(kind.equals("refusal"))return reply("stop",Map.of("role","assistant","refusal","private-refusal"));
   var tool=call(kind.equals("id")?"":"call_1",kind.equals("name")?"execute_sql":"assistant_tool",kind.equals("arguments")?"not-json":"{\"action\":\"catalog\"}");
   return reply("tool_calls",Map.of("role","assistant","tool_calls",kind.equals("parallel")?List.of(tool,tool):List.of(tool)));});
  assertThatThrownBy(()->client().converse(List.of(text("user","Tìm sân")),"2026-12-01",true,false,10000)).isInstanceOf(AiUnavailableException.class);assertThat(requests).hasSize(1);
 }
 @Test void mismatchedOrMissingToolResultIdIsRejectedBeforeAnyHttpRequest(){
  respond(200,r->Map.of());
  var model=json.valueToTree(Map.of("role","model","parts",List.of(Map.of("functionCall",Map.of("id","call_1","name","assistant_tool","args",Map.of("action","catalog"))))));
  var result=json.valueToTree(Map.of("role","user","parts",List.of(Map.of("functionResponse",Map.of("id","different","name","assistant_tool","response",Map.of("evidenceId","data1"))))));
  assertThatThrownBy(()->client().converse(List.of(model,result),"2026-12-01",false,false,10000)).isInstanceOf(AiUnavailableException.class);assertThat(requests).isEmpty();
 }
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.CsvSource({"400,REQUEST","401,AUTHENTICATION","403,PERMISSION","404,MODEL","429,QUOTA","500,UPSTREAM"})
 void providerHttpFailuresAreClassifiedWithoutRetryOrSecretLeak(int status,AiUnavailableException.Reason reason){
  respond(status,r->Map.of("error",Map.of("message","private-fixture-key private-provider-body","type","provider_error")));
  var error=catchThrowableOfType(()->client().converse(List.of(text("user","test")),"2026-12-01",true,false,10000),AiUnavailableException.class);
  assertThat(error.reason()).isEqualTo(reason);assertThat(error.getMessage()).doesNotContain("private-fixture-key","private-provider-body");assertThat(requests).hasSize(1);
 }
 @Test void timeoutUsesRemainingBudgetWithoutAutomaticRetry(){
  respond(200,r->{try{Thread.sleep(1000);}catch(InterruptedException e){Thread.currentThread().interrupt();}return reply("stop",Map.of("role","assistant","content","{}"));});
  var client=client();var error=catchThrowableOfType(()->client.converse(List.of(text("user","test")),"2026-12-01",true,false,600),AiUnavailableException.class);
  assertThat(error.reason()).isEqualTo(AiUnavailableException.Reason.TIMEOUT);assertThat(client.diagnostics().getLast().stage()).isEqualTo("HTTP_TIMEOUT");assertThat(requests).hasSize(1);
 }
 @Test void exhaustedMessageBudgetIsTimeoutWithoutSendingHttp(){
  respond(200,r->Map.of());var client=client();
  var error=catchThrowableOfType(()->client.converse(List.of(text("user","test")),"2026-12-01",true,false,499),AiUnavailableException.class);
  assertThat(error.reason()).isEqualTo(AiUnavailableException.Reason.TIMEOUT);assertThat(requests).isEmpty();
 }
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.CsvSource({"length,INCOMPLETE","content_filter,BLOCKED"})
 void truncatedAndFilteredOutputIsNeverAccepted(String finish,AiUnavailableException.Reason reason){
  respond(200,r->reply(finish,Map.of("role","assistant","content","{\"answer\":\"unfinished")));
  var error=catchThrowableOfType(()->client().converse(List.of(text("user","test")),"2026-12-01",false,true,10000),AiUnavailableException.class);assertThat(error.reason()).isEqualTo(reason);
 }
 @Test void tokenLimitWithPartialToolArgumentsIsIncompleteNotAParseFailure(){
  respond(200,r->reply("length",Map.of("role","assistant","tool_calls",List.of(call("call_partial","assistant_tool","{\"action\":")))));
  var client=client();var error=catchThrowableOfType(()->client.converse(List.of(text("user","test")),"2026-12-01",true,false,10000),AiUnavailableException.class);
  assertThat(error.reason()).isEqualTo(AiUnavailableException.Reason.INCOMPLETE);assertThat(client.diagnostics().getLast().finishReason()).isEqualTo("MAX_TOKENS");assertThat(requests).hasSize(1);
 }
 @Test void accountQuotaAndRetryAfterAreNotGuessedAsMinuteOrDay(){
  server.createContext("/v1/chat/completions",exchange->{requests.add(json.readTree(exchange.getRequestBody()));byte[] bytes=json.writeValueAsBytes(Map.of("error",Map.of("code","insufficient_quota","message","private-provider-body")));exchange.getResponseHeaders().set("Retry-After","90");exchange.sendResponseHeaders(429,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});server.start();
  var client=client();var error=catchThrowableOfType(()->client.converse(List.of(text("user","test")),"2026-12-01",true,false,10000),AiUnavailableException.class);
  assertThat(error.reason()).isEqualTo(AiUnavailableException.Reason.QUOTA);assertThat(error.providerLimit().scope()).isEqualTo("ACCOUNT");assertThat(error.providerLimit().retryAfterSeconds()).isEqualTo(90);assertThat(client.diagnostics().getLast().providerCode()).isEqualTo("INSUFFICIENT_QUOTA");assertThat(requests).hasSize(1);
 }
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"http://example.com/v1","https://user:secret@example.com/v1","https://example.com/v1?api_key=secret","https://example.com/v1#secret","not-a-url"})
 void unsafeConfiguredEndpointsDisableAiWithoutNetwork(String url){
  var client=new AiIntentClient(json,new OpenAiCompatibleChatProvider("private-fixture-key","test/model",url,"json_object","max_tokens"));assertThat(client.available()).isFalse();assertThatThrownBy(()->client.converse(List.of(),"2026-12-01",true,false,10000)).isInstanceOf(AiUnavailableException.class);
 }
 @Test void gptOssReasonsLowAndTheFirstRoundAsksForFewerTokens()throws Exception{
  respond(200,r->reply("tool_calls",Map.of("role","assistant","tool_calls",List.of(call("call_low","assistant_tool","{\"action\":\"catalog\"}")))));
  var oss=new AiIntentClient(json,new OpenAiCompatibleChatProvider("private-fixture-key","openai/gpt-oss-120b",base,"json_object","max_tokens"));
  oss.converse(List.of(text("user","Tìm sân")),"2026-12-01",true,false,10000);
  assertThat(requests.getLast().path("reasoning_effort").asText()).isEqualTo("low");assertThat(requests.getLast().path("max_tokens").asInt()).isEqualTo(1024);
  client().converse(List.of(text("user","Tìm sân")),"2026-12-01",true,false,10000);
  assertThat(requests.getLast().has("reasoning_effort")).isFalse();
 }
 @Test void geminiFallbackAnswersWhileTheMainProviderIsRateLimited()throws Exception{
  var geminiCalls=new java.util.concurrent.atomic.AtomicInteger();
  server.createContext("/v1/chat/completions",exchange->{exchange.getRequestBody().readAllBytes();byte[] bytes=json.writeValueAsBytes(Map.of("error",Map.of("code","rate_limit_exceeded","message","private-provider-body")));exchange.getResponseHeaders().add("Retry-After","120");exchange.sendResponseHeaders(429,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});
  server.createContext("/v1beta/models/gemini-test:generateContent",exchange->{geminiCalls.incrementAndGet();assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isNull();exchange.getRequestBody().readAllBytes();
   var call=Map.of("name","assistant_tool","args",Map.of("action","catalog"));byte[] bytes=json.writeValueAsBytes(Map.of("candidates",List.of(Map.of("finishReason","STOP","content",Map.of("role","model","parts",List.of(Map.of("functionCall",call))))),"usageMetadata",Map.of("totalTokenCount",30)));
   exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});
  server.start();
  var gemini=new GeminiChatProvider("gemini-fixture-key","gemini-test",java.net.URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/v1beta/models/gemini-test:generateContent"));
  var client=new AiIntentClient(json,new OpenAiCompatibleChatProvider("private-fixture-key","test/model",base,"json_object","max_tokens"),gemini);
  assertThat(client.fallbackConfigured()).isTrue();assertThat(client.preferFallback()).isFalse();assertThat(client.status().fallbackConfigured()).isTrue();assertThat(client.status().toString()).doesNotContain("gemini-fixture-key");
  var limited=catchThrowableOfType(()->client.converse(List.of(text("user","Tìm sân")),"2026-12-01",true,false,10000),AiUnavailableException.class);
  assertThat(limited.reason()).isEqualTo(AiUnavailableException.Reason.QUOTA);assertThat(client.canFallBack(limited.reason())).isTrue();
  assertThat(client.preferFallback()).as("Groq báo chờ 120 giây: các câu sau đi thẳng sang Gemini").isTrue();
  var answered=client.converse(List.of(text("user","Tìm sân")),"2026-12-01",true,false,10000,true);
  assertThat(answered.calls()).hasSize(1);assertThat(answered.calls().getFirst().path("name").asText()).isEqualTo("assistant_tool");assertThat(geminiCalls.get()).isEqualTo(1);
  assertThat(client.diagnostics().getLast().model()).isEqualTo("gemini-test");
  // Giới hạn của chính Sân Nhà (BUSY) hoặc nội dung bị chặn: đổi nhà cung cấp không giúp gì.
  assertThat(client.canFallBack(AiUnavailableException.Reason.BUSY)).isFalse();assertThat(client.canFallBack(AiUnavailableException.Reason.BLOCKED)).isFalse();
  // Không cấu hình dự phòng thì không có gì thay đổi.
  var single=client();catchThrowableOfType(()->single.converse(List.of(text("user","Tìm sân")),"2026-12-01",true,false,10000),AiUnavailableException.class);
  assertThat(single.fallbackConfigured()).isFalse();assertThat(single.preferFallback()).isFalse();assertThat(single.canFallBack(AiUnavailableException.Reason.QUOTA)).isFalse();
 }
 @Test void geminiBecomesTheFallbackOnlyWhenItIsFullyConfiguredBesideAnotherProvider(){
  AiEnvironmentCredentials keys=new AiEnvironmentCredentials(){@Override public String key(String provider){return "gemini".equals(provider)?"gemini-fixture-key":"private-fixture-key";}};
  AiEnvironmentCredentials noGemini=new AiEnvironmentCredentials(){@Override public String key(String provider){return "gemini".equals(provider)?"":"private-fixture-key";}};
  assertThat(new AiIntentClient(json,keys,"gemini-test","openai-compatible",base,"test/model","json_object","max_tokens").fallbackConfigured()).isTrue();
  assertThat(new AiIntentClient(json,keys," ","openai-compatible",base,"test/model","json_object","max_tokens").fallbackConfigured()).as("thiếu GEMINI_MODEL").isFalse();
  assertThat(new AiIntentClient(json,keys,"../not-gemini","openai-compatible",base,"test/model","json_object","max_tokens").fallbackConfigured()).as("model sai").isFalse();
  assertThat(new AiIntentClient(json,noGemini,"gemini-test","openai-compatible",base,"test/model","json_object","max_tokens").fallbackConfigured()).as("thiếu GEMINI_API_KEY").isFalse();
  assertThat(new AiIntentClient(json,keys,"gemini-test","gemini",base,"test/model","json_object","max_tokens").fallbackConfigured()).as("Gemini đã là chính").isFalse();
 }
 @Test void aRejectedMainProviderKeyPausesItAndAnUnconfiguredMainProviderFallsBackAtOnce()throws Exception{
  server.createContext("/v1/chat/completions",exchange->{exchange.getRequestBody().readAllBytes();byte[] bytes=json.writeValueAsBytes(Map.of("error",Map.of("code","invalid_api_key","message","private-provider-body")));exchange.sendResponseHeaders(401,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});
  server.start();
  var gemini=new GeminiChatProvider("gemini-fixture-key","gemini-test",java.net.URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/v1beta/models/gemini-test:generateContent"));
  var client=new AiIntentClient(json,new OpenAiCompatibleChatProvider("private-fixture-key","test/model",base,"json_object","max_tokens"),gemini);
  var rejected=catchThrowableOfType(()->client.converse(List.of(text("user","Tìm sân")),"2026-12-01",true,false,10000),AiUnavailableException.class);
  assertThat(rejected.reason()).isEqualTo(AiUnavailableException.Reason.AUTHENTICATION);assertThat(client.preferFallback()).isTrue();
  var unconfigured=new AiIntentClient(json,new OpenAiCompatibleChatProvider("","test/model",base,"json_object","max_tokens"),gemini);
  var missing=catchThrowableOfType(()->unconfigured.converse(List.of(text("user","Tìm sân")),"2026-12-01",true,false,10000),AiUnavailableException.class);
  assertThat(unconfigured.canFallBack(missing.reason())).isTrue();assertThat(unconfigured.structuredFinalAfterTool(true)).isFalse();
 }
 @Test void groqToolUseFailedIsAModelOutputErrorNotAConfigurationError(){
  respond(400,r->Map.of("error",Map.of("code","tool_use_failed","message","Tool choice is required, but model did not call a tool","type","invalid_request_error")));
  assertThatThrownBy(()->client().converse(List.of(text("user","Lúc nãy tôi hỏi gì?")),"2026-12-01",true,false,10000))
      .isInstanceOfSatisfying(AiUnavailableException.class,ex->assertThat(ex.reason()).isEqualTo(AiUnavailableException.Reason.INVALID_RESPONSE));
 }
 @Test void otherBadRequestsStillReportTheRequestFormat(){
  respond(400,r->Map.of("error",Map.of("code","invalid_request_error","message","bad field")));
  assertThatThrownBy(()->client().converse(List.of(text("user","Tìm sân")),"2026-12-01",true,false,10000))
      .isInstanceOfSatisfying(AiUnavailableException.class,ex->assertThat(ex.reason()).isEqualTo(AiUnavailableException.Reason.REQUEST));
 }
 @Test void legacyOptionalOwnerChatInterpretAlsoUsesSelectedProviderProtocol()throws Exception{
  respond(200,r->reply("tool_calls",Map.of("role","assistant","tool_calls",List.of(call("call_intent","assistant_tool","{\"action\":\"catalog\",\"sport\":\"Cầu lông\"}")))));
  assertThat(client().interpret(List.of(),"Mình muốn hỏi sân","2026-12-01").path("action").asText()).isEqualTo("catalog");assertThat(requests.getFirst().path("messages").isArray()).isTrue();
 }
}
