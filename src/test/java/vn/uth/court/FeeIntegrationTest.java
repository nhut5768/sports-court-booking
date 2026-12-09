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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Phí duy trì tài khoản chủ sân theo tháng (thay phí mở tài khoản và chiết khấu). */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:fees;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class FeeIntegrationTest {
 static class TestClock extends Clock {
  volatile Instant instant=Instant.parse("2026-12-01T01:00:00Z");
  public ZoneId getZone(){return AppConstants.ZONE;}
  public Clock withZone(ZoneId zone){return Clock.fixed(instant,zone);}
  public Instant instant(){return instant;}
 }
 @TestConfiguration static class TimeConfig{@Bean @Primary TestClock testClock(){return new TestClock();}}
 @Autowired TestClock clock;
 @Autowired OwnerDocumentRepository documentRows;
 @Autowired FeeService fees;@Autowired FeeChargeRepository charges;@Autowired FeeEventRepository events;
 @Autowired FeeChargeItemRepository items;@Autowired AccountRepository accounts;@Autowired AccountService accountService;
 @Autowired BookingRepository bookings;@Autowired CourtRepository courts;
 @Autowired VenueRepository venues;@Autowired AdminAuditRepository audit;
 @Autowired EmailOtpRepository codes;@Autowired OwnerApprovalService approvals;@Autowired EmailOtpService otp;
 @Autowired AdminControlRepository control;@Autowired BookingService bookingService;@Autowired MockMvc mvc;
 @Autowired MaintenanceFeeJob job;
 @MockitoBean OtpMailer mail;
 Account admin,owner;AtomicReference<String> code=new AtomicReference<>();
 static final String DEC="2026-12";
 @BeforeEach void setup(){
  clock.instant=Instant.parse("2026-12-01T01:00:00Z");
  events.deleteAll();items.deleteAll();charges.deleteAll();audit.deleteAll();codes.deleteAll();bookings.deleteAll();courts.deleteAll();venues.deleteAll();documentRows.deleteAll();accounts.deleteAll();
  if(!control.existsById(1L))control.saveAndFlush(new AdminControl(1L));
  admin=account("admin-fees@test.vn","ADMIN");owner=account("owner-fees@test.vn","OWNER");
  fees.configure(admin.getEmail(),BigDecimal.ZERO,10,"","","");
  doAnswer(i->{code.set(i.getArgument(2));return null;}).when(mail).send(anyString(),anyString(),anyString());
 }
 Account account(String email,String role){var a=new Account();a.setName(role+" test");a.setEmail(email);a.setRole(role);a.setPassword("unused");TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);}
 void config(String monthly){fees.configure(admin.getEmail(),new BigDecimal(monthly),10,"VCB","0123456789","SAN NHA TEST");}
 Account register(String email){var f=new RegistrationForm();f.setName("New Fee Owner");f.setEmail(email);f.setPhone("09"+String.format("%08d",accounts.count()+11));f.setPassword("TestPassword123");f.setOwnerTermsAccepted(true);f.setOwnerTermsVersion(OwnerTerms.VERSION);return accountService.registerOwner(f,TestOwnerDocuments.files());}
 Account register(){return register("new-fee-owner@test.vn");}
 Account approve(Account a){var saved=accounts.findById(a.getId()).orElseThrow();saved.setEmailVerified(true);accounts.saveAndFlush(saved);approvals.decide(admin.getEmail(),a.getId(),"APPROVED","");return accounts.findById(a.getId()).orElseThrow();}
 Optional<FeeCharge> fee(Account a,String month){return charges.findByOwnerIdAndKindAndPeriodKey(a.getId(),FeeService.MAINTENANCE,month);}
 Account read(Account a){return accounts.findById(a.getId()).orElseThrow();}
 void at(String instant){clock.instant=Instant.parse(instant);}

 @Test void defaultNoFeeAndLegacyExemptionAreExplicit(){
  assertThat(owner.getOpeningFeeStatus()).isEqualTo("EXEMPT_LEGACY");assertThat(owner.canManageCourts()).isTrue();
  var a=register();assertThat(a.getOpeningFeeStatus()).isEqualTo("ASSESSING");assertThat(charges.count()).isZero();
  a=approve(a);assertThat(a.getOpeningFeeStatus()).isEqualTo("NOT_REQUIRED");assertThat(fee(a,DEC).orElseThrow().getStatus()).isEqualTo("WAIVED");
  assertThat(a.canManageCourts()).isTrue();
  assertThat(fees.billCurrentMonth((Long)null)).isZero();assertThat(charges.count()).isEqualTo(1);
  var s=fees.settings(admin.getEmail());assertThat(s.getMonthlyAmount()).isEqualByComparingTo("0");assertThat(s.getDueDay()).isEqualTo(10);
 }
 @Test void newOwnerPaysTheFirstMonthAfterApprovalBeforeManagingCourts()throws Exception{
  config("200000");var a=register();assertThat(charges.count()).isZero();
  otp.send(a.getEmail(),"VERIFY","192.0.2.20");otp.confirm(a.getEmail(),"VERIFY",code.get(),"","");
  approvals.decide(admin.getEmail(),a.getId(),"APPROVED","");approvals.decide(admin.getEmail(),a.getId(),"APPROVED","");
  var charge=fee(a,DEC).orElseThrow();assertThat(charges.count()).isEqualTo(1);
  assertThat(charge.getAmount()).isEqualByComparingTo("200000");assertThat(charge.getStatus()).isEqualTo("DUE");
  assertThat(charge.getDueAt()).isEqualTo(LocalDateTime.parse("2026-12-10T23:59:59"));assertThat(charge.kindLabel()).isEqualTo("Phí duy trì tháng");
  var saved=read(a);assertThat(saved.getOpeningFeeStatus()).isEqualTo("DUE");assertThat(saved.canManageCourts()).isFalse();
  mvc.perform(get("/owner").with(user(a.getEmail()).roles("OWNER"))).andExpect(redirectedUrl("/owner/fees"));
  mvc.perform(post("/owner/courts/save").with(user(a.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().isForbidden());
  assertThatThrownBy(()->bookingService.saveCourt(null,new CourtForm(),saved,List.of())).isInstanceOf(AccessDeniedException.class);
  // tháng đầu chưa trả thì đợt lập phí đầu tháng không lập thêm
  assertThat(fees.billCurrentMonth((Long)null)).isEqualTo(1);assertThat(fee(owner,DEC)).isPresent();assertThat(charges.count()).isEqualTo(2);
  fees.report(a.getEmail(),charge.id);fees.report(a.getEmail(),charge.id);assertThat(read(a).canManageCourts()).isFalse();
  fees.confirm(admin.getEmail(),charge.id);var paid=charges.findById(charge.id).orElseThrow();fees.confirm(admin.getEmail(),charge.id);
  assertThat(read(a).canManageCourts()).isTrue();assertThat(read(a).getOpeningFeeStatus()).isEqualTo("PAID");assertThat(paid.confirmedBy).isEqualTo(admin.getId());
  assertThat(events.countByChargeIdAndAction(charge.id,"PAID")).isEqualTo(1);assertThat(events.countByChargeIdAndAction(charge.id,"REPORTED")).isEqualTo(1);
  assertThat(charges.findById(charge.id).orElseThrow().confirmedAt).isEqualTo(paid.confirmedAt);
  // từ tháng sau chủ sân mới cũng được lập phí đầu tháng như mọi chủ sân
  at("2027-01-01T00:20:00Z");assertThat(fees.billCurrentMonth((Long)null)).isEqualTo(2);assertThat(fee(a,"2027-01")).isPresent();
 }
 @Test void billingSkipsLockedPendingAndUnpaidOwnersAndNeverDuplicates(){
  config("150000");
  var locked=account("locked-fee-owner@test.vn","OWNER");locked.setLocked(true);accounts.saveAndFlush(locked);
  var pending=register("pending-fee-owner@test.vn");
  var deleted=account("deleted-fee-owner@test.vn","OWNER");deleted.softDelete(admin.getId(),"test");accounts.saveAndFlush(deleted);
  account("customer-fees@test.vn","CUSTOMER");
  assertThat(fees.billCurrentMonth((Long)null)).isEqualTo(1);assertThat(fees.billCurrentMonth((Long)null)).isZero();
  assertThat(charges.findAll()).extracting(c->c.ownerId).containsExactly(owner.getId());
  assertThat(fee(owner,DEC).orElseThrow().getDueAt()).isEqualTo(LocalDateTime.parse("2026-12-10T23:59:59"));
  assertThat(events.countByChargeIdAndAction(fee(owner,DEC).orElseThrow().id,"CREATED")).isEqualTo(1);
  assertThat(fee(pending,DEC)).isEmpty();assertThat(fee(locked,DEC)).isEmpty();
  // mở khóa giữa tháng: lần lập sau có phí tháng đó, hạn nộp ít nhất 3 ngày
  at("2026-12-20T03:00:00Z");locked.setLocked(false);accounts.saveAndFlush(locked);job.bill();
  assertThat(fee(locked,DEC).orElseThrow().getDueAt()).isEqualTo(LocalDateTime.parse("2026-12-23T10:00:00"));
 }
 @Test void dueDateIsTheConfiguredDayOrAtLeastThreeDaysAway(){
  var dec=YearMonth.parse(DEC);
  assertThat(FeeService.dueAt(dec,10,LocalDateTime.parse("2026-12-01T08:00"))).isEqualTo(LocalDateTime.parse("2026-12-10T23:59:59"));
  assertThat(FeeService.dueAt(dec,10,LocalDateTime.parse("2026-12-07T23:59:59"))).isEqualTo(LocalDateTime.parse("2026-12-10T23:59:59"));
  assertThat(FeeService.dueAt(dec,10,LocalDateTime.parse("2026-12-09T00:00"))).isEqualTo(LocalDateTime.parse("2026-12-12T00:00"));
  assertThat(FeeService.dueAt(dec,1,LocalDateTime.parse("2026-12-01T00:15"))).isEqualTo(LocalDateTime.parse("2026-12-04T00:15"));
 }
 @Test void overdueOwnersAreListedForTheAdminToLockAndUnlock()throws Exception{
  config("150000");var other=account("other-fee-owner@test.vn","OWNER");fees.billCurrentMonth((Long)null);
  var mine=fee(owner,DEC).orElseThrow();var theirs=fee(other,DEC).orElseThrow();
  assertThat(fees.overdue(admin.getEmail())).isEmpty();
  mvc.perform(get("/owner").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isOk())
    .andExpect(content().string(org.hamcrest.Matchers.containsString("Phí duy trì tháng 2026-12: 150.000 VNĐ")));
  at("2026-12-10T16:59:59Z");assertThat(fees.overdue(admin.getEmail())).isEmpty();
  at("2026-12-10T17:00:00Z");assertThat(fees.overdue(admin.getEmail())).extracting(o->o.charge().id).containsExactly(mine.id,theirs.id);
  fees.report(other.getEmail(),theirs.id);
  var overdue=fees.overdue(admin.getEmail());assertThat(overdue).extracting(o->o.charge().id).containsExactly(mine.id);
  assertThat(overdue.getFirst().ownerLocked()).isFalse();assertThat(fees.detail(owner.getEmail(),mine.id,false).overdue()).isTrue();
  assertThatThrownBy(()->fees.overdue(owner.getEmail())).isInstanceOf(AccessDeniedException.class);
  mvc.perform(get("/admin/revenue").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk())
    .andExpect(content().string(org.hamcrest.Matchers.containsString("Quá hạn phí duy trì · 1 khoản")))
    .andExpect(content().string(org.hamcrest.Matchers.containsString("/admin/accounts/"+owner.getId()+"/lock")));
  mvc.perform(get("/owner/fees").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isOk())
    .andExpect(content().string(org.hamcrest.Matchers.containsString("Quá hạn")));
  // hệ thống không tự khóa
  assertThat(read(owner).isLocked()).isFalse();
  mvc.perform(post("/admin/accounts/"+owner.getId()+"/lock").param("locked","true").with(user(admin.getEmail()).roles("ADMIN")).with(csrf()))
    .andExpect(status().is3xxRedirection());
  assertThat(read(owner).isLocked()).isTrue();assertThat(fees.overdue(admin.getEmail()).getFirst().ownerLocked()).isTrue();
  mvc.perform(get("/admin/revenue/charges/"+mine.id).with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk())
    .andExpect(content().string(org.hamcrest.Matchers.containsString("Mở khóa tài khoản chủ sân")));
  // bị khóa thì tháng sau không lập thêm phí
  at("2027-01-01T00:20:00Z");fees.billCurrentMonth((Long)null);assertThat(fee(owner,"2027-01")).isEmpty();assertThat(fee(other,"2027-01")).isPresent();
 }
 @Test void settingsAreValidated(){
  for(String bad:List.of("-1","1.5","1000000000000"))assertThatThrownBy(()->config(bad)).isInstanceOf(IllegalArgumentException.class);
  for(int day:List.of(0,29))assertThatThrownBy(()->fees.configure(admin.getEmail(),BigDecimal.ZERO,day,"","","")).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->fees.configure(admin.getEmail(),BigDecimal.ZERO,null,"","","")).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->fees.configure(admin.getEmail(),BigDecimal.ONE,10,"","","")).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->fees.configure(admin.getEmail(),BigDecimal.ONE,10,"XYZ","0123456789","A")).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->fees.configure(owner.getEmail(),BigDecimal.ZERO,10,"","","")).isInstanceOf(AccessDeniedException.class);
  fees.configure(admin.getEmail(),new BigDecimal("99000"),28,"VCB","0123456789","SAN NHA TEST");
  assertThat(fees.offer()).isEqualTo(new FeeService.Offer(new BigDecimal("99000"),28));
 }
 @Test void dashboardNeverCountsReportsAsCollectedOrDuplicatesEvents(){
  config("100000");var other=account("other-fee-owner@test.vn","OWNER");fees.billCurrentMonth((Long)null);
  var mine=fee(owner,DEC).orElseThrow();var theirs=fee(other,DEC).orElseThrow();
  fees.report(owner.getEmail(),mine.id);var t=fees.dashboard(admin.getEmail(),null,"","","",0).totals();
  assertThat(t.getCollected()).isEqualByComparingTo("0");assertThat(t.getAwaiting()).isEqualByComparingTo("100000");assertThat(t.getReceivable()).isEqualByComparingTo("200000");
  fees.confirm(admin.getEmail(),mine.id);fees.confirm(admin.getEmail(),mine.id);
  t=fees.dashboard(admin.getEmail(),null,"","","",0).totals();assertThat(t.getMaintenanceCollected()).isEqualByComparingTo("100000");assertThat(t.getLegacyCollected()).isEqualByComparingTo("0");
  assertThat(t.getCollected()).isEqualByComparingTo("100000");assertThat(t.getReceivable()).isEqualByComparingTo("100000");
  var filtered=fees.dashboard(admin.getEmail(),owner.getId(),DEC,FeeService.MAINTENANCE,"PAID",0);assertThat(filtered.rows()).hasSize(1);assertThat(filtered.totals().getCollected()).isEqualByComparingTo("100000");
  assertThat(fees.open(other.getId())).extracting(c->c.id).containsExactly(theirs.id);assertThat(fees.open(owner.getId())).isEmpty();
  assertThatThrownBy(()->fees.dashboard(admin.getEmail(),null,"","COMMISSION","",0)).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->fees.dashboard(admin.getEmail(),null,"2026-13","","",0)).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void repeatedConcurrentBillingAndConfirmingProduceOnlyOneRecord()throws Exception{
  config("100000");String actor=admin.getEmail();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
  try{Callable<Integer> bill=()->{start.await();return fees.billCurrentMonth(actor);};var one=pool.submit(bill);var two=pool.submit(bill);start.countDown();
   assertThat(one.get(10,TimeUnit.SECONDS)+two.get(10,TimeUnit.SECONDS)).isEqualTo(1);long id=fee(owner,DEC).orElseThrow().id;
   fees.report(owner.getEmail(),id);var confirmStart=new CountDownLatch(1);Callable<Boolean> confirm=()->{confirmStart.await();fees.confirm(actor,id);return true;};var p=pool.submit(confirm);var q=pool.submit(confirm);confirmStart.countDown();assertThat(p.get(10,TimeUnit.SECONDS)).isTrue();assertThat(q.get(10,TimeUnit.SECONDS)).isTrue();
   assertThat(charges.count()).isEqualTo(1);assertThat(events.countByChargeIdAndAction(id,"PAID")).isEqualTo(1);assertThat(events.countByChargeIdAndAction(id,"CREATED")).isEqualTo(1);
  }finally{pool.shutdownNow();}
 }
 @Test void accessChecksCsrfAndActualVietnamesePages()throws Exception{
  config("100000");fees.billCurrentMonth((Long)null);long id=fee(owner,DEC).orElseThrow().id;
  mvc.perform(get("/admin/revenue").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isForbidden());
  mvc.perform(post("/admin/revenue/bill").with(user(owner.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().isForbidden());
  assertThatThrownBy(()->fees.confirm(owner.getEmail(),id)).isInstanceOf(AccessDeniedException.class);
  var other=account("other-fee-owner@test.vn","OWNER");assertThatThrownBy(()->fees.report(other.getEmail(),id)).isInstanceOf(AccessDeniedException.class);
  assertThatThrownBy(()->fees.detail(other.getEmail(),id,false)).isInstanceOf(AccessDeniedException.class);
  for(String path:List.of("/admin/revenue","/admin/revenue/settings","/admin/revenue/charges/"+id))
   mvc.perform(get(path).with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk());
  mvc.perform(get("/admin/revenue/settings").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(content().string(org.hamcrest.Matchers.containsString("Phí duy trì tài khoản mỗi tháng")));
  for(String path:List.of("/owner/fees","/owner/fees/"+id))mvc.perform(get(path).with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isOk());
  mvc.perform(get("/owner/fees").with(user(owner.getEmail()).roles("OWNER"))).andExpect(content().string(org.hamcrest.Matchers.containsString("100.000 VNĐ/tháng")));
  mvc.perform(get("/owner/fees/"+id).with(user(owner.getEmail()).roles("OWNER")))
    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("href=\"/admin/revenue\""))))
    .andExpect(content().string(org.hamcrest.Matchers.containsString("Hạn nộp: 23:59 10/12/2026")));
  mvc.perform(post("/admin/revenue/charges/"+id+"/confirm").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isForbidden());
  mvc.perform(post("/owner/fees/"+id+"/report").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isForbidden());
  // admin xác nhận được ngay cả khi chủ sân chưa báo chuyển khoản
  fees.confirm(admin.getEmail(),id);assertThat(charges.findById(id).orElseThrow().getStatus()).isEqualTo("PAID");
 }
 @Test void adminCanBillTheCurrentMonthFromThePage()throws Exception{
  mvc.perform(post("/admin/revenue/bill").with(user(admin.getEmail()).roles("ADMIN")).with(csrf())).andExpect(redirectedUrl("/admin/revenue"))
    .andExpect(flash().attribute("success","Không có chủ sân nào cần lập thêm phí tháng này."));
  config("100000");
  mvc.perform(post("/admin/revenue/bill").with(user(admin.getEmail()).roles("ADMIN")).with(csrf())).andExpect(redirectedUrl("/admin/revenue"))
    .andExpect(flash().attribute("success","Đã lập phí duy trì tháng này cho 1 chủ sân."));
  assertThat(fee(owner,DEC)).isPresent();
  mvc.perform(post("/admin/revenue/settings").param("monthlyAmount","120000").param("dueDay","15").param("bankCode","VCB").param("bankAccountNo","0123456789").param("bankAccountName","SAN NHA TEST")
    .with(user(admin.getEmail()).roles("ADMIN")).with(csrf())).andExpect(redirectedUrl("/admin/revenue/settings"));
  assertThat(fees.offer()).isEqualTo(new FeeService.Offer(new BigDecimal("120000"),15));
  // khoản tháng này chưa trả nên đổi theo mức và ngày hạn mới
  assertThat(fee(owner,DEC).orElseThrow().getAmount()).isEqualByComparingTo("120000");assertThat(fee(owner,DEC).orElseThrow().getDueAt()).isEqualTo(LocalDateTime.parse("2026-12-15T23:59:59"));
 }
 @Test void adminConfirmsCollectedMoneyDirectlyWithoutWaitingForTheOwnerOrTheDueDate()throws Exception{
  config("200000");var a=approve(register());var first=fee(a,DEC).orElseThrow();assertThat(read(a).canManageCourts()).isFalse();
  // chủ sân chưa báo chuyển khoản, chưa tới hạn: admin thu trực tiếp rồi xác nhận ngay
  fees.confirm(admin.getEmail(),first.id);fees.confirm(admin.getEmail(),first.id);
  var paid=charges.findById(first.id).orElseThrow();assertThat(paid.getStatus()).isEqualTo("PAID");assertThat(paid.confirmedBy).isEqualTo(admin.getId());
  assertThat(events.countByChargeIdAndAction(first.id,"REPORTED")).isZero();assertThat(events.countByChargeIdAndAction(first.id,"PAID")).isEqualTo(1);
  assertThat(read(a).canManageCourts()).isTrue();
  fees.billCurrentMonth((Long)null);long legacy=fee(owner,DEC).orElseThrow().id;
  mvc.perform(get("/admin/revenue/charges/"+legacy).with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk())
    .andExpect(content().string(org.hamcrest.Matchers.containsString("Xác nhận đã thu đủ tiền")));
  at("2026-12-12T00:00:00Z");assertThat(fees.overdue(admin.getEmail())).extracting(o->o.charge().id).containsExactly(legacy);
  mvc.perform(get("/admin/revenue").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk())
    .andExpect(content().string(org.hamcrest.Matchers.containsString("/admin/revenue/charges/"+legacy+"/confirm?from=list")));
  mvc.perform(post("/admin/revenue/charges/"+legacy+"/confirm").param("from","list").with(user(admin.getEmail()).roles("ADMIN")).with(csrf()))
    .andExpect(redirectedUrl("/admin/revenue"));
  assertThat(charges.findById(legacy).orElseThrow().getStatus()).isEqualTo("PAID");assertThat(fees.overdue(admin.getEmail())).isEmpty();
  // khoản không phải thu thì không xác nhận được
  fees.configure(admin.getEmail(),java.math.BigDecimal.ZERO,10,"","","");var free=fee(approve(register("free-fee-owner@test.vn")),DEC).orElseThrow();
  assertThat(free.getStatus()).isEqualTo("WAIVED");assertThatThrownBy(()->fees.confirm(admin.getEmail(),free.id)).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void ownerAndAdminPagesShareTheSamePaymentStateAndIgnoreForgedAmounts()throws Exception{
  config("100000");fees.billCurrentMonth((Long)null);long id=fee(owner,DEC).orElseThrow().id;
  mvc.perform(post("/owner/fees/"+id+"/report").with(user(owner.getEmail()).roles("OWNER")).with(csrf()).param("amount","1").param("confirmedBy",owner.getId().toString()))
    .andExpect(redirectedUrl("/owner/fees/"+id));
  mvc.perform(get("/admin/revenue").param("state","REPORTED").with(user(admin.getEmail()).roles("ADMIN")))
    .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("100.000 VNĐ")));
  mvc.perform(post("/admin/revenue/charges/"+id+"/confirm").with(user(owner.getEmail()).roles("OWNER")).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/admin/revenue/charges/"+id+"/confirm").with(user(admin.getEmail()).roles("ADMIN")).with(csrf()))
    .andExpect(redirectedUrl("/admin/revenue/charges/"+id));
  mvc.perform(get("/owner/fees/"+id).with(user(owner.getEmail()).roles("OWNER")))
    .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Đã xác nhận thanh toán")));
  assertThat(charges.findById(id).orElseThrow().amount).isEqualByComparingTo("100000");
  assertThat(charges.findById(id).orElseThrow().confirmedBy).isEqualTo(admin.getId());
 }
 @Test void registrationCannotForgeExemptionOrFeeAmount()throws Exception{
  config("120000");
  mvc.perform(TestOwnerDocuments.signup().with(csrf()).param("name","Fee Registration").param("email","forged-fee@test.vn")
    .param("phone","0902233445").param("password","Password123!").param("ownerTermsAccepted","true").param("ownerTermsVersion",OwnerTerms.VERSION)
    .param("openingFeeStatus","EXEMPT_LEGACY").param("monthlyAmount","0"))
    .andExpect(redirectedUrl("/login?owner_registered"));
  var a=approve(accounts.findByEmail("forged-fee@test.vn").orElseThrow());assertThat(a.getOpeningFeeStatus()).isEqualTo("DUE");
  assertThat(fee(a,DEC).orElseThrow().amount).isEqualByComparingTo("120000");
  mvc.perform(get("/register/owner")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("120.000 VNĐ/tháng")));
 }
 @Test void changingTheFeeUpdatesUnpaidChargesButNotReportedOrPaidOnes()throws Exception{
  config("120000");var unpaid=approve(register());var reported=approve(register("reported-fee-owner@test.vn"));var paid=approve(register("paid-fee-owner@test.vn"));
  var before=fee(unpaid,DEC).orElseThrow();
  fees.report(reported.getEmail(),fee(reported,DEC).orElseThrow().id);fees.confirm(admin.getEmail(),fee(paid,DEC).orElseThrow().id);
  at("2026-12-09T03:00:00Z");
  mvc.perform(post("/admin/revenue/settings").with(user(admin.getEmail()).roles("ADMIN")).with(csrf()).param("monthlyAmount","150000").param("dueDay","5")
    .param("bankCode","BIDV").param("bankAccountNo","1111111111").param("bankAccountName","OTHER TEST ACCOUNT"))
    .andExpect(redirectedUrl("/admin/revenue/settings")).andExpect(flash().attribute("success","Đã lưu cấu hình phí và cập nhật 1 khoản chưa thanh toán theo mức mới."));
  var after=fee(unpaid,DEC).orElseThrow();
  assertThat(after.getStatus()).isEqualTo("DUE");assertThat(after.amount).isEqualByComparingTo("150000");assertThat(after.bankCode).isEqualTo("BIDV");
  // ngày hạn mới (5/12) đã qua nên chủ sân vẫn có 3 ngày kể từ lúc đổi
  assertThat(after.getDueAt()).isEqualTo(LocalDateTime.parse("2026-12-12T10:00"));
  assertThat(after.transferNote()).isEqualTo(before.transferNote());assertThat(after.qrUrl()).contains("BIDV-1111111111-compact2.png?amount=150000","addInfo=SN+PHI+");
  assertThat(fees.detail(unpaid.getEmail(),after.id,false).history()).extracting(FeeEvent::actionLabel).contains("Đổi số tiền, hạn nộp hoặc tài khoản nhận theo mức phí mới");
  assertThat(fees.open(unpaid.getId())).extracting(c->c.amount).allMatch(v->v.compareTo(new BigDecimal("150000"))==0);
  var r=fee(reported,DEC).orElseThrow();assertThat(r.getStatus()).isEqualTo("REPORTED");assertThat(r.amount).isEqualByComparingTo("120000");assertThat(r.bankCode).isEqualTo("VCB");
  var p=fee(paid,DEC).orElseThrow();assertThat(p.getStatus()).isEqualTo("PAID");assertThat(p.amount).isEqualByComparingTo("120000");
  // lưu lại đúng cấu hình đó thì không có gì để đổi
  assertThat(fees.configure(admin.getEmail(),new BigDecimal("150000"),5,"BIDV","1111111111","OTHER TEST ACCOUNT")).isZero();
  // đổi riêng ngân hàng: hạn nộp giữ nguyên
  assertThat(fees.configure(admin.getEmail(),new BigDecimal("150000"),5,"VCB","0123456789","SAN NHA TEST")).isEqualTo(1);
  assertThat(fee(unpaid,DEC).orElseThrow().bankCode).isEqualTo("VCB");assertThat(fee(unpaid,DEC).orElseThrow().getDueAt()).isEqualTo(LocalDateTime.parse("2026-12-12T10:00"));
  // phí về 0: khoản chưa trả được miễn và chủ sân mới dùng được tài khoản
  assertThat(read(unpaid).getOpeningFeeStatus()).isEqualTo("DUE");assertThat(read(unpaid).canManageCourts()).isFalse();
  assertThat(fees.configure(admin.getEmail(),BigDecimal.ZERO,5,"","","")).isEqualTo(1);
  var waived=fee(unpaid,DEC).orElseThrow();assertThat(waived.getStatus()).isEqualTo("WAIVED");assertThat(waived.amount).isEqualByComparingTo("0");
  assertThat(read(unpaid).getOpeningFeeStatus()).isEqualTo("NOT_REQUIRED");assertThat(read(unpaid).canManageCourts()).isTrue();
  assertThat(events.countByChargeIdAndAction(waived.id,"UPDATED")).isEqualTo(1);
  assertThat(fee(reported,DEC).orElseThrow().getStatus()).isEqualTo("REPORTED");
 }
 @Test void rejectedApplicationIsNeverCharged(){
  config("100000");var a=register();var saved=read(a);saved.setEmailVerified(true);accounts.saveAndFlush(saved);
  approvals.decide(admin.getEmail(),a.getId(),"REJECTED","Hồ sơ chưa đáp ứng điều kiện");
  approvals.decide(admin.getEmail(),a.getId(),"REJECTED","Hồ sơ chưa đáp ứng điều kiện");
  assertThat(charges.count()).isZero();assertThat(fees.billCurrentMonth((Long)null)).isEqualTo(1);assertThat(fee(a,DEC)).isEmpty();
  var totals=fees.dashboard(admin.getEmail(),a.getId(),"","","",0).totals();assertThat(totals.getReceivable()).isEqualByComparingTo("0");assertThat(totals.getCollected()).isEqualByComparingTo("0");
 }
 @Test void legacyOpeningAndCommissionChargesStayReadable(){
  var c=new FeeCharge();c.ownerId=owner.getId();c.kind="MONTHLY";c.periodKey="2026-10";c.monthKey="2026-10";c.amount=new BigDecimal("5000");c.revenue=new BigDecimal("100000");c.rate=new BigDecimal("5");c.status="PAID";c.createdAt=LocalDateTime.now(clock);charges.saveAndFlush(c);
  var o=new FeeCharge();o.ownerId=owner.getId();o.kind="OPENING";o.periodKey="ONCE";o.monthKey="2026-09";o.amount=new BigDecimal("50000");o.status="PAID";o.createdAt=LocalDateTime.now(clock);charges.saveAndFlush(o);
  assertThat(c.kindLabel()).isEqualTo("Chiết khấu tháng (cũ)");assertThat(o.kindLabel()).isEqualTo("Phí mở tài khoản (cũ)");assertThat(c.overdueAt(LocalDateTime.now(clock))).isFalse();
  var t=fees.dashboard(admin.getEmail(),null,"","","",0).totals();assertThat(t.getLegacyCollected()).isEqualByComparingTo("55000");assertThat(t.getMaintenanceCollected()).isEqualByComparingTo("0");
  assertThat(fees.detail(owner.getEmail(),c.id,false).charge().kind).isEqualTo("MONTHLY");
 }
}
