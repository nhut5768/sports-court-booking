package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

class GoogleOAuthConfigurationTest {
  private ApplicationContextRunner demo(Map<String,Object> environment) {
    return new ApplicationContextRunner()
        .withPropertyValues("spring.profiles.active=demo")
        .withInitializer(context->{
          // Model the JVM's real environment source; never read developer credentials.
          context.getEnvironment().getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
              new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,environment));
        })
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withUserConfiguration(GoogleOAuthConfig.class);
  }

  @Test void demoLoadsGlobalAliasesFromEnvironmentAndRegistersGoogle() {
    demo(Map.of("GOOGLE_CLIENT_ID","environment-test-client","GOOGLE_CLIENT_SECRET","environment-test-value"))
        .run(context->{
          assertThat(context).hasNotFailed().hasSingleBean(ClientRegistrationRepository.class);
          assertThat(context.getEnvironment().getActiveProfiles()).containsExactly("demo");
          assertThat(context.getEnvironment().getProperty("spring.flyway.enabled",Boolean.class)).isFalse();
          assertThat(context.getEnvironment().getProperty("app.oauth.google.client-id")).isEqualTo("environment-test-client");
          var repository=context.getBean(ClientRegistrationRepository.class);
          assertThat(GoogleOAuthConfig.googleEnabled(repository)).isTrue();
          var google=repository.findByRegistrationId("google");
          assertThat(google.getClientId()).isEqualTo("environment-test-client");
          assertThat(google.getScopes()).contains("openid","profile","email");
          assertThat(google.getRedirectUri()).isEqualTo("{baseUrl}/login/oauth2/code/{registrationId}");
          assertThat(repository.findByRegistrationId("other")).isNull();
        });
  }

  @Test void missingCredentialsAreOptionalInDemo() {
    demo(Map.of()).run(context->{
      assertThat(context).hasNotFailed();
      var repository=context.getBean(ClientRegistrationRepository.class);
      assertThat(GoogleOAuthConfig.googleEnabled(repository)).isFalse();
      assertThat(repository.findByRegistrationId("google")).isNull();
    });
  }

  @Test void partialAndWhitespaceCredentialsNeverCreateInvalidRegistrations() {
    for(var env:java.util.List.of(
        Map.<String,Object>of("GOOGLE_CLIENT_ID","environment-test-client"),
        Map.<String,Object>of("GOOGLE_CLIENT_SECRET","environment-test-value"),
        Map.<String,Object>of("GOOGLE_CLIENT_ID","   ","GOOGLE_CLIENT_SECRET","environment-test-value"))) {
      demo(env).run(context->{
        assertThat(context).hasNotFailed();
        assertThat(GoogleOAuthConfig.googleEnabled(context.getBean(ClientRegistrationRepository.class))).isFalse();
      });
    }
  }

  @Test void explicitApplicationPropertiesWorkWithoutRawEnvironmentNames() {
    demo(Map.of()).withPropertyValues("app.oauth.google.client-id=property-test-client",
        "app.oauth.google.client-secret=property-test-value").run(context->{
          assertThat(context).hasNotFailed();
          assertThat(GoogleOAuthConfig.googleEnabled(context.getBean(ClientRegistrationRepository.class))).isTrue();
        });
  }

  @Test void standardSpringOAuthPropertiesAreAlsoAccepted() {
    demo(Map.of()).withPropertyValues("spring.security.oauth2.client.registration.google.client-id=standard-test-client",
        "spring.security.oauth2.client.registration.google.client-secret=standard-test-value").run(context->{
          assertThat(context).hasNotFailed();
          var repository=context.getBean(ClientRegistrationRepository.class);
          assertThat(GoogleOAuthConfig.googleEnabled(repository)).isTrue();
          assertThat(repository.findByRegistrationId("google").getClientId()).isEqualTo("standard-test-client");
        });
  }

  @Test void anotherProviderDoesNotEnableTheGoogleButton() {
    assertThat(GoogleOAuthConfig.googleEnabled(id->null)).isFalse();
    assertThat(GoogleOAuthConfig.googleEnabled(null)).isFalse();
  }
  @Test void credentialsMustNotBeCombinedAcrossConfigurationGroups() {
    demo(Map.of()).withPropertyValues("app.oauth.google.client-id=client-from-app",
        "spring.security.oauth2.client.registration.google.client-secret=value-from-another-client")
        .run(context->{
          assertThat(context).hasNotFailed();
          assertThat(GoogleOAuthConfig.googleEnabled(context.getBean(ClientRegistrationRepository.class))).isFalse();
        });
  }
}
