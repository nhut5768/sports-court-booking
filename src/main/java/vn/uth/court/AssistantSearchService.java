package vn.uth.court;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Whitelisted intent fields only; provider output never becomes a query or URL. */
@Service
public class AssistantSearchService {
 public record Option(long courtId,String name,String venue,String address,String image,String date,
     List<Integer> hours,BigDecimal total,String url) {}
 public record Search(String message,List<CourtAssistantService.Link> links,List<Option> options,ObjectNode criteria) {}
 private final CourtRepository courts;
 private final BookingService booking;
 private final ObjectMapper json;
 public AssistantSearchService(CourtRepository courts,BookingService booking,ObjectMapper json){this.courts=courts;this.booking=booking;this.json=json;}
 static String normalized(String s){return Normalizer.normalize(s,Normalizer.Form.NFD).replaceAll("\\p{M}","").replace('đ','d').replace('Đ','D').toLowerCase(Locale.ROOT);}
 public static String safeMessage(String raw){
  String n=normalized(raw);
  if(n.matches("(?s).*(so tai khoan|ngan hang|bank account|iban|swift|so the|chu tai khoan).*"))
   throw new IllegalArgumentException("Không gửi thông tin ngân hàng trong chat tư vấn. Hãy xem hướng dẫn thanh toán trên đơn của bạn.");
  if(n.matches("(?s).*(\\botp\\b|ma xac thuc|ma bao mat|mat khau|password|api.?key|\\bsecret\\b|\\btoken\\b|\\bbearer\\b).*")||(n.matches("\\d{4,8}")&&!n.matches("[1-9]\\d*000")))
   throw new IllegalArgumentException("Đừng gửi OTP, mật khẩu hoặc khóa API. Bạn chỉ cần cho biết môn, khu vực, ngày và giờ chơi.");
  return raw.replaceAll("(?i)[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}","[ẩn email]")
      .replaceAll("(?i)https?://\\S+","[ẩn liên kết]")
      .replaceAll("(?<!\\d)(?:\\+84|0)[\\s().-]?[35789](?:[\\s().-]?\\d){8}(?!\\d)","[ẩn điện thoại]")
      .replaceAll("[A-Za-z0-9_\\-]{24,}","[ẩn chuỗi riêng]")
      .replaceAll("(?<!\\d)(?:\\d[ .-]?){9,23}(?!\\d)","[ẩn dãy số riêng]");
 }
 public ObjectNode merge(ObjectNode previous,JsonNode intent,String message,List<Option> last){
  ObjectNode next=previous==null?json.createObjectNode():previous.deepCopy();
  String n=normalized(message);
  if("reset".equals(intent.path("change").asText()))next.removeAll();
  for(String field:List.of("sport","area","date"))if(intent.hasNonNull(field)){
   JsonNode value=intent.get(field);
   boolean valid=value.isTextual()&&switch(field){case "sport"->AppConstants.SPORTS.contains(value.asText());case "area"->validArea(value.asText());default->value.asText().matches("\\d{4}-\\d{2}-\\d{2}");};
   if(valid)next.set(field,value);else next.putNull(field);
   if(field.equals("area")&&valid)next.put("allAreas",false);
  }
  if(intent.path("allAreas").asBoolean(false)){next.put("allAreas",true);next.remove("area");}
  if(intent.hasNonNull("feature")){
   if("car_parking".equals(intent.path("feature").asText()))next.put("feature","car_parking");
   else if("none".equals(intent.path("feature").asText()))next.remove("feature");
  }
  for(String field:List.of("minPrice","maxPrice"))if(intent.hasNonNull(field)){
   JsonNode value=intent.get(field);if(value.isNumber())next.set(field,value);else next.put(field,-1);
  }
  if(intent.path("unlimited").isBoolean())next.set("unlimited",intent.get("unlimited"));
  if(intent.hasNonNull("hours"))next.set("hours",intent.get("hours"));
  else if(intent.hasNonNull("hour"))next.set("hours",json.createArrayNode().add(intent.get("hour")));
  else if("time".equals(intent.path("change").asText())||n.contains("doi gio"))next.remove("hours");
  // Relative dates are resolved by the application clock, never by the model clock.
  if(n.matches("(?s).*\\b(ngay mai|mai)\\b.*"))next.put("date",booking.today().plusDays(1).toString());
  else if(n.contains("hom nay")||n.contains("toi nay"))next.put("date",booking.today().toString());
  if(n.matches("(?s).*\\b\\d{1,2}[h:]\\s*[1-5]\\d\\b.*"))next.remove("hours");
  if(n.contains("khong gioi han")||n.contains("khong can gioi han")){next.put("unlimited",true);next.remove("maxPrice");}
  if(n.contains("re hon")||"cheaper".equals(intent.path("change").asText())){
   if(!last.isEmpty()){
    BigDecimal cap=last.stream().map(Option::total).min(BigDecimal::compareTo).orElseThrow().subtract(BigDecimal.ONE).max(BigDecimal.ZERO);
    next.put("maxPrice",cap);next.put("unlimited",false);
   }
  }
  return next;
 }
 public static boolean validArea(String area){return area!=null&&!area.isBlank()&&area.length()<=100&&area.chars().noneMatch(Character::isISOControl);}
 public List<Integer> hours(JsonNode criteria){
  JsonNode h=criteria.path("hours");
  if(!h.isArray())throw new IllegalArgumentException("giờ chơi tròn giờ (ví dụ 18–20h)");
  List<Integer> values=new ArrayList<>();
  for(JsonNode v:h){if(!v.isIntegralNumber()||!v.canConvertToInt())throw new IllegalArgumentException("giờ chơi tròn giờ");values.add(v.intValue());}
  return BookingService.validateHours(values);
 }
 private BigDecimal money(JsonNode node){
  if(!node.isNumber()||node.decimalValue().scale()>0||node.decimalValue().signum()<0||node.decimalValue().compareTo(new BigDecimal("100000000"))>0)
   throw new IllegalArgumentException("Ngân sách phải là số VND không âm, tối đa 100 triệu cho cả buổi.");
  return node.decimalValue();
 }
 @Transactional(readOnly=true)
 public Search search(ObjectNode criteria,Set<Long> excluded){
  return search(criteria,excluded,null);
 }
 @Transactional(readOnly=true)
 public Search search(ObjectNode criteria,Set<Long> excluded,Long selectedCourt){
  var missing=new ArrayList<String>();
  String sport=criteria.path("sport").asText(""),area=criteria.path("area").asText("");
  if(!AppConstants.SPORTS.contains(sport))missing.add("môn thể thao");
  if(!criteria.path("allAreas").asBoolean(false)&&!validArea(area))missing.add("khu vực hoặc chọn toàn hệ thống");
  if(criteria.path("allAreas").asBoolean(false))area="";
  if(!criteria.path("date").isTextual())missing.add("ngày chơi");
  List<Integer> hours=List.of();
  try{hours=hours(criteria);}catch(IllegalArgumentException ex){missing.add("giờ chơi tròn giờ (ví dụ 18–20h)");}
  if(!missing.isEmpty())return reply("Bạn cho biết thêm "+String.join("; ",missing)+" nhé.",criteria,List.of());
  LocalDate date;
  BigDecimal min,max;
  try{
   date=LocalDate.parse(criteria.path("date").asText());booking.checkDate(date);
   min=criteria.hasNonNull("minPrice")?money(criteria.get("minPrice")):null;
   max=criteria.hasNonNull("maxPrice")?money(criteria.get("maxPrice")):null;
   if(min!=null&&max!=null&&min.compareTo(max)>0)throw new IllegalArgumentException("Ngân sách tối thiểu lớn hơn tối đa.");
   for(int h:hours)if(!date.atTime(h,0).isAfter(booking.now()))throw new IllegalArgumentException("Giờ chơi đã bắt đầu. Bạn chọn giờ khác nhé.");
  }catch(java.time.DateTimeException ex){return reply("Ngày chưa hợp lệ. Chọn từ hôm nay đến 30 ngày tới.",criteria,List.of());}
  catch(IllegalArgumentException ex){return reply(ex.getMessage(),criteria,List.of());}
  List<Option> options=new ArrayList<>();
  // Bounded, deterministic traversal of real subcourts, ranked by the full session price.
  final String requestedArea=area;
  var found=selectedCourt==null?courts.search("",sport,area,null,null,PageRequest.of(0,200)).getContent():courts.findById(selectedCourt)
      .filter(c->!c.isDeleted()&&Boolean.TRUE.equals(c.getActive())&&sport.equals(c.getSport())&&(requestedArea.isEmpty()||requestedArea.equals(c.getArea()))).stream().toList();
  String range=hours.isEmpty()?"":hours.getFirst()+"h–"+(hours.getLast()+1)+"h";
  // When the customer picked one specific court, explain exactly why it cannot be quoted instead of a generic "no match".
  String selectedIssue=selectedCourt!=null&&found.isEmpty()?"Sân bạn chọn hiện không nhận đặt cho môn "+sport+(requestedArea.isEmpty()?"":" ở "+requestedArea)+". Bạn chọn sân khác trong kết quả nhé.":null;
  for(Court c:found){
   if(selectedCourt!=null&&c.getId().longValue()!=selectedCourt.longValue())continue;
   if(excluded.contains(c.getId())||!c.getOwner().canManageCourts()){if(selectedCourt!=null)selectedIssue="Sân bạn chọn hiện chưa nhận đặt online. Bạn chọn sân khác nhé.";continue;}
   if("car_parking".equals(criteria.path("feature").asText())&&!AssistantCatalogService.hasCarParking(c.getAmenities())){if(selectedCourt!=null)selectedIssue="Sân bạn chọn chưa công bố chỗ đậu ô tô, nên không khớp bộ lọc bạn yêu cầu.";continue;}
   var slots=booking.slots(c,date);BigDecimal total=BigDecimal.ZERO;boolean free=true;Integer busy=null;
   for(int h:hours){var slot=slots.stream().filter(s->s.hour()==h&&"FREE".equals(s.state())).findFirst();if(slot.isEmpty()){free=false;busy=h;break;}total=total.add(slot.get().price());}
   if(selectedCourt!=null){
    if(!free)selectedIssue="Sân "+c.getName()+" đã kín giờ "+busy+"h–"+(busy+1)+"h ngày "+date+", nên chưa thể đặt khung "+range+". Bạn đổi giờ hoặc chọn sân khác nhé.";
    else if(max!=null&&total.compareTo(max)>0)selectedIssue="Sân "+c.getName()+" khung "+range+" ngày "+date+" có tổng "+Vnd.format(total)+", cao hơn ngân sách tối đa "+Vnd.format(max)+" bạn đưa ra. Nếu đồng ý mức giá này, hãy nhắn \"ngân sách "+Vnd.format(total)+"\" rồi chọn lại sân; chưa tạo đơn nào.";
    else if(min!=null&&total.compareTo(min)<0)selectedIssue="Sân "+c.getName()+" khung "+range+" có tổng "+Vnd.format(total)+", thấp hơn mức tối thiểu "+Vnd.format(min)+" bạn đặt ra. Bạn bỏ mức tối thiểu nếu vẫn muốn sân này nhé.";
   }
   if(!free||(min!=null&&total.compareTo(min)<0)||(max!=null&&total.compareTo(max)>0))continue;
   String image=c.getImages().isEmpty()?null:"/media/courts/"+c.getId()+"/"+c.getImages().getFirst().getStoredName();
   options.add(new Option(c.getId(),c.getName(),c.venueName(),c.getAddress(),image,date.toString(),hours,total,"/courts/"+c.getId()+"?date="+date));
  }
  options.sort(Comparator.comparing(Option::total).thenComparingLong(Option::courtId));
  options=options.stream().limit(3).toList();
  if(options.isEmpty()&&selectedIssue!=null)return reply(selectedIssue,criteria,options);
  String message=options.isEmpty()?"Không có sân phù hợp trong tối đa 200 sân con đã kiểm tra. Bạn thử đổi giờ, khu vực hoặc ngân sách nhé.":"Đây là tối đa 3 sân con còn trống, xếp theo tổng tiền cả buổi. Chọn sân để xem phiếu; chưa tạo đơn hay giữ chỗ.";
  return reply(message,criteria,options);
 }
 private Search reply(String message,ObjectNode criteria,List<Option> options){return new Search(message,List.of(new CourtAssistantService.Link("Tìm và đặt sân thường","/")),options,criteria);}
}
