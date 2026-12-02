package vn.uth.court;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.*;

/** Wire protocol boundary. Internal message parts are never forwarded unchanged to another protocol. */
interface ChatProvider {
 String name();
 URI endpoint();
 default String modelName(){return endpoint()==null?"INVALID":endpoint().getPath().substring(endpoint().getPath().lastIndexOf('/')+1).replace(":generateContent","");}
 boolean keyConfigured();
 boolean modelConfigured();
 AiUnavailableException.Reason configurationReason();
 JsonNode encode(JsonNode plan,ObjectMapper json);
 HttpRequest request(String payload,Duration timeout);
 JsonNode decode(JsonNode response,ObjectMapper json);
 default AiUnavailableException.Reason failureReason(int status,JsonNode error){return null;}
 default String errorSummary(JsonNode error){return "Provider rejected request";}
 default boolean structuredFinalAfterTool(){return false;}

 static AiUnavailableException invalid(){return new AiUnavailableException(AiUnavailableException.Reason.INVALID_RESPONSE);}
 static boolean validKey(String key){return key!=null&&!key.isBlank()&&key.length()<=4096&&key.chars().allMatch(c->c>=33&&c<=126);}
}
