package vn.uth.court;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Ghép đội, tìm đối thủ, hồ sơ người chơi, đánh giá sau buổi chơi, "báo tôi khi trống" và dự báo nhu cầu của chủ sân. */
@Controller
public class TeamController {
  private final TeamService teams;
  private final SlotRefillService refill;
  private final ReputationService reputation;
  private final DemandForecastService demand;
  private final BookingService booking;
  private final AccountService accounts;

  public TeamController(TeamService teams, SlotRefillService refill, ReputationService reputation, DemandForecastService demand,
      BookingService booking, AccountService accounts) {
    this.teams = teams;
    this.refill = refill;
    this.reputation = reputation;
    this.demand = demand;
    this.booking = booking;
    this.accounts = accounts;
  }

  private Account viewer(Principal p) { return p == null ? null : accounts.current(p.getName()); }

  private Account me(Principal p) {
    if (p == null) throw new org.springframework.security.access.AccessDeniedException("Bạn cần đăng nhập.");
    return accounts.current(p.getName());
  }

  private static String pick(String value, java.util.Collection<String> allowed) { return value != null && allowed.contains(value) ? value : ""; }

  // ---------- trang Ghép đội ----------

  @GetMapping("/teammates")
  String hub(@RequestParam(defaultValue = "") String sport, @RequestParam(defaultValue = "") String area,
      @RequestParam(defaultValue = "") String kind, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      Principal p, Model m) {
    var v = viewer(p);
    String s = pick(sport, AppConstants.SPORTS), a = pick(area, AppConstants.AREAS), k = pick(kind, TeamService.KINDS.keySet());
    m.addAttribute("requests", teams.open(s, a, date, k));
    m.addAttribute("mine", teams.mine(v));
    m.addAttribute("inbox", teams.inbox(v));
    m.addAttribute("ratings", teams.pendingRatings(v));
    m.addAttribute("profile", v == null ? null : teams.profile(v.getId()).orElse(null));
    m.addAttribute("score", v == null || !"CUSTOMER".equals(v.getRole()) ? null : reputation.of(v.getId()));
    m.addAttribute("freed", refill.recentlyFreed(s, 8));
    m.addAttribute("watches", refill.watches(v));
    m.addAttribute("kinds", TeamService.KINDS);
    m.addAttribute("sport", s);
    m.addAttribute("area", a);
    m.addAttribute("kind", k);
    m.addAttribute("date", date);
    m.addAttribute("filtered", !s.isEmpty() || !a.isEmpty() || !k.isEmpty() || date != null);
    m.addAttribute("isCustomer", v != null && "CUSTOMER".equals(v.getRole()));
    m.addAttribute("pageDescription", "Ghép đội, tìm đối thủ và sân vừa trống trên Sân Nhà: gợi ý người chơi hợp trình độ, khu vực, giờ rảnh và độ uy tín.");
    return "teammates";
  }

  @GetMapping("/teammates/profile")
  String profileForm(Principal p, Model m) {
    var v = me(p);
    m.addAttribute("profile", teams.profile(v.getId()).orElse(null));
    m.addAttribute("score", reputation.of(v.getId()));
    m.addAttribute("levels", PlayMatch.LEVELS);
    m.addAttribute("times", PlayMatchService.TIMES);
    return "teammates-profile";
  }

  @PostMapping("/teammates/profile")
  String saveProfile(@RequestParam(required = false) List<String> sports, @RequestParam(defaultValue = "ANY") String level,
      @RequestParam(defaultValue = "") String area, @RequestParam(required = false) List<String> times, @RequestParam(defaultValue = "") String bio,
      @RequestParam(defaultValue = "false") boolean openToMatch, @RequestParam(defaultValue = "false") boolean slotAlerts, Principal p, RedirectAttributes ra) {
    try {
      teams.saveProfile(me(p), new TeamService.ProfileForm(sports, level, area, times, bio, openToMatch, slotAlerts));
      ra.addFlashAttribute("success", "Đã lưu hồ sơ người chơi.");
      return "redirect:/teammates";
    } catch (IllegalArgumentException | org.springframework.security.access.AccessDeniedException e) {
      ra.addFlashAttribute("error", e.getMessage());
      return "redirect:/teammates/profile";
    }
  }

  @GetMapping("/teammates/new")
  String requestForm(@RequestParam(defaultValue = "TEAMMATES") String kind, Principal p, Model m) {
    var v = me(p);
    var profile = teams.profile(v.getId()).orElse(null);
    m.addAttribute("kinds", TeamService.KINDS);
    m.addAttribute("kind", TeamService.KINDS.containsKey(kind) ? kind : "TEAMMATES");
    m.addAttribute("levels", PlayMatch.LEVELS);
    m.addAttribute("times", PlayMatchService.TIMES);
    m.addAttribute("profile", profile);
    m.addAttribute("minDate", booking.today());
    m.addAttribute("maxDate", booking.today().plusDays(AppConstants.MAX_BOOKING_DAYS));
    return "teammates-new";
  }

  @PostMapping("/teammates")
  String create(@RequestParam(defaultValue = "") String kind, @RequestParam(defaultValue = "") String sport, @RequestParam(defaultValue = "ANY") String level,
      @RequestParam(defaultValue = "") String area, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestParam(defaultValue = "") String timeSlot, @RequestParam(defaultValue = "0") int players, @RequestParam(defaultValue = "") String note,
      Principal p, RedirectAttributes ra) {
    try {
      long id = teams.create(me(p), new TeamService.Draft(kind, sport, level, area, date, timeSlot, players, note));
      ra.addFlashAttribute("success", "Đã đăng tin. Sân Nhà đã gợi ý tin của bạn cho những người hợp nhất.");
      return "redirect:/teammates/" + id;
    } catch (IllegalArgumentException | org.springframework.security.access.AccessDeniedException e) {
      ra.addFlashAttribute("error", e.getMessage());
      return "redirect:/teammates/new?kind=" + (TeamService.KINDS.containsKey(kind) ? kind : "TEAMMATES");
    }
  }

  @GetMapping("/teammates/{id}")
  String detail(@PathVariable long id, Principal p, Model m) {
    var v = me(p);
    var r = teams.get(id);
    boolean author = v != null && v.getId() == r.authorId();
    boolean open = teams.isOpen(r);
    m.addAttribute("r", r);
    m.addAttribute("author", author);
    m.addAttribute("open", open);
    m.addAttribute("authorTier", reputation.of(r.authorId()).label());
    m.addAttribute("invites", teams.invites(r, v));
    m.addAttribute("isCustomer", v != null && "CUSTOMER".equals(v.getRole()));
    // Set kèo đấu đội gặp một đội khác (nút Thách đấu ở mục đội khác), không mời từng người chơi.
    if (author && open && !"OPPONENT".equals(r.kind())) m.addAttribute("players", teams.suggestPlayers(r, v));
    m.addAttribute("related", open ? teams.relatedRequests(r) : List.of());
    m.addAttribute("matches", open ? teams.matchingMatches(r) : List.of());
    // Nhóm (chủ tin và người đã đồng ý): chat nhóm và đặt sân chia tiền.
    boolean member = teams.isMember(r, v);
    var members = teams.members(r);
    boolean group = member && members.size() >= 2;
    var booked = teams.groupBooking(r);
    boolean canBook = group && !r.date().isBefore(booking.today())
        && booked.map(b -> "CLOSED".equals(b.state()) || "ENDED".equals(b.state())).orElse(true);
    m.addAttribute("member", member);
    m.addAttribute("groupMembers", group ? members : List.of());
    m.addAttribute("group", group);
    m.addAttribute("booked", member ? booked.orElse(null) : null);
    m.addAttribute("canBook", canBook);
    m.addAttribute("maxHours", PlayMatchService.MAX_HOURS);
    m.addAttribute("payMinutes", PlayMatchService.PAY_MINUTES);
    m.addAttribute("graceMinutes", PlayMatchService.GROUP_GRACE_MINUTES);
    m.addAttribute("courts", open || canBook ? teams.freeCourts(r) : List.of());
    return "teammates-detail";
  }

  @PostMapping("/teammates/{id}/invite")
  String invite(@PathVariable long id, @RequestParam long to, @RequestParam(defaultValue = "") String message, Principal p, RedirectAttributes ra) {
    return act(ra, "/teammates/" + id, "Đã gửi lời mời.", () -> teams.invite(id, me(p), to, message));
  }

  @PostMapping("/teammates/{id}/join")
  String join(@PathVariable long id, @RequestParam(defaultValue = "") String message, @RequestParam(required = false) Integer players,
      Principal p, RedirectAttributes ra) {
    var r = teams.get(id);
    return act(ra, "/teammates/" + id, "OPPONENT".equals(r.kind())
        ? "Đã gửi lời thách đấu. Khi đội kia nhận kèo, hai đội trưởng vào chung nhóm chat để chốt sân."
        : "Đã gửi lời xin ghép. Khi người đăng đồng ý, hai bạn sẽ thấy số điện thoại của nhau.",
        () -> teams.invite(id, me(p), r.authorId(), message, players));
  }

  @PostMapping("/teammates/{id}/close")
  String close(@PathVariable long id, Principal p, RedirectAttributes ra) {
    return act(ra, "/teammates/" + id, "Đã đóng tin.", () -> teams.close(id, me(p)));
  }

  @PostMapping("/team-invites/{inviteId}/{decision:accept|decline}")
  String decide(@PathVariable long inviteId, @PathVariable String decision, @RequestParam long request, Principal p, RedirectAttributes ra) {
    boolean accept = "accept".equals(decision);
    return act(ra, "/teammates/" + request, accept ? "Đã đồng ý. Số điện thoại của hai bên đã hiện trong tin." : "Đã từ chối lời mời.",
        () -> teams.decide(inviteId, me(p), accept));
  }

  @PostMapping("/teammates/rate")
  String rate(@RequestParam String source, @RequestParam long ref, @RequestParam long rated, @RequestParam boolean positive, Principal p, RedirectAttributes ra) {
    return act(ra, "/teammates#ratings", "Cảm ơn bạn đã đánh giá.", () -> teams.rate(me(p), source, ref, rated, positive));
  }

  // ---------- báo khi sân trống ----------

  @PostMapping("/slot-alerts")
  String watch(@RequestParam Long courtId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, @RequestParam int hour,
      Principal p, RedirectAttributes ra) {
    return act(ra, "/courts/" + courtId + "?date=" + date + "#slots",
        String.format("Sân Nhà sẽ báo bạn ngay khi khung %02d:00 có người hủy.", hour), () -> refill.watch(me(p), courtId, date, hour));
  }

  @PostMapping("/slot-alerts/{id}/delete")
  String unwatch(@PathVariable long id, Principal p, RedirectAttributes ra) {
    return act(ra, "/teammates#watches", "Đã bỏ chờ khung giờ này.", () -> refill.unwatch(me(p), id));
  }

  // ---------- chủ sân ----------

  @PostMapping("/owner/bookings/{id}/no-show")
  String noShow(@PathVariable Long id, Principal p, RedirectAttributes ra) {
    return act(ra, "/owner/bookings/" + id, "Đã ghi nhận khách không đến. Đơn được hoàn tất và khách bị trừ điểm uy tín.",
        () -> booking.markNoShow(id, me(p)));
  }

  @GetMapping("/owner/demand")
  String demand(@RequestParam(required = false) Long court, Principal p, Model m) {
    var v = me(p);
    var options = demand.courts(v);
    Long selected = court != null && options.stream().anyMatch(o -> o.id().equals(court)) ? court : null;
    m.addAttribute("options", options);
    m.addAttribute("court", selected);
    m.addAttribute("forecast", demand.forecast(v, selected));
    m.addAttribute("weekdays", DemandForecastService.WEEKDAYS);
    return "owner-demand";
  }

  // ---------- nhóm: đặt sân chia tiền, chat nhóm ----------

  @PostMapping("/teammates/{id}/book")
  String book(@PathVariable long id, @RequestParam long court, @RequestParam int startHour, @RequestParam(defaultValue = "1") int hours,
      Principal p, RedirectAttributes ra) {
    try {
      long match = teams.bookForGroup(id, me(p), court, startHour, hours);
      ra.addFlashAttribute("success", "Đã giữ sân cho nhóm. Mỗi người chuyển phần mình cho chủ sân trong " + PlayMatchService.PAY_MINUTES
          + " phút; đủ tiền là sân được chốt.");
      return "redirect:/matches/" + match;
    } catch (IllegalArgumentException | org.springframework.security.access.AccessDeniedException | NotFoundException e) {
      ra.addFlashAttribute("error", e.getMessage());
      return "redirect:/teammates/" + id;
    }
  }

  @GetMapping("/api/teams/chats")
  @ResponseBody
  org.springframework.http.ResponseEntity<?> chats(Principal p) {
    return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
        .body(java.util.Map.of("chats", teams.chats(viewer(p))));
  }

  @GetMapping("/api/teams/{id}/messages")
  @ResponseBody
  org.springframework.http.ResponseEntity<?> messages(@PathVariable long id, @RequestParam(defaultValue = "0") long after, Principal p) {
    return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
        .body(java.util.Map.of("messages", teams.messages(id, me(p), after)));
  }

  @PostMapping("/api/teams/{id}/messages")
  @ResponseBody
  org.springframework.http.ResponseEntity<?> send(@PathVariable long id, @RequestBody PlayMatchController.ChatInput input, Principal p) {
    try {
      return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
          .body(teams.post(id, me(p), input == null ? null : input.content()));
    } catch (IllegalArgumentException e) {
      return org.springframework.http.ResponseEntity.badRequest().body(java.util.Map.of("message", e.getMessage()));
    }
  }

  private static String act(RedirectAttributes ra, String target, String ok, Runnable action) {
    try {
      action.run();
      ra.addFlashAttribute("success", ok);
    } catch (IllegalArgumentException | org.springframework.security.access.AccessDeniedException | NotFoundException e) {
      ra.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:" + target;
  }
}
