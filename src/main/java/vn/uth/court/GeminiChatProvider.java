package vn.uth.court;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Existing Gemini generateContent protocol, including thought signatures, stays intact. */
final class GeminiChatProvider implements ChatProvider {
 private final String key;private final URI endpoint;private final boolean modelConfigured;
 GeminiChatProvider(String key,String model,URI endpoint){this.key=key==null?"":key.strip();this.modelConfigured=model!=null&&!model.isBlank();this.endpoint=endpoint;}
 public String name(){return "gemini";}
 public URI endpoint(){return endpoint;}
 public boolean keyConfigured(){return !key.isBlank();}
 public boolean modelConfigured(){return modelConfigured;}
 public AiUnavailableException.Reason configurationReason(){
  if(key.isBlank())return AiUnavailableException.Reason.MISSING_KEY;
  if(!ChatProvider.validKey(key))return AiUnavailableException.Reason.INVALID_KEY;
  if(!modelConfigured)return AiUnavailableException.Reason.MISSING_MODEL;
  return endpoint==null?AiUnavailableException.Reason.INVALID_MODEL:null;
 }
 public JsonNode encode(JsonNode plan,ObjectMapper json){return plan;}
 public HttpRequest request(String payload,Duration timeout){return HttpRequest.newBuilder(endpoint).timeout(timeout).header("x-goog-api-key",key).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(payload,StandardCharsets.UTF_8)).build();}
 public JsonNode decode(JsonNode response,ObjectMapper json){if(response==null||!response.isObject())throw ChatProvider.invalid();return response;}
}
