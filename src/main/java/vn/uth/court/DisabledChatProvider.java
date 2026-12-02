package vn.uth.court;
import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Duration;
/** Invalid optional configuration disables AI without preventing the website from booting. */
final class DisabledChatProvider implements ChatProvider {
 public String name(){return "unsupported";}public URI endpoint(){return null;}
 public boolean keyConfigured(){return false;}public boolean modelConfigured(){return false;}
 public AiUnavailableException.Reason configurationReason(){return AiUnavailableException.Reason.CONFIGURATION;}
 public JsonNode encode(JsonNode p,ObjectMapper j){throw new AiUnavailableException(configurationReason());}
 public JsonNode decode(JsonNode p,ObjectMapper j){throw new AiUnavailableException(configurationReason());}
 public HttpRequest request(String p,Duration d){throw new AiUnavailableException(configurationReason());}
}
