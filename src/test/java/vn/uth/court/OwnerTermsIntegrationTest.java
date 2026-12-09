package vn.uth.court;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties={"app.demo.seed=false","spring.datasource.url=jdbc:h2:mem:ownerterms;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class OwnerTermsIntegrationTest {
 @Autowired MockMvc mvc;@Autowired AccountRepository accounts;@Autowired AccountService service;
 @Autowired OwnerTermsService terms;@Autowired BookingService booking;
 @Autowired FeeChargeRepository feeCharges;@Autowired FeeChargeItemRepository feeItems;@Autowired FeeEventRepository feeEvents;
 Account legacy;
 @BeforeEach void setup(){feeEvents.deleteAll();feeItems.deleteAll();feeCharges.deleteAll();accounts.deleteAll();legacy=new Account();legacy.setName("Legacy Owner");legacy.setEmail("legacy-terms@test.vn");legacy.setRole("OWNER");legacy.setPassword("unused");legacy=accounts.saveAndFlush(legacy);}
 RegistrationForm form(){var f=new RegistrationForm();f.setName("New Owner");f.setEmail("new-terms@test.vn");f.setPhone("0901122334");f.setPassword("Password123!");return f;}
 @Test void registrationWithoutConsentNeverCreatesAccountEvenWhenCallingServiceDirectly()throws Exception{
  mvc.perform(post("/register/owner").with(csrf()).param("name","New Owner").param("email","new-terms@test.vn").param("phone","0901122334").param("password","Password123!"))
    .andExpect(status().isOk()).andExpect(view().name("register-owner"));
  assertThat(accounts.findByEmail("new-terms@test.vn")).isEmpty();
  assertThatThrownBy(()->service.registerOwner(form(),TestOwnerDocuments.files())).isInstanceOf(IllegalArgumentException.class);
  var stale=form();stale.setOwnerTermsAccepted(true);stale.setOwnerTermsVersion("old-version");
  assertThatThrownBy(()->service.registerOwner(stale,TestOwnerDocuments.files())).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void registrationStoresVersionAndServerTimeSeparatelyFromOtpAndApproval(){
  var f=form();f.setOwnerTermsAccepted(true);f.setOwnerTermsVersion(OwnerTerms.VERSION);var a=service.registerOwner(f,TestOwnerDocuments.files());
  assertThat(a.getOwnerTermsVersion()).isEqualTo(OwnerTerms.VERSION);assertThat(a.getOwnerTermsAcceptedAt()).isNotNull();
  assertThat(a.isEmailVerified()).isFalse();assertThat(a.getOwnerApprovalStatus()).isEqualTo("PENDING");assertThat(a.canManageCourts()).isFalse();
 }
 @Test void staleRegistrationFormMustRequireAnExplicitNewAcceptance()throws Exception{
  var result=mvc.perform(post("/register/owner").with(csrf()).param("name","New Owner").param("email","new-terms@test.vn")
    .param("phone","0901122334").param("password","Password123!").param("ownerTermsAccepted","true").param("ownerTermsVersion","old-version"))
    .andExpect(status().isOk()).andExpect(view().name("register-owner")).andReturn();
  assertThat(result.getResponse().getContentAsString()).doesNotContain("checked=\"checked\"");
  assertThat(accounts.findByEmail("new-terms@test.vn")).isEmpty();
 }
 @Test void formDefaultsUncheckedAndTermsArePublic()throws Exception{
  var result=mvc.perform(get("/register/owner")).andExpect(status().isOk()).andReturn();
  var html=result.getResponse().getContentAsString();assertThat(html).contains("/terms/owners","ownerTermsAccepted").doesNotContain("checked=\"checked\"");
  mvc.perform(get("/terms/owners").param("version",OwnerTerms.VERSION)).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("không giả mạo")));
  mvc.perform(get("/terms/owners").param("version","unknown")).andExpect(status().isNotFound());
 }
 @Test void legacyOwnerMustAcceptAndAcceptancePreservesDataAndOldApproval()throws Exception{
  mvc.perform(get("/owner").with(user(legacy.getEmail()).roles("OWNER"))).andExpect(redirectedUrl("/owner/terms"));
  mvc.perform(post("/owner/courts/save").with(user(legacy.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().isForbidden());
  assertThatThrownBy(()->booking.saveCourt(null,new CourtForm(),legacy,java.util.List.of())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  mvc.perform(get("/owner/terms").with(user(legacy.getEmail()).roles("OWNER"))).andExpect(status().isOk());
  mvc.perform(post("/owner/terms").with(user(legacy.getEmail()).roles("OWNER")).with(csrf()).param("accepted","true").param("version",OwnerTerms.VERSION))
   .andExpect(redirectedUrl("/owner"));
  var saved=accounts.findById(legacy.getId()).orElseThrow();assertThat(saved.canManageCourts()).isTrue();assertThat(saved.isEmailVerified()).isFalse();
  assertThat(saved.isOwnerApprovalRequired()).isFalse();assertThat(saved.getOwnerApprovalStatus()).isEqualTo("APPROVED");assertThat(saved.getName()).isEqualTo(legacy.getName());
  var at=saved.getOwnerTermsAcceptedAt();terms.accept(legacy.getEmail(),true,OwnerTerms.VERSION);
  assertThat(accounts.findById(legacy.getId()).orElseThrow().getOwnerTermsAcceptedAt()).isEqualTo(at);
 }
 @Test void ownerWhoAcceptedThePreviousVersionMustAcceptTheFeeAndRefundTermsAgain()throws Exception{
  legacy.setOwnerTermsVersion("2026-11-14.1");legacy.setOwnerTermsAcceptedAt(java.time.LocalDateTime.now(AppConstants.ZONE).minusDays(20));accounts.saveAndFlush(legacy);
  assertThat(OwnerTerms.ARCHIVED).doesNotContain(OwnerTerms.VERSION);
  assertThat(accounts.findById(legacy.getId()).orElseThrow().canManageCourts()).isFalse();
  mvc.perform(get("/owner").with(user(legacy.getEmail()).roles("OWNER"))).andExpect(redirectedUrl("/owner/terms"));
  mvc.perform(get("/owner/terms").with(user(legacy.getEmail()).roles("OWNER"))).andExpect(status().isOk())
   .andExpect(content().string(org.hamcrest.Matchers.containsString("trong vòng 48 giờ")))
   .andExpect(content().string(org.hamcrest.Matchers.containsString("hoàn lại 90%")))
   .andExpect(content().string(org.hamcrest.Matchers.containsString("Phí duy trì tài khoản")))
   .andExpect(content().string(org.hamcrest.Matchers.containsString("Đồng ý và tiếp tục")));
  mvc.perform(post("/owner/terms").with(user(legacy.getEmail()).roles("OWNER")).with(csrf()).param("accepted","true").param("version","2026-11-14.1"))
   .andExpect(flash().attributeExists("error"));
  mvc.perform(post("/owner/terms").with(user(legacy.getEmail()).roles("OWNER")).with(csrf()).param("accepted","true").param("version",OwnerTerms.VERSION))
   .andExpect(redirectedUrl("/owner"));
  var saved=accounts.findById(legacy.getId()).orElseThrow();assertThat(saved.getOwnerTermsVersion()).isEqualTo(OwnerTerms.VERSION);assertThat(saved.canManageCourts()).isTrue();
  var old=mvc.perform(get("/terms/owners").param("version","2026-11-14.1")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  assertThat(old).contains("Phiên bản 2026-11-14.1","Đã được thay thế","xử lý tiền cọc").doesNotContain("Đồng ý và tiếp tục","name=\"accepted\"");
  var previous=mvc.perform(get("/terms/owners").param("version","2026-12-09.1")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  assertThat(previous).contains("Phiên bản 2026-12-09.1","Đã được thay thế","khoản đã lập giữ nguyên số tiền").doesNotContain("Đồng ý và tiếp tục","name=\"accepted\"");
  mvc.perform(get("/terms/owners")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Phiên bản "+OwnerTerms.VERSION)))
   .andExpect(content().string(org.hamcrest.Matchers.containsString("khoản phí duy trì tôi chưa thanh toán (kể cả tháng hiện tại) đổi theo cấu hình mới")))
   .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Đồng ý và tiếp tục"))));
 }
 @Test void acceptanceRequiresCsrfCheckboxAndCurrentVersion()throws Exception{
  mvc.perform(post("/owner/terms").with(user(legacy.getEmail()).roles("OWNER")).param("accepted","true").param("version",OwnerTerms.VERSION)).andExpect(status().isForbidden());
  for(String version:java.util.List.of("",OwnerTerms.VERSION))mvc.perform(post("/owner/terms").with(user(legacy.getEmail()).roles("OWNER")).with(csrf()).param("version",version))
   .andExpect(redirectedUrl("/owner/terms")).andExpect(flash().attributeExists("error"));
  mvc.perform(post("/owner/terms").with(user(legacy.getEmail()).roles("OWNER")).with(csrf()).param("accepted","true").param("version","stale"))
   .andExpect(flash().attributeExists("error"));
  assertThat(accounts.findById(legacy.getId()).orElseThrow().getOwnerTermsAcceptedAt()).isNull();
 }
 @Test void newOwnerStillNeedsOtpFirstAndConsentNeverApprovesAnApplication()throws Exception{
  legacy.setOwnerApprovalRequired(true);legacy.setOwnerApprovalStatus("PENDING");legacy.setEmailVerificationRequired(true);accounts.saveAndFlush(legacy);
  mvc.perform(get("/owner/terms").with(user(legacy.getEmail()).roles("OWNER"))).andExpect(redirectedUrl("/email/verify"));
  assertThatThrownBy(()->terms.accept(legacy.getEmail(),true,OwnerTerms.VERSION)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  legacy.setEmailVerified(true);accounts.saveAndFlush(legacy);
  mvc.perform(post("/owner/terms").with(user(legacy.getEmail()).roles("OWNER")).with(csrf()).param("accepted","true").param("version",OwnerTerms.VERSION))
   .andExpect(redirectedUrl("/owner/application"));
  assertThat(accounts.findById(legacy.getId()).orElseThrow().getOwnerApprovalStatus()).isEqualTo("PENDING");
 }
 @Test void customersCannotConfirmOwnerTerms()throws Exception{
  var c=new Account();c.setName("Customer");c.setEmail("terms-customer@test.vn");c.setRole("CUSTOMER");c.setPassword("unused");accounts.saveAndFlush(c);
  mvc.perform(post("/owner/terms").with(user(c.getEmail()).roles("CUSTOMER")).with(csrf()).param("accepted","true").param("version",OwnerTerms.VERSION)).andExpect(status().isForbidden());
  assertThatThrownBy(()->terms.accept(c.getEmail(),true,OwnerTerms.VERSION)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
 }
}
