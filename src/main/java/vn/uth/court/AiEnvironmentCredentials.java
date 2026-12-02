package vn.uth.court;

import org.springframework.stereotype.Component;

/** Only environment variables supply production credentials. Never bind keys from properties/files. */
@Component
public class AiEnvironmentCredentials {
 public String key(String provider){
  if("openai-compatible".equals(provider))return System.getenv("CHAT_API_KEY");
  if("gemini".equals(provider))return System.getenv("GEMINI_API_KEY");
  return null;
 }
}
