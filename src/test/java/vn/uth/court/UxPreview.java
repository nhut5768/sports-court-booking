package vn.uth.court;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.springframework.boot.SpringApplication;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Isolated demo fixture for browser QA; never included in the production JAR. */
public class UxPreview {
 public static void main(String[] args){
  var app=new SpringApplication(CourtApplication.class);app.setAdditionalProfiles("demo");
  var context=app.run(args);
  new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(status->{
   var accounts=context.getBean(AccountRepository.class);var encoder=context.getBean(PasswordEncoder.class);
   for(String role:java.util.List.of("OWNER","CUSTOMER","ADMIN")){
    String email=role.equals("OWNER")?"owner@demo.vn":role.equals("CUSTOMER")?"guest@demo.vn":"admin@demo.vn";
    var a=accounts.findByEmail(email).orElseGet(Account::new);a.setEmail(email);a.setName("Kiểm thử "+role);a.setRole(role);a.setPassword(encoder.encode("Demo@12345"));a.setEmailVerified(true);a.setOwnerTermsVersion(OwnerTerms.VERSION);a.setOwnerTermsAcceptedAt(LocalDateTime.now(AppConstants.ZONE));accounts.saveAndFlush(a);
   }
   var owner=accounts.findByEmail("owner@demo.vn").orElseThrow();
   var venues=context.getBean(VenueRepository.class);var courts=context.getBean(CourtRepository.class);
   for(var c:courts.findByOwnerIdOrderByIdDesc(owner.getId())){
    var v=new Venue();v.setOwner(owner);v.setName(c.getName());v.setAddress(c.getAddress());v.setArea(c.getArea());venues.saveAndFlush(v);c.setVenue(v);
   }
   var customer=accounts.findByEmail("guest@demo.vn").orElseThrow();var bookings=context.getBean(BookingRepository.class);
   var court=courts.findByOwnerIdOrderByIdDesc(owner.getId()).getFirst();
   for(int i=0;i<3;i++){
    var b=new Booking();b.setCourt(court);b.setCustomer(customer);b.setPlayDate(java.time.LocalDate.now(AppConstants.ZONE).plusDays(1));b.setStartHour(17+i);b.setAmount(new BigDecimal("180000"));b.setDepositAmount(new BigDecimal("90000"));b.setStatus(java.util.List.of("PENDING_DEPOSIT","DEPOSIT_SENT","CONFIRMED").get(i));b.setHoldUntil(LocalDateTime.now(AppConstants.ZONE).plusHours(1));b.setCreatedAt(LocalDateTime.now(AppConstants.ZONE));b.setActiveSlotKey(BookingService.key(court.getId(),b.getPlayDate(),b.getStartHour()));bookings.saveAndFlush(b);
   }
   var pending=new Account();pending.setName("Hồ sơ kiểm thử chờ duyệt");pending.setEmail("pending@demo.vn");pending.setRole("OWNER");pending.setPassword(encoder.encode("Demo@12345"));pending.setEmailVerified(true);pending.setOwnerApprovalRequired(true);pending.setOwnerApprovalStatus("PENDING");pending.setOwnerTermsVersion(OwnerTerms.VERSION);pending.setOwnerTermsAcceptedAt(LocalDateTime.now(AppConstants.ZONE));accounts.saveAndFlush(pending);
   var disposable=new Account();disposable.setName("Khách kiểm thử xóa mềm");disposable.setEmail("disposable@demo.vn");disposable.setRole("CUSTOMER");disposable.setPassword(encoder.encode("Demo@12345"));accounts.saveAndFlush(disposable);
   var fee=new FeeCharge();fee.ownerId=owner.getId();fee.kind="MONTHLY";fee.periodKey=java.time.YearMonth.now(AppConstants.ZONE).toString();fee.monthKey=fee.periodKey;fee.amount=new BigDecimal("9000");fee.revenue=new BigDecimal("180000");fee.rate=new BigDecimal("5");fee.bookingCount=1;fee.status="PAID";fee.createdAt=LocalDateTime.now(AppConstants.ZONE);context.getBean(FeeChargeRepository.class).saveAndFlush(fee);
  });
 }
}
