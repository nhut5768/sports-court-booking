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
 // Email/số điện thoại khách tự gõ không được gửi cho nhà cung cấp AI, kể cả khi viết tách bằng dấu cách, gạch hay chữ.
 private static final String MAIL_HOSTS="(?:gmail|yahoo|outlook|hotmail|icloud|proton(?:mail)?|live|ymail)";
 // Lượng từ possessive (++, *+) và số lần lặp có giới hạn: không quay lui, không đệ quy sâu với chuỗi dài.
 private static final String SEP_DOT="(?:\\.|\\(\\s*+dot\\s*+\\)|\\[\\s*+dot\\s*+\\]|\\bdot\\b|chấm|cham)";
 /** Có @ (dấu cách quanh @ vẫn bắt). Dấu cách quanh dấu chấm chỉ chấp nhận với nhà cung cấp email quen thuộc, để không nuốt câu sau. */
 private static final String EMAIL="(?iu)(?<![\\p{L}\\p{N}._%+-])[\\p{L}\\p{N}._%+-]++\\s*+@\\s*+(?:"+MAIL_HOSTS+"(?:\\s*+\\.\\s*+(?:com|vn|net|org|edu|co)){0,3}\\b|[\\p{L}\\p{N}-]++(?:\\.[\\p{L}\\p{N}-]++){1,5})";
 private static final String EMAIL_SPELLED="(?iu)(?<![\\p{L}\\p{N}._%+-])[\\p{L}\\p{N}._%+-]++\\s*+(?:\\(\\s*+at\\s*+\\)|\\[\\s*+at\\s*+\\]|\\bat\\b|a\\s*+còng|a\\s*+cong)\\s*+"
     +"(?:"+MAIL_HOSTS+"(?:\\s*+"+SEP_DOT+"\\s*+[a-z]{2,}+){0,3}|[\\p{L}\\p{N}-]++(?:\\s*+"+SEP_DOT.replace("\\.|","")+"\\s*+[a-z]{2,}+){1,3})";
 /** Số di động VN, các chữ số có thể cách nhau bằng bất kỳ số dấu cách, chấm, gạch, gạch dưới hay ngoặc. */
 private static final String PHONE="(?<!\\d)(?:\\+\\s*+84|0)[\\s().\\-_]*+[35789](?:[\\s().\\-_]*+\\d){8}(?!\\d)";
 /** Chữ số toàn khổ hoặc chữ số Unicode khác được đổi về 0-9 để không lách qua bộ lọc. */
 static String asciiDigits(String s){
  var out=new StringBuilder(s.length());
  s.codePoints().forEach(c->{if(Character.isDigit(c)&&(c<'0'||c>'9'))out.append((char)('0'+Character.digit(c,10)));else out.appendCodePoint(c);});
  return out.toString();
 }
 private static final String SECRET_WORD="(?:\\botp\\b|ma xac thuc|ma bao mat|mat khau|password|api.?key|\\bsecret\\b|\\btoken\\b|\\bbearer\\b)";
 private static final java.util.regex.Pattern SECRET_TOPIC=java.util.regex.Pattern.compile(SECRET_WORD);
 /** Câu hỏi về OTP/mật khẩu (quên, không nhận được mã, đổi mật khẩu...) được gửi cho trợ lý; chính mã hay mật khẩu thì không. */
 private static final java.util.regex.Pattern HELP_CUE=java.util.regex.Pattern.compile("\\?|\\b(?:quen|lay lai|dat lai|doi|khong nhan|chua nhan|khong thay|khong toi|lam sao|the nao|o dau|bao lau|het han|gui lai|nhap|la gi|can|phai)\\b");
 /** Giá trị bí mật: "là/:/= ..." ngay sau từ khóa, dãy 4–8 chữ số, hoặc chuỗi lẫn chữ và số từ 6 ký tự. */
 private static final java.util.regex.Pattern SECRET_VALUE=java.util.regex.Pattern.compile(SECRET_WORD+"(?:\\s++(?:cua|moi|cu)(?:\\s++\\w++){0,2})?\\s*+(?:\\bla\\b|[=:])\\s*+(?!gi\\b)\\S|(?<!\\d)\\d{4,8}(?!\\d)|\\b(?=[a-z]*+\\d)(?=\\d*+[a-z])[a-z0-9]{6,}+\\b");
 static boolean sharesSecret(String normalized){
  return SECRET_TOPIC.matcher(normalized).find()&&(SECRET_VALUE.matcher(normalized).find()||!HELP_CUE.matcher(normalized).find());
 }
 public static String safeMessage(String raw){
  String n=normalized(asciiDigits(raw));
  if(n.matches("(?s).*(so tai khoan|ngan hang|bank account|iban|swift|so the|chu tai khoan).*"))
   throw new IllegalArgumentException("Không gửi thông tin ngân hàng trong chat tư vấn. Hãy xem hướng dẫn thanh toán trên đơn của bạn.");
  if(sharesSecret(n)||(n.matches("\\d{4,8}")&&!n.matches("[1-9]\\d*000")))
   throw new IllegalArgumentException("Đừng gửi OTP, mật khẩu hoặc khóa API. Bạn chỉ cần cho biết môn, khu vực, ngày và giờ chơi.");
  return asciiDigits(raw)
      .replaceAll("(?i)https?://\\S+","[ẩn liên kết]")
      .replaceAll(EMAIL,"[ẩn email]").replaceAll(EMAIL_SPELLED,"[ẩn email]") // NOSONAR java:S8786 - chỉ lượng từ possessive, không quay lui; đo tuyến tính (32k ký tự < 30ms), xem AssistantPrivacyScrubTest
      .replaceAll(PHONE,"[ẩn điện thoại]")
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
 /** Free and taken hours of one court on one day; past hours are left out. */
 public record DayPlan(long courtId,String name,String date,List<Integer> free,List<Integer> taken) {}
 /** Consecutive hours as ranges: [6,7,8,14] -> "6h–9h, 14h–15h". */
 static String ranges(List<Integer> hours){
  var out=new StringJoiner(", ");int i=0;
  while(i<hours.size()){int start=hours.get(i),end=start;while(i+1<hours.size()&&hours.get(i+1)==end+1){end++;i++;}out.add(start+"h–"+(end+1)+"h");i++;}
  return out.toString();
 }
 private DayPlan plan(Court c,LocalDate date){
  var free=new ArrayList<Integer>();var taken=new ArrayList<Integer>();
  for(var slot:booking.slots(c,date)){if("FREE".equals(slot.state()))free.add(slot.hour());else if(Set.of("BOOKED","BLOCKED").contains(slot.state()))taken.add(slot.hour());}
  return new DayPlan(c.getId(),c.getName(),date.toString(),free,taken);
 }
 private Optional<Court> bookable(long id){return courts.findById(id).filter(c->!c.isDeleted()&&Boolean.TRUE.equals(c.getActive())&&c.getOwner().canManageCourts());}
 /** True when the customer gave a date but no hours (or hours=[]): answer with the day's free and taken slots. */
 public static boolean wantsSchedule(JsonNode criteria){
  if(criteria==null||!criteria.path("date").isTextual())return false;
  var h=criteria.path("hours");return h.isMissingNode()||h.isNull()||(h.isArray()&&h.isEmpty());
 }
 private static String line(DayPlan p){
  return p.name()+": "+(p.free().isEmpty()?"hết giờ trống":"còn trống "+ranges(p.free()))+(p.taken().isEmpty()?"":"; đã có người đặt/khóa "+ranges(p.taken()));
 }
 private LocalDate scheduleDate(ObjectNode criteria){var date=LocalDate.parse(criteria.path("date").asText());booking.checkDate(date);return date;}
 /** The day's schedule of the selected court, or of up to 5 courts matching sport/area. Prices are left to the quote. */
 @Transactional(readOnly=true)
 public Search schedule(ObjectNode criteria,Long selectedCourt){
  LocalDate date;
  try{date=scheduleDate(criteria);}
  catch(RuntimeException ex){return reply("Ngày chưa hợp lệ. Chọn từ hôm nay đến "+AppConstants.MAX_BOOKING_DAYS+" ngày tới.",criteria,List.of());}
  if(selectedCourt!=null){
   var c=bookable(selectedCourt);
   if(c.isEmpty())return reply("Sân bạn chọn hiện không nhận đặt online. Bạn chọn sân khác nhé.",criteria,List.of());
   var p=plan(c.get(),date);
   var text=new StringBuilder("Lịch sân ").append(line(p)).append(" (ngày ").append(date).append(", giờ đã qua không tính).");
   if(p.free().isEmpty())text.append(" ").append(nextFreeDays(c.get(),date));
   text.append(" Lịch đọc lúc này và được kiểm tra lại khi xác nhận; chưa giữ chỗ.");
   return new Search(text.toString(),List.of(new CourtAssistantService.Link("Xem lịch "+c.get().getName()+" ngày "+date,"/courts/"+c.get().getId()+"?date="+date)),List.of(),criteria);
  }
  String sport=criteria.path("sport").asText(""),area=criteria.path("allAreas").asBoolean(false)?"":criteria.path("area").asText("");
  if(!AppConstants.SPORTS.contains(sport))return reply("Bạn cho biết môn thể thao (và khu vực nếu muốn) để mình xem lịch trống cả ngày "+date+" nhé.",criteria,List.of());
  var open=new ArrayList<DayPlan>();var full=new ArrayList<String>();
  for(Court c:courts.search("",sport,area,null,null,PageRequest.of(0,200))){
   if(!c.getOwner().canManageCourts())continue;
   var p=plan(c,date);if(p.free().isEmpty())full.add(c.getName());else open.add(p);
  }
  String scope="môn "+sport+(area.isEmpty()?"":" ở "+area);
  if(open.isEmpty()&&full.isEmpty())return reply("Chưa có sân "+scope+" nhận đặt online.",criteria,List.of());
  open.sort(Comparator.comparing((DayPlan p)->-p.free().size()).thenComparingLong(DayPlan::courtId));
  var text=new StringBuilder("Lịch ngày "+date+", "+scope+" (giờ đã qua không tính):");
  open.stream().limit(5).forEach(p->text.append("\n- ").append(line(p)));
  if(open.size()>5)text.append("\n- Còn ").append(open.size()-5).append(" sân khác có giờ trống.");
  if(!full.isEmpty())text.append("\nĐã kín cả ngày: ").append(String.join(", ",full.stream().limit(5).toList())).append(full.size()>5?" và "+(full.size()-5)+" sân khác.":".");
  text.append("\nNói sân và giờ muốn chơi để mình lập phiếu; chưa giữ chỗ.");
  var links=open.stream().limit(3).map(p->new CourtAssistantService.Link("Lịch "+p.name(),"/courts/"+p.courtId()+"?date="+date)).toList();
  return new Search(text.toString(),links,List.of(),criteria);
 }
 private String nextFreeDays(Court c,LocalDate from){
  var found=new ArrayList<String>();var last=booking.today().plusDays(AppConstants.MAX_BOOKING_DAYS);
  for(int d=1;d<=7&&found.size()<2;d++){
   var day=from.plusDays(d);if(day.isAfter(last))break;
   var p=plan(c,day);if(!p.free().isEmpty())found.add(day+" ("+ranges(p.free())+")");
  }
  return found.isEmpty()?"Các ngày kế tiếp sân này cũng đã kín.":"Ngày gần nhất còn trống: "+String.join("; ",found)+".";
 }
 /**
  * When the selected court is taken at the requested hours: its other free hours that day plus other courts of the
  * same sport free at exactly those hours (same area first, then system-wide). Null when the court is not taken.
  */
 @Transactional(readOnly=true)
 public Search alternatives(ObjectNode criteria,long takenCourt){
  LocalDate date;List<Integer> hours;
  try{date=scheduleDate(criteria);hours=hours(criteria);}catch(RuntimeException ex){return null;}
  var c=bookable(takenCourt);if(c.isEmpty())return null;
  var p=plan(c.get(),date);
  if(p.free().containsAll(hours))return null;
  var others=search(criteria,Set.of(takenCourt));boolean widened=false;
  if(others.options().isEmpty()&&!criteria.path("allAreas").asBoolean(false)){
   var wide=criteria.deepCopy();wide.put("allAreas",true);wide.remove("area");others=search(wide,Set.of(takenCourt));widened=true;
  }
  String range=hours.getFirst()+"h–"+(hours.getLast()+1)+"h";
  var text=new StringBuilder(p.free().isEmpty()?"Sân "+p.name()+" đã kín cả ngày "+date+". "+nextFreeDays(c.get(),date):"Giờ khác còn trống ở sân "+p.name()+" ngày "+date+": "+ranges(p.free())+".");
  text.append(others.options().isEmpty()?" Chưa có sân "+c.get().getSport()+" khác còn trống đúng khung "+range+".":" Sân khác còn trống đúng khung "+range+(widened?" (đã mở rộng toàn hệ thống)":"")+": xem thẻ bên dưới, tổng tiền cả buổi nằm trên thẻ.");
  return new Search(text.toString(),List.of(new CourtAssistantService.Link("Xem lịch "+p.name()+" ngày "+date,"/courts/"+p.courtId()+"?date="+date)),others.options(),criteria);
 }
 /** Other free hours on the same day when no court fits the requested hours. Empty when the request is incomplete. */
 @Transactional(readOnly=true)
 public String otherHours(ObjectNode criteria){
  LocalDate date;int length;
  try{date=scheduleDate(criteria);length=hours(criteria).size();}catch(RuntimeException ex){return "";}
  String sport=criteria.path("sport").asText(""),area=criteria.path("allAreas").asBoolean(false)?"":criteria.path("area").asText("");
  if(!AppConstants.SPORTS.contains(sport))return "";
  var lines=new ArrayList<String>();
  for(Court c:courts.search("",sport,area,null,null,PageRequest.of(0,200))){
   if(lines.size()>=3)break;
   if(!c.getOwner().canManageCourts())continue;
   var free=plan(c,date).free();if(longestRun(free)>=length)lines.add(c.getName()+" "+ranges(free));
  }
  return lines.isEmpty()?"Ngày "+date+" không còn sân nào trống liền "+length+" giờ.":"Khung khác còn trống ngày "+date+": "+String.join("; ",lines)+".";
 }
 static int longestRun(List<Integer> hours){int best=0,run=0,prev=-2;for(int h:hours){run=h==prev+1?run+1:1;best=Math.max(best,run);prev=h;}return best;}
 private Search reply(String message,ObjectNode criteria,List<Option> options){return new Search(message,List.of(new CourtAssistantService.Link("Tìm và đặt sân thường","/")),options,criteria);}
}
