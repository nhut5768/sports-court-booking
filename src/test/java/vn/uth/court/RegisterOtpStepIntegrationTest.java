package vn.uth.court;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Đăng ký và nhập mã OTP trên cùng một trang: không phải đăng nhập rồi mới sang trang xác thực email. */
@SpringBootTest(properties={"app.demo.seed=false","spring.datasource.url=jdbc:h2:mem:registerotp;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class RegisterOtpStepIntegrationTest {
 @Autowired MockMvc mvc;
 @Autowired AccountRepository accounts;
 @MockitoBean OtpMailer mail;
 final AtomicReference<String> delivered=new AtomicReference<>();
 static final String PASS="RegisterOtp123!";

 @BeforeEach void capture(){
  doAnswer(i->{delivered.set(i.getArgument(2));return null;}).when(mail).send(anyString(),anyString(),anyString());
 }
 String body(org.springframework.test.web.servlet.ResultActions r)throws Exception{return r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);}

 @Test void aCustomerTypesTheCodeOnTheRegisterPageAndThenSignsIn()throws Exception{
  assertThat(body(mvc.perform(get("/register")))).contains("Thông tin tài khoản").contains("Xác thực email").contains("Tạo tài khoản");
  var session=new MockHttpSession();
  mvc.perform(post("/register").session(session).with(csrf()).param("name","Khách Mới").param("email","Khach.Moi@Signup.test")
    .param("phone","0906667788").param("password",PASS)).andExpect(redirectedUrl("/register/verify"));
  verify(mail).send(eq("khach.moi@signup.test"),eq("VERIFY"),anyString());
  String step=body(mvc.perform(get("/register/verify").session(session)).andExpect(status().isOk()));
  assertThat(step).contains("Đã gửi mã 6 số tới").contains("khach.moi@signup.test").contains("Xác thực và hoàn tất").doesNotContain("name=\"password\"");
  // a wrong code stays on the same step with the reason
  mvc.perform(post("/register/verify").session(session).with(csrf()).param("code","000000".equals(delivered.get())?"111111":"000000"))
    .andExpect(redirectedUrl("/register/verify")).andExpect(flash().attributeExists("error"));
  assertThat(accounts.findByEmail("khach.moi@signup.test").orElseThrow().isEmailVerified()).isFalse();
  mvc.perform(post("/register/verify").session(session).with(csrf()).param("code"," "+delivered.get()+" ")).andExpect(redirectedUrl("/login?verified"));
  var a=accounts.findByEmail("khach.moi@signup.test").orElseThrow();
  assertThat(a.isEmailVerified()).isTrue();assertThat(a.requiresEmailOtp()).isFalse();
  assertThat(body(mvc.perform(get("/login?verified")))).contains("Email đã được xác thực");
  // the step is finished: going back to it starts a new registration
  mvc.perform(get("/register/verify").session(session)).andExpect(redirectedUrl("/register"));
  mvc.perform(post("/login").with(csrf()).param("username","khach.moi@signup.test").param("password",PASS)).andExpect(redirectedUrl("/"));
 }

 @Test void anOwnerSeesTheCodeStepOnTheOwnerPageAndGoesOnToApproval()throws Exception{
  assertThat(body(mvc.perform(get("/register/owner")))).contains("register-steps").contains("Thông tin tài khoản").contains("Xác thực email");
  var session=new MockHttpSession();
  mvc.perform(TestOwnerDocuments.signup().session(session).with(csrf()).param("ownerTermsAccepted","true").param("ownerTermsVersion",OwnerTerms.VERSION)
    .param("name","Chủ Sân Mới").param("email","chu.san@signup.test").param("phone","0907778899").param("password",PASS))
    .andExpect(redirectedUrl("/register/verify"));
  String step=body(mvc.perform(get("/register/verify").session(session)).andExpect(status().isOk()));
  assertThat(step).contains("Đăng ký chủ sân").contains("Đã gửi mã 6 số tới").doesNotContain("idFront");
  mvc.perform(post("/register/verify").session(session).with(csrf()).param("code",delivered.get())).andExpect(redirectedUrl("/login?owner_verified"));
  var a=accounts.findByEmail("chu.san@signup.test").orElseThrow();
  assertThat(a.isEmailVerified()).isTrue();assertThat(a.getOwnerApprovalStatus()).isEqualTo("PENDING");
  mvc.perform(post("/login").with(csrf()).param("username","chu.san@signup.test").param("password",PASS)).andExpect(redirectedUrl("/owner/application"));
 }

 @Test void aFailedOrRepeatedSendIsExplainedAndTheStepNeedsThisSession()throws Exception{
  doThrow(new OtpDeliveryException()).when(mail).checkReady();
  var session=new MockHttpSession();
  mvc.perform(post("/register").session(session).with(csrf()).param("name","Khách Chờ Mã").param("email","cho.ma@signup.test")
    .param("phone","0908889900").param("password",PASS))
    .andExpect(redirectedUrl("/register/verify")).andExpect(flash().attribute("error",org.hamcrest.Matchers.startsWith("Chưa gửi được mã")));
  doNothing().when(mail).checkReady();
  mvc.perform(post("/register/resend").session(session).with(csrf())).andExpect(redirectedUrl("/register/verify")).andExpect(flash().attributeExists("notice"));
  assertThat(delivered.get()).matches("[0-9]{6}");
  // another browser cannot use or resend for this registration
  mvc.perform(get("/register/verify")).andExpect(redirectedUrl("/register"));
  mvc.perform(post("/register/verify").with(csrf()).param("code",delivered.get())).andExpect(redirectedUrl("/register"));
  mvc.perform(post("/register/resend").with(csrf())).andExpect(redirectedUrl("/register"));
  assertThat(accounts.findByEmail("cho.ma@signup.test").orElseThrow().isEmailVerified()).isFalse();
 }
}
