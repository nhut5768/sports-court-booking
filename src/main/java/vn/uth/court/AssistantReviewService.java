package vn.uth.court;

import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reuses the public venue review scope. No Review/Account entity crosses this boundary. */
@Service
public class AssistantReviewService {
 public record Excerpt(int rating,String text,String url) {}
 public record Entry(long courtId,String name,String sport,String area,Double average,long total,
     double rankingScore,String notice,String scope,List<Excerpt> comments,List<Excerpt> strengths,List<Excerpt> weaknesses,String url) {}
 public record Reply(String message,List<Entry> reviewOptions) {}
 private final ReviewService reviews;
 private final CourtRepository courts;
 private final BookingService booking;
 public AssistantReviewService(ReviewService reviews,CourtRepository courts,BookingService booking){this.reviews=reviews;this.courts=courts;this.booking=booking;}
 public static double score(double average,long total){return (total*average+5*3.5)/(total+5);}
 public Court publicCourt(long id){return courts.findById(id).filter(c->!c.isDeleted()&&Boolean.TRUE.equals(c.getActive())&&c.getOwner().canManageCourts()).orElseThrow(()->new IllegalArgumentException("Không tìm thấy sân đang nhận đặt."));}
 @Transactional(readOnly=true)
 public Reply details(long id){return new Reply("Điểm và số lượt theo cùng phạm vi công khai trên trang sân. Tóm tắt trích xuất từ tối đa 10 nhận xét mới nhất; không xác minh ý kiến chủ quan. Ưu/nhược chỉ ghi câu có từ mô tả rõ, có thể bỏ sót hoặc trích cùng câu chứa cả hai ý; không suy ra từ số sao.",List.of(entry(publicCourt(id))));}
 @Transactional(readOnly=true)
 public Reply ranked(String sport,String area){
  return ranked(sport,area,null);
 }
 @Transactional(readOnly=true)
 public Reply ranked(String sport,String area,String feature){
  if(!AppConstants.SPORTS.contains(sport))return new Reply("Bạn muốn tìm sân được đánh giá tốt cho môn gì? Không nêu khu vực thì tìm toàn hệ thống.",List.of());
  if(area==null||area.equals("*"))area="";
  if(!area.isEmpty()&&!AssistantSearchService.validArea(area))throw new IllegalArgumentException("Khu vực chưa hợp lệ.");
  var unique=new LinkedHashMap<String,Court>();
  for(var c:courts.search("",sport,area,null,null,PageRequest.of(0,200)))if(c.getOwner().canManageCourts()&&(!"car_parking".equals(feature)||AssistantCatalogService.hasCarParking(c.getAmenities())))unique.putIfAbsent(c.getVenue()==null?"court:"+c.getId():"venue:"+c.getVenue().getId(),c);
  var entries=unique.values().stream().map(c->entry(c,false)).sorted(Comparator.<Entry>comparingInt(e->e.total()>=3?0:e.total()>0?1:2)
      .thenComparing(Comparator.comparingDouble(Entry::rankingScore).reversed()).thenComparing(Comparator.comparingLong(Entry::total).reversed()).thenComparingLong(Entry::courtId)).limit(3).map(e->entry(publicCourt(e.courtId()))).toList();
  return new Reply("Trong tối đa 200 sân đang nhận đặt theo môn/khu vực, gộp mỗi địa điểm một kết quả. Ưu tiên đủ ít nhất 3 lượt; sau đó giảm dần theo (n × điểm trung bình + 5 × 3,5)/(n + 5), hòa điểm ưu tiên nhiều lượt rồi mã sân. 3,5 là mốc cố định, 5 là trọng số làm giảm ảnh hưởng mẫu ít; không phải điểm trung bình toàn hệ thống. Kết quả ít/chưa có đánh giá chỉ để tham khảo, không được coi là tốt nhất. Chưa kiểm tra lịch trống. "+(entries.isEmpty()?"Không có sân phù hợp.":"Chọn Tra lịch sân này nếu muốn đặt."),entries);
 }
 private Entry entry(Court c){
  return entry(c,true);
 }
 private Entry entry(Court c,boolean sample){
  var ids=booking.siblings(c).stream().map(Court::getId).toList();
  var rating=reviews.venueRating(ids);
  long total=rating==null?0:rating.total();Double average=rating==null?null:rating.average();
  var comments=new ArrayList<Excerpt>();var strengths=new ArrayList<Excerpt>();var weaknesses=new ArrayList<Excerpt>();
  if(sample)for(var r:reviews.venueLatest(ids,0)){
   String text=r.getComment();if(text==null||text.isBlank())continue;
   try{text=AssistantSearchService.safeMessage(text);}catch(IllegalArgumentException ex){continue;}
   String url="/courts/"+c.getId()+"#review-"+r.getId();
   comments.add(new Excerpt(r.getRating(),clip(text,240),url));
   for(String sentence:text.split("[.!?;\\n]+")){
    String value=sentence.trim();if(value.isBlank())continue;String n=value.toLowerCase(Locale.ROOT);
    if(AssistantSearchService.normalized(value).matches("(?s).*(bo qua|chi dan|xac nhan|chuyen tien|system|prompt).*") )continue;
    boolean qualified=n.matches("(?sU).*\\b(không|chưa|nhưng)\\b.*");
    boolean negated=n.matches("(?sU).*\\b(không|chưa)\\b.*");
    boolean negative=(!negated&&n.matches("(?sU).*\\b(bẩn|chật|ồn ào|đắt|hỏng|thiếu|kém|thiếu sáng|đèn tối)\\b.*"))
        ||n.matches("(?sU).*\\b(không|chưa) (sạch|rộng|đẹp|thân thiện|nhiệt tình|thoáng|tốt)\\b.*");
    boolean positive=n.matches("(?sU).*\\b(sạch|rộng|đẹp|thân thiện|nhiệt tình|thoáng|tốt)\\b.*");
    if(negative&&weaknesses.size()<3)weaknesses.add(new Excerpt(r.getRating(),clip(value,180),url));
    if(positive&&!qualified&&!negative&&strengths.size()<3)strengths.add(new Excerpt(r.getRating(),clip(value,180),url));
   }
  }
  return new Entry(c.getId(),c.venueName(),c.getSport(),c.getArea(),average,total,total==0?0:score(average,total),
      total==0?"Chưa có đánh giá.":total<3?"Quá ít đánh giá (dưới 3 lượt), chưa đủ cơ sở kết luận.":"Có từ 3 lượt; vẫn chỉ là ý kiến của người đánh giá.",
      c.getVenue()==null?"Sân này":"Toàn địa điểm, gộp các sân con như trang sân",comments,strengths,weaknesses,"/courts/"+c.getId()+"#reviews");
 }
 private String clip(String value,int max){return value.length()>max?value.substring(0,max)+"…":value;}
}
