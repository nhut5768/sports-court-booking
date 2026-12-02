package vn.uth.court;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;

/** Deterministic chat controls. This service has no Gemini dependency. */
@Service
public class AssistantFlowService {
 public record Choice(String label,String value) {}
 public record Step(int number,String field,String title,String type,List<Choice> choices,String min,String max) {}
 public record Command(String action,String field,String value) {}
 private final ObjectMapper json;
 private final BookingService booking;
 private final AssistantSearchService search;
 @org.springframework.beans.factory.annotation.Autowired private CourtRepository courts;
 public AssistantFlowService(ObjectMapper json,BookingService booking,AssistantSearchService search){this.json=json;this.booking=booking;this.search=search;}
 public ObjectNode empty(){return json.createObjectNode();}
 public ObjectNode tree(Object body){return json.valueToTree(body);}
 public Step step(ObjectNode input){
  ObjectNode c=input==null?empty():input;
  if(!AppConstants.SPORTS.contains(c.path("sport").asText()))return new Step(1,"sport","Bạn muốn chơi môn gì?","select",AppConstants.SPORTS.stream().map(s->new Choice(s,s)).toList(),null,null);
  if(!c.path("allAreas").asBoolean(false)&&!AssistantSearchService.validArea(c.path("area").asText()))return areaStep();
  LocalDate date;
  try{date=LocalDate.parse(c.path("date").asText());booking.checkDate(date);}
  catch(RuntimeException ex){return new Step(3,"date","Bạn muốn chơi ngày nào?","date",List.of(new Choice("Hôm nay",booking.today().toString()),new Choice("Ngày mai",booking.today().plusDays(1).toString())),booking.today().toString(),booking.today().plusDays(AppConstants.MAX_BOOKING_DAYS).toString());}
  try{for(int h:search.hours(c))if(!date.atTime(h,0).isAfter(booking.now()))throw new IllegalArgumentException();}
  catch(IllegalArgumentException ex){
   List<Choice> choices=new ArrayList<>();for(int h=0;h<24;h++)if(date.atTime(h,0).isAfter(booking.now()))choices.add(new Choice(String.format("%02d–%02dh",h,h+1),String.valueOf(h)));
   return new Step(4,"hours","Chọn từng khung 1 giờ muốn chơi (có thể chọn nhiều).","hours",choices,null,null);
  }
  // Budget is optional: customers are never asked for it. A budget they volunteer still filters results.
  return null;
 }
 public ObjectNode apply(ObjectNode previous,String field,String value){
  if(field==null||value==null)throw new IllegalArgumentException();
  ObjectNode c=previous==null?empty():previous.deepCopy();
  switch(field==null?"":field){
   case "sport"->{if(!AppConstants.SPORTS.contains(value))throw new IllegalArgumentException();c.put("sport",value);}
   case "area"->{if("*".equals(value)){c.remove("area");c.put("allAreas",true);}else{if(!AssistantSearchService.validArea(value))throw new IllegalArgumentException();c.put("area",value);c.put("allAreas",false);}}
   case "date"->{LocalDate date=parseDate(value);booking.checkDate(date);c.put("date",date.toString());}
   case "hours"->{
    List<Integer> hours=Arrays.stream(value.split(",",-1)).map(Integer::valueOf).toList();hours=BookingService.validateHours(hours);
    LocalDate date=parseDate(c.path("date").asText());booking.checkDate(date);
    var array=json.createArrayNode();for(int h:hours){if(!date.atTime(h,0).isAfter(booking.now()))throw new IllegalArgumentException();array.add(h);}c.set("hours",array);
   }
   case "budget"->{
    c.remove(List.of("minPrice","perHourBudget"));
    if("unlimited".equals(value)){c.remove("maxPrice");c.put("unlimited",true);}
    else{if(!value.matches("\\d{1,9}"))throw new IllegalArgumentException();BigDecimal amount=new BigDecimal(value);if(amount.compareTo(new BigDecimal("100000000"))>0)throw new IllegalArgumentException();c.put("maxPrice",amount);c.put("unlimited",false);}
   }
   default->throw new IllegalArgumentException();
  }
  return c;
 }
 public Step areaStep(){
  var names=new TreeSet<String>(AppConstants.AREAS);if(courts!=null)names.addAll(courts.assistantAreas());
  var choices=new ArrayList<Choice>();choices.add(new Choice("Toàn hệ thống","*"));names.forEach(a->choices.add(new Choice(a,a)));
  return new Step(2,"area","Khu vực nào, hoặc chọn toàn hệ thống?","select",choices,null,null);
 }
 private LocalDate parseDate(String value){if("today".equals(value))return booking.today();if("tomorrow".equals(value))return booking.today().plusDays(1);try{return LocalDate.parse(value);}catch(java.time.DateTimeException ex){throw new IllegalArgumentException();}}
 public Optional<Command> local(String message,ObjectNode criteria){
  String n=AssistantSearchService.normalized(message).trim().replaceAll("[.!?]+$","");
  String action=switch(n){case "tim san","bat dau","chon tung buoc"->"start";case "re hon"->"cheaper";case "san khac"->"other";case "doi gio"->"time";case "doi ngan sach"->"budget";case "tim lai tu dau"->"reset";case "huong dan huy dat san","huong dan huy"->"cancel_help";case "huong dan dat san"->"booking_help";default->null;};
  if(action!=null)return Optional.of(new Command(action,null,null));
  for(String s:AppConstants.SPORTS)if(AssistantSearchService.normalized(s).equals(n))return Optional.of(new Command("set","sport",s));
  for(String s:AppConstants.AREAS)if(AssistantSearchService.normalized(s).equals(n))return Optional.of(new Command("set","area",s));
  if(n.equals("tat ca khu vuc")||n.equals("toan he thong"))return Optional.of(new Command("set","area","*"));
  if(n.equals("hom nay")||n.equals("mai")||n.equals("ngay mai"))return Optional.of(new Command("set","date",n.equals("hom nay")?booking.today().toString():booking.today().plusDays(1).toString()));
  if(n.matches("\\d{4}-\\d{2}-\\d{2}"))return Optional.of(new Command("set","date",n));
  Step step=step(criteria);
  if(n.equals("khong gioi han"))return Optional.of(new Command("set","budget","unlimited"));
  if(n.matches("\\d{1,6}\\s*k"))return Optional.of(new Command("set","budget",new BigDecimal(n.replaceAll("[\\sk]","")).multiply(BigDecimal.valueOf(1000)).toPlainString()));
  if(step!=null&&step.field().equals("budget")){
   if(n.matches("\\d{1,9}"))return Optional.of(new Command("set","budget",n));
  }
  if(((step!=null&&step.field().equals("hours"))||(n.contains("h")&&criteria!=null&&criteria.hasNonNull("date")))&&n.matches("\\d{1,2}(?:h)?(?:,\\s*\\d{1,2}(?:h)?)*"))return Optional.of(new Command("set","hours",n.replace("h","").replace(" ","")));
  return Optional.empty();
 }
}
