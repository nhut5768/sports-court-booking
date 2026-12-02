package vn.uth.court;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class HomeController {

  private final CourtRepository courts;
  private final CourtImageRepository images;
  private final BookingService service;
  private final ReviewService reviews;

  public HomeController(
      CourtRepository courts,
      CourtImageRepository images,
      BookingService service,
      ReviewService reviews) {
    this.courts = courts;
    this.images = images;
    this.service = service;
    this.reviews = reviews;
  }

  @GetMapping("/")
  public String home(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String sport,
      @RequestParam(defaultValue = "") String area,
      @RequestParam(required = false) String minPrice,
      @RequestParam(required = false) String maxPrice,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(required = false) LocalDate date,
      Model model) {

    if (date != null) service.checkDate(date);
    BigDecimal minimum = money(minPrice);
    BigDecimal maximum = money(maxPrice);

    if ((minimum != null && minimum.signum() < 0)
        || (maximum != null && maximum.signum() < 0)) {
      throw new IllegalArgumentException("Giá không được nhỏ hơn 0.");
    }

    if (minimum != null
        && maximum != null
        && minimum.compareTo(maximum) > 0) {
      throw new IllegalArgumentException(
          "Giá từ không được lớn hơn giá đến.");
    }

    Page<Court> result =
        service.searchVenues(
            q.trim(),
            sport,
            area,
            minimum,
            maximum,
            date, page);

    Map<String, Long> counts = sportCounts();

    Map<Long,Long> availability = new LinkedHashMap<>();
    if (date != null) for (Court court : result) availability.put(court.getId(),service.siblings(court).stream().flatMap(c -> service.slots(c,date).stream()).filter(slot -> "FREE".equals(slot.state())).count());
    model.addAttribute("selectedDate", date);
    model.addAttribute("searchLastDate",service.today().plusDays(AppConstants.MAX_BOOKING_DAYS));
    model.addAttribute("availability",availability);
    model.addAttribute("hasSearch", !q.isBlank() || !sport.isBlank() || !area.isBlank() || minimum != null || maximum != null || date != null);
    model.addAttribute("courts", result);
    model.addAttribute("covers", covers(result.getContent()));
    Map<Long,ReviewService.Rating> venueRatings=new LinkedHashMap<>();
    for(Court c:result){var r=reviews.venueRating(service.siblings(c).stream().map(Court::getId).toList());if(r!=null)venueRatings.put(c.getId(),r);}
    model.addAttribute("ratings",venueRatings);

    // Danh sách môn và dữ liệu đếm sử dụng cùng một bộ khóa.
    model.addAttribute("sports", List.copyOf(counts.keySet()));
    model.addAttribute("sportCounts", counts);

    model.addAttribute("q", q);
    model.addAttribute("sport", sport);
    model.addAttribute("area", area);
    model.addAttribute("minPrice", minPrice);
    model.addAttribute("maxPrice", maxPrice);

    return "home";
  }

  @GetMapping("/courts/{id}")
  public String detail(
      @PathVariable Long id,
      @RequestParam(required = false) LocalDate date,
      @RequestParam(defaultValue = "0") int reviewPage,
      @RequestParam(defaultValue = "-1") int group,
      Model model,
      Principal principal) {

    Court court = service.loadDetails(id);
    LocalDate selectedDate = date == null ? service.today() : date;

    model.addAttribute("court", court);
    List<Court> siblings=service.siblings(court);
    model.addAttribute("venueCourt",service.loadDetails(siblings.get(0).getId()));
    int selectedGroup=group<0?Math.max(0,siblings.indexOf(siblings.stream().filter(c -> c.getId().equals(id)).findFirst().orElse(court)))/5:group;
    int groups=(siblings.size()+4)/5;
    if(selectedGroup>=groups)selectedGroup=Math.max(0,groups-1);
    int offset=selectedGroup*5;
    model.addAttribute("children",siblings.subList(offset,Math.min(offset+5,siblings.size())));
    model.addAttribute("childCount",siblings.size());
    model.addAttribute("childGroup",selectedGroup);
    model.addAttribute("childGroups",groups);
    Map<Long,Long> free=new LinkedHashMap<>();
    for(Court child:siblings)free.put(child.getId(),service.slots(child,selectedDate).stream().filter(s -> "FREE".equals(s.state())).count());
    model.addAttribute("childFree",free);
    model.addAttribute("childCovers",covers(siblings));
    model.addAttribute("date", selectedDate);
    model.addAttribute("slots", service.slots(court, selectedDate));
    model.addAttribute(
        "lastDate",
        service.today().plusDays(AppConstants.MAX_BOOKING_DAYS));

    boolean isOwner =
        principal != null
            && court.getOwner().getEmail().equals(principal.getName());

    model.addAttribute("isOwner", isOwner);
    model.addAttribute("rating", reviews.venueRating(siblings.stream().map(Court::getId).toList()));
    model.addAttribute("reviews", reviews.venueLatest(siblings.stream().map(Court::getId).toList(), reviewPage));

    return "detail";
  }

  private Map<Long, CourtImage> covers(List<Court> courtList) {
    Map<Long, CourtImage> result = new LinkedHashMap<>();

    List<Long> ids =
        courtList.stream()
            .map(Court::getId)
            .toList();

    if (ids.isEmpty()) {
      return result;
    }

    for (CourtImage image :
        images.findByCourtIdInOrderBySortOrderAsc(ids)) {
      result.putIfAbsent(image.getCourt().getId(), image);
    }

    return result;
  }

  private Map<String, Long> sportCounts() {
    Map<String, Long> counts = new LinkedHashMap<>();

    // Đếm toàn bộ sân đang nhận đặt theo môn,
    // không chỉ các sân trong trang kết quả hiện tại.
    for (String sport : AppConstants.SPORTS) {
      long count = courts.countByActiveTrueAndSport(sport);
      counts.put(sport, count);
    }

    return counts;
  }

  private static BigDecimal money(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }

    try {
      return new BigDecimal(raw.trim());
    } catch (NumberFormatException exception) {
      throw new IllegalArgumentException("Khoảng giá không hợp lệ.");
    }
  }
}
