package vn.uth.court;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Only explicit public DTO fields can cross the model boundary. Private results terminate the loop. */
@Component
public class AssistantGrounding {
 private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(AssistantGrounding.class);
 private final ObjectMapper json;
 public AssistantGrounding(ObjectMapper json){this.json=json;}
 public void validateTool(JsonNode args){
  var allowed=Set.of("action","courtId","position","orderPosition","hour","minPrice","maxPrice","perHourBudget","sport","area","date","name","allAreas","unlimited","currentCourt","hours","positions","feature","change");
  args.fieldNames().forEachRemaining(f->{if(!allowed.contains(f))throw new IllegalArgumentException("Trường công cụ không được cấp quyền.");});
  if(!Set.of("catalog","top_rated","court_details","court_reviews","compare","availability","search","refine","select_court","quote","policy","matches","my_bookings","order_details","cancel_booking","reschedule").contains(args.path("action").asText()))throw new IllegalArgumentException("Công cụ không được cấp quyền.");
  for(String f:List.of("courtId","position","orderPosition","hour","minPrice","maxPrice","perHourBudget"))if(args.has(f)&&(!args.get(f).isIntegralNumber()||!args.get(f).canConvertToLong()||args.get(f).longValue()<0||args.get(f).longValue()>100000000))throw new IllegalArgumentException("Đầu vào số không hợp lệ.");
  for(String f:List.of("sport","area","date","name"))if(args.has(f)&&(!args.get(f).isTextual()||args.get(f).asText().length()>100))throw new IllegalArgumentException("Đầu vào văn bản không hợp lệ.");
  for(String f:List.of("allAreas","unlimited","currentCourt"))if(args.has(f)&&!args.get(f).isBoolean())throw new IllegalArgumentException("Đầu vào logic không hợp lệ.");
  for(String f:List.of("hours","positions"))if(args.has(f)){if(!args.get(f).isArray()||args.get(f).size()>24)throw new IllegalArgumentException("Danh sách không hợp lệ.");for(var n:args.get(f))if(!n.isIntegralNumber()||n.asInt()<0||n.asInt()>23)throw new IllegalArgumentException("Phần tử không hợp lệ.");}
 }
 public boolean privateResult(JsonNode result){for(String field:List.of("orders","quote","receipt","cancelQuote","cancelledBooking","authRequired"))if(result.has(field))return true;return false;}
 public String clarification(String answer){return clarification(answer,"");}
 /** A clarifying question may repeat only amounts the customer just typed (e.g. "20.000 cho cả buổi hay mỗi giờ?"). */
 public String clarification(String answer,String customerMessage){
  if(answer==null||answer.isBlank()||answer.length()>1500)throw invalid();
  String n=AssistantSearchService.normalized(answer);
  if(n.matches("(?s).*(da dat san|dat san thanh cong|da tao don|da huy don|da nhan coc|da chuyen tien|thanh toan thanh cong).*"))throw invalid();
  // Unicode word boundaries keep "2 điều" / "2 địa điểm" from being mistaken for "2 đ".
  if(Pattern.compile("(?U)https?://|javascript:|(?<!\\d)\\d++(?:[.,]\\d++)?+\\s*+(?:sao\\b|/5\\b)",Pattern.CASE_INSENSITIVE).matcher(answer).find())throw reject("UNGROUNDED_CLARIFICATION_FACT");
  var customerAmounts=amounts(customerMessage==null?"":customerMessage,true);
  for(var value:amounts(answer,false))if(customerAmounts.stream().noneMatch(p->p.compareTo(value)==0))throw reject("UNGROUNDED_CLARIFICATION_FACT");
  return answer.strip();
 }
 private static final Pattern MONEY=Pattern.compile("(?U)(\\d{1,3}(?:[.,]\\d{3})+|\\d+(?:[.,]\\d+)?)\\s*(triệu|trieu|nghìn|nghin|ngàn|ngan|vnđ|vnd|đồng|dong|đ|k)?\\b",Pattern.CASE_INSENSITIVE);
 /** Money amounts with a unit; with bareNumbers also unit-less numbers >= 1000 (customer replies like "20000" or "20.000"). */
 private Set<BigDecimal> amounts(String text,boolean bareNumbers){
  var out=new HashSet<BigDecimal>();var m=MONEY.matcher(text);
  while(m.find()){
   String digits=m.group(1),unit=m.group(2)==null?"":AssistantSearchService.normalized(m.group(2));
   try{
    BigDecimal value=Set.of("k","nghin","ngan","trieu").contains(unit)?new BigDecimal(digits.replace(',','.')).multiply(BigDecimal.valueOf(unit.equals("trieu")?1000000:1000)):new BigDecimal(digits.replaceAll("[.,]",""));
    if(!unit.isEmpty()||(bareNumbers&&value.compareTo(BigDecimal.valueOf(1000))>=0))out.add(value);
   }catch(NumberFormatException ex){if(!unit.isEmpty())throw invalid();}
  }
  return out;
 }
 public ObjectNode publicResult(JsonNode result,String id){
  if(privateResult(result))throw new IllegalArgumentException("Private result cannot be sent to model");
  var out=json.createObjectNode();out.put("evidenceId",id);
  for(String field:List.of("message","courts","reviewOptions","options","criteria","links","missingFields","code"))if(result.has(field))out.set(field,result.get(field).deepCopy());
  sanitize(out);return out;
 }
 private void sanitize(JsonNode node){
  if(node.isObject()){
   var object=(ObjectNode)node;var fields=new ArrayList<String>();object.fieldNames().forEachRemaining(fields::add);
   for(String field:fields){if(Set.of("customer","customerId","email","phone","reviewerName","bankCode","bankAccountNo","bankAccountName","snapshot","token","transferNote","qrUrl").contains(field)){object.remove(field);continue;}
    var value=object.get(field);if(value.isTextual())try{object.put(field,AssistantSearchService.safeMessage(value.asText()));}catch(IllegalArgumentException ex){object.put(field,"[Nội dung nhạy cảm đã được ẩn]");}else sanitize(value);
   }
  }else if(node.isArray())for(var item:node)sanitize(item);
 }
 public String validate(AiIntentClient.ChatTurn reply,Map<String,JsonNode> evidence){
  String answer=reply.answer();
  // Models sometimes omit or mistype the citation list. Fall back to all public data fetched this turn:
  // every monetary claim below is still checked against that backend evidence.
  var ids=reply.evidenceIds().stream().filter(evidence::containsKey).toList();
  if(ids.isEmpty())ids=List.copyOf(evidence.keySet());
  if(answer==null||answer.isBlank()||answer.length()>4000||ids.isEmpty())throw reject("ANSWER_OR_EVIDENCE_SCHEMA");
  String normalized=AssistantSearchService.normalized(answer);
  if(normalized.matches("(?s).*(da dat san|dat san thanh cong|da tao don|da huy don|huy don thanh cong|da nhan coc|da chuyen tien|thanh toan thanh cong).*"))throw invalid();
  if(Pattern.compile("https?://|javascript:|www\\.",Pattern.CASE_INSENSITIVE).matcher(answer).find())throw reject("MODEL_URL");
  var money=new HashSet<BigDecimal>();for(String id:ids)collectMoney(evidence.get(id),money);
  var matcher=Pattern.compile("(?U)(\\d{1,3}+(?:[.,]\\d{3})++|\\d{1,15}+(?:[.,]\\d{1,15}+)?+)\\s*+(triệu|trieu|nghìn|nghin|ngàn|ngan|vnđ|vnd|đồng|dong|đ|k)\\b",Pattern.CASE_INSENSITIVE).matcher(answer);
  while(matcher.find()){
   String digits=matcher.group(1),unit=AssistantSearchService.normalized(matcher.group(2));
   BigDecimal value;
   try{value=Set.of("k","nghin","ngan","trieu").contains(unit)?new BigDecimal(digits.replace(',','.')).multiply(BigDecimal.valueOf(unit.equals("trieu")?1000000:1000)):new BigDecimal(digits.replaceAll("[.,]",""));}catch(NumberFormatException ex){throw invalid();}
   if(money.stream().noneMatch(p->p.compareTo(value)==0)){log.warn("Assistant public monetary claim rejected: amount={} evidenceAmounts={}",value,money);throw reject("MONEY_NOT_IN_EVIDENCE");}
  }
  return answer.strip();
 }
 private void collectMoney(JsonNode node,Set<BigDecimal> amounts){
  if(node.isObject())node.fields().forEachRemaining(entry->{if(Set.of("price","fromHourly","amount","total","deposit","maxPrice","minPrice","depositAtRisk","perHourBudget").contains(entry.getKey())&&entry.getValue().isNumber())amounts.add(entry.getValue().decimalValue());
   // Amounts written by the backend itself in a tool message (e.g. a selected court's real total) are evidence too.
   else if("message".equals(entry.getKey())&&entry.getValue().isTextual())amounts.addAll(amounts(entry.getValue().asText(),false));
   else collectMoney(entry.getValue(),amounts);});
  else if(node.isArray())for(var item:node)collectMoney(item,amounts);
 }
 private AiUnavailableException invalid(){return new AiUnavailableException(AiUnavailableException.Reason.INVALID_RESPONSE);}
 private AiUnavailableException reject(String code){log.warn("Assistant output rejected: rule={}",code);return invalid();}
}
