package vn.uth.court;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kèo giao lưu: a customer with a deposited/confirmed booking invites other customers to play.
 * With a bank account on the match, an accepted player transfers their share straight to the host
 * (Sân Nhà never holds it) and only becomes final once the host confirms receipt. Leaving more than
 * {@link AppConstants#CUSTOMER_CANCEL_HOURS} hours before play means the host refunds; later, the share is forfeited.
 * Only given names are shown to other players; email and phone never leave the account.
 */
@Service
public class PlayMatchService {
  public static final int MAX_SLOTS = 20;
  /** Minutes an accepted player has to transfer their share before the seat is released. */
  public static final int PAY_MINUTES = 30;
  /** dd/MM/yyyy: an ISO date followed by an hour would look like a private number run to the assistant's PII scrub. */
  private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
  public static final Set<String> HOSTABLE = Set.of("DEPOSIT_SENT", "CONFIRMED");
  private static final String NOT_FOUND = "Không tìm thấy kèo.";

  /** A match with its booking group and the state derived from both. */
  public record View(PlayMatch match, List<Booking> group, String date, String time, BigDecimal total,
      String hostName, String state, String stateLabel, LocalDateTime start) {
    public boolean open() { return "OPEN".equals(state); }
    public Court court() { return match.getBooking().getCourt(); }
    /** "Venue · Court", or just the court name when it has no separate venue name. */
    public String title() { var c = court(); return c.venueName().equals(c.getName()) ? c.getName() : c.venueName() + " · " + c.getName(); }
  }
  public record Line(long id, String sender, boolean mine, String content, String sentAt) {}
  /** A match group chat the viewer belongs to, for the site-wide chat panel. */
  public record Group(long id, String title, String when, boolean host, String state) {}
  /** What a player needs to transfer their share to the host. */
  public record Payment(String bank, String accountNo, String accountName, BigDecimal amount, String note, String qrUrl, LocalDateTime dueAt) {}
  public record Bank(String code, String accountNo, String accountName) {}

  private final PlayMatchRepository matches;
  private final PlayMatchMemberRepository members;
  private final PlayMatchMessageRepository messages;
  private final BookingService booking;
  private final AccountRepository accounts;
  private final NotificationRepository notifications;

  public PlayMatchService(PlayMatchRepository matches, PlayMatchMemberRepository members, PlayMatchMessageRepository messages,
      BookingService booking, AccountRepository accounts, NotificationRepository notifications) {
    this.matches = matches; this.members = members; this.messages = messages;
    this.booking = booking; this.accounts = accounts; this.notifications = notifications;
  }

  /** Given name only ("Nguyễn Văn An" -> "An"); never email or phone. */
  public static String displayName(Account a) {
    String name = a == null ? null : AssistantLookupService.givenName(a.getName());
    return name == null ? "Người chơi" : name;
  }

  private Booking anchor(Booking b) { return booking.group(b).getFirst(); }

  private static LocalDateTime startOf(Booking first) { return first.getPlayDate().atTime(first.getStartHour(), 0); }

  private boolean started(Booking first) { return !startOf(first).isAfter(booking.now()); }

  public View view(PlayMatch m) {
    var group = booking.group(m.getBooking());
    var first = group.getFirst();
    var last = group.getLast();
    String state;
    if ("CLOSED".equals(m.getStatus())) state = "CLOSED";
    else if (!HOSTABLE.contains(first.getStatus())) state = "BOOKING_CANCELLED";
    else if (started(first)) state = "ENDED";
    else if (m.remaining() == 0) state = "FULL";
    else state = "OPEN";
    String label = switch (state) {
      case "CLOSED" -> "Chủ kèo đã đóng kèo";
      case "BOOKING_CANCELLED" -> "Đơn sân không còn hiệu lực";
      case "ENDED" -> "Đã tới giờ chơi";
      case "FULL" -> "Đã đủ người";
      default -> "Còn " + m.remaining() + " chỗ";
    };
    return new View(m, group, first.getPlayDate().toString(), first.getStartHour() + "h–" + (last.getStartHour() + 1) + "h",
        booking.groupAmount(group), displayName(m.getHost()), state, label, startOf(first));
  }

  /** Why this customer cannot open a match for the booking, or null when they can. */
  @Transactional(readOnly = true)
  public String hostProblem(Booking b, Account actor) {
    if (actor == null || !b.getCustomer().getId().equals(actor.getId())) return "Chỉ khách đặt đơn này mới tạo được kèo.";
    var first = anchor(b);
    if (!HOSTABLE.contains(first.getStatus())) return "Chỉ tạo kèo cho đơn đã báo chuyển cọc hoặc đã được xác nhận.";
    if (started(first)) return "Khung giờ đã bắt đầu, không tạo kèo được nữa.";
    return null;
  }

  @Transactional(readOnly = true)
  public Optional<PlayMatch> forBooking(Booking b) { return matches.findByBookingId(anchor(b).getId()); }

  public static BigDecimal suggestedCost(BigDecimal total, int slots) {
    if (total == null || slots < 1) return BigDecimal.ZERO;
    // Everyone (host + new players) shares the court, rounded up to the next 1.000đ.
    return total.divide(BigDecimal.valueOf(slots + 1L), 0, RoundingMode.CEILING).divide(BigDecimal.valueOf(1000), 0, RoundingMode.CEILING).multiply(BigDecimal.valueOf(1000));
  }

  private static String text(String value, int max, String field) {
    if (value == null || value.isBlank()) return null;
    String v = value.strip();
    if (v.length() > max) throw new IllegalArgumentException(field + " tối đa " + max + " ký tự.");
    return v;
  }

  /** Same rules as the owner's deposit account: known bank, 6–19 digits, VietQR-style upper-case name. Null when left empty. */
  public static Bank bank(String code, String accountNo, String accountName) {
    String c = code == null ? "" : code.strip();
    String no = accountNo == null ? "" : accountNo.replaceAll("\\s", "");
    String name = Normalizer.normalize(accountName == null ? "" : accountName, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
        .replace('đ', 'd').replace('Đ', 'D').strip().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    if (c.isEmpty() && no.isEmpty() && name.isEmpty()) return null;
    if (!AppConstants.BANKS.containsKey(c)) throw new IllegalArgumentException("Chọn ngân hàng hợp lệ.");
    if (!no.matches("\\d{6,19}")) throw new IllegalArgumentException("Số tài khoản gồm 6–19 chữ số.");
    if (!name.matches("[A-Z ]{2,100}")) throw new IllegalArgumentException("Nhập tên chủ tài khoản đúng như trên ngân hàng.");
    return new Bank(c, no, name);
  }

  @Transactional
  public PlayMatch create(Long bookingId, Account actor, String level, int slots, BigDecimal cost, String note) {
    return create(bookingId, actor, level, slots, cost, note, null);
  }

  @Transactional
  public PlayMatch create(Long bookingId, Account actor, String level, int slots, BigDecimal cost, String note, Bank bank) {
    var b = booking.requireOwnedBooking(bookingId, actor);
    String problem = hostProblem(b, actor);
    if (problem != null) throw new IllegalArgumentException(problem);
    if (!PlayMatch.LEVELS.containsKey(level)) throw new IllegalArgumentException("Trình độ chưa hợp lệ.");
    if (slots < 1 || slots > MAX_SLOTS) throw new IllegalArgumentException("Số người cần thêm từ 1 đến " + MAX_SLOTS + ".");
    var group = booking.group(b);
    var total = booking.groupAmount(group);
    if (cost == null || cost.signum() < 0 || cost.scale() > 0 || cost.compareTo(total) > 0)
      throw new IllegalArgumentException("Chi phí mỗi người phải từ 0 đến tổng tiền sân của đơn.");
    var first = group.getFirst();
    var existing = matches.findByBookingId(first.getId());
    PlayMatch m;
    if (existing.isPresent()) {
      m = existing.get();
      if ("OPEN".equals(m.getStatus())) throw new IllegalArgumentException("Đơn này đã có kèo đang mở.");
      if (slots < m.getAcceptedCount()) throw new IllegalArgumentException("Kèo đã có " + m.getAcceptedCount() + " người tham gia; số chỗ không được ít hơn.");
    } else {
      m = new PlayMatch();
      m.setBooking(first);
      m.setHost(actor);
      m.setCreatedAt(booking.now());
    }
    m.setLevel(level);
    m.setSlotsNeeded(slots);
    m.setCostPerPerson(cost);
    m.setNote(text(note, 500, "Ghi chú"));
    m.setBankCode(bank == null ? null : bank.code());
    m.setBankAccountNo(bank == null ? null : bank.accountNo());
    m.setBankAccountName(bank == null ? null : bank.accountName());
    m.setStatus("OPEN");
    m.setUpdatedAt(booking.now());
    return matches.saveAndFlush(m);
  }

  /** Releases seats whose payment window passed without a transfer report. Safe to call before any read. */
  @Transactional
  public int expireOverdue() {
    int released = 0;
    for (var stale : members.findByStatusAndPaymentDueAtBefore("AWAITING_PAYMENT", booking.now())) {
      var m = matches.lockById(stale.getMatch().getId()).orElseThrow();
      var p = members.findById(stale.getId()).orElseThrow();
      if (!"AWAITING_PAYMENT".equals(p.getStatus()) || p.getPaymentDueAt().isAfter(booking.now())) continue;
      release(m);
      p.setStatus("EXPIRED");
      p.setDecidedAt(booking.now());
      members.save(p);
      String where = describe(view(m));
      notify(p.getAccount(), m, "Quá " + PAY_MINUTES + " phút chưa báo chuyển tiền nên chỗ của bạn trong kèo " + where + " đã được trả lại.");
      notify(m.getHost(), m, displayName(p.getAccount()) + " không chuyển tiền đúng hạn; kèo " + where + " có lại 1 chỗ trống.");
      released++;
    }
    return released;
  }

  private void release(PlayMatch m) {
    m.setAcceptedCount(Math.max(0, m.getAcceptedCount() - 1));
    m.setUpdatedAt(booking.now());
    matches.save(m);
  }

  @Transactional(readOnly = true)
  public List<View> open(String sport, String area, LocalDate date, String level) {
    var now = booking.now();
    return matches.open(now.toLocalDate(), now.getHour(), sport == null ? "" : sport, area == null ? "" : area, date,
            level == null || !PlayMatch.LEVELS.containsKey(level) ? "" : level, PageRequest.of(0, 50))
        .stream().map(this::view).filter(View::open).toList();
  }

  @Transactional(readOnly = true)
  public List<View> involving(Account a) {
    return matches.involving(a.getId(), PageRequest.of(0, 20)).stream().map(this::view).toList();
  }

  /** Group chats the account can open (host or holding a seat), newest first; finished matches drop out. */
  @Transactional(readOnly = true)
  public List<Group> groups(Account a) {
    if (a == null) return List.of();
    return matches.involving(a.getId(), PageRequest.of(0, 20)).stream()
        .filter(m -> canChat(m, a)).map(this::view).filter(v -> !"ENDED".equals(v.state()))
        .map(v -> new Group(v.match().getId(), v.title(), v.date() + " · " + v.time(), isHost(v.match(), a), v.stateLabel())).toList();
  }

  @Transactional(readOnly = true)
  public PlayMatch get(Long id) { return matches.findById(id).orElseThrow(() -> new NotFoundException(NOT_FOUND)); }

  private PlayMatch lock(Long id) { return matches.lockById(id).orElseThrow(() -> new NotFoundException(NOT_FOUND)); }

  @Transactional(readOnly = true)
  public List<PlayMatchMember> members(PlayMatch m) { return members.findByMatchIdOrderByCreatedAtAsc(m.getId()); }

  @Transactional(readOnly = true)
  public Optional<PlayMatchMember> membership(PlayMatch m, Account a) {
    return a == null ? Optional.empty() : members.findByMatchIdAndAccountId(m.getId(), a.getId());
  }

  public boolean isHost(PlayMatch m, Account a) { return a != null && m.getHost().getId().equals(a.getId()); }

  /** Host and players holding a seat share the group chat (also to sort out payment). */
  @Transactional(readOnly = true)
  public boolean canChat(PlayMatch m, Account a) {
    return isHost(m, a) || membership(m, a).map(PlayMatchMember::holdsSeat).orElse(false);
  }

  /** The host owes this player their share back: they paid and left in time, or the match/booking ended early. */
  public boolean refundDue(View v, PlayMatchMember p) {
    if (!p.moneySent() || p.getRefundedAt() != null || p.isForfeited()) return false;
    return Set.of("LEFT", "EXPIRED").contains(p.getStatus()) || Set.of("CLOSED", "BOOKING_CANCELLED").contains(v.state());
  }

  /** True when leaving now still entitles a paying player to a refund. */
  public boolean refundableLeave(View v) {
    return booking.now().plusHours(AppConstants.CUSTOMER_CANCEL_HOURS).isBefore(v.start());
  }

  /** Transfer details for a player whose seat waits for payment, else null. */
  public Payment payment(PlayMatch m, PlayMatchMember p) {
    if (p == null || !m.prepay() || !Set.of("AWAITING_PAYMENT", "PAYMENT_SENT").contains(p.getStatus())) return null;
    String note = "SANNHA KEO " + m.getId() + " " + p.getId();
    return new Payment(AppConstants.BANKS.getOrDefault(m.getBankCode(), m.getBankCode()), m.getBankAccountNo(), m.getBankAccountName(),
        m.getCostPerPerson(), note, VietQr.url(m.getBankCode(), m.getBankAccountNo(), m.getBankAccountName(), m.getCostPerPerson(), note), p.getPaymentDueAt());
  }

  private Account player(Account a) {
    var actual = a == null ? null : accounts.findById(a.getId()).orElse(null);
    if (actual == null || actual.isLocked() || actual.requiresEmailOtp() || !actual.isEmailVerified())
      throw new AccessDeniedException("Tài khoản cần xác thực email và đang hoạt động.");
    if (!"CUSTOMER".equals(actual.getRole())) throw new AccessDeniedException("Chỉ tài khoản khách hàng được tham gia kèo.");
    return actual;
  }

  private void notify(Account to, PlayMatch m, String message) {
    var n = new Notification();
    n.setAccount(to);
    n.setLink("/matches/" + m.getId());
    n.setMessage(message.length() > 300 ? message.substring(0, 300) : message);
    n.setCreatedAt(booking.now());
    notifications.save(n);
  }

  private String describe(View v) { return v.court().getName() + " " + v.date() + " " + v.time(); }

  private PlayMatchMember member(PlayMatch m, Long memberId) {
    return members.findById(memberId).filter(x -> x.getMatch().getId().equals(m.getId()))
        .orElseThrow(() -> new NotFoundException("Không tìm thấy yêu cầu."));
  }

  @Transactional
  public PlayMatchMember request(Long matchId, Account actor, String message) {
    var a = player(actor);
    expireOverdue();
    var m = lock(matchId);
    if (isHost(m, a)) throw new IllegalArgumentException("Bạn là chủ kèo này.");
    var v = view(m);
    if (!v.open()) throw new IllegalArgumentException("Kèo không còn nhận người: " + v.stateLabel() + ".");
    var p = members.findByMatchIdAndAccountId(m.getId(), a.getId()).orElse(null);
    if (p != null && (p.holdsSeat() || "PENDING".equals(p.getStatus()))) throw new IllegalArgumentException("Bạn đã gửi yêu cầu hoặc đã ở trong kèo.");
    if (p != null && "REJECTED".equals(p.getStatus())) throw new IllegalArgumentException("Chủ kèo đã từ chối yêu cầu trước của bạn.");
    if (p != null && refundDue(v, p)) throw new IllegalArgumentException("Chủ kèo chưa xác nhận hoàn tiền lần trước; hãy nhắn chủ kèo trước khi xin lại.");
    if (p == null) {
      p = new PlayMatchMember();
      p.setMatch(m);
      p.setAccount(a);
    }
    p.setStatus("PENDING");
    p.setMessage(text(message, 300, "Lời nhắn"));
    p.setCreatedAt(booking.now());
    p.setDecidedAt(null);
    p.setPaymentDueAt(null);
    p.setPaymentReportedAt(null);
    p.setPaidAt(null);
    p.setRefundedAt(null);
    p.setForfeited(false);
    members.saveAndFlush(p);
    notify(m.getHost(), m, displayName(a) + " xin tham gia kèo " + describe(v) + ". Vào trang kèo để duyệt.");
    return p;
  }

  @Transactional
  public void decide(Long matchId, Long memberId, Account actor, boolean accept) {
    expireOverdue();
    var m = lock(matchId);
    if (!isHost(m, actor)) throw new AccessDeniedException("Chỉ chủ kèo được duyệt.");
    var p = member(m, memberId);
    if (!"PENDING".equals(p.getStatus())) throw new IllegalArgumentException("Yêu cầu này đã được xử lý.");
    var v = view(m);
    p.setDecidedAt(booking.now());
    if (!accept) {
      p.setStatus("REJECTED");
      members.save(p);
      notify(p.getAccount(), m, "Chủ kèo " + describe(v) + " chưa nhận thêm bạn. Bạn có thể tìm kèo khác.");
      return;
    }
    if (!v.open()) throw new IllegalArgumentException("Không nhận thêm được: " + v.stateLabel() + ".");
    m.setAcceptedCount(m.getAcceptedCount() + 1);
    m.setUpdatedAt(booking.now());
    matches.save(m);
    if (m.prepay()) {
      var due = booking.now().plusMinutes(PAY_MINUTES);
      p.setStatus("AWAITING_PAYMENT");
      p.setPaymentDueAt(due.isBefore(v.start()) ? due : v.start());
      members.save(p);
      notify(p.getAccount(), m, "Chủ kèo " + describe(v) + " đã nhận bạn. Chuyển " + Vnd.format(m.getCostPerPerson()) + " trong " + PAY_MINUTES + " phút để giữ chỗ.");
    } else {
      p.setStatus("ACCEPTED");
      members.save(p);
      notify(p.getAccount(), m, "Bạn đã được nhận vào kèo " + describe(v) + ". Vào nhóm chat của kèo để hẹn giờ.");
    }
  }

  /** The player says they transferred their share; the seat stops expiring and waits for the host. */
  @Transactional
  public void reportPayment(Long matchId, Account actor) {
    expireOverdue();
    var m = lock(matchId);
    var p = membership(m, actor).filter(x -> "AWAITING_PAYMENT".equals(x.getStatus()))
        .orElseThrow(() -> new IllegalArgumentException("Không có khoản cần chuyển cho kèo này."));
    p.setStatus("PAYMENT_SENT");
    p.setPaymentReportedAt(booking.now());
    members.save(p);
    notify(m.getHost(), m, displayName(p.getAccount()) + " báo đã chuyển " + Vnd.format(m.getCostPerPerson()) + " cho kèo " + describe(view(m)) + ". Kiểm tra tài khoản rồi xác nhận.");
  }

  /** The host confirms receipt (seat final) or says nothing arrived (player gets another payment window). */
  @Transactional
  public void confirmPayment(Long matchId, Long memberId, Account actor, boolean received) {
    var m = lock(matchId);
    if (!isHost(m, actor)) throw new AccessDeniedException("Chỉ chủ kèo được xác nhận tiền.");
    var p = member(m, memberId);
    if (!"PAYMENT_SENT".equals(p.getStatus())) throw new IllegalArgumentException("Người chơi chưa báo chuyển tiền.");
    var v = view(m);
    if (received) {
      p.setStatus("ACCEPTED");
      p.setPaidAt(booking.now());
      members.save(p);
      notify(p.getAccount(), m, "Chủ kèo đã nhận tiền của bạn. Bạn chính thức tham gia kèo " + describe(v) + ".");
    } else {
      var due = booking.now().plusMinutes(PAY_MINUTES);
      p.setStatus("AWAITING_PAYMENT");
      p.setPaymentReportedAt(null);
      p.setPaymentDueAt(due.isBefore(v.start()) ? due : v.start());
      members.save(p);
      notify(p.getAccount(), m, "Chủ kèo chưa nhận được tiền cho kèo " + describe(v) + ". Kiểm tra lại giao dịch và báo chuyển trong " + PAY_MINUTES + " phút.");
    }
  }

  /** The host returned a share that was owed; the player is told. */
  @Transactional
  public void markRefunded(Long matchId, Long memberId, Account actor) {
    var m = lock(matchId);
    if (!isHost(m, actor)) throw new AccessDeniedException("Chỉ chủ kèo được xác nhận hoàn tiền.");
    var p = member(m, memberId);
    var v = view(m);
    if (!refundDue(v, p)) throw new IllegalArgumentException("Không có khoản cần hoàn cho người này.");
    p.setRefundedAt(booking.now());
    members.save(p);
    notify(p.getAccount(), m, "Chủ kèo báo đã hoàn " + Vnd.format(m.getCostPerPerson()) + " cho bạn (kèo " + describe(v) + ").");
  }

  @Transactional
  public void leave(Long matchId, Account actor) {
    expireOverdue();
    var m = lock(matchId);
    var p = membership(m, actor).filter(x -> x.holdsSeat() || "PENDING".equals(x.getStatus()))
        .orElseThrow(() -> new IllegalArgumentException("Bạn chưa ở trong kèo này."));
    var v = view(m);
    boolean seat = p.holdsSeat();
    if (seat) release(m);
    p.setStatus("LEFT");
    p.setDecidedAt(booking.now());
    String who = displayName(p.getAccount());
    if (p.moneySent()) {
      boolean refund = refundableLeave(v);
      p.setForfeited(!refund);
      members.save(p);
      notify(m.getHost(), m, refund
          ? who + " đã rời kèo " + describe(v) + " trước giờ chơi hơn " + AppConstants.CUSTOMER_CANCEL_HOURS + " tiếng. Bạn cần hoàn " + Vnd.format(m.getCostPerPerson()) + " rồi bấm Đã hoàn tiền."
          : who + " đã rời kèo " + describe(v) + " sát giờ chơi nên không được hoàn tiền.");
      return;
    }
    members.save(p);
    if (seat) notify(m.getHost(), m, who + " đã rời kèo " + describe(v) + ".");
  }

  @Transactional
  public void close(Long matchId, Account actor) {
    var m = lock(matchId);
    if (!isHost(m, actor)) throw new AccessDeniedException("Chỉ chủ kèo được đóng kèo.");
    if ("CLOSED".equals(m.getStatus())) return;
    m.setStatus("CLOSED");
    m.setUpdatedAt(booking.now());
    matches.save(m);
    var v = view(m);
    for (var p : members(m))
      if (p.holdsSeat() || "PENDING".equals(p.getStatus()))
        notify(p.getAccount(), m, "Chủ kèo đã đóng kèo " + describe(v) + "."
            + (p.moneySent() ? " Chủ kèo sẽ hoàn " + Vnd.format(m.getCostPerPerson()) + " cho bạn." : ""));
  }

  /** Public summary for the chat assistant: court, time, level, seats and cost only; no player names or contacts. */
  @Transactional(readOnly = true)
  public CourtAssistantService.Reply suggest(String sport, String area, LocalDate date) {
    var found = open(sport, area, date, "");
    String scope = (sport == null || sport.isEmpty() ? "mọi môn" : sport) + (area == null || area.isEmpty() ? "" : " ở " + area) + (date == null ? "" : " ngày " + date.format(DAY));
    if (found.isEmpty())
      return new CourtAssistantService.Reply("Hiện chưa có kèo giao lưu đang mở cho " + scope + ". Khách có đơn đã cọc có thể tự mở kèo từ trang đơn.",
          List.of(new CourtAssistantService.Link("Xem tất cả kèo", "/matches")));
    var text = new StringBuilder("Kèo giao lưu đang mở cho " + scope + " (tối đa 5, sớm nhất trước):");
    var links = new ArrayList<CourtAssistantService.Link>();
    for (var v : found.stream().limit(5).toList()) {
      text.append("\n- ").append(v.title()).append(" (").append(v.court().getSport()).append(", ").append(v.court().getArea())
          .append("): ").append(LocalDate.parse(v.date()).format(DAY)).append(" lúc ").append(v.time()).append(", trình độ ").append(v.match().levelLabel())
          .append(", còn ").append(v.match().remaining()).append(" chỗ, chi phí dự kiến ").append(Vnd.format(v.match().getCostPerPerson())).append("/người")
          .append(v.match().prepay() ? " (chuyển trước cho chủ kèo khi được nhận)" : "");
      if (links.size() < 3) links.add(new CourtAssistantService.Link("Kèo " + v.court().getName() + " " + v.time(), "/matches/" + v.match().getId()));
    }
    if (found.size() > 5) text.append("\nCòn ").append(found.size() - 5).append(" kèo khác trong mục Kèo giao lưu.");
    text.append("\nBấm vào kèo để xin tham gia; chủ kèo duyệt rồi cả nhóm hẹn trong chat của kèo. Chi phí trả trực tiếp cho chủ kèo, Sân Nhà không giữ tiền.");
    return new CourtAssistantService.Reply(text.toString(), links);
  }

  private Line line(PlayMatchMessage x, Account viewer) {
    return new Line(x.getId(), displayName(x.getSender()), x.getSender().getId().equals(viewer.getId()), x.getContent(),
        x.getSentAt().atZone(AppConstants.ZONE).toInstant().toString());
  }

  @Transactional(readOnly = true)
  public List<Line> chat(Long matchId, Account viewer, long after) {
    var m = get(matchId);
    if (!canChat(m, viewer)) throw new AccessDeniedException("Chỉ chủ kèo và người đã được nhận mới xem nhóm chat.");
    List<PlayMatchMessage> rows;
    if (after > 0) rows = messages.findByMatchIdAndIdGreaterThanOrderByIdAsc(m.getId(), after, PageRequest.of(0, 100));
    else {
      rows = new ArrayList<>(messages.findByMatchIdOrderByIdDesc(m.getId(), PageRequest.of(0, 50)));
      Collections.reverse(rows);
    }
    return rows.stream().map(x -> line(x, viewer)).toList();
  }

  @Transactional
  public Line post(Long matchId, Account actor, String content) {
    var m = get(matchId);
    if (!canChat(m, actor)) throw new AccessDeniedException("Chỉ chủ kèo và người đã được nhận mới nhắn trong nhóm.");
    String body = text(content, 1000, "Tin nhắn");
    if (body == null) throw new IllegalArgumentException("Tin nhắn trống.");
    var x = new PlayMatchMessage();
    x.setMatch(m);
    x.setSender(actor);
    x.setContent(body);
    x.setSentAt(booking.now());
    return line(messages.saveAndFlush(x), actor);
  }
}
