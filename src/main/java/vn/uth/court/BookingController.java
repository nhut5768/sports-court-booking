package vn.uth.court;

import java.security.Principal;
import java.time.LocalDate;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class BookingController {
  private final BookingRepository bookings;
  private final AccountService accounts;
  private final BookingService service;
  private final ReviewService reviews;
  private final PlayMatchService matches;
  private final AutoPaymentService autoPayments;

  public BookingController(
      BookingRepository bookings,
      AccountService accounts,
      BookingService service,
      ReviewService reviews,
      PlayMatchService matches,
      AutoPaymentService autoPayments) {
    this.bookings = bookings;
    this.accounts = accounts;
    this.service = service;
    this.reviews = reviews;
    this.matches = matches;
    this.autoPayments = autoPayments;
  }

  @GetMapping("/bookings/confirm")
  String confirm(
      @RequestParam Long courtId,
      @RequestParam LocalDate date,
      @RequestParam(required=false) Integer hour,
      @RequestParam(required=false) java.util.List<Integer> hours,
      Principal p,
      Model m) {
    Court c = service.loadDetails(courtId);
    java.util.List<Integer> selected=BookingService.validateHours(hours==null ? (hour==null?java.util.List.of():java.util.List.of(hour)):hours);
    java.math.BigDecimal price=java.math.BigDecimal.ZERO,deposit=java.math.BigDecimal.ZERO;
    for(int h:selected){service.assertBookable(c,date,h);price=price.add(service.priceFor(c,h));deposit=deposit.add(BookingService.depositFor(service.priceFor(c,h)));}
    m.addAttribute("hours",selected);
    var hourPrices=new java.util.LinkedHashMap<Integer,java.math.BigDecimal>();
    for(int h:selected)hourPrices.put(h,service.priceFor(c,h));
    m.addAttribute("hourPrices",hourPrices);
    m.addAttribute("requestToken",java.util.UUID.randomUUID().toString());
    m.addAttribute("court", c);
    m.addAttribute("date", date);
    m.addAttribute("hour", hour);
    m.addAttribute("price", price);
    m.addAttribute("deposit", deposit);
    m.addAttribute("label", selected.stream().map(h -> String.format("%02d:00 – %02d:00",h,h+1)).collect(java.util.stream.Collectors.joining(", ")));
    return "confirm";
  }

  @PostMapping("/bookings")
  String book(
      @RequestParam Long courtId,
      @RequestParam LocalDate date,
      @RequestParam(required=false) Integer hour,
      @RequestParam(required=false) java.util.List<Integer> hours,
      @RequestParam(required=false) String requestToken,
      Principal p,
      RedirectAttributes r) {
    try {
      Booking b = hours==null && requestToken==null && hour!=null ? service.book(courtId,date,hour,accounts.current(p.getName()))
          : service.bookHours(courtId,date,hours==null?(hour==null?java.util.List.of():java.util.List.of(hour)):hours,accounts.current(p.getName()),requestToken).get(0);
      r.addFlashAttribute(
          "success",
          "Đã giữ khung giờ cho đơn #"
              + b.getId()
              + ". Xác nhận chắc chắn đến sân rồi thanh toán toàn bộ tiền sân để hoàn tất đặt sân.");
      return "redirect:/bookings/" + b.getId();
    } catch (IllegalArgumentException | org.springframework.dao.DataIntegrityViolationException e) {
      r.addFlashAttribute("selectedHours",hours==null?(hour==null?java.util.List.of():java.util.List.of(hour)):hours);
      r.addFlashAttribute(
          "error",
          e instanceof IllegalArgumentException
              ? e.getMessage()
              : "Khung giờ đã có người đặt. Vui lòng chọn lại.");
      return "redirect:/courts/" + courtId + "?date=" + date;
    }
  }

  @GetMapping("/bookings")
  String myBookings(Principal p, @RequestParam(defaultValue = "0") int page, Model m) {
    Account viewer = accounts.current(p.getName());
    m.addAttribute(
        "bookings",
        bookings.findByCustomerIdAndSourceOrderByCreatedAtDesc(
            viewer.getId(), Booking.SOURCE_ONLINE, PageRequest.of(Math.max(page, 0), 10)));
    m.addAttribute("notifications", service.recentNotifications(viewer));
    return "bookings";
  }

  /** Bấm vào một thông báo (trang gọi nền trước khi mở link): đánh dấu đúng thông báo đó đã đọc. */
  @PostMapping("/notifications/{id}/read")
  @org.springframework.web.bind.annotation.ResponseBody
  org.springframework.http.ResponseEntity<Void> readOne(@PathVariable Long id, Principal p) {
    service.markNotificationRead(accounts.current(p.getName()), id);
    return org.springframework.http.ResponseEntity.noContent().build();
  }

  /** Thông báo nổi hỏi định kỳ: thông báo mới kể từ mốc after, không lưu đệm. */
  @GetMapping(path = "/api/notifications/feed", produces = "application/json")
  @org.springframework.web.bind.annotation.ResponseBody
  org.springframework.http.ResponseEntity<BookingService.NotificationFeed> feed(
      @org.springframework.web.bind.annotation.RequestParam(defaultValue = "-1") long after, Principal p) {
    return org.springframework.http.ResponseEntity.ok()
        .cacheControl(org.springframework.http.CacheControl.noStore())
        .body(service.notificationFeed(accounts.current(p.getName()), after));
  }

  @PostMapping("/notifications/read")
  String readAll(Principal p) {
    service.markAllNotificationsRead(accounts.current(p.getName()));
    return "redirect:/bookings";
  }

  /** Trạng thái đơn cho trang chờ thanh toán tự cập nhật khi tiền về. */
  @GetMapping(path = "/bookings/{id}/state", produces = "application/json")
  @org.springframework.web.bind.annotation.ResponseBody
  java.util.Map<String, String> state(@PathVariable Long id, Principal p) {
    return java.util.Map.of("state", service.requireOwnedBooking(id, accounts.current(p.getName())).getStatus());
  }

  @GetMapping("/bookings/{id}")
  String detail(@PathVariable Long id, Principal p, Model m) {
    Account viewer = accounts.current(p.getName());
    Booking b = service.requireOwnedBooking(id, viewer);
    // đơn khách ngoài chỉ có màn hình quản lý của chủ sân
    if (b.walkIn()) return "redirect:/owner/bookings/" + id;
    service.markNotificationsRead(viewer, id);
    m.addAttribute("booking", b);
    var members=service.group(b);
    m.addAttribute("groupBookings",members);
    m.addAttribute("groupTotal",service.groupAmount(members));
    m.addAttribute("groupDeposit",service.groupDeposit(members));
    m.addAttribute("serverNow",service.now().atZone(AppConstants.ZONE).toInstant().toEpochMilli());
    m.addAttribute("holdEpoch",b.getHoldUntil()==null?null:b.getHoldUntil().atZone(AppConstants.ZONE).toInstant().toEpochMilli());
    m.addAttribute("qrUrl", service.groupQr(b,members));
    m.addAttribute("bankName", AppConstants.BANKS.get(b.getCourt().getOwner().getBankCode()));
    m.addAttribute("review", reviews.forBooking(id).orElse(null));
    m.addAttribute("ownerView", false);
    m.addAttribute("autoPay", autoPayments.enabledFor(b.getCourt().getOwner().getId()));
    m.addAttribute("banks", AppConstants.BANKS);
    m.addAttribute("refundableNow", service.refundableNow(b));
    m.addAttribute("refundCutoffHours", AppConstants.REFUND_CUTOFF_HOURS);
    m.addAttribute("refundPreview", BookingService.refundFor(service.groupDeposit(members)));
    m.addAttribute("groupRefund", members.stream().map(Booking::getRefundAmount).filter(java.util.Objects::nonNull).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add));
    m.addAttribute("viewerAccount", viewer);
    // Kèo giao lưu: the existing match of this booking group, or whether the customer may open one.
    m.addAttribute("playMatch", matches.forBooking(b).orElse(null));
    return "booking-detail";
  }

  @PostMapping("/bookings/{id}/review")
  String review(
      @PathVariable Long id,
      @RequestParam(defaultValue = "0") int rating,
      @RequestParam(required = false) String comment,
      Principal p,
      RedirectAttributes r) {
    try {
      reviews.save(id, accounts.current(p.getName()), rating, comment);
      r.addFlashAttribute("success", "Cảm ơn bạn đã đánh giá!");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/bookings/" + id + "#review";
  }

  @PostMapping("/bookings/{id}/commit")
  String commit(@PathVariable Long id, Principal p, RedirectAttributes r) {
    try {
      service.commit(id, accounts.current(p.getName()));
      r.addFlashAttribute("success", "Đã xác nhận đến sân. Quét mã QR để thanh toán.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/bookings/" + id;
  }

  @PostMapping("/bookings/{id}/deposit")
  String reportDeposit(@PathVariable Long id, Principal p, RedirectAttributes r) {
    try {
      service.reportDeposit(id, accounts.current(p.getName()));
      r.addFlashAttribute("success", "Đã báo chuyển khoản. Chủ sân sẽ kiểm tra và xác nhận.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/bookings/" + id;
  }

  @PostMapping("/bookings/{id}/cancel")
  String cancel(@PathVariable Long id, Principal p, RedirectAttributes r,
      @RequestParam(required = false) String refundBank, @RequestParam(required = false) String refundAccountNo,
      @RequestParam(required = false) String refundAccountName) {
    try {
      var to = BookingService.RefundAccount.of(refundBank, refundAccountNo, refundAccountName);
      Booking b = service.cancel(id, accounts.current(p.getName()), to);
      r.addFlashAttribute(
          "success",
          Booking.REFUND_REQUESTED.equals(b.getRefundStatus())
              ? "Đã hủy đơn. Yêu cầu hoàn tiền đã gửi tới chủ sân, chủ sân hoàn trong vòng " + AppConstants.REFUND_DEADLINE_HOURS + " giờ."
              : b.getDepositForfeited()
              ? "Đã hủy đơn. Hủy trong vòng " + AppConstants.REFUND_CUTOFF_HOURS + " tiếng trước giờ chơi nên không được hoàn tiền."
              : "Đã hủy đơn và trả lại khung giờ.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/bookings/" + id;
  }

  @PostMapping("/bookings/{id}/refund-account")
  String refundAccount(@PathVariable Long id, Principal p, RedirectAttributes r, @RequestParam(required = false) String refundBank,
      @RequestParam(required = false) String refundAccountNo, @RequestParam(required = false) String refundAccountName) {
    try {
      service.provideRefundAccount(id, accounts.current(p.getName()), BookingService.RefundAccount.of(refundBank, refundAccountNo, refundAccountName));
      r.addFlashAttribute("success", "Đã gửi tài khoản nhận hoàn tiền. Chủ sân hoàn trong vòng " + AppConstants.REFUND_DEADLINE_HOURS + " giờ.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/bookings/" + id;
  }
}
