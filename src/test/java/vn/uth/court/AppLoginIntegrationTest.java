package vn.uth.court;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {"app.demo.seed=false",
  "app.oauth.google.client-id=test-client", "app.oauth.google.client-secret=test-secret",
  "spring.datasource.url=jdbc:h2:mem:applogin;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo")
@AutoConfigureMockMvc
@Transactional
class AppLoginIntegrationTest {
 // Expected challenge computed independently: printf %s VERIFIER | openssl dgst -sha256 -binary | base64url.
 static final String VERIFIER = "dBjftJeZ4CVP-mJ92K9GTE6zh0cJV1wsqyY93bD3UJE";
 static final String CHALLENGE = "NXxmwsYJIvXvmQeItYW4RUIE11MGxf_sxa2LkuvsjWo";

 @Autowired MockMvc mvc;
 @Autowired GoogleOidcUserService users;
 @Autowired AccountRepository accounts;
 @Autowired AppLoginHandoff handoff;
 @Autowired RoleLoginSuccessHandler success;

 /** A clock the test can move forward. */
 static final class MovingClock extends Clock {
  Instant now = Instant.parse("2026-12-07T10:00:00Z");
  @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
  @Override public Clock withZone(ZoneId zone) { return this; }
  @Override public Instant instant() { return now; }
 }

 Account googleCustomer(String sub, boolean emailConfirmed) {
  var token = OidcIdToken.withTokenValue("test").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300))
      .subject(sub).claim("email", sub + "@test.vn").claim("email_verified", true).claim("name", "Khách app").build();
  users.localPrincipal(new DefaultOidcUser(List.of(), token));
  var account = accounts.findByGoogleSub(sub).orElseThrow();
  if (emailConfirmed) {
   account.setEmailVerified(true);
   account.setOtpVerifiedEmail(account.getEmail());
   accounts.saveAndFlush(account);
  }
  return account;
 }

 @Test void codesMatchTheVerifierAndWorkOnce() {
  assertThat(AppLoginHandoff.challengeOf(VERIFIER)).isEqualTo(CHALLENGE);
  var clock = new MovingClock();
  var tickets = new AppLoginHandoff(clock);

  String code = tickets.issue(7L, CHALLENGE);
  assertThat(tickets.consume(code, VERIFIER)).contains(7L);
  assertThat(tickets.consume(code, VERIFIER)).isEmpty();

  String wrong = tickets.issue(7L, CHALLENGE);
  assertThat(tickets.consume(wrong, "x".repeat(43))).isEmpty();
  assertThat(tickets.consume(wrong, VERIFIER)).as("a failed try burns the code").isEmpty();

  String late = tickets.issue(7L, CHALLENGE);
  clock.now = clock.now.plus(AppLoginHandoff.TTL).plus(Duration.ofSeconds(1));
  assertThat(tickets.consume(late, VERIFIER)).isEmpty();

  assertThat(tickets.consume(null, VERIFIER)).isEmpty();
  assertThat(tickets.consume(tickets.issue(7L, CHALLENGE), null)).isEmpty();
  assertThat(tickets.consume("not a code", VERIFIER)).isEmpty();
  assertThatThrownBy(() -> tickets.issue(7L, "short")).isInstanceOf(IllegalArgumentException.class);
 }

 @Test void startRemembersTheChallengeAndGoesToGoogle() throws Exception {
  mvc.perform(get("/app/login/google")).andExpect(status().isBadRequest());
  mvc.perform(get("/app/login/google").param("challenge", "bad")).andExpect(status().isBadRequest());
  var session = new MockHttpSession();
  mvc.perform(get("/app/login/google").param("challenge", CHALLENGE).session(session))
      .andExpect(redirectedUrl("/oauth2/authorization/google"));
  assertThat(session.getAttribute(AppLoginHandoff.CHALLENGE)).isEqualTo(CHALLENGE);
 }

 @Test void googleSuccessInTheBrowserHandsACodeToTheAppAndSignsTheBrowserOut() throws Exception {
  var account = googleCustomer("app-handoff", true);
  var request = new MockHttpServletRequest("GET", "/login/oauth2/code/google");
  var session = new MockHttpSession();
  session.setAttribute(AppLoginHandoff.CHALLENGE, CHALLENGE);
  request.setSession(session);
  var response = new MockHttpServletResponse();

  success.onAuthenticationSuccess(request, response, googleToken(account));

  assertThat(session.isInvalid()).isTrue();
  assertThat(response.getRedirectedUrl()).startsWith("/app/login/done?code=");
  String code = response.getRedirectedUrl().substring("/app/login/done?code=".length());
  assertThat(handoff.consume(code, VERIFIER)).contains(account.getId());
 }

 @Test void googleSuccessWithoutTheAppKeepsTheNormalWebLogin() throws Exception {
  var account = googleCustomer("web-only", true);
  var request = new MockHttpServletRequest("GET", "/login/oauth2/code/google");
  var response = new MockHttpServletResponse();
  success.onAuthenticationSuccess(request, response, googleToken(account));
  assertThat(response.getRedirectedUrl()).isEqualTo("/");
  assertThat(request.getSession(false).getAttribute(AccountSessionFilter.ACCOUNT_ID)).isEqualTo(account.getId());
 }

 @Test void theAppTradesTheCodeForItsOwnSession() throws Exception {
  var account = googleCustomer("app-exchange", true);
  String code = handoff.issue(account.getId(), CHALLENGE);

  var result = mvc.perform(get("/app/login/exchange").param("code", code).param("verifier", VERIFIER)
          .header(AppLoginHandoff.HEADER, AppLoginHandoff.HEADER_VALUE))
      .andExpect(redirectedUrl("/"))
      .andReturn();
  var session = (MockHttpSession) result.getRequest().getSession(false);
  var context = (SecurityContext) session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
  assertThat(context.getAuthentication().getName()).isEqualTo(account.getEmail());
  assertThat(session.getAttribute(AccountSessionFilter.ACCOUNT_ID)).isEqualTo(account.getId());

  mvc.perform(get("/bookings").session(session)).andExpect(status().isOk());

  mvc.perform(get("/app/login/exchange").param("code", code).param("verifier", VERIFIER)
          .header(AppLoginHandoff.HEADER, AppLoginHandoff.HEADER_VALUE))
      .andExpect(redirectedUrl("/login?google_error=app"));
 }

 @Test void anUnconfirmedGoogleEmailStillGoesThroughTheEmailCode() throws Exception {
  var account = googleCustomer("app-otp", false);
  String code = handoff.issue(account.getId(), CHALLENGE);
  mvc.perform(get("/app/login/exchange").param("code", code).param("verifier", VERIFIER)
          .header(AppLoginHandoff.HEADER, AppLoginHandoff.HEADER_VALUE))
      .andExpect(redirectedUrl("/email/verify"));
 }

 @Test void exchangeRefusesOtherPagesLockedAccountsAndWrongVerifiers() throws Exception {
  var account = googleCustomer("app-refused", true);
  String code = handoff.issue(account.getId(), CHALLENGE);
  mvc.perform(get("/app/login/exchange").param("code", code).param("verifier", VERIFIER))
      .andExpect(status().isBadRequest());

  mvc.perform(get("/app/login/exchange").param("code", code).param("verifier", "y".repeat(43))
          .header(AppLoginHandoff.HEADER, AppLoginHandoff.HEADER_VALUE))
      .andExpect(redirectedUrl("/login?google_error=app"));

  account.setLocked(true);
  accounts.saveAndFlush(account);
  String locked = handoff.issue(account.getId(), CHALLENGE);
  mvc.perform(get("/app/login/exchange").param("code", locked).param("verifier", VERIFIER)
          .header(AppLoginHandoff.HEADER, AppLoginHandoff.HEADER_VALUE))
      .andExpect(redirectedUrl("/login?google_error=app"));
 }

 @Test void donePageLinksBackToTheApp() throws Exception {
  String code = handoff.issue(1L, CHALLENGE);
  mvc.perform(get("/app/login/done").param("code", code))
      .andExpect(status().isOk())
      .andExpect(content().string(containsString(
          "intent://login?code=" + code + "#Intent;scheme=sannha;package=vn.uth.sannha_app;end")))
      .andExpect(content().string(containsString("Mở app Sân Nhà")));
  mvc.perform(get("/app/login/done").param("code", "<script>"))
      .andExpect(status().isOk())
      .andExpect(content().string(not(containsString("intent://"))))
      .andExpect(content().string(containsString("Liên kết không hợp lệ")));
 }

 OAuth2AuthenticationToken googleToken(Account account) {
  var token = OidcIdToken.withTokenValue("test").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300))
      .subject(account.getGoogleSub()).claim("email", account.getEmail()).claim("email_verified", true).build();
  var principal = new AccountOidcPrincipal(account, new DefaultOidcUser(List.of(), token));
  return new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "google");
 }
}
