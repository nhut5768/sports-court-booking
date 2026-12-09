package vn.uth.court;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** All private results go to UI only. Cancellation uses the existing group locks and cancel transaction. */
@Service
public class AssistantOrderService {
 public record Order(long bookingId,String court,String date,List<Integer> hours,String status,String statusLabel,
     BigDecimal total,BigDecimal deposit,String url) {}
 public record Orders(String message,List<Order> orders) {}
 public record Cancellation(long bookingId,List<Long> bookingIds,String court,String date,List<Integer> hours,
     BigDecimal total,BigDecimal depositAtRisk,boolean allowed,String consequence,String snapshot) {}
 public record Outcome(boolean changed,Cancellation preview,Order cancelledBooking) {}
 private final AccountRepository accounts;private final BookingRepository bookings;private final BookingService booking;
 @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager em;
 public AssistantOrderService(AccountRepository accounts,BookingRepository bookings,BookingService booking){this.accounts=accounts;this.bookings=bookings;this.booking=booking;}
 private Account customer(String actor,boolean lock){
  if(actor==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Đăng nhập để xem hoặc thao tác đơn của chính bạn. Nhu cầu tìm sân vẫn được giữ.");
  var a=(lock?accounts.lockByEmail(actor):accounts.findByEmail(actor)).orElseThrow(()->new AccessDeniedException("Tài khoản không khả dụng."));
  em.refresh(a);if(!"CUSTOMER".equals(a.getRole())||a.isLocked()||!a.isEmailVerified()||a.requiresEmailOtp())throw new AccessDeniedException("Chỉ khách hàng đã xác thực và đang hoạt động được thao tác đơn của mình.");
  return a;
 }
 private Booking own(long id,Account a){var b=bookings.findById(id).orElseThrow(()->new IllegalArgumentException("Không tìm thấy đơn của bạn."));if(!b.getCustomer().getId().equals(a.getId()))throw new AccessDeniedException("Đơn không thuộc khách đang đăng nhập.");return b;}
 private Order view(Booking b){var g=booking.group(b);return new Order(b.getId(),b.getCourt().getName(),b.getPlayDate().toString(),g.stream().map(Booking::getStartHour).toList(),b.getStatus(),b.statusLabel(),booking.groupAmount(g),booking.groupDeposit(g),"/bookings/"+b.getId());}
 @Transactional(readOnly=true) public Orders orders(String actor){
  var a=customer(actor,false);var rows=bookings.assistantOrders(a.getId(),PageRequest.of(0,30));
  var grouped=new LinkedHashMap<String,Order>();for(var b:rows){String key=b.getGroupKey()==null?"id:"+b.getId():b.getGroupKey();grouped.putIfAbsent(key,view(b));if(grouped.size()==5)break;}
  return new Orders(grouped.isEmpty()?"Bạn chưa có đơn đặt sân.":"Tối đa 5 đơn/nhóm đơn gần nhất của chính bạn; chọn đơn để xem hoặc yêu cầu hủy.",List.copyOf(grouped.values()));
 }
 @Transactional(readOnly=true) public Orders details(String actor,long id){var a=customer(actor,false);return new Orders("Thông tin đơn của bạn từ hệ thống.",List.of(view(own(id,a))));}
 private Cancellation preview(List<Booking> group,Account a){
  for(var b:group)if(!b.getCustomer().getId().equals(a.getId()))throw new AccessDeniedException("Đơn không thuộc khách đang đăng nhập.");
  var first=group.getFirst();boolean started=!group.stream().allMatch(b->b.isActive()&&b.getPlayDate().atTime(b.getStartHour(),0).isAfter(booking.now()));
  // Hủy đơn đã thanh toán mà còn được hoàn cần tài khoản ngân hàng: làm trên trang đơn, không qua trợ lý.
  boolean needsAccount=!started&&group.stream().anyMatch(booking::refundableNow);boolean allowed=!started&&!needsAccount;
  BigDecimal atRisk=group.stream().filter(Booking::depositPaid).map(b->b.getDepositAmount()==null?BigDecimal.ZERO:b.getDepositAmount()).reduce(BigDecimal.ZERO,BigDecimal::add);
  String consequence=started?"Đơn không còn được khách hủy: phải đang hoạt động và trước giờ chơi."
      :needsAccount?"Đơn đã thanh toán và còn được hoàn "+AppConstants.REFUND_PERCENT+"% ("+BookingService.refundFor(atRisk).toPlainString()+"đ). Hãy mở trang đơn để hủy và nhập tài khoản nhận hoàn tiền."
      :"Hủy toàn bộ "+group.size()+" khung giờ, giải phóng chỗ. "+(atRisk.signum()>0?"Bạn đã báo chuyển khoản và còn dưới "+AppConstants.REFUND_CUTOFF_HOURS+" tiếng trước giờ chơi; theo chính sách không được hoàn: "+atRisk.toPlainString()+"đ.":"Hệ thống chưa ghi nhận bạn báo chuyển khoản nên không có khoản hoàn. Đây không phải xác nhận tình trạng chuyển khoản ngoài hệ thống.");
  String snapshot=group.stream().map(b->b.getId()+":"+b.getStatus()+":"+b.getPlayDate()+":"+b.getStartHour()+":"+b.getAmount()+":"+b.getDepositAmount()+":"+b.getDepositSentAt()+":"+b.getDepositConfirmedAt()).collect(java.util.stream.Collectors.joining("|"));
  return new Cancellation(first.getId(),group.stream().map(Booking::getId).toList(),first.getCourt().getName(),first.getPlayDate().toString(),group.stream().map(Booking::getStartHour).toList(),booking.groupAmount(group),atRisk,allowed,consequence,snapshot);
 }
 @Transactional(readOnly=true) public Cancellation preview(String actor,long id){var a=customer(actor,false);return preview(booking.group(own(id,a)),a);}
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Outcome cancel(String actor,long id,String expected){
  var a=customer(actor,true);own(id,a);var group=booking.lockedGroup(id);
  for(var b:group)if(!b.getCustomer().getId().equals(a.getId()))throw new AccessDeniedException("Đơn không thuộc bạn.");
  if(group.stream().allMatch(b->"CANCELLED".equals(b.getStatus())))return new Outcome(false,null,view(group.getFirst()));
  var fresh=preview(group,a);
  if(!fresh.allowed())throw new IllegalArgumentException(fresh.consequence());
  if(!fresh.snapshot().equals(expected))return new Outcome(true,fresh,null);
  var cancelled=booking.cancel(id,a);return new Outcome(false,null,view(cancelled));
 }
 public LocalDateTime now(){return booking.now();}
}
