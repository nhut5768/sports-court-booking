package vn.uth.court;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties={"app.demo.seed=false","spring.datasource.url=jdbc:h2:mem:ownerapproval;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class OwnerApprovalIntegrationTest {
 @Autowired MockMvc mvc;
 @Autowired AccountRepository accounts;
 @Autowired AdminAuditRepository audit;
 @Autowired AdminControlRepository control;
 @Autowired EmailOtpRepository codes;
 @Autowired OwnerApprovalService approval;
 @Autowired EmailOtpService otp;
 @Autowired BookingService booking;
 @Autowired CourtRepository courts;
  @Autowired VenueRepository venues;
 @Autowired AdminAccountService adminAccounts;
 @Autowired FeeEventRepository feeEvents;
 @Autowired FeeChargeItemRepository feeItems;
 @Autowired FeeChargeRepository feeCharges;
 @MockitoBean OtpMailer mail;
 @Autowired OwnerDocumentService documents;@Autowired OwnerDocumentRepository documentRows;
 Account admin,owner;
 AtomicReference<String> delivered=new AtomicReference<>();
 @BeforeEach void setup(){
  feeEvents.deleteAll();feeItems.deleteAll();feeCharges.deleteAll();audit.deleteAll();codes.deleteAll();courts.deleteAll(); venues.deleteAll();documentRows.deleteAll();accounts.deleteAll();
  if(!control.existsById(1L))control.saveAndFlush(new AdminControl(1L));
  admin=new Account();admin.setName("Admin Review");admin.setEmail("admin-review@test.vn");admin.setRole("ADMIN");admin.setPassword("unused");admin=accounts.saveAndFlush(admin);
  owner=new Account();owner.setName("New Owner");owner.setEmail("owner-review@test.vn");owner.setRole("OWNER");TestOwnerTerms.accept(owner);owner.setPassword("unused");
  owner.setOwnerApprovalRequired(true);owner.setOwnerApprovalStatus("PENDING");owner.setEmailVerificationRequired(true);owner=accounts.saveAndFlush(owner);
  documents.saveAll(owner,TestOwnerDocuments.files());
  doAnswer(i->{delivered.set(i.getArgument(2));return null;}).when(mail).send(anyString(),anyString(),anyString());
 }
 void verifyOwner(){otp.send(owner.getEmail(),"VERIFY","192.0.2.2");otp.confirm(owner.getEmail(),"VERIFY",delivered.get(),"","");}
 void setVerified(){owner.setEmailVerified(true);accounts.saveAndFlush(owner);}
 @Test void completeRegistrationOtpPendingApprovalChain()throws Exception{
  mvc.perform(TestOwnerDocuments.signup().param("ownerTermsAccepted","true").param("ownerTermsVersion",OwnerTerms.VERSION).with(csrf()).param("name","Full Chain").param("email","full-chain@test.vn").param("phone","0901122334").param("password","TestPassword123")
    .param("ownerApprovalStatus","APPROVED").param("ownerApprovalRequired","false").param("emailVerified","true"))
    .andExpect(redirectedUrl("/login?owner_registered"));
  var registered=accounts.findByEmail("full-chain@test.vn").orElseThrow();
  assertThat(registered.getOwnerTermsVersion()).isEqualTo(OwnerTerms.VERSION);assertThat(registered.getOwnerTermsAcceptedAt()).isNotNull();
  assertThat(registered.getOwnerApprovalStatus()).isEqualTo("PENDING");assertThat(registered.isEmailVerified()).isFalse();
  var login=mvc.perform(post("/login").with(csrf()).param("username",registered.getEmail()).param("password","TestPassword123"))
    .andExpect(redirectedUrl("/email/verify")).andReturn();
  var session=(org.springframework.mock.web.MockHttpSession)login.getRequest().getSession();
  mvc.perform(get("/owner/application").session(session)).andExpect(redirectedUrl("/email/verify"));
  otp.send(registered.getEmail(),"VERIFY","192.0.2.5");
  mvc.perform(post("/email/confirm").session(session).with(csrf()).param("code",delivered.get()))
    .andExpect(redirectedUrl("/owner/application"));
  mvc.perform(get("/owner/application").session(session)).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Đang chờ admin duyệt")));
  mvc.perform(get("/admin/owners/"+registered.getId()).with(user(admin.getEmail()).roles("ADMIN")))
    .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString(OwnerTerms.VERSION)));
  mvc.perform(post("/owner/courts/save").session(session).with(csrf())).andExpect(status().isForbidden());
  approval.decide(admin.getEmail(),registered.getId(),"APPROVED","Đủ điều kiện");
  mvc.perform(get("/owner").session(session)).andExpect(status().isOk());
  mvc.perform(post("/owner/courts/save").session(session).with(csrf())
      .param("name","Approved Court").param("sport","Cầu lông").param("area","Thủ Đức").param("address","Địa chỉ sân")
      .param("price","100000").param("openHour","6").param("closeHour","22").param("active","true"))
      .andExpect(redirectedUrl("/owner"));
  assertThat(courts.countByOwnerId(registered.getId())).isEqualTo(1);
  assertThat(accounts.findById(registered.getId()).orElseThrow().canManageCourts()).isTrue();
 }
 @Test void adminCannotApproveBeforeOtpOrSetEmailVerified(){
  assertThatThrownBy(()->approval.decide(admin.getEmail(),owner.getId(),"APPROVED","")).isInstanceOf(IllegalArgumentException.class);
  assertThat(accounts.findById(owner.getId()).orElseThrow().isEmailVerified()).isFalse();assertThat(audit.count()).isZero();
 }
 @Test void otpAloneNeverAllowsCourtCreationEvenThroughService(){
  verifyOwner();var saved=accounts.findById(owner.getId()).orElseThrow();assertThat(saved.canManageCourts()).isFalse();
  assertThatThrownBy(()->booking.saveCourt(null,new CourtForm(),saved,java.util.List.of())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
 }
 @Test void pendingAndRejectedCannotUseOwnerEndpoints()throws Exception{
  verifyOwner();
  for(String state:java.util.List.of("PENDING","REJECTED")){
   owner=accounts.findById(owner.getId()).orElseThrow();owner.setOwnerApprovalStatus(state);accounts.saveAndFlush(owner);
   mvc.perform(get("/owner/courts/new").with(user(owner.getEmail()).roles("OWNER"))).andExpect(redirectedUrl("/owner/application"));
   mvc.perform(post("/owner/courts/save").with(user(owner.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().isForbidden());
  }
 }
 @Test void rejectRequiresReasonAndRepeatsDoNotChangeReviewerOrAudit(){
  setVerified();assertThatThrownBy(()->approval.decide(admin.getEmail(),owner.getId(),"REJECTED"," ")).isInstanceOf(IllegalArgumentException.class);
  approval.decide(admin.getEmail(),owner.getId(),"REJECTED","Thông tin cần bổ sung");
  var saved=accounts.findById(owner.getId()).orElseThrow();var time=saved.getOwnerReviewedAt();
  approval.decide(admin.getEmail(),owner.getId(),"REJECTED","Khác");
  assertThat(audit.count()).isEqualTo(1);saved=accounts.findById(owner.getId()).orElseThrow();
  assertThat(saved.getOwnerReviewedAt()).isEqualTo(time);assertThat(saved.getOwnerReviewedBy()).isEqualTo(admin.getId());assertThat(saved.getOwnerReviewReason()).isEqualTo("Thông tin cần bổ sung");
  assertThatThrownBy(()->approval.decide(admin.getEmail(),owner.getId(),"APPROVED","")).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void adminEndpointsRequireAdminAndCsrfAndRenderProfiles()throws Exception{
  verifyOwner();mvc.perform(get("/admin/owners").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isForbidden());
  mvc.perform(post("/admin/owners/"+owner.getId()+"/decision").with(user(admin.getEmail()).roles("ADMIN")).param("decision","APPROVED")).andExpect(status().isForbidden());
  mvc.perform(get("/admin/owners").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk());
  mvc.perform(get("/admin/owners/"+owner.getId()).with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk());
  mvc.perform(post("/admin/owners/"+owner.getId()+"/decision").with(user(admin.getEmail()).roles("ADMIN")).with(csrf()).param("decision","APPROVED"))
    .andExpect(redirectedUrl("/admin/owners/"+owner.getId()));
  assertThatThrownBy(()->approval.decide(owner.getEmail(),owner.getId(),"REJECTED","reason")).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
 }
 @Test void existingOwnersKeepWorkingAndApprovalNeverBypassesMissingEmail(){
  var legacy=new Account();legacy.setName("Legacy");legacy.setEmail("legacy-owner@test.vn");legacy.setRole("OWNER");TestOwnerTerms.accept(legacy);legacy.setPassword("unused");accounts.saveAndFlush(legacy);
  assertThat(legacy.canManageCourts()).isTrue();assertThat(legacy.isEmailVerified()).isFalse();
  owner.setOwnerApprovalStatus("APPROVED");accounts.saveAndFlush(owner);assertThat(owner.canManageCourts()).isFalse();
 }
 @Test void adminQueueOnlyContainsEmailVerifiedApplications(){
  assertThat(approval.list(admin.getEmail(),"PENDING",0).getTotalElements()).isZero();
  verifyOwner();assertThat(approval.list(admin.getEmail(),"PENDING",0).getTotalElements()).isEqualTo(1);
 }
 @Test void changingApprovedOwnersEmailRequiresOtpAgainWithoutChangingApproval(){
  verifyOwner();approval.decide(admin.getEmail(),owner.getId(),"APPROVED","");
  adminAccounts.update(admin.getEmail(),owner.getId(),owner.getName(),"changed-owner@test.vn",null);
  var saved=accounts.findById(owner.getId()).orElseThrow();
  assertThat(saved.getOwnerApprovalStatus()).isEqualTo("APPROVED");assertThat(saved.isEmailVerified()).isFalse();assertThat(saved.canManageCourts()).isFalse();
 }
 @Test void simultaneousDecisionsOnlyProduceOneHistoryEntry()throws Exception{
  setVerified();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);long id=owner.getId();String actor=admin.getEmail();
  try{Callable<Boolean> task=()->{start.await();approval.decide(actor,id,"APPROVED","");return true;};var one=pool.submit(task);var two=pool.submit(task);start.countDown();
   assertThat(one.get(10,TimeUnit.SECONDS)).isTrue();assertThat(two.get(10,TimeUnit.SECONDS)).isTrue();assertThat(audit.count()).isEqualTo(1);
  }finally{pool.shutdownNow();}
 }
}
