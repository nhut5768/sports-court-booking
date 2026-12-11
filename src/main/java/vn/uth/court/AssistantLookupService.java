package vn.uth.court;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;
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
 public static String policyText(){return "Thanh toán trước 100% tiền sân; giữ chỗ "+AppConstants.DEPOSIT_HOLD_MINUTES+" phút; chỉ đặt trong "+AppConstants.MAX_BOOKING_DAYS+" ngày tới, theo khung 60 phút tròn giờ. "+"Khách hủy trước giờ chơi từ "+AppConstants.REFUND_CUTOFF_HOURS+" tiếng trở lên được hoàn "+AppConstants.REFUND_PERCENT+"% số đã trả, chủ sân chuyển hoàn trong "+AppConstants.REFUND_DEADLINE_HOURS+" giờ; hủy muộn hơn thì không hoàn. Chủ sân hủy thì hoàn toàn bộ."+" Chủ sân xác nhận tiền thực nhận.";}
 /** One part of the Sân Nhà how-to; {@code topic} is matched against the accent-free question, null = always sent. */
 private record KnowledgeSection(Pattern topic,String text){}
 private static Pattern topic(String words){return Pattern.compile("\\b(?:"+words+")\\b");}
 private static final List<KnowledgeSection> KNOWLEDGE=knowledgeSections();
 private static List<KnowledgeSection> knowledgeSections(){return List.of(
  new KnowledgeSection(topic("chinh sach|huy|hoan|coc|giu cho"),"Chính sách: "+policyText()),
  new KnowledgeSection(topic("cach dat|dat san|dat cho|xac nhan dat"),"Cách đặt: chọn sân, ngày và giờ trên trang sân (hoặc nhờ trợ lý lập phiếu), kiểm tra phiếu rồi bấm Xác nhận đặt sân. Cần tài khoản khách hàng đã xác thực email và có số điện thoại."),
  new KnowledgeSection(topic("thanh toan|chuyen khoan|qr|coc|tra tien|ngan hang|xac nhan tu dong"),"Thanh toán: sau khi đặt, đơn ở trạng thái Chờ thanh toán; trang đơn hiện mã QR chuyển khoản tới tài khoản của chủ sân với toàn bộ tiền sân và nội dung chuyển khoản. Nếu chủ sân bật xác nhận tự động, chuyển đúng số tiền và nội dung thì đơn được xác nhận sau vài giây, trang đơn tự cập nhật, không cần bấm nút. Nếu chưa bật, chuyển xong thì bấm Tôi đã chuyển khoản; đơn chuyển sang Chờ xác nhận thanh toán cho tới khi chủ sân xác nhận đã nhận. Chuyển thiếu hoặc sai nội dung thì không tự xác nhận, liên hệ chủ sân. Không phải trả thêm tại sân."),
  new KnowledgeSection(topic("giu cho|tu huy|het han|thanh toan|chuyen khoan|qr|coc"),"Giữ chỗ: quá "+AppConstants.DEPOSIT_HOLD_MINUTES+" phút chưa báo đã chuyển khoản thì đơn tự hủy và giờ được trả lại cho người khác."),
  new KnowledgeSection(topic("huy|hoan"),"Hủy và hoàn tiền: khách tự hủy trên trang đơn trước khi giờ chơi bắt đầu. Đơn đã thanh toán hủy trước giờ chơi từ "+AppConstants.REFUND_CUTOFF_HOURS+" tiếng thì khách nhập tài khoản nhận hoàn tiền trên trang đơn và được hoàn "+AppConstants.REFUND_PERCENT+"%, chủ sân chuyển trong "+AppConstants.REFUND_DEADLINE_HOURS+" giờ; hủy muộn hơn thì không hoàn. Chủ sân hủy đơn thì hoàn toàn bộ. Sân Nhà không giữ tiền khách trả."),
  new KnowledgeSection(topic("chu san|phi duy tri|giay phep|can cuoc"),"Đăng ký chủ sân: dùng mục Dành cho chủ sân, đăng ký bằng email riêng, xác thực email, đồng ý điều khoản, nộp ảnh hai mặt căn cước và giấy phép kinh doanh, chờ quản trị viên duyệt hồ sơ rồi thanh toán phí duy trì tài khoản tháng đầu (phí duy trì thu hằng tháng); sau đó tự thêm địa điểm, sân và ghim vị trí Google Maps."),
  new KnowledgeSection(topic("tai khoan|dang ky|dang nhap|mat khau|otp|ma xac (?:thuc|nhan)|google|email|so dien thoai"),"Tài khoản: bấm Đăng ký, điền thông tin rồi nhập mã OTP 6 số gửi qua email ngay trên trang đăng ký; hoặc bấm Đăng nhập bằng Google (tạo tài khoản khách hàng). Nếu quên mật khẩu, bấm Quên mật khẩu ở trang đăng nhập, nhận mã qua email để đặt mật khẩu mới. Đặt sân cần thêm số điện thoại trong hồ sơ."),
  new KnowledgeSection(topic("ung dung|app|android|iphone|ios|tai ve"),"Ứng dụng điện thoại: bản Android tải tại trang sannha.site/app; chưa có bản iOS, người dùng iPhone dùng website trên trình duyệt."),
  new KnowledgeSection(topic("keo|giao luu|ghep"),"Kèo giao lưu: chủ sân mở kèo; khách giữ chỗ trong kèo rồi chuyển phần tiền sân của mình cho chủ kèo; khách không tự mở kèo."),
  new KnowledgeSection(null,"Hỗ trợ: hỏi chủ sân qua mục Nhắn chủ sân trong khung chat hoặc số điện thoại chủ sân trên trang đơn; vấn đề tài khoản/hồ sơ chủ sân liên hệ quản trị viên."));}
 /** Sân Nhà how-to the assistant may quote: every rule here mirrors BookingService/AppConstants, not marketing copy. */
 public static String knowledgeText(){return String.join("\n",KNOWLEDGE.stream().map(KnowledgeSection::text).toList());}
 /**
  * Only the parts a how-to question is about (plus how to get help), so the model reads a few hundred characters
  * instead of the whole guide; a question matching no topic gets everything.
  */
 public static String knowledgeFor(String normalizedQuestion){
  var picked=KNOWLEDGE.stream().filter(s->s.topic()!=null&&s.topic().matcher(normalizedQuestion).find()).map(KnowledgeSection::text).toList();
  if(picked.isEmpty())return knowledgeText();
  var parts=new ArrayList<>(picked);parts.add(KNOWLEDGE.getLast().text());return String.join("\n",parts);
 }
 /** Personalisation that may reach the model: given name and the latest order summary. Never email, phone, IDs or money. */
 public record CustomerContext(String givenName,String latestOrder) {}
 @Transactional(readOnly=true)
 public CustomerContext customer(String actor){
  if(actor==null)return null;
  var account=accounts.findByEmail(actor).filter(a->"CUSTOMER".equals(a.getRole())&&!a.isLocked()).orElse(null);
  if(account==null)return null;
  String latest=bookings.findByCustomerIdAndSourceOrderByCreatedAtDesc(account.getId(),Booking.SOURCE_ONLINE,PageRequest.of(0,1)).stream().findFirst()
   .map(b->publicText(b.getCourt().getName())+" · "+b.getPlayDate()+" · "+b.getStartHour()+"h · "+(holdOverdue(b)?"Quá hạn giữ chỗ":b.statusLabel())).orElse("Chưa có đơn");
  return new CustomerContext(givenName(account.getName()),latest);
 }
 private boolean holdOverdue(Booking b){return "PENDING_DEPOSIT".equals(b.getStatus())&&b.getHoldUntil()!=null&&!booking.now().isBefore(b.getHoldUntil());}
 /** Vietnamese names put the given name last: "Nguyễn Văn An" -> "An". */
 static String givenName(String fullName){
  if(fullName==null||fullName.isBlank())return null;
  var parts=fullName.strip().split("\\s+");String given=publicText(parts[parts.length-1]);
  return given==null||given.length()>40?null:given;
 }
 private static String publicText(String value){try{return AssistantSearchService.safeMessage(value);}catch(IllegalArgumentException ex){return null;}}
 @Transactional(readOnly=true)
 public CourtAssistantService.Reply lookup(JsonNode input,String actor){
  return switch(input.path("action").asText()){
   case "my_bookings" -> ownBookings(actor);
   case "court_details" -> details(input);
   case "policy" -> reply(knowledgeText(),List.of(new CourtAssistantService.Link("Chính sách đặt sân","/policies/booking")));
   default -> throw new IllegalArgumentException("Công cụ không hợp lệ.");
  };
 }
 private CourtAssistantService.Reply ownBookings(String actor){
  if(actor==null)throw new AccessDeniedException("Cần đăng nhập.");
  var a=accounts.findByEmail(actor).orElseThrow(()->new AccessDeniedException("Tài khoản không khả dụng."));
  if(!"CUSTOMER".equals(a.getRole())||a.isLocked()||!a.isEmailVerified()||a.requiresEmailOtp())throw new AccessDeniedException("Không đủ quyền.");
  var rows=bookings.findByCustomerIdAndSourceOrderByCreatedAtDesc(a.getId(),Booking.SOURCE_ONLINE,PageRequest.of(0,5));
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
