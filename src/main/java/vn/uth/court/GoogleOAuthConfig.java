package vn.uth.court;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.util.StringUtils;
import java.util.Iterator;
import java.util.List;

@Configuration
public class GoogleOAuthConfig {
  private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(GoogleOAuthConfig.class);

  private static final class Credentials {
    final String clientId,clientSecret,source;
    Credentials(String id,String secret,String source){
      this.clientId=id.trim();this.clientSecret=secret.trim();this.source=source;
    }
  }

  private static Credentials credentials(Environment env) {
    for(String prefix:List.of("app.oauth.google.","spring.security.oauth2.client.registration.google.")) {
      String id=env.getProperty(prefix+"client-id","");
      String secret=env.getProperty(prefix+"client-secret","");
      if(StringUtils.hasText(id)||StringUtils.hasText(secret))
        return new Credentials(id,secret,prefix.startsWith("app.")?"app_properties":"spring_oauth_properties");
    }
    return new Credentials(env.getProperty("GOOGLE_CLIENT_ID",""),
        env.getProperty("GOOGLE_CLIENT_SECRET",""),"legacy_environment");
  }

  static boolean googleEnabled(ClientRegistrationRepository registrations) {
    return registrations!=null && registrations.findByRegistrationId("google")!=null;
  }

  @Bean
  ClientRegistrationRepository googleClients(Environment env) {
    // Resolve after ConfigData/profile loading, using one source for security and the UI.
    Credentials credentials=credentials(env);
    String clientId=credentials.clientId;
    String clientSecret=credentials.clientSecret;
    boolean enabled=StringUtils.hasText(clientId)&&StringUtils.hasText(clientSecret);
    log.info("Google OAuth enabled={} (client ID present={}, client secret present={}) source={}",
        enabled,StringUtils.hasText(clientId),StringUtils.hasText(clientSecret),credentials.source);
    ClientRegistration google=enabled
        ? CommonOAuth2Provider.GOOGLE.getBuilder("google")
            .clientId(clientId)
            .clientSecret(clientSecret)
            .scope("openid", "profile", "email")
            .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
            .build() : null;
    return new OptionalGoogleRegistrations(google);
  }

  // An explicitly empty repository keeps missing/partial credentials optional without
  // relying on configuration-class condition ordering or registering an invalid client.
  private static final class OptionalGoogleRegistrations
      implements ClientRegistrationRepository,Iterable<ClientRegistration> {
    private final ClientRegistration google;
    private OptionalGoogleRegistrations(ClientRegistration google){this.google=google;}
    @Override public ClientRegistration findByRegistrationId(String id){
      return "google".equals(id)?google:null;
    }
    @Override public Iterator<ClientRegistration> iterator(){
      return (google==null?List.<ClientRegistration>of():List.of(google)).iterator();
    }
  }
}
