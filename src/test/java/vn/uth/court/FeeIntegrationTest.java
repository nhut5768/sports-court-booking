package vn.uth.court;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties={"app.demo.seed=false","spring.datasource.url=jdbc:h2:mem:fees;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class FeeIntegrationTest {
  @Autowired OwnerDocumentRepository documentRows;
 @Autowired FeeService fees;@Autowired FeeChargeRepository charges;@Autowired FeeEventRepository events;
 @Autowired FeeChargeItemRepository items;@Autowired AccountRepository accounts;@Autowired AccountService accountService;
 @Autowired BookingRepository bookings;@Autowired CourtRepository courts;
  @Autowired VenueRepository venues;@Autowired AdminAuditRepository audit;
 @Autowired EmailOtpRepository codes;@Autowired OwnerApprovalService approvals;@Autowired EmailOtpService otp;
 @Autowired AdminControlRepository control;@Autowired BookingService bookingService;@Autowired MockMvc mvc;@Autowired Clock clock;
 @MockitoBean OtpMailer mail;
 Account admin,owner,customer;Court court;String month;AtomicReference<String> code=new AtomicReference<>();
 @BeforeEach void setup(){
  events.deleteAll();items.deleteAll();charges.deleteAll();audit.deleteAll();codes.deleteAll();bookings.deleteAll();courts.deleteAll(); venues.deleteAll();documentRows.deleteAll();accounts.deleteAll();
  if(!control.existsById(1L))control.saveAndFlush(new AdminControl(1L));
  admin=account("admin-fees@test.vn","ADMIN");owner=account("owner-fees@test.vn","OWNER");customer=account("customer-fees@test.vn","CUSTOMER");
  fees.configure(admin.getEmail(),BigDecimal.ZERO,new BigDecimal("5"),"","","");
  court=new Court();court.setOwner(owner);court.setName("Fee Court");court.setSport("Cầu lông");court.setArea("Thủ Đức");court.setAddress("Test address");
  court.setPrice(new BigDecimal("100000"));court.setMinPrice(new BigDecimal("100000"));court.setOpenHour(6);court.setCloseHour(22);court.setActive(true);court=courts.saveAndFlush(court);
  month=YearMonth.now(clock).minusMonths(1).toString();
  doAnswer(i->{code.set(i.getArgument(2));return null;}).when(mail).send(anyString(),anyString(),anyString());
 }
 Account account(String email,String role){var a=new Account();a.setName(role+" test");a.setEmail(email);a.setRole(role);a.setPassword("unused");TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);}
 void config(String opening,String rate){fees.configure(admin.getEmail(),new BigDecimal(opening),new BigDecimal(rate),"VCB","0123456789","SAN NHA TEST");}
 Booking booking(String amount,String state){var b=new Booking();b.setCourt(court);b.setCustomer(customer);b.setPlayDate(YearMonth.parse(month).atDay(2));b.setStartHour(10);b.setAmount(new BigDecimal(amount));b.setStatus(state);b.setCreatedAt(LocalDateTime.now(clock));return bookings.saveAndFlush(b);}
 Account register(){var f=new RegistrationForm();f.setName("New Fee Owner");f.setEmail("new-fee-owner@test.vn");f.setPhone("0901122334");f.setPassword("TestPassword123");f.setOwnerTermsAccepted(true);f.setOwnerTermsVersion(OwnerTerms.VERSION);return accountService.registerOwner(f,TestOwnerDocuments.files());}
 FeeCharge opening(Account a){return charges.findByOwnerIdAndKindAndPeriodKey(a.getId(),"OPENING","ONCE").orElseThrow();}
 @Test void defaultNoFeeAndLegacyExemptionAreExplicit(){
  assertThat(owner.getOpeningFeeStatus()).isEqualTo("EXEMPT_LEGACY");assertThat(owner.canManageCourts()).isTrue();
  var a=register();assertThat(a.getOpeningFeeStatus()).isEqualTo("NOT_REQUIRED");assertThat(opening(a).getStatus()).isEqualTo("WAIVED");
  assertThat(fees.settings(admin.getEmail()).getCommissionRate()).isEqualByComparingTo("5");
 }
 @Test void allFourOnboardingConditionsAndActualPaymentConfirmationAreRequired()throws Exception{
  config("100000","5");var a=register();var charge=opening(a);assertThat(a.getOpeningFeeStatus()).isEqualTo("DUE");
  assertThatThrownBy(()->fees.report(a.getEmail(),charge.id)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  otp.send(a.getEmail(),"VERIFY","192.0.2.20");otp.confirm(a.getEmail(),"VERIFY",code.get(),"","");
  approvals.decide(admin.getEmail(),a.getId(),"APPROVED","");
  var saved=accounts.findById(a.getId()).orElseThrow();assertThat(saved.canManageCourts()).isFalse();
  mvc.perform(get("/owner").with(user(a.getEmail()).roles("OWNER"))).andExpect(redirectedUrl("/owner/fees"));
  mvc.perform(post("/owner/courts/save").with(user(a.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().isForbidden());
  assertThatThrownBy(()->bookingService.saveCourt(null,new CourtForm(),saved,List.of())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  fees.report(a.getEmail(),charge.id);fees.report(a.getEmail(),charge.id);assertThat(accounts.findById(a.getId()).orElseThrow().canManageCourts()).isFalse();
  fees.confirm(admin.getEmail(),charge.id);var paid=charges.findById(charge.id).orElseThrow();fees.confirm(admin.getEmail(),charge.id);
  assertThat(accounts.findById(a.getId()).orElseThrow().canManageCourts()).isTrue();assertThat(paid.confirmedBy).isEqualTo(admin.getId());
  assertThat(events.countByChargeIdAndAction(charge.id,"PAID")).isEqualTo(1);assertThat(events.countByChargeIdAndAction(charge.id,"REPORTED")).isEqualTo(1);
  assertThat(charges.findById(charge.id).orElseThrow().confirmedAt).isEqualTo(paid.confirmedAt);
 }
 @Test void monthlySnapshotIncludesOnlyCompletedAndSurvivesConfigAndBookingChanges(){
  config("0","5");var b=booking("100001","COMPLETED");booking("200000","COMPLETED");booking("999999","CANCELLED");booking("100000","CONFIRMED");
  long id=fees.closeMonth(admin.getEmail(),owner.getId(),month);var c=charges.findById(id).orElseThrow();
  assertThat(c.revenue).isEqualByComparingTo("300001");assertThat(c.amount).isEqualByComparingTo("15000");assertThat(c.bookingCount).isEqualTo(2);assertThat(items.findByChargeIdOrderByBookingIdAsc(id)).hasSize(2);
  config("0","10");b.setAmount(BigDecimal.ONE);bookings.saveAndFlush(b);
  var preview=fees.previewAdmin(admin.getEmail(),owner.getId(),month);assertThat(preview.rate()).isEqualByComparingTo("5");assertThat(preview.revenue()).isEqualByComparingTo("300001");
  assertThat(fees.closeMonth(admin.getEmail(),owner.getId(),month)).isEqualTo(id);assertThat(charges.count()).isEqualTo(1);
  assertThat(items.findByChargeIdOrderByBookingIdAsc(id).getFirst().amount).isEqualByComparingTo("100001");
 }
 @Test void ratesAndRoundingAndMissingBankAreValidated(){
  assertThat(FeeService.commission(new BigDecimal("110"),new BigDecimal("5"))).isEqualByComparingTo("6");
  assertThat(FeeService.commission(new BigDecimal("101"),new BigDecimal("5"))).isEqualByComparingTo("5");
  for(String rate:List.of("4.99","10.01","5.555"))assertThatThrownBy(()->config("0",rate)).isInstanceOf(IllegalArgumentException.class);
  config("0","10");config("0","5");
  assertThatThrownBy(()->fees.configure(admin.getEmail(),BigDecimal.ONE,new BigDecimal("5"),"","","")).isInstanceOf(IllegalArgumentException.class);
  fees.configure(admin.getEmail(),BigDecimal.ZERO,new BigDecimal("5"),"","","");booking("100000","COMPLETED");
  assertThatThrownBy(()->fees.closeMonth(admin.getEmail(),owner.getId(),month)).isInstanceOf(IllegalArgumentException.class);assertThat(charges.count()).isZero();
 }
 @Test void dashboardNeverCountsReportsAsCollectedOrDuplicatesEvents(){
  config("100000","5");var a=register();a.setEmailVerified(true);a.setOwnerApprovalStatus("APPROVED");accounts.saveAndFlush(a);var open=opening(a);
  booking("200000","COMPLETED");long monthly=fees.closeMonth(admin.getEmail(),owner.getId(),month);
  fees.report(a.getEmail(),open.id);var t=fees.dashboard(admin.getEmail(),null,"","","",0).totals();
  assertThat(t.getCollected()).isEqualByComparingTo("0");assertThat(t.getAwaiting()).isEqualByComparingTo("100000");assertThat(t.getReceivable()).isEqualByComparingTo("110000");
  fees.confirm(admin.getEmail(),open.id);fees.report(owner.getEmail(),monthly);fees.confirm(admin.getEmail(),monthly);fees.confirm(admin.getEmail(),monthly);
  t=fees.dashboard(admin.getEmail(),null,"","","",0).totals();assertThat(t.getOpeningCollected()).isEqualByComparingTo("100000");assertThat(t.getCommissionCollected()).isEqualByComparingTo("10000");
  assertThat(t.getCollected()).isEqualByComparingTo("110000");assertThat(t.getBookingRevenue()).isEqualByComparingTo("200000");assertThat(t.getReceivable()).isEqualByComparingTo("0");
  var filtered=fees.dashboard(admin.getEmail(),owner.getId(),month,"MONTHLY","PAID",0);assertThat(filtered.rows()).hasSize(1);assertThat(filtered.totals().getCollected()).isEqualByComparingTo("10000");
 }
 @Test void repeatedConcurrentClosingAndConfirmingProduceOnlyOneRecord()throws Exception{
  config("0","5");booking("100000","COMPLETED");String actor=admin.getEmail();long ownerId=owner.getId();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
  try{Callable<Long> close=()->{start.await();return fees.closeMonth(actor,ownerId,month);};var one=pool.submit(close);var two=pool.submit(close);start.countDown();long id=one.get(10,TimeUnit.SECONDS);assertThat(two.get(10,TimeUnit.SECONDS)).isEqualTo(id);
   fees.report(owner.getEmail(),id);var confirmStart=new CountDownLatch(1);Callable<Boolean> confirm=()->{confirmStart.await();fees.confirm(actor,id);return true;};var p=pool.submit(confirm);var q=pool.submit(confirm);confirmStart.countDown();assertThat(p.get(10,TimeUnit.SECONDS)).isTrue();assertThat(q.get(10,TimeUnit.SECONDS)).isTrue();
   assertThat(charges.count()).isEqualTo(1);assertThat(events.countByChargeIdAndAction(id,"PAID")).isEqualTo(1);assertThat(events.countByChargeIdAndAction(id,"CREATED")).isEqualTo(1);
  }finally{pool.shutdownNow();}
 }
 @Test void accessChecksCsrfAndActualVietnamesePages()throws Exception{
  config("0","5");booking("100000","COMPLETED");long id=fees.closeMonth(admin.getEmail(),owner.getId(),month);
  mvc.perform(get("/admin/revenue").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isForbidden());
  assertThatThrownBy(()->fees.confirm(owner.getEmail(),id)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  var other=account("other-fee-owner@test.vn","OWNER");assertThatThrownBy(()->fees.report(other.getEmail(),id)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  assertThatThrownBy(()->fees.detail(other.getEmail(),id,false)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  for(String path:List.of("/admin/revenue","/admin/revenue/settings","/admin/revenue/preview?ownerId="+owner.getId()+"&month="+month,"/admin/revenue/charges/"+id))
   mvc.perform(get(path).with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk());
  for(String path:List.of("/owner/fees","/owner/fees/"+id))mvc.perform(get(path).with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isOk());
  mvc.perform(get("/owner/fees/"+id).with(user(owner.getEmail()).roles("OWNER")))
    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("href=\"/admin/revenue\""))));
  mvc.perform(post("/admin/revenue/charges/"+id+"/confirm").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isForbidden());
  mvc.perform(post("/owner/fees/"+id+"/report").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isForbidden());
  assertThatThrownBy(()->fees.confirm(admin.getEmail(),id)).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void paidAndNoFeeOwnersAreNotRetroactivelyChargedWhenConfigurationChanges(){
  var a=register();config("500000","10");assertThat(accounts.findById(a.getId()).orElseThrow().getOpeningFeeStatus()).isEqualTo("NOT_REQUIRED");
  assertThat(opening(a).amount).isEqualByComparingTo("0");assertThat(accounts.findById(owner.getId()).orElseThrow().getOpeningFeeStatus()).isEqualTo("EXEMPT_LEGACY");
 }
 @Test void zeroMonthAndCurrentMonthRules(){
  long id=fees.closeMonth(admin.getEmail(),owner.getId(),month);assertThat(charges.findById(id).orElseThrow().status).isEqualTo("WAIVED");
  assertThatThrownBy(()->fees.closeMonth(admin.getEmail(),owner.getId(),YearMonth.now(clock).toString())).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void ownerAndAdminPagesShareTheSamePaymentStateAndIgnoreForgedAmounts()throws Exception{
  config("0","5");booking("100000","COMPLETED");long id=fees.closeMonth(admin.getEmail(),owner.getId(),month);
  mvc.perform(post("/owner/fees/"+id+"/report").with(user(owner.getEmail()).roles("OWNER")).with(csrf()).param("amount","1").param("confirmedBy",owner.getId().toString()))
    .andExpect(redirectedUrl("/owner/fees/"+id));
  mvc.perform(get("/admin/revenue").param("state","REPORTED").with(user(admin.getEmail()).roles("ADMIN")))
    .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("5.000 VNĐ")));
  mvc.perform(post("/admin/revenue/charges/"+id+"/confirm").with(user(owner.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/admin/revenue/charges/"+id+"/confirm").with(user(admin.getEmail()).roles("ADMIN")).with(csrf()))
    .andExpect(redirectedUrl("/admin/revenue/charges/"+id));
  mvc.perform(get("/owner/fees/"+id).with(user(owner.getEmail()).roles("OWNER")))
    .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Đã xác nhận thanh toán")));
  assertThat(charges.findById(id).orElseThrow().amount).isEqualByComparingTo("5000");
  assertThat(charges.findById(id).orElseThrow().confirmedBy).isEqualTo(admin.getId());
 }
 @Test void registrationCannotForgeExemptionOrOpeningFeeAmount()throws Exception{
  config("120000","5");
  mvc.perform(TestOwnerDocuments.signup().with(csrf()).param("name","Fee Registration").param("email","forged-fee@test.vn")
    .param("phone","0902233445").param("password","Password123!").param("ownerTermsAccepted","true").param("ownerTermsVersion",OwnerTerms.VERSION)
    .param("openingFeeStatus","EXEMPT_LEGACY").param("openingAmount","0"))
    .andExpect(redirectedUrl("/login?owner_registered"));
  var a=accounts.findByEmail("forged-fee@test.vn").orElseThrow();assertThat(a.getOpeningFeeStatus()).isEqualTo("DUE");
  assertThat(opening(a).amount).isEqualByComparingTo("120000");
 }
 @Test void openingAmountBankAndTransferNoteRemainPinnedToTheIssuedCharge(){
  config("120000","5");var a=register();var before=opening(a);
  fees.configure(admin.getEmail(),BigDecimal.ZERO,new BigDecimal("10"),"BIDV","1111111111","OTHER TEST ACCOUNT");
  var after=opening(a);assertThat(after.amount).isEqualByComparingTo("120000");assertThat(after.bankCode).isEqualTo("VCB");
  assertThat(after.transferNote()).isEqualTo(before.transferNote());assertThat(after.qrUrl()).contains("VCB-0123456789-compact2.png?amount=120000","addInfo=SN+PHI+");
 }
 @Test void rejectingAnUnpaidApplicationVoidsTheOpeningDebtWithoutCountingMoneyCollected(){
  config("100000","5");var a=register();a.setEmailVerified(true);accounts.saveAndFlush(a);var c=opening(a);
  approvals.decide(admin.getEmail(),a.getId(),"REJECTED","Hồ sơ chưa đáp ứng điều kiện");
  approvals.decide(admin.getEmail(),a.getId(),"REJECTED","Hồ sơ chưa đáp ứng điều kiện");
  assertThat(charges.findById(c.id).orElseThrow().status).isEqualTo("VOID");assertThat(charges.findById(c.id).orElseThrow().qrUrl()).isNull();
  assertThat(events.countByChargeIdAndAction(c.id,"VOID")).isEqualTo(1);
  var totals=fees.dashboard(admin.getEmail(),null,"","","",0).totals();assertThat(totals.getReceivable()).isEqualByComparingTo("0");assertThat(totals.getCollected()).isEqualByComparingTo("0");
  assertThatThrownBy(()->fees.report(a.getEmail(),c.id)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
 }
}
