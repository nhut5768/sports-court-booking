package vn.uth.court;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
@SpringBootTest(properties={"app.demo.seed=false","spring.datasource.url=jdbc:h2:mem:otptests;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class EmailOtpIntegrationTest {
 @Autowired EmailOtpService service;
 @Autowired EmailOtpRepository codes;
 @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
 @Autowired AccountRepository accounts;
 @Autowired PasswordEncoder encoder;
 @Autowired MockMvc mvc;
 @MockitoBean OtpMailer mail;
 static final AtomicReference<Instant> TEST_NOW=new AtomicReference<>(Instant.parse("2026-11-13T00:00:00Z"));
 @org.springframework.boot.test.context.TestConfiguration
 static class TimeConfig {
  @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary
  Clock otpTestClock(){return new Clock(){
   public ZoneId getZone(){return AppConstants.ZONE;}
   public Clock withZone(ZoneId zone){return Clock.fixed(instant(),zone);}
   public Instant instant(){return TEST_NOW.get();}
  };}
 }
 final AtomicReference<Instant> now=TEST_NOW;
 final AtomicReference<String> delivered=new AtomicReference<>();
 Account account;
 @BeforeEach void setup(){
  codes.deleteAll();accounts.deleteAll();
  jdbc.update("UPDATE otp_rate SET requests=0, window_start=?",java.sql.Timestamp.from(Instant.EPOCH));
  now.set(Instant.parse("2026-11-13T00:00:00Z"));
  doAnswer(i->{delivered.set(i.getArgument(2));return null;}).when(mail).send(anyString(),anyString(),anyString());
  account=new Account();account.setName("OTP user");account.setEmail("otp@example.test");account.setRole("CUSTOMER");account.setPassword(encoder.encode("OldPassword123"));account=accounts.saveAndFlush(account);
 }
 void send(String purpose){service.send(account.getEmail(),purpose,"127.0.0.1");}
 void confirm(String purpose,String code){service.confirm(account.getEmail(),purpose,code,"NewPassword123","NewPassword123");}
 @Test void resetChangesPasswordRevokesSessionsAndCannotBeReused(){
  send("RESET");String code=delivered.get();
  assertThat(code).matches("[0-9]{6}");assertThat(codes.findAll().getFirst().codeHash).isNotEqualTo(code);
  confirm("RESET",code);
  var saved=accounts.findById(account.getId()).orElseThrow();assertThat(encoder.matches("NewPassword123",saved.getPassword())).isTrue();assertThat(saved.getSecurityVersion()).isEqualTo(1);
  assertThatThrownBy(()->confirm("RESET",code)).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void verificationIsBoundToPurposeAndEmail(){
  send("VERIFY");String code=delivered.get();assertThatThrownBy(()->confirm("RESET",code)).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->service.confirm("other@example.test","VERIFY",code,"","")).isInstanceOf(IllegalArgumentException.class);
  confirm("VERIFY",code);assertThat(accounts.findById(account.getId()).orElseThrow().isEmailVerified()).isTrue();
 }
 @Test void wrongCodesPersistAndFifthAttemptLocksCode(){
  send("RESET");String good=delivered.get();String wrong=good.equals("000000")?"111111":"000000";
  for(int i=0;i<5;i++)assertThatThrownBy(()->confirm("RESET",wrong)).isInstanceOf(IllegalArgumentException.class);
  assertThat(codes.findAll().getFirst().attempts).isEqualTo(5);
  assertThatThrownBy(()->confirm("RESET",good)).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void expirationIsExactlyFiveMinutes(){send("RESET");now.set(now.get().plusSeconds(300));assertThatThrownBy(()->confirm("RESET",delivered.get())).isInstanceOf(IllegalArgumentException.class);}
 @Test void resendWaitsSixtySecondsAndReplacesOldCode(){
  send("RESET");String oldHash=codes.findAll().getFirst().codeHash;String oldCode=delivered.get();
  now.set(now.get().plusSeconds(59));send("RESET");verify(mail,times(1)).send(anyString(),anyString(),anyString());
  now.set(now.get().plusSeconds(1));send("RESET");verify(mail,times(2)).send(anyString(),anyString(),anyString());
  assertThat(codes.findAll().getFirst().codeHash).isNotEqualTo(oldHash);
  assertThatThrownBy(()->confirm("RESET",oldCode)).isInstanceOf(IllegalArgumentException.class);
  confirm("RESET",delivered.get());
 }
 @Test void failedDeliveryRollsBackOtp(){doThrow(new IllegalArgumentException("Mail unavailable")).when(mail).send(anyString(),anyString(),anyString());assertThatThrownBy(()->send("RESET")).isInstanceOf(IllegalArgumentException.class);assertThat(codes.count()).isZero();}
 @Test void failedResendKeepsPreviousCode(){send("RESET");String old=delivered.get();now.set(now.get().plusSeconds(60));doThrow(new IllegalArgumentException("Mail unavailable")).when(mail).send(anyString(),anyString(),anyString());assertThatThrownBy(()->send("RESET")).isInstanceOf(IllegalArgumentException.class);confirm("RESET",old);}
 @Test void accountRateLimitSurvivesRequestRollback(){for(int i=0;i<5;i++)send("RESET");assertThatThrownBy(()->send("RESET")).isInstanceOf(IllegalArgumentException.class);}
 @Test void ipLimitAlsoAppliesToUnknownAddresses(){for(int i=0;i<20;i++)service.send("unknown"+i+"@example.test","RESET","192.0.2.1");assertThatThrownBy(()->service.send("another@example.test","RESET","192.0.2.1")).isInstanceOf(IllegalArgumentException.class);}
 @Test void googleOnlyNeverGetsLocalPassword(){account.setGoogleSub("sub");account.setPassword("{google-only}random");accounts.saveAndFlush(account);send("RESET");verify(mail,never()).send(anyString(),anyString(),anyString());assertThat(codes.count()).isZero();}
 @Test void concurrentConsumptionSucceedsOnlyOnce()throws Exception{
  send("RESET");String code=delivered.get();var start=new CountDownLatch(1);var executor=Executors.newFixedThreadPool(2);
  try{Callable<Boolean> task=()->{start.await();try{confirm("RESET",code);return true;}catch(IllegalArgumentException e){return false;}};
   var a=executor.submit(task);var b=executor.submit(task);start.countDown();assertThat(java.util.List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
  }finally{executor.shutdownNow();}
 }
 @Test void pagesHaveCsrfAndNoSecretsAndUnknownResponseIsGeneric()throws Exception{
  for(String path:java.util.List.of("/password/forgot","/email/verify"))mvc.perform(get(path)).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("_csrf")));
  mvc.perform(post("/password/forgot").param("email",account.getEmail())).andExpect(status().isForbidden());
  mvc.perform(post("/password/forgot").with(csrf()).param("email","missing@example.test")).andExpect(flash().attribute("notice",EmailOtpService.GENERIC));
 }
 @Test void newAccountMustVerifyButLegacyCanContinue()throws Exception{
  mvc.perform(get("/account").with(user(account.getEmail()).roles("CUSTOMER"))).andExpect(status().isOk());
  account.setEmailVerificationRequired(true);accounts.saveAndFlush(account);
  mvc.perform(get("/account").with(user(account.getEmail()).roles("CUSTOMER"))).andExpect(redirectedUrl("/email/verify"));
  send("VERIFY");confirm("VERIFY",delivered.get());mvc.perform(get("/account").with(user(account.getEmail()).roles("CUSTOMER"))).andExpect(status().isOk());
 }
 @Test void passwordValidationDoesNotConsumeValidOtp(){send("RESET");String code=delivered.get();assertThatThrownBy(()->service.confirm(account.getEmail(),"RESET",code,"short","short")).isInstanceOf(IllegalArgumentException.class);confirm("RESET",code);}
 @Test void resetRevokesAnExistingBrowserSession()throws Exception{
  var login=mvc.perform(post("/login").with(csrf()).param("username",account.getEmail()).param("password","OldPassword123"))
    .andExpect(status().is3xxRedirection()).andReturn();
  var session=(org.springframework.mock.web.MockHttpSession)login.getRequest().getSession();
  send("RESET");confirm("RESET",delivered.get());
  mvc.perform(get("/account").session(session)).andExpect(redirectedUrl("/login?session_expired"));
 }
 @Test void ownerCanResetAndLinkedLocalPasswordRemainsLocal(){
  account.setRole("OWNER");account.setGoogleSub("linked-local");accounts.saveAndFlush(account);
  send("RESET");confirm("RESET",delivered.get());
  assertThat(encoder.matches("NewPassword123",accounts.findById(account.getId()).orElseThrow().getPassword())).isTrue();
 }
 @Test void smtpNotReadyGivesSameExplicitErrorForKnownAndUnknownEmail()throws Exception{
  doThrow(new IllegalArgumentException("Dịch vụ email chưa sẵn sàng.")).when(mail).checkReady();
  for(String email:java.util.List.of(account.getEmail(),"unknown@example.test"))
   mvc.perform(post("/password/forgot").with(csrf()).param("email",email))
     .andExpect(flash().attribute("error","Dịch vụ email chưa sẵn sàng."))
     .andExpect(flash().attributeCount(2));
  assertThat(codes.count()).isZero();
 }
 @Test void controllerNeverReportsSuccessWhenDeliveryFails()throws Exception{
  doThrow(new OtpDeliveryException()).when(mail).send(anyString(),anyString(),anyString());
  for(String email:java.util.List.of(account.getEmail(),"unknown@example.test"))
   mvc.perform(post("/password/forgot").with(csrf()).param("email",email))
     .andExpect(flash().attribute("notice",EmailOtpService.GENERIC))
     .andExpect(flash().attributeCount(2));
  assertThat(codes.count()).isZero();
 }
 @Test void cooldownAppliesAcrossPurposes(){
  send("VERIFY");send("RESET");verify(mail,times(1)).send(anyString(),anyString(),anyString());
  now.set(now.get().plusSeconds(60));send("RESET");verify(mail,times(2)).send(anyString(),anyString(),anyString());
 }
 @Test void formActionsIncludeTheApplicationContextPath()throws Exception{
  mvc.perform(get("/san-nha/password/forgot").contextPath("/san-nha").servletPath("/password/forgot"))
    .andExpect(status().isOk())
    .andExpect(content().string(org.hamcrest.Matchers.containsString("action=\"/san-nha/password/forgot\"")))
    .andExpect(content().string(org.hamcrest.Matchers.containsString("action=\"/san-nha/password/reset\"")));
 }
}
