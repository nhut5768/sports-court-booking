package vn.uth.court;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public facts only; shares the court repository and public venue rating scope. */
@Service
public class AssistantCatalogService {
 public record Card(long courtId,String name,String venue,String address,String sport,String area,String amenities,
     int openHour,int closeHour,BigDecimal fromHourly,Double average,long reviewCount,String url) {}
 public record Reply(String message,List<Card> courts,List<CourtAssistantService.Link> links) {}
 private final CourtRepository courts;private final ReviewService reviews;private final BookingService booking;
 public AssistantCatalogService(CourtRepository courts,ReviewService reviews,BookingService booking){this.courts=courts;this.reviews=reviews;this.booking=booking;}
 public List<String> areas(){return courts.assistantAreas();}
 public static boolean hasCarParking(String amenities){
  if(amenities==null)return false;
  for(String sentence:AssistantSearchService.normalized(amenities).split("[.;!\\n]+")){
   if(sentence.matches("(?s).*(khong|chua|cam|khong ro).*") )continue;
   if(sentence.matches("(?s).*(o to|oto|xe hoi|car parking).*")&&sentence.matches("(?s).*(dau|do|bai|parking).*") )return true;
  }
  return false;
 }
 private String publicText(String value){if(value==null||value.isBlank())return "Chưa công bố";try{return AssistantSearchService.safeMessage(value);}catch(IllegalArgumentException ex){return "Nội dung chứa thông tin nhạy cảm đã được ẩn; xem trang sân.";}}
 public Court publicCourt(long id){return courts.findById(id).filter(c->!c.isDeleted()&&Boolean.TRUE.equals(c.getActive())&&c.getOwner().canManageCourts()).orElseThrow(()->new IllegalArgumentException("Không tìm thấy sân đang nhận đặt với mã này."));}
 private Card card(Court c){var rating=reviews.venueRating(booking.siblings(c).stream().map(Court::getId).toList());return new Card(c.getId(),c.getName(),c.venueName(),c.getAddress(),c.getSport(),c.getArea(),publicText(c.getAmenities()),c.getOpenHour(),c.getCloseHour(),c.getMinPrice()==null?c.getPrice():c.getMinPrice(),rating==null?null:rating.average(),rating==null?0:rating.total(),"/courts/"+c.getId());}
 @Transactional(readOnly=true)
 public Reply find(JsonNode criteria,Set<Long> excluded){
  String sport=criteria.path("sport").asText(""),area=criteria.path("allAreas").asBoolean(false)?"":criteria.path("area").asText("");
  if(!sport.isEmpty()&&!AppConstants.SPORTS.contains(sport))throw new IllegalArgumentException("Môn chưa hợp lệ.");
  if(!area.isEmpty()&&!AssistantSearchService.validArea(area))throw new IllegalArgumentException("Khu vực chưa hợp lệ.");
  List<Court> result=new ArrayList<>();
  for(var c:courts.search("",sport,area,null,null,PageRequest.of(0,200))){
   if(excluded.contains(c.getId())||!c.getOwner().canManageCourts())continue;
   if("car_parking".equals(criteria.path("feature").asText())&&!hasCarParking(c.getAmenities()))continue;
   if(criteria.hasNonNull("maxHourly")&&(c.getMinPrice()==null?c.getPrice():c.getMinPrice()).compareTo(criteria.path("maxHourly").decimalValue())>0)continue;
   if(criteria.hasNonNull("name")&&!AssistantSearchService.normalized(c.getName()+" "+c.venueName()).contains(AssistantSearchService.normalized(criteria.path("name").asText())))continue;
   result.add(c);
  }
  result.sort(Comparator.comparing((Court c)->c.getMinPrice()==null?c.getPrice():c.getMinPrice()).thenComparing(Court::getId));
  var cards=result.stream().limit(3).map(this::card).toList();
  return new Reply(cards.isEmpty()?"Không có sân khớp thông tin đã công bố trong tối đa 200 sân đã kiểm tra. Không suy ra tiện ích khi sân chưa công bố.":"Tối đa 3 sân khớp dữ liệu công khai, xếp theo giá từ thấp đến cao. Giá từ là VND/giờ, không phải tổng cả buổi; chưa kiểm tra lịch trống. Điểm/số lượt gộp theo địa điểm như trang sân.",cards,List.of());
 }
 @Transactional(readOnly=true)
 public Reply details(long id){
  var c=publicCourt(id);var map=c.getVenue()==null?MapLinks.of(null,c.getAddress()):c.getVenue().map();
  String where="Địa chỉ: "+publicText(c.getAddress())+". "+(map.pinned()?"Chủ sân đã ghim vị trí trên Google Maps; nút Chỉ đường mở đường đi tới đúng điểm ghim.":"Chủ sân chưa ghim vị trí; nút Chỉ đường tìm theo địa chỉ, nên kiểm tra lại khi tới gần.");
  var links=List.of(new CourtAssistantService.Link("Chỉ đường (Google Maps)",map.directionsUrl()),new CourtAssistantService.Link("Xem bản đồ trên trang sân","/courts/"+c.getId()+"#court-location"));
  return new Reply("Thông tin sân đã công bố. "+where+" Không cần ngày, giờ hoặc ngân sách để xem tiện ích. Tra lịch để biết giá từng giờ và tổng buổi.",List.of(card(c)),links);
 }
 @Transactional(readOnly=true)
 public Reply compare(List<Long> ids){
  var cards=ids.stream().distinct().limit(3).map(this::publicCourt).map(this::card).toList();
  return new Reply(cards.isEmpty()?"Bạn muốn so sánh những sân nào? Hãy tìm sân trước hoặc cho biết mã sân.":"So sánh theo địa chỉ, tiện ích đã công bố, giờ mở cửa, giá từ/giờ và điểm/số lượt thực tế. Không tự kết luận sân tốt nhất từ một lượt 5 sao. Lịch trống và giá buổi cần tra riêng.",cards,List.of());
 }
}
