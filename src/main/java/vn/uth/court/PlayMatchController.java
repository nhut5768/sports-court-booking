package vn.uth.court;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Kèo giao lưu pages: public list/detail with filters, the owner's match page, player and host actions, and the group chat API. */
@Controller
public class PlayMatchController {
  private final PlayMatchService service;
  private final AccountService accounts;
  private final BookingService booking;
  private final AutoPaymentService autoPayments;
  private final TeamService teams;

  public PlayMatchController(PlayMatchService service, AccountService accounts, BookingService booking,
      AutoPaymentService autoPayments, TeamService teams) {
    this.service = service; this.accounts = accounts; this.booking = booking; this.autoPayments = autoPayments; this.teams = teams;
  }

  private Account viewer(Principal p) { return p == null ? null : accounts.current(p.getName()); }

  /** Giá tối đa mỗi người nhập tự do: số nguyên dương hợp lệ, còn lại bỏ qua. */
  private static BigDecimal amount(String value) {
    String digits = value == null ? "" : value.replaceAll("[.,\\s]", "");
    return digits.matches("\\d{1,9}") ? new BigDecimal(digits) : null;
  }

  @GetMapping("/matches")
  String list(@RequestParam(defaultValue = "") String sport, @RequestParam(defaultValue = "") String area,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestParam(defaultValue = "") String level, @RequestParam(defaultValue = "") String time,
      @RequestParam(defaultValue = "") String maxCost, @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String tab, Principal p, Model m) {
    service.expireOverdue();
    String s = AppConstants.SPORTS.contains(sport) ? sport : "";
    String a = AssistantSearchService.validArea(area) ? area.strip() : "";
    String l = PlayMatch.LEVELS.containsKey(level) ? level : "";
    String t = PlayMatchService.TIMES.containsKey(time) ? time : "";
    BigDecimal max = amount(maxCost);
    String keyword = q.strip().length() > 60 ? q.strip().substring(0, 60) : q.strip();
    // Ba tab: "Ghép người" (kèo của chủ sân, từng người vào lấp chỗ), "Kèo đấu đội" (kèo đấu đội của chủ sân + tin set kèo
    // của các đội chưa có sân) và "Tìm đồng đội" (tin của người chưa có sân, cần thêm người).
    String shown = "teams".equals(tab) || "mates".equals(tab) ? tab : "players";
    boolean teamTab = "teams".equals(shown);
    m.addAttribute("tab", shown);
    m.addAttribute("matches", "mates".equals(shown) ? java.util.List.of()
        : service.open(new PlayMatchService.Filter(s, a, date, l, t, max, keyword)).stream().filter(v -> v.match().isTeamMatch() == teamTab).toList());
    m.addAttribute("setKeo", teamTab ? requests(s, a, date, l, t, "OPPONENT") : java.util.List.of());
    m.addAttribute("mates", "mates".equals(shown) ? requests(s, a, date, l, t, "TEAMMATES") : java.util.List.of());
    m.addAttribute("sports", AppConstants.SPORTS);
    m.addAttribute("areas", AppConstants.AREAS);
    m.addAttribute("levels", PlayMatch.LEVELS);
    m.addAttribute("times", PlayMatchService.TIMES);
    m.addAttribute("sport", s);
    m.addAttribute("area", a);
    m.addAttribute("date", date);
    m.addAttribute("level", l);
    m.addAttribute("time", t);
    m.addAttribute("maxCost", max);
    m.addAttribute("q", keyword);
    m.addAttribute("filtered", !s.isEmpty() || !a.isEmpty() || date != null || !l.isEmpty() || !t.isEmpty() || max != null || !keyword.isEmpty());
    var viewer = viewer(p);
    var mine = viewer == null ? java.util.List.<PlayMatchService.View>of() : service.involving(viewer);
    m.addAttribute("mine", mine);
    m.addAttribute("mineMedia", service.mediaBadges(mine, viewer));
    // Ghép đội gộp vào trang này: tin đã đăng, lời mời chờ trả lời và đánh giá sau buổi chơi của người xem.
    m.addAttribute("myRequests", teams.mine(viewer));
    m.addAttribute("inbox", teams.inbox(viewer));
    m.addAttribute("pendingRatings", teams.pendingRatings(viewer).size());
    return "matches";
  }

  /** Tin ghép đội đang mở theo bộ lọc của trang kèo (môn, khu, ngày, buổi, trình độ). */
  private java.util.List<TeamService.Request> requests(String sport, String area, LocalDate date, String level, String time, String kind) {
    return teams.open(sport, area, date, kind).stream().filter(r -> time.isEmpty() || time.equals(r.timeSlot()))
        .filter(r -> level.isEmpty() || "ANY".equals(r.level()) || level.equals(r.level())).toList();
  }

  /** Trạng thái chỗ của người chơi cho trang chờ thanh toán tự cập nhật khi tiền về. */
  @GetMapping(path = "/matches/{id}/state", produces = "application/json")
  @org.springframework.web.bind.annotation.ResponseBody
  java.util.Map<String, String> state(@PathVariable Long id, Principal p) {
    var match = service.get(id);
    return java.util.Map.of("state", service.membership(match, viewer(p)).map(PlayMatchMember::getStatus).orElse("NONE"));
  }

  @GetMapping("/matches/{id}")
  String detail(@PathVariable Long id, Principal p, Model m) {
    service.expireOverdue();
    var match = service.get(id);
    var viewer = viewer(p);
    // Kèo riêng của nhóm ghép đội: chỉ thành viên nhóm và chủ sân xem được.
    if (!service.canView(match, viewer)) throw new NotFoundException("Không tìm thấy kèo.");
    boolean host = service.isHost(match, viewer);
    var members = service.members(match);
    var view = service.view(match);
    var membership = service.membership(match, viewer).orElse(null);
    boolean refundable = service.refundableLeave(view);
    m.addAttribute("view", view);
    m.addAttribute("host", host);
    m.addAttribute("members", host ? members : members.stream().filter(x -> "ACCEPTED".equals(x.getStatus())).toList());
    m.addAttribute("membership", membership);
    m.addAttribute("payment", service.payment(match, membership));
    m.addAttribute("autoPay", membership != null && autoPayments.enabledFor(match.getHost().getId()));
    // Chủ kèo chưa bật SePay (đã có tài khoản nhận tiền): gợi ý ngay chỗ phải xác nhận tay.
    m.addAttribute("hostAutoPayOff", host && match.getHost().canReceiveDeposit() && !autoPayments.enabledFor(match.getHost().getId()));
    m.addAttribute("refundable", refundable);
    m.addAttribute("leaveRefund", membership == null ? PlayMatchService.leaveRefund(match) : PlayMatchService.leaveRefund(match, membership));
    m.addAttribute("maxGuests", Math.max(0, Math.min(PlayMatchService.MAX_GUESTS, match.remaining() - 1)));
    m.addAttribute("maxTeamPlayers", PlayMatchService.MAX_SLOTS);
    var states = new java.util.HashMap<Long, String>();
    var labels = new java.util.HashMap<Long, String>();
    var qrs = new java.util.HashMap<Long, String>();
    for (var x : members) {
      String s = service.refundState(view, x);
      if (s == null) continue;
      states.put(x.getId(), s);
      labels.put(x.getId(), service.refundLabel(view, x));
      if (host) { String qr = PlayMatchService.refundQr(match, x); if (qr != null) qrs.put(x.getId(), qr); }
    }
    var mediaStates = new java.util.HashMap<Long, String>();
    for (var x : members) { String s = service.mediaState(match, x); if (s != null) mediaStates.put(x.getId(), s); }
    m.addAttribute("mediaStates", mediaStates);
    m.addAttribute("myMediaState", membership == null ? null : mediaStates.get(membership.getId()));
    m.addAttribute("mediaDeadline", PlayMatchService.mediaDeadline(match));
    m.addAttribute("mediaStarted", !booking.now().isBefore(match.getPlayDate().atTime(match.getStartHour(), 0)));
    m.addAttribute("mediaHours", PlayMatchService.MEDIA_DELIVERY_HOURS);
    m.addAttribute("refundStates", states);
    m.addAttribute("refundLabels", labels);
    m.addAttribute("refundQrs", qrs);
    m.addAttribute("refundDue", members.stream().filter(x -> service.refundDue(view, x)).map(PlayMatchMember::getId).toList());
    m.addAttribute("myRefundState", membership == null ? null : states.get(membership.getId()));
    m.addAttribute("myRefundDue", membership != null && service.refundDue(view, membership));
    m.addAttribute("myRefund", membership == null ? null : PlayMatchService.owed(match, membership));
    m.addAttribute("now", booking.now());
    m.addAttribute("banks", AppConstants.BANKS);
    m.addAttribute("viewerAccount", viewer);
    m.addAttribute("refundDeadlineHours", AppConstants.REFUND_DEADLINE_HOURS);
    m.addAttribute("payMinutes", PlayMatchService.PAY_MINUTES);
    m.addAttribute("cancelHours", PlayMatchService.cutoffHours(match));
    m.addAttribute("refundPercent", AppConstants.REFUND_PERCENT);
    m.addAttribute("canChat", service.canChat(match, viewer) && !match.isPrivateGroup());
    m.addAttribute("groupSeats", service.groupSeats(match, viewer));
    m.addAttribute("organizer", membership != null && membership.isOrganizer());
    m.addAttribute("graceMinutes", PlayMatchService.GROUP_GRACE_MINUTES);
    m.addAttribute("cutoffHours", AppConstants.REFUND_CUTOFF_HOURS);
    m.addAttribute("signedIn", viewer != null);
    return "match-detail";
  }

  @GetMapping("/owner/matches")
  String ownerMatches(Principal p, Model m) {
    service.expireOverdue();
    var owner = viewer(p);
    var mine = service.involving(owner);
    var media = service.mediaToSend(mine);
    var toConfirm = service.paymentsToConfirm(owner);
    Map<Long, Long> confirmByMatch = new java.util.HashMap<>();
    toConfirm.forEach(t -> confirmByMatch.merge(t.member().getMatch().getId(), 1L, Long::sum));
    // Kèo đang có việc (tiền chờ xác nhận, video/ảnh chờ gửi) lên đầu bảng; còn lại giữ thứ tự mới mở trước.
    var sorted = mine.stream()
        .sorted(java.util.Comparator.comparing((PlayMatchService.View v) ->
            !(confirmByMatch.containsKey(v.match().getId()) || media.containsKey(v.match().getId()))))
        .toList();
    long refundsDue = service.openRefundsForHost(owner).stream()
        .filter(x -> Booking.REFUND_REQUESTED.equals(x.getRefundStatus())).count();
    m.addAttribute("matches", sorted);
    m.addAttribute("mediaToSend", media);
    m.addAttribute("toConfirm", toConfirm);
    m.addAttribute("confirmByMatch", confirmByMatch);
    m.addAttribute("refundsDue", refundsDue);
    m.addAttribute("courts", service.hostableCourts(owner));
    m.addAttribute("levels", PlayMatch.LEVELS);
    m.addAttribute("bankReady", owner.hasBankAccount());
    m.addAttribute("today", booking.today());
    m.addAttribute("lastDate", booking.today().plusDays(AppConstants.MAX_BOOKING_DAYS));
    m.addAttribute("minPlayers", PlayMatchService.MIN_PLAYERS);
    m.addAttribute("maxPlayers", PlayMatchService.MAX_SLOTS);
    m.addAttribute("maxHours", PlayMatchService.MAX_HOURS);
    m.addAttribute("payMinutes", PlayMatchService.PAY_MINUTES);
    m.addAttribute("mediaFee", PlayMatchService.MEDIA_FEE);
    m.addAttribute("cutoffHours", AppConstants.REFUND_CUTOFF_HOURS);
    m.addAttribute("refundPercent", AppConstants.REFUND_PERCENT);
    return "owner-matches";
  }

  @PostMapping("/owner/matches")
  String createForOwner(@RequestParam Long court, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestParam int startHour, @RequestParam int endHour, @RequestParam(defaultValue = "ANY") String level,
      @RequestParam int players, @RequestParam(required = false) String note, @RequestParam(defaultValue = "false") boolean media,
      @RequestParam(defaultValue = "PLAYERS") String type, Principal p, RedirectAttributes r) {
    try {
      var match = service.createForOwner(viewer(p), court, date, startHour, endHour, level, players, note, media, "TEAMS".equals(type));
      r.addFlashAttribute("success", "Đã mở kèo và gửi thông báo gợi ý tới khách trên Sân Nhà. Các giờ của kèo đã được giữ, khách khác không đặt trùng.");
      return "redirect:/matches/" + match.getId();
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
      return "redirect:/owner/matches";
    }
  }

  private String act(Long id, RedirectAttributes r, String success, Runnable action) {
    return act(id, r, success, action, null);
  }

  /** back=owner: chủ sân bấm từ mục Cần xử lý trên trang Kèo giao lưu của sân, xong quay lại đúng chỗ đó. */
  private String act(Long id, RedirectAttributes r, String success, Runnable action, String back) {
    try {
      action.run();
      r.addFlashAttribute("success", success);
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "owner".equals(back) ? "redirect:/owner/matches#can-xu-ly" : "redirect:/matches/" + id;
  }

  @PostMapping("/matches/{id}/join")
  String join(@PathVariable Long id, @RequestParam(required = false) String message, @RequestParam(defaultValue = "0") int guests,
      @RequestParam(defaultValue = "false") boolean media, @RequestParam(required = false) String teamName,
      @RequestParam(required = false) Integer teamPlayers, Principal p, RedirectAttributes r) {
    try {
      var seat = service.request(id, viewer(p), message, guests, media, teamName, teamPlayers);
      String seats = seat.getTeamPlayers() != null ? " chỗ cho đội" : seat.getGuests() > 0 ? " " + seat.seats() + " chỗ (bạn và " + seat.getGuests() + " người đi cùng)" : " chỗ";
      r.addFlashAttribute("success", "AWAITING_PAYMENT".equals(seat.getStatus())
          ? "Đã giữ" + seats + ". Chuyển " + Vnd.format(PlayMatchService.due(seat.getMatch(), seat)) + " trong " + PlayMatchService.PAY_MINUTES + " phút rồi bấm “Tôi đã chuyển tiền”."
          : seat.getGuests() > 0 ? "Bạn và " + seat.getGuests() + " người đi cùng đã vào kèo." : "Bạn đã vào kèo.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/matches/" + id;
  }

  @PostMapping("/matches/{id}/members/{memberId}/accept")
  String accept(@PathVariable Long id, @PathVariable Long memberId, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã nhận người chơi vào kèo.", () -> service.decide(id, memberId, viewer(p), true));
  }

  @PostMapping("/matches/{id}/members/{memberId}/reject")
  String reject(@PathVariable Long id, @PathVariable Long memberId, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã từ chối yêu cầu.", () -> service.decide(id, memberId, viewer(p), false));
  }

  @PostMapping("/matches/{id}/pay")
  String pay(@PathVariable Long id, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã báo chuyển tiền. Chủ kèo kiểm tra tài khoản rồi xác nhận.", () -> service.reportPayment(id, viewer(p)));
  }

  @PostMapping("/matches/{id}/members/{memberId}/received")
  String received(@PathVariable Long id, @PathVariable Long memberId, @RequestParam(required = false) String back,
      Principal p, RedirectAttributes r) {
    return act(id, r, "Đã xác nhận nhận tiền. Người chơi chính thức tham gia kèo.", () -> service.confirmPayment(id, memberId, viewer(p), true), back);
  }

  @PostMapping("/matches/{id}/members/{memberId}/not-received")
  String notReceived(@PathVariable Long id, @PathVariable Long memberId, @RequestParam(required = false) String back,
      Principal p, RedirectAttributes r) {
    return act(id, r, "Đã báo người chơi kiểm tra lại giao dịch.", () -> service.confirmPayment(id, memberId, viewer(p), false), back);
  }

  @PostMapping("/matches/{id}/members/{memberId}/refunded")
  String refunded(@PathVariable Long id, @PathVariable Long memberId, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã ghi nhận hoàn tiền và báo người chơi.", () -> service.markRefunded(id, memberId, viewer(p)));
  }

  @PostMapping("/matches/{id}/members/{memberId}/refund-not-received")
  String refundNotReceived(@PathVariable Long id, @PathVariable Long memberId, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã ghi nhận chưa nhận được tiền của người chơi và báo cho họ.", () -> service.markRefundNotReceived(id, memberId, viewer(p)));
  }

  /** Rời kèo như hủy đơn đặt sân: đã chuyển tiền và rời đủ sớm thì kèm tài khoản nhận hoàn tiền. */
  @PostMapping("/matches/{id}/leave")
  String leave(@PathVariable Long id, Principal p, RedirectAttributes r,
      @RequestParam(required = false) String refundBank, @RequestParam(required = false) String refundAccountNo,
      @RequestParam(required = false) String refundAccountName) {
    try {
      var to = BookingService.RefundAccount.of(refundBank, refundAccountNo, refundAccountName);
      var left = service.leave(id, viewer(p), to);
      r.addFlashAttribute("success", Booking.REFUND_REQUESTED.equals(left.getRefundStatus())
          ? "Đã rời kèo. Yêu cầu hoàn tiền đã gửi tới chủ kèo, chủ kèo hoàn trong vòng " + AppConstants.REFUND_DEADLINE_HOURS + " giờ."
          : left.isForfeited()
          ? "Đã rời kèo. Rời trong vòng " + PlayMatchService.cutoffHours(left.getMatch()) + " tiếng trước giờ chơi nên không được hoàn tiền."
          : "Bạn đã rời kèo.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/matches/" + id;
  }

  @PostMapping("/matches/{id}/refund-account")
  String refundAccount(@PathVariable Long id, Principal p, RedirectAttributes r, @RequestParam(required = false) String refundBank,
      @RequestParam(required = false) String refundAccountNo, @RequestParam(required = false) String refundAccountName) {
    return act(id, r, "Đã gửi tài khoản nhận hoàn tiền. Chủ kèo hoàn trong vòng " + AppConstants.REFUND_DEADLINE_HOURS + " giờ.",
        () -> service.provideRefundAccount(id, viewer(p), BookingService.RefundAccount.of(refundBank, refundAccountNo, refundAccountName)));
  }

  /** Chủ sân gửi (hoặc sửa) link video/ảnh highlight cho người chơi đã đặt dịch vụ. */
  @PostMapping("/matches/{id}/members/{memberId}/media")
  String sendMedia(@PathVariable Long id, @PathVariable Long memberId, @RequestParam(required = false) String link, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã gửi link video/ảnh highlight và báo người chơi.", () -> service.sendMedia(id, memberId, viewer(p), link));
  }

  /** Quá hạn chưa nhận video/ảnh: người chơi yêu cầu hoàn phí quay/chụp vào tài khoản của mình. */
  @PostMapping("/matches/{id}/media-refund")
  String mediaRefund(@PathVariable Long id, Principal p, RedirectAttributes r, @RequestParam(required = false) String refundBank,
      @RequestParam(required = false) String refundAccountNo, @RequestParam(required = false) String refundAccountName) {
    return act(id, r, "Đã gửi yêu cầu hoàn phí quay/chụp. Chủ sân hoàn trong vòng " + AppConstants.REFUND_DEADLINE_HOURS + " giờ.",
        () -> service.claimMediaRefund(id, viewer(p), BookingService.RefundAccount.of(refundBank, refundAccountNo, refundAccountName)));
  }

  /** Kèo nhóm: trưởng nhóm báo đã chuyển thay phần của một thành viên. */
  @PostMapping("/matches/{id}/members/{memberId}/pay-for")
  String payFor(@PathVariable Long id, @PathVariable Long memberId, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã báo chuyển thay. Chủ sân kiểm tra tài khoản rồi xác nhận.", () -> service.reportPaymentFor(id, memberId, viewer(p)));
  }

  /** Kèo nhóm: trưởng nhóm hủy đặt sân cho cả nhóm. */
  @PostMapping("/matches/{id}/cancel-group")
  String cancelGroup(@PathVariable Long id, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã hủy đặt sân và báo cả nhóm.", () -> service.cancelGroup(id, viewer(p)));
  }

  @PostMapping("/matches/{id}/close")
  String close(@PathVariable Long id, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã đóng kèo và báo cho người chơi.", () -> service.close(id, viewer(p)));
  }

  @GetMapping("/api/matches/chats")
  @ResponseBody
  ResponseEntity<?> groups(Principal p) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("chats", service.groups(viewer(p))));
  }

  @GetMapping("/api/matches/{id}/messages")
  @ResponseBody
  ResponseEntity<?> chat(@PathVariable Long id, @RequestParam(defaultValue = "0") long after, Principal p) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("messages", service.chat(id, viewer(p), after)));
  }

  public record ChatInput(String content) {}

  @PostMapping("/api/matches/{id}/messages")
  @ResponseBody
  ResponseEntity<?> send(@PathVariable Long id, @RequestBody ChatInput input, Principal p) {
    try {
      return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.post(id, viewer(p), input == null ? null : input.content()));
    } catch (IllegalArgumentException e) {
      return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
    }
  }
}
