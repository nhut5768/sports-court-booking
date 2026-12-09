package vn.uth.court;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AssistantBookingService {
 public record Line(int hour,String label,BigDecimal amount,BigDecimal deposit) {}
 public record Details(long courtId,String court,String address,String date,List<Line> lines,
     BigDecimal total,BigDecimal deposit,String cancellationPolicy) {}
 public record Quote(String token,String expiresAt,Details details) {}
 public record Receipt(long bookingId,List<Long> bookingIds,String status,String statusLabel,BigDecimal total,BigDecimal deposit,
     String qrUrl,String transferNote,String holdUntil,String url) {}
 public record Result(String code,String message,Quote quote,Receipt receipt) {}
 private final AccountRepository accounts;
 private final CourtRepository courts;
 private final AssistantBookingQuoteRepository quotes;
 private final BookingRepository bookings;
 private final BookingService booking;
 private final AssistantSearchService search;
 private final ObjectMapper json;
 @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager em;
 public AssistantBookingService(AccountRepository accounts,CourtRepository courts,AssistantBookingQuoteRepository quotes,
     BookingRepository bookings,BookingService booking,AssistantSearchService search,ObjectMapper json){
  this.accounts=accounts;this.courts=courts;this.quotes=quotes;this.bookings=bookings;this.booking=booking;this.search=search;this.json=json;
 }
 private Account customer(String email){
  if(email==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Đăng nhập tài khoản khách hàng để đặt sân.");
  Account a=accounts.lockByEmail(email).orElseThrow(()->new AccessDeniedException("Tài khoản không còn khả dụng."));
  em.refresh(a);
  if(!"CUSTOMER".equals(a.getRole())||a.isLocked()||!a.isEmailVerified()||a.requiresEmailOtp())
   throw new AccessDeniedException("Chỉ CUSTOMER đã xác thực email và đang hoạt động được đặt sân.");
  if(a.getPhone()==null)throw new AccessDeniedException("Cập nhật số điện thoại trong Tài khoản trước khi đặt sân.");
  return a;
 }
 private Court court(long id){
  Court c=courts.lockById(id).orElseThrow(()->new IllegalArgumentException("Sân không còn khả dụng."));
  em.refresh(c);em.refresh(c.getOwner());return c;
 }
 private Details snapshot(Court c,LocalDate date,List<Integer> hours){
  if(c.isDeleted()||!c.getActive()||!c.getOwner().canManageCourts())throw new IllegalArgumentException("Sân đang ngừng nhận đặt.");
  List<Line> lines=new ArrayList<>();var slots=booking.slots(c,date);
  for(int h:BookingService.validateHours(hours)){
   var slot=slots.stream().filter(s->s.hour()==h&&"FREE".equals(s.state())).findFirst()
       .orElseThrow(()->new IllegalArgumentException("Giờ vừa bị đặt, bị khóa hoặc đã bắt đầu."));
   BigDecimal amount=slot.price().setScale(0);
   lines.add(new Line(h,slot.label(),amount,BookingService.depositFor(amount).setScale(0)));
  }
  return new Details(c.getId(),c.getVenue()==null?c.getName():c.venueName()+" · "+c.getName(),c.getAddress(),date.toString(),lines,
      lines.stream().map(Line::amount).reduce(BigDecimal.ZERO,BigDecimal::add),
      lines.stream().map(Line::deposit).reduce(BigDecimal.ZERO,BigDecimal::add),
      "Thanh toán 100% tiền sân qua QR; giữ chỗ "+AppConstants.DEPOSIT_HOLD_MINUTES+" phút. "+"Khách hủy trước giờ chơi từ "+AppConstants.REFUND_CUTOFF_HOURS+" tiếng trở lên được hoàn "+AppConstants.REFUND_PERCENT+"% số đã trả, chủ sân chuyển hoàn trong "+AppConstants.REFUND_DEADLINE_HOURS+" giờ; hủy muộn hơn thì không hoàn. Chủ sân hủy thì hoàn toàn bộ."+" Chủ sân xác nhận tiền sau khi nhận thực tế.");
 }
 private String encode(Details details){try{return json.writeValueAsString(details);}catch(com.fasterxml.jackson.core.JsonProcessingException ex){throw new IllegalStateException("Không lập được phiếu.");}}
 private Details decode(AssistantBookingQuote q){try{return json.readValue(q.snapshot,Details.class);}catch(com.fasterxml.jackson.core.JsonProcessingException ex){throw new IllegalStateException("Phiếu không hợp lệ.");}}
 private Quote view(AssistantBookingQuote q){return new Quote(q.id,q.expiresAt.atZone(AppConstants.ZONE).toInstant().toString(),decode(q));}
 private AssistantBookingQuote issue(Account a,Details details){
  var q=new AssistantBookingQuote();q.id=UUID.randomUUID().toString();q.customerId=a.getId();q.courtId=details.courtId();q.snapshot=encode(details);q.expiresAt=booking.now().plusMinutes(5);return quotes.saveAndFlush(q);
 }
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Result quote(String actor,long courtId,ObjectNode criteria){
  Account a=customer(actor);Court c=court(courtId);
  var q=issue(a,snapshot(c,LocalDate.parse(criteria.path("date").asText()),search.hours(criteria)));
  return new Result("QUOTE","Kiểm tra từng giờ, tổng tiền và chính sách. Phiếu có hạn 5 phút; chưa giữ chỗ.",view(q),null);
 }
 private ResponseStatusException gone(){return new ResponseStatusException(HttpStatus.GONE,"Phiếu đã hết hạn hoặc không còn hiệu lực. Hãy tìm và chọn sân lại.");}
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Result confirm(String actor,String token,boolean accepted){
  Account a=customer(actor);
  if(!accepted)throw new IllegalArgumentException("Bạn cần đồng ý chính sách và xác nhận đến sân.");
  var q=quotes.findById(token).orElseThrow(this::gone);
  if(q.customerId!=a.getId())throw new AccessDeniedException("Phiếu không thuộc tài khoản này.");
  // All requests for this customer serialize on the account before touching quotes/courts.
  if("BOOKED".equals(q.state))return receipt(q);
  if(!booking.now().isBefore(q.expiresAt))throw gone();
  if("REPLACED".equals(q.state)){
   var newer=quotes.findById(q.replacementId).orElseThrow(this::gone);
   if(!"OPEN".equals(newer.state)||!booking.now().isBefore(newer.expiresAt))throw gone();
   return new Result("RECONFIRM","Phiếu này đã thay đổi. Kiểm tra và xác nhận phiếu mới.",view(newer),null);
  }
  if(!"OPEN".equals(q.state))throw gone();
  Court c=court(q.courtId);
  q=quotes.lock(token).orElseThrow(this::gone);em.refresh(q);
  if(!booking.now().isBefore(q.expiresAt))throw gone();
  Details old=decode(q),fresh;
  try{fresh=snapshot(c,LocalDate.parse(old.date()),old.lines().stream().map(Line::hour).toList());}
  catch(IllegalArgumentException ex){q.state="STALE";return new Result("CONFLICT",ex.getMessage()+" Chưa tạo đơn; hãy chọn gợi ý mới.",null,null);}
  if(!q.snapshot.equals(encode(fresh))){
   var newer=issue(a,fresh);q.state="REPLACED";q.replacementId=newer.id;
   return new Result("RECONFIRM","Giá hoặc thông tin sân đã thay đổi. Chưa tạo đơn; bạn cần xác nhận phiếu mới.",view(newer),null);
  }
  var members=booking.bookHours(c.getId(),LocalDate.parse(old.date()),old.lines().stream().map(Line::hour).toList(),a,q.id);
  // This explicit button also confirms attendance, never confirms a money transfer.
  booking.commit(members.getFirst().getId(),a);
  q.state="BOOKED";q.bookingId=members.getFirst().getId();quotes.saveAndFlush(q);
  return receipt(q);
 }
 private Result receipt(AssistantBookingQuote q){
  Booking first=bookings.findById(q.bookingId).orElseThrow(this::gone);var members=booking.group(first);
  var receipt=new Receipt(first.getId(),members.stream().map(Booking::getId).toList(),first.getStatus(),first.statusLabel(),booking.groupAmount(members),booking.groupDeposit(members),
      "PENDING_DEPOSIT".equals(first.getStatus())&&first.getHoldUntil()!=null&&booking.now().isBefore(first.getHoldUntil())?booking.groupQr(first,members):null,
      first.transferNote(),first.getHoldUntil()==null?null:first.getHoldUntil().atZone(AppConstants.ZONE).toInstant().toString(),"/bookings/"+first.getId());
  return new Result("BOOKED","Đã tạo đơn. Chưa xác nhận thanh toán; hãy chuyển cọc đúng hạn rồi báo chuyển trên trang đơn.",null,receipt);
 }
 @Transactional public void invalidate(String actor,String token){
  Account a=customer(actor);quotes.lock(token).filter(q->q.customerId==a.getId()&&"OPEN".equals(q.state)).ifPresent(q->q.state="STALE");
 }
}
