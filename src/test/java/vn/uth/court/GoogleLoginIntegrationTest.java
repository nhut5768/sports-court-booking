package vn.uth.court;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.*;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;

@SpringBootTest(properties={"app.demo.seed=false","spring.datasource.url=jdbc:h2:mem:googlelogin;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE","app.oauth.google.client-id=test-client","app.oauth.google.client-secret=test-secret"})
@ActiveProfiles("demo")
@AutoConfigureMockMvc
@Transactional
class GoogleLoginIntegrationTest {
  @Autowired GoogleOidcUserService users;
  @Autowired AccountRepository accounts;
  @Autowired MockMvc mvc;
  OidcUser identity(String sub, String email, boolean verified) {
    return new DefaultOidcUser(List.of(), OidcIdToken.withTokenValue("test")
        .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).subject(sub)
        .claim("email",email).claim("email_verified",verified).claim("name","Customer").build());
  }
  @Test void createsCustomerAndReusesSubject() {
    var p=users.localPrincipal(identity("sub1","google@test.vn",true));
    var a=accounts.findByGoogleSub("sub1").orElseThrow();
    assertThat(a.getRole()).isEqualTo("CUSTOMER");
    assertThat(a.getPhone()).isNull();
    assertThat(a.getMustChangePassword()).isFalse();
    assertThat(a.isEmailVerified()).isFalse();
    assertThat(a.requiresEmailOtp()).isTrue();
    assertThat(p.getName()).isEqualTo(a.getEmail());
    assertThat(p.getAuthorities()).extracting("authority").containsExactly("ROLE_CUSTOMER");
    assertThat(users.localPrincipal(identity("sub1","changed@test.vn",true)).getName())
        .isEqualTo("changed@test.vn");
    assertThat(accounts.findByGoogleSub("sub1").orElseThrow().getId()).isEqualTo(a.getId());
  }
  @Test void refusesLockedOrPrivilegedGoogleAccount() {
    users.localPrincipal(identity("restricted","restricted@test.vn",true));
    var a=accounts.findByGoogleSub("restricted").orElseThrow();
    a.setLocked(true);accounts.saveAndFlush(a);
    assertThatThrownBy(()->users.localPrincipal(identity("restricted",a.getEmail(),true)))
        .isInstanceOf(OAuth2AuthenticationException.class);
    a.setLocked(false);a.setRole("OWNER");accounts.saveAndFlush(a);
    assertThatThrownBy(()->users.localPrincipal(identity("restricted",a.getEmail(),true)))
        .isInstanceOf(OAuth2AuthenticationException.class);
  }
  @Test void googleCustomerCanAccessMessaging() throws Exception {
    var principal=users.localPrincipal(identity("chat-google","chat-google@test.vn",true));
    mvc.perform(get("/api/messages/conversations").with(
        org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(
          new org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken(principal,principal.getAuthorities(),"google"))))
        .andExpect(status().isForbidden());
    var account=accounts.findByGoogleSub("chat-google").orElseThrow();
    account.setEmailVerified(true);account.setOtpVerifiedEmail(account.getEmail());accounts.saveAndFlush(account);
    mvc.perform(get("/api/messages/conversations").with(
        org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(
          new org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken(principal,principal.getAuthorities(),"google"))))
        .andExpect(status().isOk());
  }
  @Test void localCallbackUsesPort8082() throws Exception {
    mvc.perform(get("http://localhost:8082/oauth2/authorization/google"))
        .andExpect(status().is3xxRedirection())
        .andExpect(header().string("Location",org.hamcrest.Matchers.containsString(
          "redirect_uri=http://localhost:8082/login/oauth2/code/google")));
  }
  @Test void refusesExistingOwnerEmail() {
    Account a=new Account(); a.setName("Owner"); a.setEmail("existing@test.vn");
    a.setPassword("unused"); a.setRole("OWNER"); accounts.saveAndFlush(a);
    assertThatThrownBy(()->users.localPrincipal(identity("attack","EXISTING@test.vn",true)))
        .isInstanceOf(OAuth2AuthenticationException.class);
    assertThat(a.getGoogleSub()).isNull();
    assertThat(accounts.findByGoogleSub("attack")).isEmpty();
  }
  @Test void refusesUnverifiedEmail() {
    assertThatThrownBy(()->users.localPrincipal(identity("bad","bad@test.vn",false)))
        .isInstanceOf(OAuth2AuthenticationException.class);
    assertThat(accounts.findByGoogleSub("bad")).isEmpty();
  }
  @Test void googleEmailVerifiedNeverSubstitutesForSanNhaOtp() {
    users.localPrincipal(identity("legacy-google","legacy-google@test.vn",true));
    var a=accounts.findByGoogleSub("legacy-google").orElseThrow();
    a.setEmailVerified(false);accounts.saveAndFlush(a);
    users.localPrincipal(identity("legacy-google","legacy-google@test.vn",true));
    assertThat(a.isEmailVerified()).isFalse();
    assertThat(a.getOtpVerifiedEmail()).isNull();
    assertThat(a.requiresEmailOtp()).isTrue();
  }
  @Test void changedGoogleEmailCannotTakeOverAnotherAccount() {
    users.localPrincipal(identity("email-change","original@test.vn",true));
    Account other=new Account();other.setName("Other");other.setRole("CUSTOMER");
    other.setEmail("taken@test.vn");other.setPassword("unused");accounts.saveAndFlush(other);
    assertThatThrownBy(()->users.localPrincipal(identity("email-change","taken@test.vn",true)))
        .isInstanceOf(OAuth2AuthenticationException.class);
    assertThat(accounts.findByGoogleSub("email-change").orElseThrow().getEmail()).isEqualTo("original@test.vn");
  }
  @Test void redirectsToRealGoogleAccountChooser() throws Exception {
    mvc.perform(get("/login")).andExpect(status().isOk())
        .andExpect(model().attribute("googleEnabled",true))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("/oauth2/authorization/google")))
        .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(
            "Đăng nhập Google chưa được cấu hình trên máy chủ."))));
    mvc.perform(get("/oauth2/authorization/google")).andExpect(status().is3xxRedirection())
        .andExpect(header().string("Location",org.hamcrest.Matchers.allOf(
          org.hamcrest.Matchers.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"),
          org.hamcrest.Matchers.containsString("prompt=select_account"),
          org.hamcrest.Matchers.containsString("state="),
          org.hamcrest.Matchers.containsString("nonce="))));
  }
  @Test void passwordLoginRemainsAvailableWithGoogleEnabled() throws Exception {
    Account local = new Account();
    local.setName("Local"); local.setEmail("local-google-test@test.vn");
    local.setRole("CUSTOMER");
    var encoder = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();
    local.setPassword(encoder.encode("Password123"));
    accounts.saveAndFlush(local);
    mvc.perform(post("/login")
        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
        .param("username", local.getEmail()).param("password", "Password123"))
        .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/"));
  }
  @Test void googleAccountHasNoUsablePassword() {
    users.localPrincipal(identity("no-password", "no-password@test.vn", true));
    var a = accounts.findByGoogleSub("no-password").orElseThrow();
    var encoder = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();
    assertThat(encoder.matches(a.getPassword(), a.getPassword())).isFalse();
  }
  @Test void callbackWithoutStateFails() throws Exception {
    mvc.perform(get("/login/oauth2/code/google").param("code","fake").param("state","fake"))
        .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?google_error=session"));
  }
  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({
    "credentials,Google từ chối xác thực ứng dụng",
    "session,Phiên đăng nhập Google không còn hợp lệ",
    "identity,Không thể xác minh danh tính hoặc email Google",
    "email_conflict,hệ thống không tự liên kết tài khoản",
    "account_restricted,Tài khoản không được phép đăng nhập Google",
    "registration_conflict,xung đột dữ liệu",
    "unavailable,Máy chủ chưa kết nối được với Google",
    "cancelled,Bạn chưa cấp quyền đăng nhập Google",
    "unsafe-untrusted-provider-value,Không thể đăng nhập Google"
  })
  void failurePageShowsOnlyTheSafeReason(String code,String message)throws Exception {
    mvc.perform(get("/login").param("google_error",code))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString(message)))
        .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("unsafe-untrusted-provider-value"))));
  }
}
