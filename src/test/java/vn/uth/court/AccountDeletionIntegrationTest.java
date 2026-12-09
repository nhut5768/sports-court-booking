package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;

@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","app.upload-dir=${java.io.tmpdir}/sannha-permanent-${random.uuid}","spring.datasource.url=jdbc:h2:mem:accountdeletion;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class AccountDeletionIntegrationTest {
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts;
 @Autowired BookingRepository bookings; @Autowired AdminAccountService admin;
 @Autowired BookingService booking; @Autowired MockMvc mvc; @Autowired PasswordEncoder passwords;
 @Autowired AdminAuditRepository audit; @Autowired FeeChargeRepository fees;
 @Autowired FeeChargeItemRepository feeItems;
 @Autowired GoogleAccountService google; @Autowired EmailOtpService otp;
 @Autowired EmailOtpRepository codes; @Autowired AccountService accountService;
 @Autowired CourtMessagingService chat; @Autowired CourtConversationRepository conversations;
 @Autowired CourtChatMessageRepository messages; @Autowired CourtChatEvents events;
 @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired ImageStorageService storage;
 @Autowired AccountFileCleanup cleanup;
 @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
 Account operator,owner,customer; Court court;
 static final String PASSWORD="DeletionTestPassword123!";
 Account account(String role){var a=new Account();a.setName("Test "+role);a.setEmail(UUID.randomUUID()+"@delete.test");a.setRole(role);a.setPassword(passwords.encode(PASSWORD));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);}
 @BeforeEach void setup(){
  operator=account("ADMIN");owner=account("OWNER");customer=account("CUSTOMER");customer.setPhone("09"+String.format("%08d",customer.getId()));accounts.saveAndFlush(customer);
  court=new Court();court.setOwner(owner);court.setName("Deletion "+UUID.randomUUID());court.setAddress("Test address");court.setArea("Thủ Đức");court.setSport("Cầu lông");court.setOpenHour(6);court.setCloseHour(23);court.setPrice(new BigDecimal("100000"));court.setMinPrice(new BigDecimal("100000"));court.setActive(true);court=courts.saveAndFlush(court);
 }
 Account read(Account a){return accounts.findById(a.getId()).orElseThrow();}
 Booking historic(String state){var b=new Booking();b.setCourt(court);b.setCustomer(customer);b.setStatus(state);b.setPlayDate(booking.today().minusDays(40));b.setStartHour(18);b.setAmount(new BigDecimal("100000"));b.setDepositAmount(new BigDecimal("50000"));if(!state.equals("CANCELLED"))b.setDepositConfirmedAt(booking.now().minusDays(41));b.setCreatedAt(booking.now().minusDays(42));return bookings.saveAndFlush(b);}
 @Test void rolesCsrfSelfAndAdminAreProtected()throws Exception{
  String path="/admin/accounts/"+customer.getId()+"/delete";
  for(var actor:List.of(owner,customer)){
   mvc.perform(post(path).with(user(actor.getEmail()).roles(actor.getRole())).with(csrf()).param("confirmationEmail",customer.getEmail())).andExpect(status().isForbidden());
   assertThatThrownBy(()->admin.delete(actor.getEmail(),customer.getId(),customer.getEmail())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  }
  mvc.perform(post(path).with(user(operator.getEmail()).roles("ADMIN")).param("confirmationEmail",customer.getEmail())).andExpect(status().isForbidden());
  assertThatThrownBy(()->admin.delete(operator.getEmail(),operator.getId(),operator.getEmail())).isInstanceOf(IllegalArgumentException.class);
  var other=account("ADMIN");assertThatThrownBy(()->admin.delete(operator.getEmail(),other.getId(),other.getEmail())).isInstanceOf(IllegalArgumentException.class);
  for(String reason:List.of(""," ","x".repeat(251)))assertThatThrownBy(()->admin.delete(operator.getEmail(),customer.getId(),reason)).isInstanceOf(IllegalArgumentException.class);
  assertThat(read(customer).isDeleted()).isFalse();
 }
 @ParameterizedTest @ValueSource(strings={"PENDING_DEPOSIT","DEPOSIT_SENT","CONFIRMED","UNKNOWN_UNFINISHED"})
 void unfinishedBookingsBlockBothPartiesWithoutChangingMoney(String status){
  var b=historic(status);
  for(var a:List.of(customer,owner))assertThatThrownBy(()->admin.delete(operator.getEmail(),a.getId(),a.getEmail())).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("#"+b.getId()).hasMessageContaining(b.statusLabel());
  assertThat(bookings.findById(b.getId()).orElseThrow().getStatus()).isEqualTo(status);assertThat(read(owner).isDeleted()).isFalse();
 }
 @ParameterizedTest @ValueSource(strings={"DUE","REPORTED"})
 void outstandingFeesBlockDeletion(String state){
  var f=new FeeCharge();f.ownerId=owner.getId();f.kind="MONTHLY";f.periodKey="2020-01";f.monthKey="2020-01";f.amount=BigDecimal.TEN;f.revenue=BigDecimal.valueOf(100);f.rate=BigDecimal.TEN;f.status=state;f.createdAt=booking.now();fees.saveAndFlush(f);
  assertThatThrownBy(()->admin.delete(operator.getEmail(),owner.getId(),owner.getEmail())).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("#"+f.id).hasMessageContaining(f.statusLabel());
  assertThat(fees.findById(f.id).orElseThrow().status).isEqualTo(state);
 }
 @Test void unassessedRevenueBlocksBothParties(){
  historic("COMPLETED");
  for(var a:List.of(owner,customer))assertThatThrownBy(()->admin.delete(operator.getEmail(),a.getId(),a.getEmail())).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void cancelledDepositNeedsExplicitSettlement(){
  var b=historic("CANCELLED");b.setDepositSentAt(booking.now().minusDays(40));b.setDepositConfirmedAt(booking.now().minusDays(40));bookings.saveAndFlush(b);
  for(var a:List.of(owner,customer))assertThatThrownBy(()->admin.delete(operator.getEmail(),a.getId(),a.getEmail())).isInstanceOf(IllegalArgumentException.class);
  assertThat(bookings.findById(b.getId()).orElseThrow().getDepositConfirmedAt()).isNotNull();
 }
 @Test void permanentlyDeletesHistoryAndAllowsFreshRegistration()throws Exception{
  var b=historic("CANCELLED");
  long thread=chat.openOwner(owner.getId(),customer.getEmail());
  chat.send(thread,customer.getEmail(),UUID.randomUUID().toString(),"Private message",false);
  var login=mvc.perform(post("/login").with(csrf()).param("username",customer.getEmail()).param("password",PASSWORD)).andReturn();
  var session=(MockHttpSession)login.getRequest().getSession();
  admin.delete(operator.getEmail(),customer.getId(),customer.getEmail());
  assertThat(accounts.findById(customer.getId())).isEmpty();
  assertThat(bookings.findById(b.getId())).isEmpty();
  assertThat(conversations.findById(thread)).isEmpty();
  assertThat(courts.findById(court.getId())).isPresent();
  assertThat(accounts.findById(owner.getId())).isPresent();
  var form=new RegistrationForm();form.setName("Fresh customer");form.setEmail(customer.getEmail());form.setPhone(customer.getPhone());form.setPassword(PASSWORD);
  var fresh=accountService.register(form);
  assertThat(fresh.getId()).isNotEqualTo(customer.getId());
  assertThat(fresh.requiresEmailOtp()).isTrue();
  assertThat(session.isInvalid()).isTrue();
  mvc.perform(get("/account").with(user(new AccountPasswordPrincipal(customer)))).andExpect(redirectedUrl("/login?session_expired"));
  mvc.perform(get("/admin/audit").with(user(operator.getEmail()).roles("ADMIN"))).andExpect(status().isOk());
 }
 @Test void googleStartsNewIdentityAndOtpAfterDeletion(){
  customer.setGoogleSub("sub-"+customer.getId());accounts.saveAndFlush(customer);
  admin.delete(operator.getEmail(),customer.getId(),customer.getEmail());
  var token=OidcIdToken.withTokenValue("test").subject(customer.getGoogleSub()).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).claim("email",customer.getEmail()).claim("email_verified",true).build();
  var fresh=google.resolve(new DefaultOidcUser(List.of(),token));
  assertThat(fresh.getId()).isNotEqualTo(customer.getId());
  assertThat(fresh.requiresEmailOtp()).isTrue();assertThat(fresh.getPhone()).isNull();
  assertThatThrownBy(()->otp.confirm(fresh.getEmail(),"VERIFY","123456",null,null)).isInstanceOf(IllegalArgumentException.class);
  var code=new EmailOtp();code.accountId=fresh.getId();code.email=fresh.getEmail();code.purpose="VERIFY";code.codeHash=passwords.encode("654321");code.sentAt=Instant.now();code.expiresAt=Instant.now().plusSeconds(300);codes.saveAndFlush(code);
  otp.confirm(fresh.getEmail(),"VERIFY","654321",null,null);
  assertThat(read(fresh).requiresEmailOtp()).isFalse();
 }
 @Test void ownerRegistrationNeedsNewConsentOtpApprovalAndConfiguredFee(){
  owner.setPhone("08"+String.format("%08d",owner.getId()));accounts.saveAndFlush(owner);
  var oldCode=new EmailOtp();oldCode.accountId=owner.getId();oldCode.email=owner.getEmail();oldCode.purpose="VERIFY";oldCode.codeHash=passwords.encode("123456");oldCode.sentAt=Instant.now();oldCode.expiresAt=Instant.now().plusSeconds(300);codes.saveAndFlush(oldCode);
  admin.delete(operator.getEmail(),owner.getId(),owner.getEmail());
  assertThat(codes.findById(oldCode.id)).isEmpty();
  db.update("update fee_settings set monthly_amount=120000,bank_code='VCB',bank_account_no='0123456789',bank_account_name='SAN NHA TEST' where id=1");
  try{
   var form=new RegistrationForm();form.setName("Fresh owner");form.setEmail(owner.getEmail());form.setPhone(owner.getPhone());form.setPassword(PASSWORD);
   assertThatThrownBy(()->accountService.registerOwner(form,TestOwnerDocuments.files())).isInstanceOf(IllegalArgumentException.class);
   form.setOwnerTermsAccepted(true);form.setOwnerTermsVersion(OwnerTerms.VERSION);
   var fresh=accountService.registerOwner(form,TestOwnerDocuments.files());
   assertThat(fresh.getId()).isNotEqualTo(owner.getId());assertThat(fresh.requiresEmailOtp()).isTrue();
   assertThat(fresh.getOwnerApprovalStatus()).isEqualTo("PENDING");assertThat(fresh.canManageCourts()).isFalse();
   assertThat(fresh.getOpeningFeeStatus()).isEqualTo("ASSESSING");assertThat(courts.countByOwnerId(fresh.getId())).isZero();
   assertThat(fresh.getGoogleSub()).isNull();
   assertThatThrownBy(()->otp.confirm(fresh.getEmail(),"VERIFY","123456",null,null)).isInstanceOf(IllegalArgumentException.class);
  }finally{db.update("update fee_settings set monthly_amount=0,bank_code=null,bank_account_no=null,bank_account_name=null where id=1");}
 }
 @Test void deletesLegacySoftDeletedOwnerWithoutTouchingOtherOwner(){
  var another=account("OWNER");
  owner.softDelete(operator.getId(),"legacy");accounts.saveAndFlush(owner);
  admin.delete(operator.getEmail(),owner.getId(),owner.getEmail());
  assertThat(accounts.findById(owner.getId())).isEmpty();assertThat(courts.findById(court.getId())).isEmpty();
  assertThat(accounts.findById(another.getId())).isPresent();
 }
 @ParameterizedTest @ValueSource(booleans={false,true})
 void adminFormDeletionReleasesIdentityAndOwnerSignupStartsFresh(boolean legacy)throws Exception{
  owner.setPhone("08"+String.format("%08d",owner.getId()));
  owner.setEmailVerified(true);owner.setOtpVerifiedEmail(owner.getEmail());
  owner.setOwnerApprovalRequired(true);owner.setOwnerApprovalStatus("APPROVED");
  owner.setOwnerReviewedBy(operator.getId());owner.setOwnerReviewedAt(booking.now());
  if(legacy)owner.softDelete(operator.getId(),"legacy deletion");
  accounts.saveAndFlush(owner);
  // Reproduce the reserved identity, including the old soft-delete behavior.
  mvc.perform(TestOwnerDocuments.signup().with(csrf()).param("name","Fresh owner")
      .param("email",owner.getEmail().toUpperCase(Locale.ROOT)).param("phone",owner.getPhone())
      .param("password",PASSWORD).param("ownerTermsAccepted","true").param("ownerTermsVersion",OwnerTerms.VERSION))
      .andExpect(status().isOk()).andExpect(model().attributeHasErrors("form"));
  String path="/admin/accounts/"+owner.getId();
  var actor=user(operator.getEmail()).roles("ADMIN");
  var session=(MockHttpSession)mvc.perform(get(path).with(actor)).andExpect(status().isOk())
      .andReturn().getRequest().getSession();
  mvc.perform(post(path+"/delete").session(session).with(actor).with(csrf()).param("confirmationEmail",owner.getEmail()))
      .andExpect(redirectedUrl("/admin/accounts")).andExpect(flash().attribute("success","Đã lưu thay đổi."));
  assertThat(accounts.findById(owner.getId())).isEmpty();
  assertThat(accounts.existsByPhone(owner.getPhone())).isFalse();
  mvc.perform(TestOwnerDocuments.signup().with(csrf()).param("name","Fresh owner")
      .param("email",owner.getEmail().toUpperCase(Locale.ROOT)).param("phone",owner.getPhone())
      .param("password",PASSWORD).param("ownerTermsAccepted","true").param("ownerTermsVersion",OwnerTerms.VERSION)
      .param("role","ADMIN").param("emailVerified","true").param("ownerApprovalStatus","APPROVED"))
      .andExpect(redirectedUrl("/login?owner_registered"));
  var fresh=accounts.findByEmail(owner.getEmail()).orElseThrow();
  assertThat(fresh.getId()).isNotEqualTo(owner.getId());assertThat(fresh.getRole()).isEqualTo("OWNER");
  assertThat(fresh.requiresEmailOtp()).isTrue();assertThat(fresh.getOtpVerifiedEmail()).isNull();
  assertThat(fresh.getOwnerApprovalStatus()).isEqualTo("PENDING");
  assertThat(fresh.getOwnerReviewedBy()).isNull();assertThat(fresh.getOwnerReviewedAt()).isNull();
  assertThat(fresh.canManageCourts()).isFalse();assertThat(courts.countByOwnerId(fresh.getId())).isZero();
  // Phone uniqueness still applies independently of email for existing accounts.
  mvc.perform(TestOwnerDocuments.signup().with(csrf()).param("name","Duplicate phone")
      .param("email",UUID.randomUUID()+"@delete.test").param("phone",fresh.getPhone())
      .param("password",PASSWORD).param("ownerTermsAccepted","true").param("ownerTermsVersion",OwnerTerms.VERSION))
      .andExpect(status().isOk()).andExpect(model().attributeHasErrors("form"));
 }
 @Test void settledOwnerDeletionRemovesCompleteDependencyGraph(){
  var b=historic("COMPLETED");
  var f=new FeeCharge();f.ownerId=owner.getId();f.kind="MONTHLY";f.periodKey="2020-01";f.monthKey="2020-01";f.amount=BigDecimal.TEN;f.revenue=b.getAmount();f.rate=BigDecimal.TEN;f.status="PAID";f.createdAt=booking.now();fees.saveAndFlush(f);
  var item=new FeeChargeItem();item.chargeId=f.id;item.bookingId=b.getId();item.courtId=court.getId();item.playDate=b.getPlayDate();item.amount=b.getAmount();feeItems.saveAndFlush(item);
  db.update("insert into fee_events(charge_id,actor_id,action,created_at) values (?,?,'REPORTED',CURRENT_TIMESTAMP)",f.id,owner.getId());
  db.update("insert into price_rules(court_id,start_hour,end_hour,price) values (?,6,12,100000)",court.getId());
  db.update("insert into blocked_slots(court_id,play_date,start_hour,slot_key) values (?,CURRENT_DATE,7,?)",court.getId(),"test:"+court.getId());
  db.update("insert into notifications(account_id,booking_id,message,created_at) values (?,?,'private',CURRENT_TIMESTAMP)",customer.getId(),b.getId());
  db.update("insert into reviews(booking_id,court_id,customer_id,rating,comment,created_at,updated_at) values (?,?,?,5,'private',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",b.getId(),court.getId(),customer.getId());
  var preview=admin.deletionPreview(operator.getEmail(),owner.getId());
  assertThat(preview.get("price_rules")).isEqualTo(1);assertThat(preview.get("fee_charge_items")).isEqualTo(1);
  admin.deleteConfirmed(operator.getEmail(),owner.getId(),owner.getEmail(),preview);
  assertThat(accounts.findById(customer.getId())).isPresent();assertThat(courts.findById(court.getId())).isEmpty();assertThat(bookings.findById(b.getId())).isEmpty();
  assertThat(fees.findById(f.id)).isEmpty();assertThat(feeItems.findById(item.id)).isEmpty();
  assertThat(db.queryForObject("select count(*) from reviews where booking_id=?",Long.class,b.getId())).isZero();
  assertThat(db.queryForObject("select count(*) from notifications where booking_id=?",Long.class,b.getId())).isZero();
 }
 long match(Account host,Court on){
  db.update("insert into play_matches(court_id,play_date,start_hour,end_hour,total_amount,host_id,level,slots_needed,accepted_count,cost_per_person,status,created_at,updated_at) values (?,CURRENT_DATE,18,20,200000,?,'ANY',4,1,50000,'CLOSED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",on.getId(),host.getId());
  return db.queryForObject("select max(id) from play_matches",Long.class);
 }
 @Test void deletionRemovesMatchesAndPlayerRowsInDependencyOrder(){
  long id=match(owner,court);
  db.update("insert into blocked_slots(court_id,play_date,start_hour,slot_key,match_id) values (?,CURRENT_DATE,18,?,?)",court.getId(),"match:"+id,id);
  db.update("insert into play_match_members(match_id,account_id,status,created_at,forfeited) values (?,?,'ACCEPTED',CURRENT_TIMESTAMP,false)",id,customer.getId());
  db.update("insert into play_match_messages(match_id,sender_id,content,sent_at) values (?,?,'hẹn 18h',CURRENT_TIMESTAMP)",id,customer.getId());
  var preview=admin.deletionPreview(operator.getEmail(),owner.getId());
  assertThat(preview.get("play_matches")).isEqualTo(1);assertThat(preview.get("play_match_members")).isEqualTo(1);assertThat(preview.get("play_match_messages")).isEqualTo(1);assertThat(preview.get("blocked_slots")).isEqualTo(1);
  admin.deleteConfirmed(operator.getEmail(),owner.getId(),owner.getEmail(),preview);
  assertThat(db.queryForObject("select count(*) from play_matches where id=?",Long.class,id)).isZero();
  assertThat(db.queryForObject("select count(*) from play_match_members where match_id=?",Long.class,id)).isZero();
  assertThat(db.queryForObject("select count(*) from blocked_slots where match_id=?",Long.class,id)).isZero();
  assertThat(accounts.findById(customer.getId())).isPresent();
  // A deleted player leaves another owner's match without touching it.
  var other=account("OWNER");var otherCourt=new Court();otherCourt.setOwner(other);otherCourt.setName("Other "+UUID.randomUUID());otherCourt.setAddress("x");otherCourt.setArea("Thủ Đức");otherCourt.setSport("Cầu lông");otherCourt.setOpenHour(6);otherCourt.setCloseHour(23);otherCourt.setPrice(new BigDecimal("100000"));otherCourt.setMinPrice(new BigDecimal("100000"));otherCourt.setActive(true);otherCourt=courts.saveAndFlush(otherCourt);
  long kept=match(other,otherCourt);
  db.update("insert into play_match_members(match_id,account_id,status,created_at,forfeited) values (?,?,'LEFT',CURRENT_TIMESTAMP,false)",kept,customer.getId());
  admin.delete(operator.getEmail(),customer.getId(),customer.getEmail());
  assertThat(db.queryForObject("select count(*) from play_matches where id=?",Long.class,kept)).isEqualTo(1);
  assertThat(db.queryForObject("select count(*) from play_match_members where match_id=?",Long.class,kept)).isZero();
 }
 @Test void confirmationRequiresPreviewAndDetectsChangedCounts()throws Exception{
  String path="/admin/accounts/"+customer.getId();
  var actor=user(operator.getEmail()).roles("ADMIN");
  mvc.perform(post(path+"/delete").with(actor).with(csrf()).param("confirmationEmail",customer.getEmail()))
      .andExpect(status().is3xxRedirection());
  assertThat(accounts.findById(customer.getId())).isPresent();
  var session=(MockHttpSession)mvc.perform(get(path).with(actor)).andExpect(status().isOk()).andReturn().getRequest().getSession();
  historic("CANCELLED");
  mvc.perform(post(path+"/delete").session(session).with(actor).with(csrf()).param("confirmationEmail",customer.getEmail())).andExpect(status().is3xxRedirection());
  assertThat(accounts.findById(customer.getId())).isPresent();
  mvc.perform(get(path).session(session).with(actor)).andExpect(status().isOk());
  mvc.perform(post(path+"/delete").session(session).with(actor).with(csrf()).param("confirmationEmail","wrong@test.vn")).andExpect(status().is3xxRedirection());
  assertThat(accounts.findById(customer.getId())).isPresent();
  mvc.perform(post(path+"/delete").session(session).with(actor).with(csrf()).param("confirmationEmail",customer.getEmail())).andExpect(redirectedUrl("/admin/accounts"));
  assertThat(accounts.findById(customer.getId())).isEmpty();
 }
 @Test void rollbackKeepsAccountFilesAndAuditThenCommittedCleanupRemovesPrivateFile(){
  String name=UUID.randomUUID()+".png";
  var image=new org.springframework.mock.web.MockMultipartFile("file",name,"image/png",new byte[]{(byte)137,80,78,71,13,10,26,10});
  storage.writePaymentQr(owner.getId(),name,image);
  owner.setPaymentQr(name);accounts.saveAndFlush(owner);
  long auditBefore=audit.count();
  new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status->{
   admin.delete(operator.getEmail(),owner.getId(),owner.getEmail());
   status.setRollbackOnly();return null;
  });
  assertThat(accounts.findById(owner.getId())).isPresent();assertThat(audit.count()).isEqualTo(auditBefore);
  assertThat(storage.resolvePaymentQr(owner.getId(),name)).exists();
  assertThat(db.queryForObject("select count(*) from account_file_cleanup where object_key=?",Long.class,"payment-qr/"+owner.getId()+"/"+name)).isZero();
  admin.delete(operator.getEmail(),owner.getId(),owner.getEmail());
  assertThat(storage.resolvePaymentQr(owner.getId(),name)).exists();
  cleanup.clean();
  assertThatThrownBy(()->storage.resolvePaymentQr(owner.getId(),name)).isInstanceOf(NotFoundException.class);
  var last=audit.findAllByOrderByIdDesc(org.springframework.data.domain.PageRequest.of(0,1)).getContent().getFirst();
  assertThat(last.getTargetId()).isNull();assertThat(last.getDetail()).isEqualTo("permanent deletion");
 }
 @Test void existingSseIsClosedAfterDeletionCommits()throws Exception{
  var login=mvc.perform(post("/login").with(csrf()).param("username",customer.getEmail()).param("password",PASSWORD)).andReturn();
  var session=(MockHttpSession)login.getRequest().getSession();
  var stream=mvc.perform(get("/api/messages/events").session(session)).andExpect(request().asyncStarted()).andReturn();
  admin.delete(operator.getEmail(),customer.getId(),customer.getEmail());
  stream.getAsyncResult(2000);
  assertThat(session.isInvalid()).isTrue();
  mvc.perform(get("/api/messages/events").with(user(customer.getEmail()).roles("CUSTOMER"))).andExpect(status().isUnauthorized());
 }
 @ParameterizedTest @ValueSource(strings={"CUSTOMER","OWNER"})
 void concurrentBookingAndDeleteCannotBothSucceed(String role)throws Exception{
  var target=role.equals("OWNER")?owner:customer;
   var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
   try{
    var deletion=pool.submit(()->{start.await();try{admin.delete(operator.getEmail(),target.getId(),target.getEmail());return true;}catch(IllegalArgumentException e){return false;}});
    var reservation=pool.submit(()->{start.await();try{booking.book(court.getId(),booking.today().plusDays(1),18,customer);return true;}catch(IllegalArgumentException|NotFoundException|org.springframework.security.access.AccessDeniedException e){return false;}});
    start.countDown();assertThat(List.of(deletion.get(15,TimeUnit.SECONDS),reservation.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
   }finally{pool.shutdownNow();}
 }
}
