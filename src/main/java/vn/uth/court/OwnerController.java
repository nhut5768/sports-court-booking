package vn.uth.court;

import jakarta.validation.Valid;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class OwnerController {
  private final CourtRepository courts;
  private final BookingRepository bookings;
  private final AccountService accounts;
  private final BookingService service;
  private final ReviewService reviews;
  private final VenueRepository venues;
  private final WorkspaceService workspace;
  private final CourtImageRepository images;
  private final OwnerVenueController venuePages;
  private final FeeService fees;
  private final PlayMatchService matches;

  public OwnerController(
      CourtRepository courts,
      BookingRepository bookings,
      AccountService accounts,
      BookingService service,
      ReviewService reviews, VenueRepository venues,WorkspaceService workspace,CourtImageRepository images,OwnerVenueController venuePages,FeeService fees,
      PlayMatchService matches) {
    this.courts = courts;
    this.bookings = bookings;
    this.accounts = accounts;
    this.service = service;
    this.reviews = reviews;
    this.venues=venues;
    this.workspace=workspace;
    this.images=images;
    this.venuePages=venuePages;
    this.fees=fees;
    this.matches=matches;
  }

  @ModelAttribute("venues")
  List<Venue> ownedVenues(Principal p){return p==null?List.of():venues.findByOwnerIdOrderByIdDesc(accounts.current(p.getName()).getId());}

  @GetMapping("/owner")
  String owner(
      Principal p,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(required = false) String courtId,
      @RequestParam(required = false) Long venueId,
      @RequestParam(required = false) LocalDate scheduleDate,
      @RequestParam(defaultValue = "") String status,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "overview") String view,
      Model m) {
    if(!java.util.Set.of("overview","courts","calendar","bookings","revenue").contains(view))throw new IllegalArgumentException("Mục quản lý không hợp lệ.");
    if("courts".equals(view))return venueId==null?venuePages.list(p,false,m):venuePages.manage(venueId,parseId(courtId),scheduleDate,null,p,m);
    m.addAttribute("workspaceView",view);
    Account owner = accounts.current(p.getName());
    m.addAttribute("openFees", fees.open(owner.getId()));
    m.addAttribute("feeNow", fees.now());
    LocalDate start = from == null ? service.today().withDayOfMonth(1) : from;
    LocalDate end = to == null ? service.today() : to;
    if (end.isBefore(start)) {
      throw new IllegalArgumentException("Ngày kết thúc phải từ ngày bắt đầu trở đi.");
    }
    List<Court> owned = courts.findByOwnerIdOrderByIdDesc(owner.getId());
    Long selectedCourt = parseId(courtId);
    if(venueId!=null) {
      Venue v=venues.findById(venueId).orElseThrow(() -> new NotFoundException("Không tìm thấy địa điểm."));
      if(!v.getOwner().getId().equals(owner.getId()))throw new org.springframework.security.access.AccessDeniedException("Địa điểm không thuộc bạn.");
      owned=owned.stream().filter(c -> c.getVenue()!=null && c.getVenue().getId().equals(venueId)).toList();
    }
    if(selectedCourt==null && "calendar".equals(view))selectedCourt=owned.stream().filter(c->!c.isDeleted()).map(Court::getId).findFirst().orElse(null);
    if(scheduleDate!=null&&"overview".equals(view)){view="calendar";m.addAttribute("workspaceView",view);}
    if (selectedCourt != null) {
      Court selected = service.requireCourt(selectedCourt);
      service.requireOwner(selected, owner);
      if(venueId!=null && (selected.getVenue()==null || !selected.getVenue().getId().equals(venueId)))throw new IllegalArgumentException("Sân không thuộc địa điểm đang chọn.");
      m.addAttribute("deletedCourtSelected",selected.isDeleted());
      if(!selected.isDeleted()){
        LocalDate calendarDate=scheduleDate==null?service.today():scheduleDate;
        m.addAttribute("scheduleCourt",selected);
        m.addAttribute("scheduleDate",calendarDate);
        m.addAttribute("ownerSlots",service.slots(selected,calendarDate));
        m.addAttribute("lastDate",service.today().plusDays(AppConstants.MAX_BOOKING_DAYS));
      }
    }
    BookingService.RevenueReport report =
        service.revenueReport(owner.getId(), start, end, selectedCourt,venueId,status);
    m.addAttribute("filterVenueId",venueId);
    var insights=workspace.owner(p.getName(),start,end,selectedCourt,venueId,status);
    m.addAttribute("insights",insights);
    m.addAttribute("groupCount",insights.groupCount());m.addAttribute("slotCount",Math.toIntExact(insights.slotCount()));
    m.addAttribute("calendarBookings",selectedCourt==null?List.of():bookings.findByCourtIdAndPlayDate(selectedCourt,scheduleDate==null?service.today():scheduleDate).stream().filter(Booking::isActive).filter(b->!b.isHoldOverdue()).toList());
    m.addAttribute("courtFilters",owned);
    var covers=new java.util.HashMap<Long,CourtImage>();
    if(!owned.isEmpty())for(var image:images.findByCourtIdInOrderBySortOrderAsc(owned.stream().map(Court::getId).toList()))covers.putIfAbsent(image.getCourt().getId(),image);
    m.addAttribute("ownerCovers",covers);
    m.addAttribute("courts", owned.stream().filter(c -> !c.isDeleted()).toList());
    m.addAttribute(
        "bookings",
        bookings.searchForOwner(
            owner.getId(),
            status == null ? "" : status,
            selectedCourt,
            venueId,
            start,
            end,
            PageRequest.of(Math.max(page, 0), 10)));
    m.addAttribute("revenue", report.revenue());
    m.addAttribute("report", report);
    m.addAttribute("paidCount", report.completedCount());
    m.addAttribute(
        "pendingCount",
        insights.activeCount());
    m.addAttribute("byCourt", report.byCourt());
    m.addAttribute("from", start);
    m.addAttribute("to", end);
    // The deposit alert counts every DEPOSIT_SENT booking; its links must cover every such play date (past or far ahead).
    LocalDate today = service.today();
    LocalDate firstSent = bookings.firstDepositSentPlayDate(owner.getId());
    LocalDate lastSent = bookings.lastDepositSentPlayDate(owner.getId());
    m.addAttribute("depositFrom", firstSent != null && firstSent.isBefore(today.minusDays(30)) ? firstSent : today.minusDays(30));
    m.addAttribute("depositTo", lastSent != null && lastSent.isAfter(today.plusDays(30)) ? lastSent : today.plusDays(30));
    m.addAttribute("filterCourtId", selectedCourt);
    m.addAttribute("filterStatus", status);
    return "owner";
  }

  @GetMapping("/owner/courts/new")
  String newCourt(Model m) {
    m.addAttribute("form", new CourtForm());
    m.addAttribute("courtId", null);
    m.addAttribute("courtImages", List.of());
    return "court-form";
  }

  @GetMapping("/owner/courts/{id}/edit")
  String editCourt(@PathVariable Long id, Principal p, Model m) {
    Court c = service.loadDetails(id);
    service.requireOwner(c, accounts.current(p.getName()));
    m.addAttribute("form", new CourtForm(c));
    if(id!=null)service.requireOwner(service.requireCourt(id),accounts.current(p.getName()));
    m.addAttribute("courtId", id);
    m.addAttribute("courtImages", c.getImages());
    return "court-form";
  }

  @PostMapping("/owner/courts/save")
  String saveCourt(
      @RequestParam(required = false) Long id,
      @Valid @ModelAttribute("form") CourtForm f,
      BindingResult errors,
      @RequestParam(name = "photos", required = false) List<MultipartFile> photos,
      Principal p,
      Model m,
      RedirectAttributes r) {
    if(id!=null)service.requireOwner(service.requireCourt(id),accounts.current(p.getName()));
    m.addAttribute("courtId", id);
    m.addAttribute(
        "courtImages", id == null ? List.of() : service.loadDetails(id).getImages());
    if (errors.hasErrors()) {
      return "court-form";
    }
    try {
      service.saveCourt(id, f, accounts.current(p.getName()), photos);
    } catch (IllegalArgumentException e) {
      errors.reject("court", e.getMessage());
      return "court-form";
    }
    r.addFlashAttribute("success", "Đã lưu thông tin sân.");
    return "redirect:/owner";
  }

  @PostMapping("/owner/courts/{id}/images/{imageId}/delete")
  String deleteImage(
      @PathVariable Long id,
      @PathVariable Long imageId,
      Principal p,
      RedirectAttributes r) {
    try {
      service.deleteImage(id, imageId, accounts.current(p.getName()));
      r.addFlashAttribute("success", "Đã xóa ảnh.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/owner/courts/" + id + "/edit";
  }

  @PostMapping("/owner/courts/{id}/delete")
  String deleteCourt(@PathVariable Long id,Principal p,RedirectAttributes r){
    try{
      service.deleteCourt(id,accounts.current(p.getName()));
      r.addFlashAttribute("success","Đã xóa sân con khỏi danh sách nhận đặt mới. Lịch sử đơn, thanh toán và đánh giá được giữ nguyên.");
    }catch(IllegalArgumentException ex){r.addFlashAttribute("error",ex.getMessage());}
    return "redirect:/owner?view=courts#owner-courts";
  }

  @PostMapping("/owner/courts/{id}/block")
  String block(
      @PathVariable Long id,
      @RequestParam LocalDate date,
      @RequestParam int hour,
      @RequestParam(defaultValue="false") boolean workspaceReturn,
      Principal p,
      RedirectAttributes r) {
    try {
      service.toggleBlock(id, date, hour, accounts.current(p.getName()));
      r.addFlashAttribute("success", "Đã cập nhật trạng thái khung giờ.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return workspaceReturn?"redirect:/owner?view=calendar&courtId="+id+"&scheduleDate="+date:"redirect:/courts/" + id + "?date=" + date;
  }

  /** Chủ sân ghi đơn cho khách đặt ngoài app (gọi điện, đến trực tiếp) để lịch không trùng và doanh thu tháng đủ. */
  @GetMapping("/owner/bookings/new")
  String walkInForm(Principal p, @RequestParam(required = false) Long courtId, @RequestParam(required = false) LocalDate date,
      @RequestParam(required = false) List<Integer> hour, Model m) {
    walkInModel(accounts.current(p.getName()), courtId, date, hour, m);
    return "owner-walkin";
  }

  @PostMapping("/owner/bookings/new")
  String createWalkIn(Principal p, @RequestParam Long courtId, @RequestParam LocalDate date,
      @RequestParam(required = false) List<Integer> hours, @RequestParam(defaultValue = "") String guestName,
      @RequestParam(defaultValue = "") String guestPhone, @RequestParam(defaultValue = "") String guestNote,
      @RequestParam(defaultValue = "false") boolean paid, @RequestParam(defaultValue = "") String total,
      Model m, RedirectAttributes r) {
    Account owner = accounts.current(p.getName());
    try {
      if (hours == null || hours.isEmpty()) throw new IllegalArgumentException("Chọn ít nhất một khung giờ.");
      List<Booking> made = service.ownerBook(courtId, date, hours, owner, BookingService.WalkIn.of(guestName, guestPhone, guestNote, paid, total));
      Booking first = made.get(0);
      boolean done = made.stream().allMatch(b -> "COMPLETED".equals(b.getStatus()));
      r.addFlashAttribute("success", "Đã ghi đơn #" + first.getId() + " cho khách " + first.getWalkInName() + " · " + made.size() + " giờ · "
          + Vnd.format(service.groupAmount(made)) + ". "
          + (done ? "Lượt chơi đã kết thúc nên đã tính vào doanh thu." : "Sau giờ chơi, khi đã thu đủ tiền, bấm “Xác nhận hoàn tất” để tính vào doanh thu."));
      return "redirect:/owner/bookings/" + first.getId();
    } catch (IllegalArgumentException e) {
      m.addAttribute("error", e.getMessage());
      walkInModel(owner, courtId, date, hours, m);
      m.addAttribute("guestName", guestName);
      m.addAttribute("guestPhone", guestPhone);
      m.addAttribute("guestNote", guestNote);
      m.addAttribute("paid", paid);
      m.addAttribute("total", total);
      return "owner-walkin";
    }
  }

  private void walkInModel(Account owner, Long courtId, LocalDate date, List<Integer> hours, Model m) {
    List<Court> owned = courts.findByOwnerIdOrderByIdDesc(owner.getId()).stream().filter(c -> !c.isDeleted()).toList();
    Court selected = courtId == null ? owned.stream().findFirst().orElse(null) : service.requireCourt(courtId);
    if (selected != null) {
      service.requireOwner(selected, owner);
      if (selected.isDeleted()) throw new IllegalArgumentException("Sân con đã được xóa, không thể ghi đơn mới.");
    }
    LocalDate day = date == null ? service.today() : date;
    m.addAttribute("walkInCourts", owned);
    m.addAttribute("walkInCourt", selected);
    m.addAttribute("walkInDate", day);
    m.addAttribute("minDate", service.today().minusDays(AppConstants.WALK_IN_PAST_DAYS));
    m.addAttribute("maxDate", service.today().plusDays(AppConstants.MAX_BOOKING_DAYS));
    m.addAttribute("pastDays", AppConstants.WALK_IN_PAST_DAYS);
    m.addAttribute("selectedHours", hours == null ? List.of() : hours);
    m.addAttribute("paid", true);
    List<BookingService.Slot> slots = List.of();
    if (selected != null) {
      try {
        slots = service.walkInSlots(selected, day);
      } catch (IllegalArgumentException e) {
        m.addAttribute("error", e.getMessage());
      }
    }
    m.addAttribute("walkInSlots", slots);
  }

  @PostMapping("/owner/bookings/{id}/complete")
  String complete(@PathVariable Long id, Principal p, RedirectAttributes r) {
    try {
      service.complete(id, accounts.current(p.getName()));
      r.addFlashAttribute("success", "Đã ghi nhận hoàn tất và thu tiền.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/owner";
  }

  @PostMapping("/owner/bookings/{id}/deposit/confirm")
  String confirmDeposit(@PathVariable Long id, Principal p, RedirectAttributes r) {
    try {
      service.confirmDeposit(id, accounts.current(p.getName()));
      r.addFlashAttribute("success", "Đã xác nhận nhận tiền cho đơn #" + id + ".");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/owner/bookings/" + id;
  }

  @PostMapping("/owner/bookings/{id}/deposit/reject")
  String rejectDeposit(@PathVariable Long id, Principal p, RedirectAttributes r) {
    try {
      service.rejectDeposit(id, accounts.current(p.getName()));
      r.addFlashAttribute(
          "success", "Đã báo khách chưa nhận được tiền. Đơn quay lại bước chờ thanh toán.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/owner/bookings/" + id;
  }

  @PostMapping("/owner/reviews/{id}/reply")
  String replyReview(
      @PathVariable Long id,
      @RequestParam(required = false) String reply,
      Principal p,
      RedirectAttributes r) {
    Review review;
    try {
      review = reviews.reply(id, accounts.current(p.getName()), reply);
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
      return "redirect:/owner";
    }
    r.addFlashAttribute(
        "success", review.getOwnerReply() == null ? "Đã xóa phản hồi." : "Đã lưu phản hồi.");
    return "redirect:/courts/" + review.getCourt().getId() + "#review-" + id;
  }

  @PostMapping("/owner/bookings/{id}/cancel")
  String ownerCancel(@PathVariable Long id, Principal p, RedirectAttributes r) {
    try {
      Booking b = service.cancel(id, accounts.current(p.getName()));
      r.addFlashAttribute(
          "success",
          b.walkIn() ? "Đã hủy đơn khách ngoài. Khung giờ được trả lại và đơn không còn tính vào doanh thu."
          : b.depositPaid()
              ? "Đã hủy đơn. Khách đã thanh toán: khi khách nhập tài khoản nhận, hãy hoàn toàn bộ trong vòng " + AppConstants.REFUND_DEADLINE_HOURS + " giờ."
              : "Đã hủy đơn.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/owner";
  }

  /** Khoản hoàn tiền chủ sân phải chuyển cho khách sau khi đơn đã thanh toán bị hủy. */
  @GetMapping("/owner/refunds")
  String refunds(Principal p, Model m) {
    Account owner = accounts.current(p.getName());
    m.addAttribute("openRefunds", service.openRefundsForOwner(owner.getId()));
    m.addAttribute("settledRefunds", service.settledRefundsForOwner(owner.getId()));
    m.addAttribute("matchRefunds", matches.openRefundsForHost(owner));
    m.addAttribute("settledMatchRefunds", matches.settledRefundsForHost(owner));
    m.addAttribute("now", service.now());
    m.addAttribute("deadlineHours", AppConstants.REFUND_DEADLINE_HOURS);
    m.addAttribute("refundPercent", AppConstants.REFUND_PERCENT);
    m.addAttribute("cutoffHours", AppConstants.REFUND_CUTOFF_HOURS);
    return "owner-refunds";
  }

  @PostMapping("/owner/bookings/{id}/refund/done")
  String refunded(@PathVariable Long id, Principal p, RedirectAttributes r) {
    try { service.markRefunded(id, accounts.current(p.getName())); r.addFlashAttribute("success", "Đã ghi nhận hoàn tiền, khách đã được thông báo."); }
    catch (IllegalArgumentException e) { r.addFlashAttribute("error", e.getMessage()); }
    return "redirect:/owner/bookings/" + id;
  }

  @PostMapping("/owner/bookings/{id}/refund/not-received")
  String refundNotReceived(@PathVariable Long id, Principal p, RedirectAttributes r) {
    try { service.markRefundNotReceived(id, accounts.current(p.getName())); r.addFlashAttribute("success", "Đã báo khách là bạn chưa nhận được tiền."); }
    catch (IllegalArgumentException e) { r.addFlashAttribute("error", e.getMessage()); }
    return "redirect:/owner/bookings/" + id;
  }

  @GetMapping("/owner/bookings/{id}")
  String ownerBooking(@PathVariable Long id, Principal p, Model m) {
    Account owner = accounts.current(p.getName());
    Booking b = service.requireOwnedBooking(id, owner);
    if (!b.getCourt().getOwner().getId().equals(owner.getId())) {
      throw new org.springframework.security.access.AccessDeniedException("Không phải đơn của sân bạn.");
    }
    m.addAttribute("booking", b);
    var members=service.group(b);
    m.addAttribute("groupBookings",members);
    m.addAttribute("groupTotal",service.groupAmount(members));
    m.addAttribute("groupDeposit",service.groupDeposit(members));
    m.addAttribute("serverNow",service.now().atZone(AppConstants.ZONE).toInstant().toEpochMilli());
    m.addAttribute("holdEpoch",b.getHoldUntil()==null?null:b.getHoldUntil().atZone(AppConstants.ZONE).toInstant().toEpochMilli());
    m.addAttribute("review", reviews.forBooking(id).orElse(null));
    m.addAttribute("ownerView", true);
    m.addAttribute("groupRefund", members.stream().map(Booking::getRefundAmount).filter(java.util.Objects::nonNull).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add));
    m.addAttribute("refundBankName", b.getRefundBankCode() == null ? null : AppConstants.BANKS.get(b.getRefundBankCode()));
    m.addAttribute("refundQr", Booking.REFUND_REQUESTED.equals(b.getRefundStatus())
        ? VietQr.url(b.getRefundBankCode(), b.getRefundAccountNo(), b.getRefundAccountName(),
            members.stream().map(Booking::getRefundAmount).filter(java.util.Objects::nonNull).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add),
            "HOAN " + b.transferNote()) : null);
    return "booking-detail";
  }

  private static Long parseId(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return Long.valueOf(raw.trim());
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Mã sân không hợp lệ.");
    }
  }
}
