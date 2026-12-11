package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Thanh toán tự động qua webhook SePay: tiền đặt sân, tiền kèo, phí duy trì và hoàn tiền được tự xác nhận theo mã chuyển khoản. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:autopay;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class AutoPaymentIntegrationTest {
 static class TestClock extends Clock {
  volatile Instant value;
  public ZoneId getZone(){return AppConstants.ZONE;}
  public Clock withZone(ZoneId zone){return Clock.fixed(value,zone);}
  public Instant instant(){return value;}
 }
 @TestConfiguration static class Config {@Bean @Primary TestClock autoPayClock(){return new TestClock();}}
 @Autowired TestClock clock; @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingRepository bookings; @Autowired BookingService booking;
 @Autowired PlayMatchService matches; @Autowired PlayMatchMemberRepository members; @Autowired FeeService fees; @Autowired FeeChargeRepository charges;
 @Autowired AutoPaymentService payments; @Autowired PaymentTransactionRepository transactions; @Autowired NotificationRepository notifications;
 @Autowired AdminControlRepository control;
 Account admin,owner,other,p1,p2;Court court;LocalDate tomorrow;String ownerKey;int seq;

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@autopay.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("07"+String.format("%08d",accounts.count()+71));TestOwnerTerms.accept(a);
  if("OWNER".equals(role)){a.setBankCode("MB");a.setBankAccountNo("0123456789");a.setBankAccountName("NGUYEN VAN AN");}
  return accounts.saveAndFlush(a);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 void at(LocalDateTime local){clock.value=local.atZone(AppConstants.ZONE).toInstant();}
 String page(String url,Account a)throws Exception{return mvc.perform(get(url).with(as(a))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);}
 ResultActions hook(String key,String type,long amount,String content,String id)throws Exception{
  String json="{\"id\":"+id+",\"gateway\":\"MBBank\",\"transactionDate\":\"2026-12-10 10:05:00\",\"accountNumber\":\"0123456789\",\"code\":null,"
    +"\"content\":\""+content+"\",\"transferType\":\""+type+"\",\"transferAmount\":"+amount+",\"accumulated\":0,\"subAccount\":null,\"referenceCode\":\"FT26344\",\"description\":\"\"}";
  var req=post("/api/sepay/webhook").contentType(MediaType.APPLICATION_JSON).content(json);
  if(key!=null)req.header("Authorization","Apikey "+key);
  return mvc.perform(req);
 }
 ResultActions pay(String type,long amount,String content)throws Exception{return hook(ownerKey,type,amount,content,String.valueOf(++seq)).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));}
 PaymentTransaction last(){return transactions.findAll().stream().max(java.util.Comparator.comparing(PaymentTransaction::getId)).orElseThrow();}
 Booking read(Booking b){return bookings.findById(b.getId()).orElseThrow();}

 @BeforeEach void setup(){
  at(LocalDateTime.of(2026,12,10,10,0));seq=1000;
  for(String table:List.of("payment_transactions","payment_hooks","play_match_messages","play_match_members","blocked_slots","play_matches","fee_events","fee_charge_items","fee_charges","assistant_booking_quotes","admin_audit","email_otp","notifications","reviews","bookings","price_rules","court_images","courts","venues","owner_documents","accounts"))db.update("delete from "+table);
  if(!control.existsById(1L))control.saveAndFlush(new AdminControl(1L));
  admin=account("ADMIN","admin","Quản trị");owner=account("OWNER","owner","Chủ Sân");other=account("OWNER","other","Chủ Khác");
  p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");
  var c=new Court();c.setOwner(owner);c.setName("Sân 1");c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  court=courts.saveAndFlush(c);tomorrow=booking.today().plusDays(1);
  fees.configure(admin.getEmail(),BigDecimal.ZERO,10,"","","");
  ownerKey=payments.issueKey(PaymentHook.ownerScope(owner.getId()),owner.getId());
 }

 @Test void onlyAValidKeyIsAccepted()throws Exception{
  hook(null,"in",1000,"x","1").andExpect(status().isUnauthorized());
  hook("sn_khong_dung_khoa_nay_123456","in",1000,"x","1").andExpect(status().isUnauthorized());
  hook(ownerKey,"in",0,"x","1").andExpect(status().isBadRequest());
  // a replaced key stops working at once
  String fresh=payments.issueKey(PaymentHook.ownerScope(owner.getId()),owner.getId());
  hook(ownerKey,"in",1000,"x","2").andExpect(status().isUnauthorized());
  hook(fresh,"in",1000,"tien an trua","3").andExpect(status().isOk());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.IGNORED);
  payments.revoke(PaymentHook.ownerScope(owner.getId()));
  hook(fresh,"in",1000,"x","4").andExpect(status().isUnauthorized());
 }

 @Test void aBookingIsConfirmedTheMomentTheMoneyArrivesAndOnlyOnce()throws Exception{
  var group=booking.bookHours(court.getId(),tomorrow,List.of(18,19),p1,UUID.randomUUID().toString());
  booking.commit(group.get(0).getId(),p1);
  // the customer sees that payment confirms itself and the page watches for it
  String detail=page("/bookings/"+group.get(0).getId(),p1);
  assertThat(detail).contains("Chủ sân bật xác nhận tự động").contains("data-auto-pay-watch").containsPattern("/vendor/payment-watch-[0-9a-f]{32}\\.js");
  mvc.perform(get("/bookings/"+group.get(0).getId()+"/state").with(as(p1))).andExpect(jsonPath("$.state").value("PENDING_DEPOSIT"));
  // a short transfer is left for the owner, who is told
  String note=group.get(0).transferNote().toLowerCase();
  pay("in",200000,"MBVCB.123 "+note+" CT tu 0901");
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.UNMATCHED);assertThat(last().getDetail()).contains("chuyển thiếu");
  assertThat(read(group.get(0)).getStatus()).isEqualTo("PENDING_DEPOSIT");
  // the full amount (customer never pressed "Tôi đã chuyển") confirms the whole group
  String id=String.valueOf(++seq);
  hook(ownerKey,"in",300000,"MBVCB.124."+group.get(0).transferNote().replace(" ","-")+".CT",id).andExpect(status().isOk());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.MATCHED);assertThat(last().getTarget()).isEqualTo("BOOKING:"+group.get(0).getId());
  for(var b:group){var saved=read(b);assertThat(saved.getStatus()).isEqualTo("CONFIRMED");assertThat(saved.getDepositConfirmedAt()).isNotNull();assertThat(saved.getDepositSentAt()).isNotNull();}
  mvc.perform(get("/bookings/"+group.get(0).getId()+"/state").with(as(p1))).andExpect(jsonPath("$.state").value("CONFIRMED"));
  assertThat(notifications.findAll()).extracting(Notification::getMessage).anyMatch(m -> m.startsWith("Chủ sân đã nhận 300.000đ"))
    .anyMatch(m -> m.startsWith("Đã tự xác nhận nhận 300.000đ"));
  // SePay retrying the same transaction changes nothing
  long count=transactions.count();
  hook(ownerKey,"in",300000,"SANNHA G",id).andExpect(status().isOk());
  assertThat(transactions.count()).isEqualTo(count);
  // paying again is flagged as a possible duplicate
  pay("in",300000,group.get(0).transferNote());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.UNMATCHED);assertThat(last().getDetail()).contains("chuyển trùng");
  // the owner's log shows every transaction
  assertThat(page("/owner/payments",owner)).contains("Đang bật").contains("Đã tự xác nhận").contains("Cần kiểm tra").contains("/owner/bookings/"+group.get(0).getId());
 }

 @Test void anotherOwnersKeyCannotConfirmThisOwnersBooking()throws Exception{
  var b=booking.bookHours(court.getId(),tomorrow,List.of(9),p1,UUID.randomUUID().toString()).get(0);
  String otherKey=payments.issueKey(PaymentHook.ownerScope(other.getId()),other.getId());
  hook(otherKey,"in",150000,b.transferNote(),"77").andExpect(status().isOk());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.IGNORED);assertThat(read(b).getStatus()).isEqualTo("PENDING_DEPOSIT");
  // the same SePay id on a different connection is a different transaction
  hook(ownerKey,"in",150000,b.transferNote(),"77").andExpect(status().isOk());
  assertThat(read(b).getStatus()).isEqualTo("CONFIRMED");
 }

 @Test void moneyForABookingThatAlreadyExpiredIsFlaggedForARefund()throws Exception{
  var b=booking.bookHours(court.getId(),tomorrow,List.of(9),p1,UUID.randomUUID().toString()).get(0);
  at(LocalDateTime.of(2026,12,10,11,0));booking.expireHolds();
  pay("in",150000,b.transferNote());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.UNMATCHED);assertThat(last().getDetail()).contains("đã hủy trước khi tiền về");
  assertThat(read(b).getStatus()).isEqualTo("CANCELLED");
 }

 @Test void anOwnersRefundTransferMarksTheRefundDone()throws Exception{
  var b=booking.bookHours(court.getId(),tomorrow,List.of(9),p1,UUID.randomUUID().toString()).get(0);
  pay("in",150000,b.transferNote());
  booking.cancel(b.getId(),owner);
  booking.provideRefundAccount(b.getId(),p1,BookingService.RefundAccount.of("VCB","970412345678","Tran Thi Binh"));
  assertThat(read(b).getRefundStatus()).isEqualTo(Booking.REFUND_REQUESTED);
  pay("out",100000,"HOAN "+b.transferNote());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.UNMATCHED);assertThat(read(b).getRefundStatus()).isEqualTo(Booking.REFUND_REQUESTED);
  pay("out",150000,"HOAN "+b.transferNote());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.MATCHED);
  var refunded=read(b);assertThat(refunded.getRefundStatus()).isEqualTo(Booking.REFUND_DONE);assertThat(refunded.getRefundDoneAt()).isNotNull();
  assertThat(notifications.findAll()).extracting(Notification::getMessage).anyMatch(m -> m.startsWith("Chủ sân đã hoàn 150.000đ"));
  // other money leaving the account is not the platform's business
  pay("out",50000,"thanh toan tien dien");
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.IGNORED);
 }

 @Test void aMatchPlayerJoinsAndIsRefundedAutomatically()throws Exception{
  long id=matches.createForOwner(owner,court.getId(),tomorrow,18,20,"ANY",4,null).getId();
  var seat=matches.request(id,p2,null,1);
  assertThat(seat.getStatus()).isEqualTo("AWAITING_PAYMENT");
  var due=PlayMatchService.due(matches.get(id),seat);
  assertThat(page("/matches/"+id,p2)).contains("Chủ sân bật xác nhận tự động").contains("data-auto-pay-watch");
  String note=matches.payment(matches.get(id),seat).note();
  pay("in",due.longValue(),"IBFT "+note);
  var paid=members.findById(seat.getId()).orElseThrow();
  assertThat(paid.getStatus()).isEqualTo("ACCEPTED");assertThat(paid.getPaidAt()).isNotNull();
  mvc.perform(get("/matches/"+id+"/state").with(as(p2))).andExpect(jsonPath("$.state").value("ACCEPTED"));
  matches.leave(id,p2,BookingService.RefundAccount.of("VCB","970412345678","Le Minh Chau"));
  var left=members.findById(seat.getId()).orElseThrow();assertThat(left.getRefundStatus()).isEqualTo(Booking.REFUND_REQUESTED);
  pay("out",PlayMatchService.owed(matches.get(id),left).longValue(),"HOAN KEO "+id+" "+seat.getId());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.MATCHED);
  assertThat(members.findById(seat.getId()).orElseThrow().getRefundStatus()).isEqualTo(Booking.REFUND_DONE);
 }

 @Test void matchMoneyThatDoesNotFitIsLeftForTheHostToCheck()throws Exception{
  long id=matches.createForOwner(owner,court.getId(),tomorrow,18,20,"ANY",4,null).getId();
  var seat=matches.request(id,p2,null,1);
  long due=PlayMatchService.due(matches.get(id),seat).longValue();
  // a short transfer, a seat that is not in this match and a match of another host are not confirmed
  pay("in",due-1000,"SANNHA KEO "+id+" "+seat.getId());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.UNMATCHED);assertThat(last().getDetail()).contains("chuyển thiếu");
  assertThat(members.findById(seat.getId()).orElseThrow().getStatus()).isEqualTo("AWAITING_PAYMENT");
  pay("in",due,"SANNHA KEO "+id+" 999999");
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.UNMATCHED);
  var oc=new Court();oc.setOwner(other);oc.setName("Sân Khác");oc.setSport("Cầu lông");oc.setArea("Thủ Đức");oc.setAddress("3 Lê Văn Việt");oc.setPrice(BigDecimal.valueOf(150000));oc.setMinPrice(oc.getPrice());oc.setOpenHour(6);oc.setCloseHour(23);oc.setActive(true);
  long foreign=matches.createForOwner(other,courts.saveAndFlush(oc).getId(),tomorrow,18,20,"ANY",4,null).getId();
  pay("in",due,"SANNHA KEO "+foreign+" "+seat.getId());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.IGNORED);
  // a refund transfer before the player asked for one cannot be matched
  pay("out",due,"HOAN KEO "+id+" "+seat.getId());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.UNMATCHED);
  pay("in",due,"SANNHA KEO "+id+" "+seat.getId());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.MATCHED);
  assertThat(last().targetUrl(false)).isEqualTo("/matches/"+id);assertThat(last().outcomeLabel()).isEqualTo("Đã tự xác nhận");
  // paying twice is flagged as a possible duplicate
  pay("in",due,"SANNHA KEO "+id+" "+seat.getId());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.UNMATCHED);assertThat(last().getDetail()).contains("chuyển trùng");
  assertThat(last().outcomeLabel()).isEqualTo("Cần kiểm tra");
  matches.leave(id,p2,BookingService.RefundAccount.of("VCB","970412345678","Le Minh Chau"));
  long owed=PlayMatchService.owed(matches.get(id),members.findById(seat.getId()).orElseThrow()).longValue();
  pay("out",owed-1000,"HOAN KEO "+id+" "+seat.getId());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.UNMATCHED);assertThat(last().getDetail()).contains("hoàn thiếu");
  pay("out",owed,"HOAN KEO "+id+" "+seat.getId());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.MATCHED);
  pay("out",owed,"HOAN KEO "+id+" "+seat.getId());
  assertThat(last().getOutcome()).isEqualTo(PaymentTransaction.IGNORED);assertThat(last().outcomeLabel()).isEqualTo("Bỏ qua");
  // an amount SePay cannot express as a number is refused
  mvc.perform(post("/api/sepay/webhook").contentType(MediaType.APPLICATION_JSON).header("Authorization","Apikey "+ownerKey)
    .content("{\"id\":77,\"content\":\"x\",\"transferType\":\"in\",\"transferAmount\":\"mot tram\"}")).andExpect(status().isBadRequest());
 }

 @Test void aMaintenanceFeeIsMarkedPaidOnTheSanNhaAccount()throws Exception{
  fees.configure(admin.getEmail(),new BigDecimal("200000"),10,"VCB","0999888777","SAN NHA");
  fees.billCurrentMonth((Long)null);
  var charge=fees.open(owner.getId()).get(0);
  String platformKey=payments.issueKey(PaymentHook.PLATFORM,null);
  assertThat(page("/owner/fees/"+charge.getId(),owner)).contains("Sân Nhà bật xác nhận tự động");
  // the owner's own connection does not settle platform fees
  pay("in",200000,charge.transferNote());
  assertThat(charges.findById(charge.getId()).orElseThrow().getStatus()).isEqualTo("DUE");
  hook(platformKey,"in",200000,"CK "+charge.transferNote()+" thang 12","9001").andExpect(status().isOk());
  var paid=charges.findById(charge.getId()).orElseThrow();
  assertThat(paid.getStatus()).isEqualTo("PAID");assertThat(paid.getConfirmedBy()).isNull();
  mvc.perform(get("/owner/fees/"+charge.getId()+"/state").with(as(owner))).andExpect(jsonPath("$.state").value("PAID"));
  assertThat(notifications.findAll()).extracting(Notification::getMessage).anyMatch(m -> m.startsWith("Sân Nhà đã nhận 200.000 VNĐ"));
  assertThat(page("/admin/payments",admin)).contains("Đang bật").contains("Đã ghi nhận thu phí #"+charge.getId());
  assertThat(page("/admin/revenue/charges/"+charge.getId(),admin)).contains("Tự xác nhận đã thu (SePay)");
 }

 @Test void ownersWithoutTheConnectionAreRemindedWhereTheyConfirmByHand()throws Exception{
  var group=booking.bookHours(court.getId(),tomorrow,List.of(18),p1,UUID.randomUUID().toString());
  booking.commit(group.get(0).getId(),p1);booking.reportDeposit(group.get(0).getId(),p1);
  long matchId=matches.createForOwner(owner,court.getId(),tomorrow,20,22,"ANY",4,null).getId();
  // connected: no reminder next to "Đã nhận tiền"
  assertThat(page("/owner/bookings/"+group.get(0).getId(),owner)).contains("Đã nhận tiền").doesNotContain("auto-pay-hint");
  assertThat(page("/matches/"+matchId,owner)).doesNotContain("auto-pay-hint");
  payments.revoke(PaymentHook.ownerScope(owner.getId()));
  assertThat(page("/owner/bookings/"+group.get(0).getId(),owner)).contains("auto-pay-hint").contains("Bật xác nhận tiền tự động (SePay)").contains("href=\"/owner/payments\"");
  assertThat(page("/matches/"+matchId,owner)).contains("auto-pay-hint").contains("href=\"/owner/payments\"");
  // customers never see the owner's reminder
  assertThat(page("/bookings/"+group.get(0).getId(),p1)).doesNotContain("auto-pay-hint");
  assertThat(page("/matches/"+matchId,p2)).doesNotContain("auto-pay-hint");
 }

 @Test void ownersAndAdminTurnTheConnectionOnAndOff()throws Exception{
  payments.revoke(PaymentHook.ownerScope(owner.getId()));
  assertThat(page("/owner/payments",owner)).contains("Đang tắt").contains("Bật: tạo khóa kết nối").contains("/api/sepay/webhook").contains("Loại giao dịch: <strong>Tất cả</strong>");
  // the overview suggests turning it on, without adding to the count of waiting tasks
  String overview=page("/owner",owner);
  assertThat(overview).contains("Bật xác nhận tiền tự động").contains("Không có việc nào đang chờ");
  assertThat(page("/admin/payments",admin)).contains("Loại giao dịch: <strong>Tiền vào</strong>");
  var created=mvc.perform(post("/owner/payments/key").with(as(owner)).with(csrf())).andExpect(redirectedUrl("/owner/payments")).andReturn();
  String key=(String)created.getFlashMap().get("newKey");
  assertThat(key).startsWith("sn_");assertThat(payments.authenticate("Apikey "+key)).isPresent();
  assertThat(db.queryForObject("select count(*) from payment_hooks where key_hash like ?",Integer.class,"%"+key+"%")).isZero();
  assertThat(page("/owner",owner)).doesNotContain("Bật xác nhận tiền tự động");
  mvc.perform(post("/owner/payments/key/delete").with(as(owner)).with(csrf())).andExpect(redirectedUrl("/owner/payments"));
  assertThat(payments.enabledFor(owner.getId())).isFalse();
  mvc.perform(post("/admin/payments/key").with(as(owner)).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/admin/payments/key").with(as(admin)).with(csrf())).andExpect(redirectedUrl("/admin/payments"));
  assertThat(payments.platformEnabled()).isTrue();
 }
}
