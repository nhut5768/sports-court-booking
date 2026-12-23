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
  /** Kèo giao lưu sắp diễn ra, gợi ý cho mọi người ở trang chủ. */
  private final PlayMatchService matches;

  private final CourtRepository courts;
  private final CourtImageRepository images;
  private final BookingService service;
  private final ReviewService reviews;
  private final String publicUrl;
  private final SlotRefillService refill;
  private final AccountService accounts;

  public HomeController(
      CourtRepository courts,
      CourtImageRepository images,
      BookingService service,
      ReviewService reviews,
      @org.springframework.beans.factory.annotation.Value("${sannha.public-url:" + PageSeoAdvice.DEFAULT_PUBLIC_URL + "}") String publicUrl,
      PlayMatchService matches,
      SlotRefillService refill,
      AccountService accounts) {
    this.courts = courts;
    this.images = images;
    this.service = service;
    this.reviews = reviews;
    this.publicUrl = PageSeoAdvice.normalize(publicUrl);
    this.matches = matches;
    this.refill = refill;
    this.accounts = accounts;
  }

  /** Search and link-preview text for a venue page: name, sport, place and the lowest hourly price. */
  static String describe(Court court, List<Court> siblings) {
    BigDecimal lowest = siblings.stream().map(Court::getMinPrice).filter(java.util.Objects::nonNull)
        .min(BigDecimal::compareTo).orElse(court.getMinPrice());
    var text = new StringBuilder(court.venueName()).append(": sân ").append(court.getSport().toLowerCase(java.util.Locale.ROOT));
    if (court.getAddress() != null && !court.getAddress().isBlank()) text.append(" tại ").append(court.getAddress().strip());
    if (court.getArea() != null && !court.getArea().isBlank()
        && (court.getAddress() == null || !court.getAddress().contains(court.getArea()))) text.append(", ").append(court.getArea());
    text.append('.');
    if (siblings.size() > 1) text.append(' ').append(siblings.size()).append(" sân con.");
    if (lowest != null) text.append(" Giá từ ").append(String.format(java.util.Locale.ROOT, "%,d", lowest.longValue()).replace(',', '.')).append("đ/giờ.");
    text.append(" Xem lịch trống và đặt sân online trên Sân Nhà.");
    return text.toString();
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

    model.addAttribute("openMatches", Boolean.TRUE.equals(model.getAttribute("hasSearch")) ? List.of() : matches.open(PlayMatchService.Filter.none()).stream().limit(3).toList());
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
    Court venueCourt=service.loadDetails(siblings.get(0).getId());
    model.addAttribute("venueCourt",venueCourt);
    model.addAttribute("pageDescription",describe(court,siblings));
    if(!venueCourt.getImages().isEmpty())
      model.addAttribute("pageImage",publicUrl+"/media/courts/"+venueCourt.getId()+"/"
          +org.springframework.web.util.UriUtils.encodePathSegment(venueCourt.getImages().get(0).getStoredName(),java.nio.charset.StandardCharsets.UTF_8)+"?width=1440");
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
    // Khung giờ khách đang chờ "Báo tôi khi trống" trên sân này.
    model.addAttribute("watchedHours", principal == null ? java.util.Set.of() : refill.watchedHours(accounts.current(principal.getName()), court.getId(), selectedDate));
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
