package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** "Việc cần làm" của chủ sân và quản trị viên: số trên menu quản lý, danh sách trên trang tổng quan, trang duyệt hồ sơ. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:workspacetasks;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class WorkspaceTasksIntegrationTest {
 static class TestClock extends Clock {
  volatile Instant value;
  public ZoneId getZone(){return AppConstants.ZONE;}
  public Clock withZone(ZoneId zone){return Clock.fixed(value,zone);}
  public Instant instant(){return value;}
 }
 @TestConfiguration static class Config {@Bean @Primary TestClock tasksClock(){return new TestClock();}}
 @Autowired TestClock clock; @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingRepository bookings; @Autowired BookingService booking;
 @Autowired PlayMatchService matches; @Autowired FeeService fees; @Autowired WorkspaceTasks tasks; @Autowired AdminControlRepository control;
 Account admin,owner,p1,p2;Court court;LocalDate tomorrow;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@tasks.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("07"+String.format("%08d",accounts.count()+31));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 void at(LocalDateTime local){clock.value=local.atZone(AppConstants.ZONE).toInstant();}
 String page(String url,Account a)throws Exception{return mvc.perform(get(url).with(as(a))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);}
 Booking booking(String status,int hour,String group){
  var b=new Booking();b.setCourt(court);b.setCustomer(p1);b.setPlayDate(tomorrow);b.setStartHour(hour);b.setAmount(new BigDecimal("150000"));b.setStatus(status);
  b.setGroupKey(group);b.setCreatedAt(booking.now());if(!"CANCELLED".equals(status))b.setActiveSlotKey(BookingService.key(court.getId(),tomorrow,hour));
  return bookings.saveAndFlush(b);
 }

 @BeforeEach void setup(){
  at(LocalDateTime.of(2026,12,10,10,0));
  for(String table:List.of("play_match_messages","play_match_members","blocked_slots","play_matches","fee_events","fee_charge_items","fee_charges","assistant_booking_quotes","admin_audit","email_otp","notifications","reviews","bookings","price_rules","court_images","courts","venues","owner_documents","accounts"))db.update("delete from "+table);
  if(!control.existsById(1L))control.saveAndFlush(new AdminControl(1L));
  admin=account("ADMIN","admin","Quản trị");owner=account("OWNER","owner","Chủ Sân");p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");
  var c=new Court();c.setOwner(owner);c.setName("Sân 1");c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  court=courts.saveAndFlush(c);tomorrow=booking.today().plusDays(1);
  fees.configure(admin.getEmail(),BigDecimal.ZERO,10,"","","");
 }

 @Test void anOwnerWithNothingPendingIsToldSo()throws Exception{
  owner.setBankCode("MB");owner.setBankAccountNo("0123456789");owner.setBankAccountName("NGUYEN VAN AN");owner=accounts.saveAndFlush(owner);
  var t=tasks.owner(owner);
  assertThat(t.total()).isZero();assertThat(t.bankMissing()).isFalse();
  assertThat(page("/owner",owner)).contains("Không có việc nào đang chờ").contains("Đã xử lý hết việc đang chờ.").doesNotContain("nav-badge-urgent");
  assertThat(tasks.admin().total()).isZero();
  assertThat(page("/admin",admin)).contains("Không có việc nào đang chờ").contains("Tìm tài khoản");
 }

 @Test void everyPendingOwnerTaskIsCountedListedAndBadged()throws Exception{
  // No bank account yet: the only task, flagged on "Cài đặt & ngân hàng".
  var t=tasks.owner(owner);
  assertThat(t.bankMissing()).isTrue();assertThat(t.total()).isEqualTo(1);
  assertThat(page("/owner",owner)).contains("1 việc đang chờ bạn").contains("Chưa có tài khoản nhận thanh toán").contains("Chưa có tài khoản nhận tiền");
  owner.setBankCode("MB");owner.setBankAccountNo("0123456789");owner.setBankAccountName("NGUYEN VAN AN");owner=accounts.saveAndFlush(owner);
  // A two-hour booking the customer says they paid counts once.
  booking("DEPOSIT_SENT",8,"g-paid");booking("DEPOSIT_SENT",9,"g-paid");
  // A cancelled paid booking whose 48 hours already passed.
  var late=booking("CANCELLED",10,null);late.setRefundStatus(Booking.REFUND_REQUESTED);late.setRefundAmount(new BigDecimal("135000"));late.setRefundDueAt(booking.now().minusHours(1));bookings.saveAndFlush(late);
  var waiting=booking("CANCELLED",11,null);waiting.setRefundStatus(Booking.REFUND_WAITING_ACCOUNT);waiting.setRefundAmount(new BigDecimal("150000"));bookings.saveAndFlush(waiting);
  // A match: one player reported a transfer, another paid then left early with a refund request.
  long id=matches.createForOwner(owner,court.getId(),tomorrow,18,20,"ANY",4,null).getId();
  matches.request(id,p1,null);matches.reportPayment(id,p1);
  var seat=matches.request(id,p2,null);matches.reportPayment(id,p2);matches.confirmPayment(id,seat.getId(),owner,true);
  matches.leave(id,p2,BookingService.RefundAccount.of("MB","970412345678","Le Minh Chau"));
  // This month's maintenance fee is due.
  fees.configure(admin.getEmail(),new BigDecimal("100000"),10,"VCB","0123456789","SAN NHA TEST");fees.billCurrentMonth((Long)null);

  t=tasks.owner(owner);
  assertThat(t.payments()).isEqualTo(1);assertThat(t.refunds()).isEqualTo(2);assertThat(t.refundsOverdue()).isEqualTo(1);
  assertThat(t.matchPayments()).isEqualTo(1);assertThat(t.matchRefunds()).isEqualTo(1);assertThat(t.matchRefundsOverdue()).isZero();
  assertThat(t.feesDue()).isEqualTo(1);assertThat(t.feesOverdue()).isZero();assertThat(t.bankMissing()).isFalse();
  assertThat(t.allRefunds()).isEqualTo(3);assertThat(t.overdueRefunds()).isEqualTo(1);assertThat(t.total()).isEqualTo(6);

  String overview=page("/owner",owner);
  assertThat(overview).contains("6 việc đang chờ bạn").contains("Có việc quá hạn")
   .contains("1 khoản hoàn tiền đã quá hạn 48 giờ").contains("2 khoản hoàn tiền đang chờ")
   .contains("đơn báo đã chuyển khoản").contains("1 người chơi kèo báo đã chuyển tiền").contains("Phí duy trì tháng 2026-12: 100.000 VNĐ")
   .contains("nav-badge-urgent").contains("6 việc đang chờ bạn xử lý. Xem danh sách →").doesNotContain("Chưa có tài khoản nhận thanh toán");
  // Other owner pages carry the same menu badges but not the list.
  String refunds=page("/owner/refunds",owner);
  assertThat(refunds).contains("3 khoản cần hoàn").contains("Khi nào phải hoàn tiền?").doesNotContain("VIỆC CẦN LÀM");
  assertThat(page("/owner/fees",owner)).contains("Nộp phí (QR)").contains("Cách nộp phí").contains("1 khoản phí cần nộp");
  assertThat(page("/owner/matches",owner)).contains("Kèo giao lưu hoạt động thế nào?").contains("1 người chơi chờ xác nhận tiền");
  assertThat(page("/owner?view=bookings",owner)).contains("đơn báo đã chuyển khoản").doesNotContain("VIỆC CẦN LÀM");

  // Once the fee date passes the fee is overdue too.
  at(LocalDateTime.of(2026,12,20,10,0));
  t=tasks.owner(owner);
  assertThat(t.feesOverdue()).isEqualTo(1);assertThat(t.matchRefundsOverdue()).isEqualTo(1);
  assertThat(tasks.admin().feesOverdue()).isEqualTo(1);
 }

 @Test void theAdminSeesPendingApprovalsReportsAndOverdueFees()throws Exception{
  var applicant=account("OWNER","applicant","Chủ Sân Mới");applicant.setOwnerApprovalRequired(true);applicant.setOwnerApprovalStatus("PENDING");applicant=accounts.saveAndFlush(applicant);
  var unverified=account("OWNER","unverified","Chưa OTP");unverified.setOwnerApprovalRequired(true);unverified.setOwnerApprovalStatus("PENDING");unverified.setEmailVerified(false);unverified=accounts.saveAndFlush(unverified);
  fees.configure(admin.getEmail(),new BigDecimal("100000"),10,"VCB","0123456789","SAN NHA TEST");fees.billCurrentMonth((Long)null);
  var t=tasks.admin();
  assertThat(t.owners()).isEqualTo(1);assertThat(t.feeReports()).isZero();assertThat(t.feesOverdue()).isZero();assertThat(t.total()).isEqualTo(1);
  String dashboard=page("/admin",admin);
  assertThat(dashboard).contains("1 việc đang chờ xử lý").contains("1 hồ sơ chủ sân chờ duyệt").contains("/admin/owners?state=PENDING").contains("1 hồ sơ chờ duyệt");
  // The review page explains what is missing before the decision buttons appear.
  String ready=page("/admin/owners/"+applicant.getId(),admin);
  assertThat(ready).contains("Kiểm tra trước khi duyệt").contains("Email đã xác thực OTP").contains("Đã đồng ý điều khoản hiện hành").contains("Duyệt hồ sơ");
  String blocked=page("/admin/owners/"+unverified.getId(),admin);
  assertThat(blocked).contains("Chưa xác thực email (OTP)").contains("chưa thể duyệt").doesNotContain("name=\"decision\"");
  // The owner reports the transfer, then the next month's fee goes overdue.
  var charge=fees.open(owner.getId()).getFirst();fees.report(owner.getEmail(),charge.id);
  assertThat(tasks.admin().feeReports()).isEqualTo(1);
  assertThat(page("/admin",admin)).contains("1 khoản phí chủ sân báo đã chuyển");
  assertThat(page("/owner",owner)).contains("Đã báo chuyển khoản, chờ Sân Nhà xác nhận").contains("Xem →");
  db.update("update fee_charges set status='DUE', due_at=? where id=?",LocalDateTime.of(2026,12,9,0,0),charge.id);
  t=tasks.admin();
  assertThat(t.feeReports()).isZero();assertThat(t.feesOverdue()).isEqualTo(1);assertThat(t.fees()).isEqualTo(1);
  assertThat(page("/admin",admin)).contains("1 chủ sân quá hạn phí duy trì").contains("Có phí quá hạn").contains("/admin/revenue#overdue");
 }
}
