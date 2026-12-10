package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;

class AiIntentClientTest {
  final ObjectMapper json=new ObjectMapper();
  HttpServer server;
  URI endpoint;
  @BeforeEach void start() throws Exception {
    server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    endpoint=URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/v1beta/models/gemini-3.5-flash-lite:generateContent");
  }
  @AfterEach void stop() { server.stop(0); }
  @Test void realHttpRequestUsesGeminiSchemaAndHeader() throws Exception {
    AtomicReference<JsonNode> request=new AtomicReference<>();
    server.createContext("/v1beta/models/gemini-3.5-flash-lite:generateContent",exchange->{
      assertThat(exchange.getRequestHeaders().getFirst("x-goog-api-key")).isEqualTo("test-key");
      assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isNull();
      assertThat(exchange.getRequestURI().getQuery()).isNull();
      request.set(json.readTree(exchange.getRequestBody()));
      var intent=Map.of("action","search","sport","Cầu lông","area","Thủ Đức","date","2026-11-03","hour",19,"minPrice",0,"maxPrice",200000);
      var content=Map.of("role","model","parts",List.of(Map.of("functionCall",Map.of("name","assistant_tool","args",intent))));
      byte[] response=json.writeValueAsBytes(Map.of("candidates",List.of(Map.of("finishReason","STOP","content",content))));
      exchange.sendResponseHeaders(200,response.length);exchange.getResponseBody().write(response);exchange.close();
    });server.start();
    var client=new AiIntentClient(json,"test-key","gemini-3.5-flash-lite",endpoint);
    var result=client.interpret(List.of(new AiIntentClient.Turn("assistant","Bạn muốn tìm sân ở đâu?")),"Thủ Đức ngày mai 19h","2026-11-02");
    assertThat(result.path("hour").asInt()).isEqualTo(19);
    assertThat(request.get().at("/tools/0/functionDeclarations/0/parametersJsonSchema/type").asText()).isEqualTo("object");
    assertThat(request.get().at("/toolConfig/functionCallingConfig/mode").asText()).isEqualTo("ANY");
    assertThat(request.get().path("contents").size()).isEqualTo(2);
    assertThat(request.get().at("/contents/0/role").asText()).isEqualTo("model");
    assertThat(request.get().at("/contents/1/role").asText()).isEqualTo("user");
    assertThat(request.get().at("/generationConfig/maxOutputTokens").asInt()).isEqualTo(2048);
    assertThat(request.get().has("model")).isFalse();
    assertThat(request.get().has("input")).isFalse();
    assertThat(request.get().has("store")).isFalse();
    assertThat(request.get().toString()).doesNotContain("test-key");
  }
  @Test void upstreamFailureNeverLeaksResponseBody() {
    server.createContext("/v1beta/models/gemini-3.5-flash-lite:generateContent",exchange->{byte[] b="secret-provider-error".getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(429,b.length);exchange.getResponseBody().write(b);exchange.close();});server.start();
    assertThatThrownBy(()->new AiIntentClient(json,"test-key","gemini-3.5-flash-lite",endpoint).interpret(List.of(),"hello","2026-11-02"))
        .isInstanceOf(AiUnavailableException.class).hasMessageNotContaining("secret-provider-error").hasMessageNotContaining("test-key");
  }
  @Test void multipleOrUnknownToolCallsAreRejected() throws Exception {
    server.createContext(endpoint.getPath(),exchange->{
      var call=Map.of("functionCall",Map.of("name","confirm_payment","args",Map.of()));
      byte[] body=json.writeValueAsBytes(Map.of("candidates",List.of(Map.of("finishReason","STOP","content",Map.of("parts",List.of(call,call))))));
      exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
    });server.start();
    assertThatThrownBy(()->new AiIntentClient(json,"test-key","gemini-test",endpoint).interpret(List.of(),"xem lịch","2026-11-30")).isInstanceOf(AiUnavailableException.class);
  }
  @Test void malformedOrRefusedOutputFailsClosed() {
    server.createContext("/v1beta/models/gemini-3.5-flash-lite:generateContent",exchange->{byte[] b="{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}".getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(200,b.length);exchange.getResponseBody().write(b);exchange.close();});server.start();
    assertThatThrownBy(()->new AiIntentClient(json,"test-key","gemini-3.5-flash-lite",endpoint).interpret(List.of(),"hello","2026-11-02")).isInstanceOf(AiUnavailableException.class);
  }
  @Test void conversationUsesNativeFunctionsAndPreservesThoughtSignature()throws Exception{
    var captured=new AtomicReference<JsonNode>();
    server.createContext(endpoint.getPath(),exchange->{captured.set(json.readTree(exchange.getRequestBody()));var call=Map.of("name","assistant_tool","args",Map.of("action","catalog","sport","Cầu lông"));byte[] bytes=json.writeValueAsBytes(Map.of("candidates",List.of(Map.of("finishReason","STOP","content",Map.of("role","model","parts",List.of(Map.of("functionCall",call,"thoughtSignature","opaque-signature")))))));exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});server.start();
    var result=new AiIntentClient(json,"test-key","gemini-test",endpoint).converse(List.of(json.valueToTree(Map.of("role","user","parts",List.of(Map.of("text","Mình muốn tìm hiểu sân"))))),"2026-11-30",true,false,10000);
    assertThat(result.calls()).hasSize(1);assertThat(result.content().toString()).contains("opaque-signature");assertThat(captured.get().at("/toolConfig/functionCallingConfig/mode").asText()).isEqualTo("ANY");assertThat(captured.get().at("/tools/0/functionDeclarations").size()).isEqualTo(3);
    assertThat(captured.get().toString()).doesNotContain("test-key","execute_sql");
    var system=captured.get().at("/systemInstruction/parts/0/text").asText();
    assertThat(system).contains("Thời gian tại Việt Nam: 2026-11-30","Thủ Đức","Gò Vấp","theo bảng ngày ở trên","Kiến thức chung về các môn thể thao","đăng nhập Google");
  }
  @Test void productionEndpointOnlyTargetsGemini() {
    assertThat(AiIntentClient.geminiEndpoint("gemini-3.5-flash-lite").toString())
        .isEqualTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent");
    assertThatThrownBy(()->AiIntentClient.geminiEndpoint("../openai")).isInstanceOf(IllegalArgumentException.class);
    assertThat(new AiIntentClient(json,"","gemini-3.5-flash-lite").available()).isFalse();
  }
  @Test void nativeFinalAnswerIsParsedWithEvidenceAndCannotSkipInitialTool()throws Exception{
    server.createContext(endpoint.getPath(),exchange->{
      exchange.getRequestBody().readAllBytes();
      var args=Map.of("answer","Có hai sân trong dữ liệu vừa tra.","evidenceIds",List.of("data1"));
      var call=Map.of("name","respond_customer","args",args);
      var content=Map.of("role","model","parts",List.of(Map.of("functionCall",call)));
      byte[] bytes=json.writeValueAsBytes(Map.of("candidates",List.of(Map.of("finishReason","STOP","content",content))));
      exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
    });server.start();
    var client=new AiIntentClient(json,"test-key","gemini-test",endpoint);
    var result=client.converse(List.of(json.valueToTree(Map.of("role","user","parts",List.of(Map.of("text","data1"))))),"2026-12-01",false,false,10000);
    assertThat(result.calls()).isEmpty();assertThat(result.evidenceIds()).containsExactly("data1");assertThat(result.answer()).contains("hai sân");
    assertThatThrownBy(()->client.converse(List.of(),"2026-12-01",true,false,10000)).isInstanceOf(AiUnavailableException.class);
  }
  @Test @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
  void diagnosticsDistinguishHttpParseAndTokenFailuresWithoutLoggingPayload(org.springframework.boot.test.system.CapturedOutput output)throws Exception{
    var status=new java.util.concurrent.atomic.AtomicInteger(400);
    var body=new AtomicReference<>("{\"error\":{\"status\":\"INVALID_ARGUMENT\",\"message\":\"private-provider-body test-key\"}}");
    server.createContext(endpoint.getPath(),exchange->{exchange.getRequestBody().readAllBytes();byte[] bytes=body.get().getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(status.get(),bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});server.start();
    var client=new AiIntentClient(json,"test-key","gemini-test",endpoint);
    assertThatThrownBy(()->client.converse(List.of(),"2026-12-01",true,false,10000)).isInstanceOf(AiUnavailableException.class);
    var http=client.diagnostics().getLast();assertThat(http.httpStatus()).isEqualTo(400);assertThat(http.providerCode()).isEqualTo("INVALID_ARGUMENT");assertThat(http.stage()).isEqualTo("HTTP_RESPONSE");
    status.set(200);body.set("{not-json");
    assertThatThrownBy(()->client.converse(List.of(),"2026-12-01",true,false,10000)).isInstanceOf(AiUnavailableException.class);
    assertThat(client.diagnostics().getLast().stage()).isEqualTo("RESPONSE_JSON");
    body.set("{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\"}],\"usageMetadata\":{\"thoughtsTokenCount\":2048,\"totalTokenCount\":3000}}");
    assertThatThrownBy(()->client.converse(List.of(),"2026-12-01",true,false,10000)).isInstanceOf(AiUnavailableException.class);
    var limited=client.diagnostics().getLast();assertThat(limited.finishReason()).isEqualTo("MAX_TOKENS");assertThat(limited.thoughtTokens()).isEqualTo(2048);assertThat(limited.result()).isEqualTo("INCOMPLETE");
    assertThat(output.getAll()).doesNotContain("test-key","private-provider-body");
  }
  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({"GenerateRequestsPerMinutePerProjectPerModel-FreeTier,MINUTE","GenerateRequestsPerDayPerProjectPerModel-FreeTier,DAY","UnspecifiedQuota,UNSPECIFIED"})
  void quotaScopeAndRetryDelayComeOnlyFromStructuredProviderDetails(String quotaId,String expected)throws Exception{
    server.createContext(endpoint.getPath(),exchange->{
      exchange.getRequestBody().readAllBytes();
      var quota=Map.of("@type","type.googleapis.com/google.rpc.QuotaFailure","violations",List.of(Map.of("quotaId",quotaId,"quotaDimensions",Map.of("project","private-project"))));
      var retry=Map.of("@type","type.googleapis.com/google.rpc.RetryInfo","retryDelay","73.2s");
      byte[] bytes=json.writeValueAsBytes(Map.of("error",Map.of("status","RESOURCE_EXHAUSTED","message","private-provider-error","details",List.of(quota,retry))));
      exchange.sendResponseHeaders(429,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
    });server.start();var client=new AiIntentClient(json,"test-key","gemini-test",endpoint);
    var error=catchThrowableOfType(()->client.converse(List.of(),"2026-12-01",true,false,10000),AiUnavailableException.class);
    assertThat(error.providerLimit().scope()).isEqualTo(expected);assertThat(error.providerLimit().retryAfterSeconds()).isEqualTo(74);
    assertThat(client.diagnostics().getLast().quotaScope()).isEqualTo(expected);assertThat(client.diagnostics().getLast().retryAfterSeconds()).isEqualTo(74);
    assertThat(client.diagnostics().toString()).doesNotContain("private-project","private-provider-error","test-key");
  }
  @Test void secretInputIsBlockedBeforeAnyProviderRequest(){
    var calls=new java.util.concurrent.atomic.AtomicInteger();
    server.createContext("/v1beta/models/gemini-3.5-flash-lite:generateContent",exchange->{calls.incrementAndGet();exchange.sendResponseHeaders(500,-1);exchange.close();});server.start();
    var client=new AiIntentClient(json,"test-key","gemini-3.5-flash-lite",endpoint);
    assertThatThrownBy(()->client.interpret(List.of(),"OTP 123456, mật khẩu private-fixture","2026-11-23")).isInstanceOf(AiUnavailableException.class);
    assertThat(calls.get()).isZero();
  }
  @Test void missingKeyDoesNotCallNetwork() {
    var client=new AiIntentClient(json,"","gemini-3.5-flash-lite",endpoint);
    assertThat(client.available()).isFalse();
    assertThatThrownBy(()->client.interpret(List.of(),"hello","2026-11-02")).isInstanceOf(AiUnavailableException.class);
  }
  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.NullAndEmptySource
  @org.junit.jupiter.params.provider.ValueSource(strings = {" ", "../model", "models/gemini-3.5-flash-lite",
      "\"gemini-3.5-flash-lite\"", "GEMINI_MODEL=gemini-3.5-flash-lite", "https://example.org/model"})
  void invalidModelDisablesAiInsteadOfThrowingInConstructor(String model) {
    var client = new AiIntentClient(json, "config-test-key", model);
    assertThat(client.available()).isFalse();
    assertThatThrownBy(() -> client.interpret(List.of(), "hello", "2026-11-02"))
        .isInstanceOf(AiUnavailableException.class).hasMessageNotContaining("config-test-key");
  }
  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.NullAndEmptySource
  @org.junit.jupiter.params.provider.ValueSource(strings = {" ", "bad\nheader", "bad key", "bad\u007fkey"})
  void missingOrMalformedKeyDisablesAiWithoutCreatingANetworkClient(String key) {
    var client = new AiIntentClient(json, key, "gemini-3.5-flash-lite");
    assertThat(client.available()).isFalse();
    assertThatThrownBy(() -> client.interpret(List.of(), "hello", "2026-11-02"))
        .isInstanceOf(AiUnavailableException.class);
  }
  @Test void surroundingWhitespaceInEnvironmentValuesIsTrimmed() {
    assertThat(new AiIntentClient(json, " config-test-key ", " gemini-3.5-flash-lite ").available()).isTrue();
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({"429,QUOTA", "400,REQUEST", "401,AUTHENTICATION", "403,PERMISSION", "404,MODEL", "500,UPSTREAM", "503,UPSTREAM", "504,TIMEOUT"})
  void reportsProviderFailureWithoutLeakingSecrets(int status, AiUnavailableException.Reason reason) {
    server.createContext(endpoint.getPath(),exchange->{
      byte[] body="upstream-private-test-key".getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(status,body.length);exchange.getResponseBody().write(body);exchange.close();
    });server.start();
    assertThatThrownBy(()->new AiIntentClient(json,"test-key","gemini-test",endpoint).interpret(List.of(),"hello","2026-11-02"))
        .isInstanceOfSatisfying(AiUnavailableException.class,ex->{
          assertThat(ex.reason()).isEqualTo(reason);
          assertThat(ex.getMessage()).doesNotContain("test-key","upstream-private");
        });
  }
  @Test void truncatedOutputIsNotMisreportedAsConnectionFailure() {
    server.createContext(endpoint.getPath(),exchange->{
      byte[] body="{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\"}]}".getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
    });server.start();
    assertThatThrownBy(()->new AiIntentClient(json,"test-key","gemini-test",endpoint).interpret(List.of(),"hello","2026-11-02"))
        .isInstanceOfSatisfying(AiUnavailableException.class,ex->assertThat(ex.reason()).isEqualTo(AiUnavailableException.Reason.INCOMPLETE));
  }
  @Test void statusIdentifiesMissingSettingsWithoutNetworkOrSecretValues() throws Exception {
    var missingKey=new AiIntentClient(json,"","gemini-test");
    assertThat(missingKey.status().configurationCode()).isEqualTo("MISSING_KEY");
    assertThat(missingKey.status().keyConfigured()).isFalse();
    var missingModel=new AiIntentClient(json,"private-fixture-key","");
    assertThat(missingModel.status().configurationCode()).isEqualTo("MISSING_MODEL");
    assertThat(missingModel.status().keyConfigured()).isTrue();
    assertThat(missingModel.status().modelConfigured()).isFalse();
    assertThat(missingModel.status().lastCallCode()).isEqualTo("NOT_CHECKED");
    assertThat(json.writeValueAsString(missingModel.status())).doesNotContain("private-fixture-key");
    assertThat(new AiIntentClient(json,"key with spaces","gemini-test").status().configurationCode()).isEqualTo("INVALID_KEY");
    assertThat(new AiIntentClient(json,"private-fixture-key","models/wrong").status().configurationCode()).isEqualTo("INVALID_MODEL");
  }
  @Test @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
  void invalidApiKeyInside400ErrorIsNotMisreportedAsModelOrRequestFailure(
      org.springframework.boot.test.system.CapturedOutput output) throws Exception {
    server.createContext(endpoint.getPath(),exchange->{
      byte[] body=json.writeValueAsBytes(Map.of("error",Map.of("message","private-fixture-key", "status","INVALID_ARGUMENT",
          "details",List.of(Map.of("reason","API_KEY_INVALID","metadata",Map.of("key","private-fixture-key"))))));
      exchange.sendResponseHeaders(400,body.length);exchange.getResponseBody().write(body);exchange.close();
    });server.start();
    var client=new AiIntentClient(json,"private-fixture-key","gemini-test",endpoint);
    assertThatThrownBy(()->client.interpret(List.of(),"hello","2026-11-13"))
        .isInstanceOfSatisfying(AiUnavailableException.class,ex->{
          assertThat(ex.reason()).isEqualTo(AiUnavailableException.Reason.AUTHENTICATION);
          assertThat(ex.getMessage()).doesNotContain("private-fixture-key");
        });
    assertThat(client.status().lastCallCode()).isEqualTo("AUTHENTICATION");
    assertThat(json.writeValueAsString(client.status())).doesNotContain("private-fixture-key");
    assertThat(output.getOut()).contains("code=AUTHENTICATION").doesNotContain("private-fixture-key");
  }
  @Test void statusOnlyChecksConfigurationUntilAnActualCallSucceeds() {
    server.createContext(endpoint.getPath(),exchange->{
      byte[] body="{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":\"{\\\"action\\\":\\\"other\\\"}\"}]}}]}".getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
    });server.start();
    var client=new AiIntentClient(json,"test-key","gemini-test",endpoint);
    assertThat(client.status().available()).isTrue();
    assertThat(client.status().lastCallCode()).isEqualTo("NOT_CHECKED");
    client.interpret(List.of(),"hello","2026-11-13");
    assertThat(client.status().lastCallCode()).isEqualTo("OK");
  }
  @Test void refusedConnectionIsNotMisreportedAsInvalidKeyOrModel() {
    server.start();server.stop(0);
    var client=new AiIntentClient(json,"test-key","gemini-test",endpoint);
    assertThatThrownBy(()->client.interpret(List.of(),"hello","2026-11-13"))
        .isInstanceOfSatisfying(AiUnavailableException.class,
            ex->assertThat(ex.reason()).isEqualTo(AiUnavailableException.Reason.CONNECTION));
    assertThat(client.status().lastCallCode()).isEqualTo("CONNECTION");
  }
  @Test void emptySuccessfulResponseIsAnInvalidResponseInsteadOfBackendFailure() {
    server.createContext(endpoint.getPath(),exchange->{exchange.sendResponseHeaders(200,0);exchange.close();});server.start();
    var client=new AiIntentClient(json,"test-key","gemini-test",endpoint);
    assertThatThrownBy(()->client.interpret(List.of(),"hello","2026-11-13"))
        .isInstanceOfSatisfying(AiUnavailableException.class,
            ex->assertThat(ex.reason()).isEqualTo(AiUnavailableException.Reason.INVALID_RESPONSE));
  }

}
