package vn.uth.court;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Results go directly to the UI, never back into the model context. */
@Service
public class AssistantLookupService {
 private final CourtRepository courts;
 private final AccountRepository accounts;
 private final BookingRepository bookings;
 private final BookingService booking;
 public AssistantLookupService(CourtRepository courts,AccountRepository accounts,BookingRepository bookings,BookingService booking){
  this.courts=courts;this.accounts=accounts;this.bookings=bookings;this.booking=booking;
 }
 private CourtAssistantService.Reply reply(String message,List<CourtAssistantService.Link> links){return new CourtAssistantService.Reply(message,links);}
 public static String policyText(){return "Cọc "+AppConstants.DEPOSIT_PERCENT+"%; giữ chỗ "+AppConstants.DEPOSIT_HOLD_MINUTES+" phút; chỉ đặt trong "+AppConstants.MAX_BOOKING_DAYS+" ngày tới, theo khung 60 phút tròn giờ. Khách hủy trước giờ chơi trên "+AppConstants.CUSTOMER_CANCEL_HOURS+" tiếng; hủy sau khi cọc sẽ mất cọc. Chủ sân xác nhận tiền thực nhận.";}
 @Transactional(readOnly=true)
 public CourtAssistantService.Reply lookup(JsonNode input,String actor){
  return switch(input.path("action").asText()){
   case "my_bookings" -> ownBookings(actor);
   case "court_details" -> details(input);
   case "policy" -> reply(policyText(),List.of(new CourtAssistantService.Link("Chính sách đặt sân","/policies/booking")));
   default -> throw new IllegalArgumentException("Công cụ không hợp lệ.");
  };
 }
 private CourtAssistantService.Reply ownBookings(String actor){
  if(actor==null)throw new AccessDeniedException("Cần đăng nhập.");
  var a=accounts.findByEmail(actor).orElseThrow(()->new AccessDeniedException("Tài khoản không khả dụng."));
  if(!"CUSTOMER".equals(a.getRole())||a.isLocked()||!a.isEmailVerified()||a.requiresEmailOtp())throw new AccessDeniedException("Không đủ quyền.");
  var rows=bookings.findByCustomerIdOrderByCreatedAtDesc(a.getId(),PageRequest.of(0,5));
  StringBuilder text=new StringBuilder(rows.isEmpty()?"Bạn chưa có đơn đặt sân.":"Tối đa 5 đơn gần nhất của bạn:");
  var links=new ArrayList<CourtAssistantService.Link>();
  for(var b:rows){text.append("\n#").append(b.getId()).append(" · ").append(b.getCourt().getName()).append(" · ").append(b.getPlayDate()).append(" · ").append(b.getStartHour()).append(":00 · ").append(b.statusLabel());links.add(new CourtAssistantService.Link("Đơn #"+b.getId(),"/bookings/"+b.getId()));}
  return reply(text.toString(),links);
 }
 private CourtAssistantService.Reply details(JsonNode input){
  var id=input.path("courtId");
  if(!id.isIntegralNumber()||!id.canConvertToLong()||id.longValue()<1)return reply("Bạn cho biết mã sân trên thẻ hoặc liên kết trang sân cần xem nhé.",List.of());
  var optional=courts.findById(id.longValue()).filter(c->!c.isDeleted()&&Boolean.TRUE.equals(c.getActive())&&c.getOwner().canManageCourts());
  if(optional.isEmpty())return reply("Không tìm thấy sân đang nhận đặt với mã này.",List.of());
  var c=optional.get();var link=new CourtAssistantService.Link("Xem sân và chính sách","/courts/"+c.getId()+"#court-policies");
  String text=c.getName()+" · "+c.getAddress()+"\nMôn: "+c.getSport()+" · "+c.getArea()+"\nMở cửa: "+c.getOpenHour()+":00–"+c.getCloseHour()+":00\nGiá cơ bản: "+c.getPrice().toPlainString()+"đ/giờ (giá từng giờ xem lịch).\nTiện ích: "+(c.getAmenities()==null||c.getAmenities().isBlank()?"Chưa công bố":c.getAmenities());
  if(!input.hasNonNull("date"))return reply(text,List.of(link));
  LocalDate date;
  try{if(!input.path("date").isTextual())throw new IllegalArgumentException();date=LocalDate.parse(input.path("date").asText());booking.checkDate(date);}catch(RuntimeException ex){return reply("Ngày chưa hợp lệ. Chọn ngày trong 30 ngày tới.",List.of(link));}
  StringBuilder result=new StringBuilder(text+"\nLịch và giá ngày "+date+":");
  for(var slot:booking.slots(c,date))result.append("\n").append(slot.label()).append(" · ").append(slot.price().toPlainString()).append("đ · ").append("FREE".equals(slot.state())?"Còn trống":"Không còn trống");
  return reply(result+"\nGiá và lịch sẽ được kiểm tra lại khi xác nhận phiếu.",List.of(link));
 }
}
