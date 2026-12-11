package vn.uth.court;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Small, deterministic Vietnamese grammar for common actions and references. Unknown text uses AI once. */
@Service
public class AssistantLanguageService {
 private final ObjectMapper json;private final AssistantCatalogService catalog;private final BookingService booking;
 public AssistantLanguageService(ObjectMapper json,AssistantCatalogService catalog,BookingService booking){this.json=json;this.catalog=catalog;this.booking=booking;}
 public Optional<ObjectNode> parse(String message){
  String n=Texts.stripTrailing(AssistantSearchService.normalized(message).trim(),".!?");var out=json.createObjectNode();
  if(n.matches("(tim san|bat dau|chon tung buoc|mai|ngay mai|hom nay|re hon|san khac|doi gio|doi ngan sach|tim lai tu dau)"))return Optional.empty();
  var areas=new TreeSet<String>(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));areas.addAll(AppConstants.AREAS);areas.addAll(catalog.areas());
  for(String s:AppConstants.SPORTS)if(contains(n,AssistantSearchService.normalized(s)))out.put("sport",s);
  for(String a:areas)if(contains(n,AssistantSearchService.normalized(a))&&(!a.equals("Khác")||n.contains("khu vuc khac")||n.equals("khac"))){out.put("area",a);break;}
  if(n.contains("tat ca khu vuc")||n.contains("toan he thong")||n.contains("bat ky khu vuc")||n.contains("o dau cung duoc")){out.put("allAreas",true);out.remove("area");}
  if(n.matches("(?s).*(o to|oto|xe hoi|car parking).*")&&n.matches("(?s).*(dau|do|bai|parking).*") )out.put("feature","car_parking");
  if(n.contains("bo loc tien ich")||n.contains("khong can bai xe"))out.put("feature","none");
  var position=Pattern.compile("(?:san|cai) (?:thu )?(nhat|mot|hai|ba|tu|\\d+)(?=\\s|$)").matcher(n);
  if(position.find()&&(n.contains("thu ")||!position.group(1).matches("\\d+"))){String p=position.group(1);out.put("position",switch(p){case "nhat","mot"->1;case "hai"->2;case "ba"->3;case "tu"->4;default->Integer.parseInt(p);});}
  var id=Pattern.compile("(?:ma san|san ma|san so|san)\\s*+#?+\\s*+(\\d{1,18}+)(?=\\s|$|[?!.,])").matcher(n);if(id.find())try{out.put("courtId",Long.parseLong(id.group(1)));}catch(NumberFormatException ignored){}
  if(n.contains("san nay")||n.contains("san do")||n.contains("san vua"))out.put("currentCourt",true);
  var order=Pattern.compile("(?:don|booking)\\s*+(?:so|ma|#)?+\\s*+(\\d{1,18}+)(?=\\s|$|[?!.,])").matcher(n);if(order.find())try{out.put("bookingId",Long.parseLong(order.group(1)));}catch(NumberFormatException ignored){}
  var orderPosition=Pattern.compile("don thu (nhat|mot|hai|ba|\\d+)").matcher(n);if(orderPosition.find())out.put("orderPosition",switch(orderPosition.group(1)){case "nhat","mot"->1;case "hai"->2;case "ba"->3;default->Integer.parseInt(orderPosition.group(1));});
  if(n.contains("mai"))out.put("date",booking.today().plusDays(1).toString());else if(n.contains("hom nay")||n.contains("toi nay"))out.put("date",booking.today().toString());
  var iso=Pattern.compile("\\b\\d{4}-\\d{2}-\\d{2}\\b").matcher(n);if(iso.find())out.put("date",iso.group());
  var day=Pattern.compile("\\b(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?\\b").matcher(n);if(day.find())try{out.put("date",LocalDate.of(day.group(3)==null?booking.today().getYear():Integer.parseInt(day.group(3)),Integer.parseInt(day.group(2)),Integer.parseInt(day.group(1))).toString());}catch(RuntimeException ex){out.put("date","invalid");}
  var range=Pattern.compile("\\b(\\d{1,2}+)\\s*+(?:h|gio|:00)?+\\s*+(?:[-–—]|den)\\s*+(\\d{1,2}+)\\s*(?:h|gio|:00)?\\b").matcher(n);
  if(range.find()){var h=out.putArray("hours");int start=Integer.parseInt(range.group(1)),end=Integer.parseInt(range.group(2));if(start>=0&&end<=24&&end>start)for(int i=start;i<end;i++)h.add(i);}
  else{var hour=Pattern.compile("\\b(\\d{1,2})\\s*(?:h|gio|:00)\\b").matcher(n);if(hour.find())out.putArray("hours").add(Integer.parseInt(hour.group(1)));}
  if(n.matches("(?s).*\\b\\d{1,2}(?:h|:)\\s*[1-5]\\d\\b.*"))out.putArray("hours");
  var money=Pattern.compile("\\b(\\d{1,3}(?:[.,]\\d{3})+|\\d{1,9})\\s*(k|nghin|ngan|trieu|tr|dong|vnd|d)\\b").matcher(n);
  if(money.find()){
   long amount=Long.parseLong(money.group(1).replaceAll("[.,]",""));String unit=money.group(2);amount*=Set.of("k","nghin","ngan").contains(unit)?1000:Set.of("trieu","tr").contains(unit)?1000000:1;
   if(n.substring(0,money.start()).stripTrailing().endsWith("-"))amount=-amount;
   out.put(n.contains("/gio")||n.contains("moi gio")?"perHourBudget":"maxPrice",amount);out.put("unlimited",false);
  }
  if(n.contains("khong gioi han")){out.put("unlimited",true);out.remove("maxPrice");}
  String action=null;
  if(n.contains("doi lich")||(n.contains("doi ngay")&&n.contains("don")))action="reschedule";
  else if(n.matches("(?s).*(chuyen tien|nhan coc|da chuyen|da coc|thanh toan ho|ve may bay|mua giay|chan thuong).*"))action="unsupported";
  else if(n.contains("huong dan huy"))action="cancel_help";
  else if(n.matches("(?s).*\\bhuy\\b.*\\bdon\\b.*"))action="cancel_booking";
  else if(n.contains("don cua toi")||n.contains("lich cua toi")||n.contains("cac don da dat"))action="my_bookings";
  else if(n.contains("don nay")||out.has("bookingId")||out.has("orderPosition"))action="order_details";
  else if(n.contains("chinh sach"))action="policy";
  else if(n.contains("huong dan")||n.contains("cach dung")||n.contains("cach dat")||Set.of("xin chao","chao","hello","ban la ai").contains(n))action="help";
  else if(n.contains("so sanh"))action="compare";
  else if(n.contains("danh gia tot")||n.contains("danh gia cao")||n.contains("diem cao")||n.contains("san tot nhat"))action="top_rated";
  else if(n.contains("danh gia")||n.contains("nhan xet")||n.contains("uu diem")||n.contains("nhuoc diem")||n.contains("may sao")||n.contains("diem trung binh")||n.contains("xem diem"))action="court_reviews";
  else if(out.has("feature"))action="catalog";
  else if(n.contains("dat luon")||n.contains("dat ngay")||n.contains("lap phieu")||n.contains("chot san"))action="quote";
  else if(n.contains("con khong")||n.contains("con trong")||n.contains("tra lich")||n.contains("lich trong")||(hasCourt(out)&&out.has("hours")))action="availability";
  else if(n.contains("tien ich")||n.contains("thong tin")||n.contains("mo cua")||n.contains("dia chi")||n.contains("xem gia"))action=hasCourt(out)?"court_details":"catalog";
  else if(n.matches("(?s).*(doi sang|doi khu vuc|chuyen sang).*")){
   action="refine";
   if(!out.has("area")){String a=n.replaceFirst("^.*?(?:doi sang|doi khu vuc|chuyen sang)\\s*","").trim();if(AssistantSearchService.validArea(a))out.put("area",a);else out.put("askArea",true);}
  }
  else if(out.path("allAreas").asBoolean(false))action="refine";
  else if(n.contains("ngan sach")||out.has("maxPrice")||out.has("perHourBudget")||out.has("unlimited"))action="refine";
  else if(n.contains("dat san")||((n.contains("tim san")||n.contains("tim giup"))&&(out.has("sport")||out.has("area")||out.has("date")||out.has("hours")))||(out.has("sport")&&n.contains("san")))action="search";
  else if(hasCourt(out))action="select_court";
  else if(out.has("date")||out.has("hours")||(out.has("area")&&n.equals(AssistantSearchService.normalized(out.path("area").asText())))||(out.has("sport")&&n.equals(AssistantSearchService.normalized(out.path("sport").asText()))))action="refine";
  if(action==null)return Optional.empty();out.put("action",action);return Optional.of(out);
 }
 private boolean hasCourt(ObjectNode n){return n.has("courtId")||n.has("position")||n.has("currentCourt");}
 private boolean contains(String n,String phrase){return Pattern.compile("\\b"+Pattern.quote(phrase)+"\\b").matcher(n).find();}
}
