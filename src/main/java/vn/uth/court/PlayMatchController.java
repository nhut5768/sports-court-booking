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

/** Kèo giao lưu pages: public list/detail, host and player actions, and the match group chat API. */
@Controller
public class PlayMatchController {
  private final PlayMatchService service;
  private final AccountService accounts;
  private final BookingService booking;

  public PlayMatchController(PlayMatchService service, AccountService accounts, BookingService booking) {
    this.service = service; this.accounts = accounts; this.booking = booking;
  }

  private Account viewer(Principal p) { return p == null ? null : accounts.current(p.getName()); }

  @GetMapping("/matches")
  String list(@RequestParam(defaultValue = "") String sport, @RequestParam(defaultValue = "") String area,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestParam(defaultValue = "") String level, Principal p, Model m) {
    service.expireOverdue();
    String s = AppConstants.SPORTS.contains(sport) ? sport : "";
    String a = AssistantSearchService.validArea(area) ? area.strip() : "";
    m.addAttribute("matches", service.open(s, a, date, level));
    m.addAttribute("sports", AppConstants.SPORTS);
    m.addAttribute("areas", AppConstants.AREAS);
    m.addAttribute("levels", PlayMatch.LEVELS);
    m.addAttribute("sport", s);
    m.addAttribute("area", a);
    m.addAttribute("date", date);
    m.addAttribute("level", PlayMatch.LEVELS.containsKey(level) ? level : "");
    var viewer = viewer(p);
    m.addAttribute("mine", viewer == null ? java.util.List.of() : service.involving(viewer));
    return "matches";
  }

  @GetMapping("/matches/{id}")
  String detail(@PathVariable Long id, Principal p, Model m) {
    service.expireOverdue();
    var match = service.get(id);
    var viewer = viewer(p);
    boolean host = service.isHost(match, viewer);
    var members = service.members(match);
    var view = service.view(match);
    var membership = service.membership(match, viewer).orElse(null);
    m.addAttribute("view", view);
    m.addAttribute("host", host);
    m.addAttribute("members", host ? members : members.stream().filter(x -> "ACCEPTED".equals(x.getStatus())).toList());
    m.addAttribute("membership", membership);
    m.addAttribute("payment", service.payment(match, membership));
    m.addAttribute("refundable", service.refundableLeave(view));
    m.addAttribute("refundDue", members.stream().filter(x -> service.refundDue(view, x)).map(PlayMatchMember::getId).toList());
    m.addAttribute("myRefundDue", membership != null && service.refundDue(view, membership));
    m.addAttribute("payMinutes", PlayMatchService.PAY_MINUTES);
    m.addAttribute("cancelHours", AppConstants.CUSTOMER_CANCEL_HOURS);
    m.addAttribute("canChat", service.canChat(match, viewer));
    m.addAttribute("signedIn", viewer != null);
    return "match-detail";
  }

  @GetMapping("/matches/new")
  String form(@RequestParam("booking") Long bookingId, Principal p, Model m, RedirectAttributes r) {
    var viewer = viewer(p);
    var b = booking.requireOwnedBooking(bookingId, viewer);
    var existing = service.forBooking(b);
    if (existing.isPresent() && "OPEN".equals(existing.get().getStatus())) return "redirect:/matches/" + existing.get().getId();
    String problem = service.hostProblem(b, viewer);
    if (problem != null) {
      r.addFlashAttribute("error", problem);
      return "redirect:/bookings/" + bookingId;
    }
    var group = booking.group(b);
    var total = booking.groupAmount(group);
    m.addAttribute("booking", b);
    m.addAttribute("group", group);
    m.addAttribute("total", total);
    m.addAttribute("time", group.getFirst().getStartHour() + "h–" + (group.getLast().getStartHour() + 1) + "h");
    m.addAttribute("levels", PlayMatch.LEVELS);
    int slots = existing.map(PlayMatch::getSlotsNeeded).orElse(1);
    m.addAttribute("slots", slots);
    m.addAttribute("level", existing.map(PlayMatch::getLevel).orElse("ANY"));
    m.addAttribute("cost", existing.map(PlayMatch::getCostPerPerson).orElse(PlayMatchService.suggestedCost(total, slots)));
    m.addAttribute("note", existing.map(PlayMatch::getNote).orElse(""));
    m.addAttribute("maxSlots", PlayMatchService.MAX_SLOTS);
    m.addAttribute("banks", AppConstants.BANKS);
    m.addAttribute("bankCode", existing.map(PlayMatch::getBankCode).orElse(""));
    m.addAttribute("bankAccountNo", existing.map(PlayMatch::getBankAccountNo).orElse(""));
    m.addAttribute("bankAccountName", existing.map(PlayMatch::getBankAccountName).orElse(""));
    m.addAttribute("payMinutes", PlayMatchService.PAY_MINUTES);
    m.addAttribute("cancelHours", AppConstants.CUSTOMER_CANCEL_HOURS);
    return "match-form";
  }

  @PostMapping("/matches")
  String create(@RequestParam("booking") Long bookingId, @RequestParam(defaultValue = "ANY") String level,
      @RequestParam(defaultValue = "1") int slots, @RequestParam(required = false) BigDecimal cost,
      @RequestParam(required = false) String note, @RequestParam(required = false) String bankCode,
      @RequestParam(required = false) String bankAccountNo, @RequestParam(required = false) String bankAccountName,
      Principal p, RedirectAttributes r) {
    try {
      var match = service.create(bookingId, viewer(p), level, slots, cost, note, PlayMatchService.bank(bankCode, bankAccountNo, bankAccountName));
      r.addFlashAttribute("success", "Đã mở kèo. Khách khác sẽ thấy kèo trong mục Kèo giao lưu.");
      return "redirect:/matches/" + match.getId();
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
      return "redirect:/matches/new?booking=" + bookingId;
    }
  }

  private String act(Long id, RedirectAttributes r, String success, Runnable action) {
    try {
      action.run();
      r.addFlashAttribute("success", success);
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/matches/" + id;
  }

  @PostMapping("/matches/{id}/join")
  String join(@PathVariable Long id, @RequestParam(required = false) String message, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã gửi yêu cầu. Chủ kèo duyệt xong bạn sẽ nhận thông báo.", () -> service.request(id, viewer(p), message));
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
  String received(@PathVariable Long id, @PathVariable Long memberId, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã xác nhận nhận tiền. Người chơi chính thức tham gia kèo.", () -> service.confirmPayment(id, memberId, viewer(p), true));
  }

  @PostMapping("/matches/{id}/members/{memberId}/not-received")
  String notReceived(@PathVariable Long id, @PathVariable Long memberId, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã báo người chơi kiểm tra lại giao dịch.", () -> service.confirmPayment(id, memberId, viewer(p), false));
  }

  @PostMapping("/matches/{id}/members/{memberId}/refunded")
  String refunded(@PathVariable Long id, @PathVariable Long memberId, Principal p, RedirectAttributes r) {
    return act(id, r, "Đã ghi nhận hoàn tiền và báo người chơi.", () -> service.markRefunded(id, memberId, viewer(p)));
  }

  @PostMapping("/matches/{id}/leave")
  String leave(@PathVariable Long id, Principal p, RedirectAttributes r) {
    return act(id, r, "Bạn đã rời kèo.", () -> service.leave(id, viewer(p)));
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
