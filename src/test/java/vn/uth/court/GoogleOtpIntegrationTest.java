package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties={"app.demo.seed=false", "GOOGLE_CLIENT_ID=test-client", "GOOGLE_CLIENT_SECRET=test-secret",
    "spring.datasource.url=jdbc:h2:mem:google_otp;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class GoogleOtpIntegrationTest {
  static final String EMAIL="google-otp@example.test";
  @Autowired GoogleOidcUserService users;
  @Autowired RoleLoginSuccessHandler success;
  @Autowired AccountRepository accounts;
  @Autowired EmailOtpRepository codes;
  @Autowired EmailOtpService otp;
  @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
  @Autowired MockMvc mvc;
  @MockitoBean OtpMailer mail;
  final Map<String,String> delivered=new ConcurrentHashMap<>();

  @BeforeEach void setup(){
    codes.deleteAll();accounts.deleteAll();delivered.clear();
    jdbc.update("UPDATE otp_rate SET requests=0, window_start=?", java.sql.Timestamp.from(Instant.EPOCH));
    doAnswer(i->{delivered.put(i.getArgument(0),i.getArgument(2));return null;})
        .when(mail).send(anyString(),anyString(),anyString());
  }
  record Login(MockHttpSession session,MockHttpServletResponse response){}
  Login login(String email)throws Exception{
    var id=OidcIdToken.withTokenValue("test-token").subject("google-otp-sub")
        .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300))
        .claim("email",email).claim("email_verified",true).claim("name","Google OTP").build();
    // Run the same account mapping and success handler used after Spring validates OIDC.
    var principal=users.localPrincipal(new DefaultOidcUser(List.of(),id));
    var token=new OAuth2AuthenticationToken(principal,principal.getAuthorities(),"google");
    var request=new MockHttpServletRequest();request.setRemoteAddr("192.0.2.42");
    var response=new MockHttpServletResponse();success.onAuthenticationSuccess(request,response,token);
    var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(token);
    var session=(MockHttpSession)request.getSession();
    session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,context);
    return new Login(session,response);
  }
  void allowResend(){
    var code=codes.findAll().getFirst();code.sentAt=Instant.now().minusSeconds(61);codes.saveAndFlush(code);
  }
  void verifyEmail(Login login,String email)throws Exception{
    mvc.perform(post("/email/confirm").session(login.session()).with(csrf())
        .param("email",email).param("code",delivered.get(email)))
        .andExpect(redirectedUrl("/"));
  }

  @Test void firstGoogleLoginAutomaticallySendsOtpAndRequiresVerification()throws Exception{
    var login=login(EMAIL);
    assertThat(login.response().getRedirectedUrl()).isEqualTo("/email/verify");
    verify(mail).send(eq(EMAIL),eq("VERIFY"),anyString());
    var account=accounts.findByEmail(EMAIL).orElseThrow();
    assertThat(account.isEmailVerified()).isFalse();assertThat(account.getOtpVerifiedEmail()).isNull();
    mvc.perform(get("/email/verify").session(login.session()))
        .andExpect(status().isOk()).andExpect(model().attribute("email",EMAIL))
        .andExpect(model().attribute("emailLocked",true))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("readonly=\"readonly\"")));
    verifyEmail(login,EMAIL);
    account=accounts.findByEmail(EMAIL).orElseThrow();
    assertThat(account.getOtpVerifiedEmail()).isEqualTo(EMAIL);assertThat(account.requiresEmailOtp()).isFalse();
    mvc.perform(get("/account").session(login.session())).andExpect(status().isOk());
  }
  @Test void unverifiedSessionCanOnlyVerifyResendOrLogout()throws Exception{
    var login=login(EMAIL);
    for(String path:List.of("/account","/messages","/owner","/password/forgot","/"))
      mvc.perform(get(path).session(login.session())).andExpect(redirectedUrl("/email/verify"));
    mvc.perform(get("/api/messages/conversations").session(login.session())).andExpect(status().isForbidden());
    mvc.perform(post("/account/phone").session(login.session()).with(csrf()).param("phone","0901234567"))
        .andExpect(redirectedUrl("/email/verify"));
    assertThat(accounts.findByEmail(EMAIL).orElseThrow().getPhone()).isNull();
    for(String path:List.of("/email/send","/email/confirm"))
      mvc.perform(post(path).session(login.session()).param("email",EMAIL).param("code","invalid"))
          .andExpect(status().isForbidden());
    mvc.perform(post("/logout").session(login.session()).with(csrf())).andExpect(redirectedUrl("/?logout"));
    assertThat(login.session().isInvalid()).isTrue();
  }
  @Test void resendAndConfirmationIgnoreTamperedEmailAndCannotVerifyAnotherAccount()throws Exception{
    var login=login(EMAIL);
    String old=delivered.get(EMAIL);
    mvc.perform(post("/email/send").session(login.session()).with(csrf()).param("email","attacker@example.test"))
        .andExpect(redirectedUrl("/email/verify"));
    verify(mail,times(1)).send(anyString(),anyString(),anyString());
    allowResend();
    mvc.perform(post("/email/send").session(login.session()).with(csrf()).param("email","attacker@example.test"))
        .andExpect(redirectedUrl("/email/verify"));
    verify(mail,times(2)).send(eq(EMAIL),eq("VERIFY"),anyString());
    mvc.perform(post("/email/confirm").session(login.session()).with(csrf()).param("email",EMAIL).param("code",old))
        .andExpect(redirectedUrl("/email/verify")).andExpect(flash().attributeExists("error"));
    var other=new Account();other.setName("Other");other.setEmail("other@example.test");
    other.setRole("CUSTOMER");other.setPassword("unused");accounts.saveAndFlush(other);
    otp.send(other.getEmail(),"VERIFY","192.0.2.88");
    mvc.perform(post("/email/confirm").session(login.session()).with(csrf())
        .param("email",other.getEmail()).param("code",delivered.get(other.getEmail())))
        .andExpect(redirectedUrl("/email/verify")).andExpect(flash().attributeExists("error"));
    assertThat(accounts.findById(other.getId()).orElseThrow().isEmailVerified()).isFalse();
    mvc.perform(post("/email/confirm").session(login.session()).with(csrf())
        .param("email",other.getEmail()).param("code",delivered.get(EMAIL)))
        .andExpect(redirectedUrl("/"));
    assertThat(accounts.findByEmail(EMAIL).orElseThrow().getOtpVerifiedEmail()).isEqualTo(EMAIL);
    assertThat(accounts.findById(other.getId()).orElseThrow().isEmailVerified()).isFalse();
  }
  @Test void subsequentLoginDoesNotSendOrRequireOtpForTheSameEmail()throws Exception{
    var first=login(EMAIL);verifyEmail(first,EMAIL);
    doThrow(new IllegalArgumentException("SMTP unavailable")).when(mail).checkReady();
    var next=login(EMAIL);
    assertThat(next.response().getRedirectedUrl()).isEqualTo("/");
    verify(mail,times(1)).send(anyString(),anyString(),anyString());
    mvc.perform(get("/account").session(next.session())).andExpect(status().isOk());
  }
  @Test void changedGoogleEmailRequiresNewOtpAndRevokesPreviousSession()throws Exception{
    var first=login(EMAIL);String oldCode=delivered.get(EMAIL);verifyEmail(first,EMAIL);allowResend();
    String changed="changed-google@example.test";var next=login(changed);
    assertThat(next.response().getRedirectedUrl()).isEqualTo("/email/verify");
    verify(mail).send(eq(changed),eq("VERIFY"),anyString());
    assertThat(accounts.findByEmail(changed).orElseThrow().getOtpVerifiedEmail()).isNull();
    // Reuse of the released address must never let the old session become this account.
    var replacement=new Account();replacement.setName("Replacement");replacement.setEmail(EMAIL);
    replacement.setRole("CUSTOMER");replacement.setPassword("unused");accounts.saveAndFlush(replacement);
    mvc.perform(get("/account").session(first.session())).andExpect(redirectedUrl("/login?session_expired"));
    mvc.perform(post("/email/confirm").session(next.session()).with(csrf()).param("email",EMAIL).param("code",oldCode))
        .andExpect(redirectedUrl("/email/verify")).andExpect(flash().attributeExists("error"));
    verifyEmail(next,changed);
    assertThat(accounts.findByEmail(changed).orElseThrow().getOtpVerifiedEmail()).isEqualTo(changed);
  }
  @Test void oldGoogleVerifiedFlagDoesNotBypassOtp()throws Exception{
    var account=new Account();account.setName("Legacy Google");account.setEmail(EMAIL);
    account.setRole("CUSTOMER");account.setPassword("{google-only}legacy");account.setGoogleSub("google-otp-sub");
    account.setEmailVerified(true);accounts.saveAndFlush(account);
    var login=login(EMAIL);
    assertThat(login.response().getRedirectedUrl()).isEqualTo("/email/verify");
    verify(mail).send(eq(EMAIL),eq("VERIFY"),anyString());
    mvc.perform(get("/account").session(login.session())).andExpect(redirectedUrl("/email/verify"));
    verifyEmail(login,EMAIL);
  }
  @Test void deliveryFailureStillBlocksTheSessionAndOffersRetry()throws Exception{
    doThrow(new OtpDeliveryException()).when(mail).send(anyString(),anyString(),anyString());
    var login=login(EMAIL);
    assertThat(login.response().getRedirectedUrl()).isEqualTo("/email/verify");
    assertThat(codes.count()).isZero();
    mvc.perform(get("/email/verify").session(login.session())).andExpect(status().isOk())
        .andExpect(model().attributeExists("error"));
    mvc.perform(get("/account").session(login.session())).andExpect(redirectedUrl("/email/verify"));
  }
  @Test void fifthWrongAttemptBlocksTheGoogleCodeUntilResent()throws Exception{
    var login=login(EMAIL);
    for(int i=0;i<5;i++)mvc.perform(post("/email/confirm").session(login.session()).with(csrf()).param("code","invalid"))
        .andExpect(redirectedUrl("/email/verify")).andExpect(flash().attributeExists("error"));
    mvc.perform(post("/email/confirm").session(login.session()).with(csrf()).param("code",delivered.get(EMAIL)))
        .andExpect(redirectedUrl("/email/verify")).andExpect(flash().attributeExists("error"));
    allowResend();
    mvc.perform(post("/email/send").session(login.session()).with(csrf())).andExpect(redirectedUrl("/email/verify"));
    verifyEmail(login,EMAIL);
  }
}
