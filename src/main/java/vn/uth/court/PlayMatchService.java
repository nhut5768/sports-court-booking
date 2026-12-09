package vn.uth.court;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kèo giao lưu do chủ sân mở trên sân của mình. Tiền sân của cả khung giờ chia đều cho số người chơi;
 * người chơi giữ chỗ rồi chuyển phần của mình vào tài khoản của chủ sân trong {@link #PAY_MINUTES} phút,
 * chủ sân xác nhận đã nhận tiền thì người chơi mới chính thức vào kèo (Sân Nhà không giữ tiền này).
 * Rời kèo trước giờ chơi từ {@link AppConstants#REFUND_CUTOFF_HOURS} tiếng được hoàn {@link AppConstants#REFUND_PERCENT}%,
 * chủ sân đóng kèo thì hoàn toàn bộ. Mở kèo thì mọi khách nhận thông báo gợi ý.
 * Kèo cũ do khách mở từ đơn đặt sân vẫn chạy tới hết theo quy định cũ (hoàn đủ khi rời sớm hơn
 * {@link AppConstants#CUSTOMER_CANCEL_HOURS} tiếng). Người chơi chỉ thấy tên gọi của nhau, không thấy email hay số điện thoại.
 */
@Service
public class PlayMatchService {
  public static final int MIN_PLAYERS = 2;
  public static final int MAX_SLOTS = 20;
  public static final int MAX_HOURS = 6;
  /** Minutes a player holding a seat has to transfer their share before the seat is released. */
  public static final int PAY_MINUTES = 30;
  /** dd/MM/yyyy: an ISO date followed by an hour would look like a private number run to the assistant's PII scrub. */
  private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
  /** Booking states in which an old customer-hosted match is still playable. */
  public static final Set<String> HOSTABLE = Set.of("DEPOSIT_SENT", "CONFIRMED");
  /** Buổi chơi để lọc kèo: nhãn và khoảng giờ bắt đầu [từ, tới trước). */
  public static final Map<String, String> TIMES = new LinkedHashMap<>();
  private static final Map<String, int[]> TIME_RANGES = Map.of("morning", new int[] {0, 12}, "afternoon", new int[] {12, 17}, "evening", new int[] {17, 24});
  static {
    TIMES.put("morning", "Sáng (trước 12h)");
    TIMES.put("afternoon", "Chiều (12h–17h)");
    TIMES.put("evening", "Tối (từ 17h)");
  }
  private static final String NOT_FOUND = "Không tìm thấy kèo.";

  /** A match with the state derived from it (and, for an old customer match, from its booking). */
  public record View(PlayMatch match, String date, String time, BigDecimal total, String hostName, String state,
      String stateLabel, LocalDateTime start) {
    public boolean open() { return "OPEN".equals(state); }
    public Court court() { return match.getCourt(); }
    /** "Venue · Court", or just the court name when it has no separate venue name. */
    public String title() { var c = court(); return c.venueName().equals(c.getName()) ? c.getName() : c.venueName() + " · " + c.getName(); }
  }
  /** Bộ lọc kèo của khách; giá trị rỗng/null là không lọc. */
  public record Filter(String sport, String area, LocalDate date, String level, String time, BigDecimal maxCost, String q) {
    public static Filter none() { return new Filter("", "", null, "", "", null, ""); }
  }
  public record Line(long id, String sender, boolean mine, String content, String sentAt) {}
  /** A match group chat the viewer belongs to, for the site-wide chat panel. */
  public record Group(long id, String title, String when, boolean host, String state) {}
  /** What a player needs to transfer their share to the host. */
  public record Payment(String bank, String accountNo, String accountName, BigDecimal amount, String note, String qrUrl, LocalDateTime dueAt) {}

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

  private static LocalDateTime startOf(PlayMatch m) { return m.getPlayDate().atTime(m.getStartHour(), 0); }

  public View view(PlayMatch m) {
    var start = startOf(m);
    String state;
    if ("CLOSED".equals(m.getStatus())) state = "CLOSED";
    else if (!m.ownerHosted() && !HOSTABLE.contains(m.getBooking().getStatus())) state = "BOOKING_CANCELLED";
    else if (!start.isAfter(booking.now())) state = "ENDED";
    else if (m.remaining() == 0) state = "FULL";
    else state = "OPEN";
    String label = switch (state) {
      case "CLOSED" -> "Chủ kèo đã đóng kèo";
      case "BOOKING_CANCELLED" -> "Đơn sân không còn hiệu lực";
      case "ENDED" -> "Đã tới giờ chơi";
      case "FULL" -> "Đã đủ người";
      default -> "Còn " + m.remaining() + " chỗ";
    };
    return new View(m, m.getPlayDate().toString(), m.getStartHour() + "h–" + m.getEndHour() + "h", m.getTotalAmount(),
        m.ownerHosted() ? "Chủ sân" : displayName(m.getHost()), state, label, start);
  }

  @Transactional(readOnly = true)
  public Optional<PlayMatch> forBooking(Booking b) { return matches.findByBookingId(booking.group(b).getFirst().getId()); }

  /** Tiền sân chia đều cho số người chơi, làm tròn lên tới nghìn đồng. */
  public static BigDecimal share(BigDecimal total, int players) {
    if (total == null || players < 1) return BigDecimal.ZERO;
    return total.divide(BigDecimal.valueOf(players * 1000L), 0, RoundingMode.CEILING).multiply(BigDecimal.valueOf(1000));
  }

  private static String text(String value, int max, String field) {
    if (value == null || value.isBlank()) return null;
    String v = value.strip();
    if (v.length() > max) throw new IllegalArgumentException(field + " tối đa " + max + " ký tự.");
    return v;
  }

  /** Sân chủ sân đang quản lý và còn nhận đặt, để chọn khi mở kèo. */
  @Transactional(readOnly = true)
  public List<Court> hostableCourts(Account owner) {
    return booking.courtsOf(owner).stream().filter(c -> !c.isDeleted() && c.getActive()).toList();
  }

  /**
   * Chủ sân mở kèo trên sân của mình: giữ các giờ [startHour, endHour) như lịch khóa, chia đều tiền sân cho
   * {@code players} người chơi và gửi thông báo gợi ý cho mọi khách. Người chơi chuyển tiền vào tài khoản nhận tiền của chủ sân.
   */
  @Transactional
  public PlayMatch createForOwner(Account actor, Long courtId, LocalDate date, int startHour, int endHour, String level, int players, String note) {
    var owner = actor == null ? null : accounts.findById(actor.getId()).orElse(null);
    if (owner == null || !owner.isOwner() || owner.isLocked() || !owner.canManageCourts())
      throw new AccessDeniedException("Chỉ chủ sân đang hoạt động được mở kèo giao lưu.");
    var court = booking.requireCourt(courtId);
    booking.requireOwner(court, owner);
    if (!owner.hasBankAccount())
      throw new IllegalArgumentException("Cập nhật tài khoản nhận tiền trong Cài đặt trước khi mở kèo: người chơi chuyển phần tiền sân vào tài khoản này.");
    if (!PlayMatch.LEVELS.containsKey(level)) throw new IllegalArgumentException("Trình độ chưa hợp lệ.");
    if (players < MIN_PLAYERS || players > MAX_SLOTS) throw new IllegalArgumentException("Số người chơi từ " + MIN_PLAYERS + " đến " + MAX_SLOTS + ".");
    if (startHour < 0 || endHour > 24 || endHour <= startHour || endHour - startHour > MAX_HOURS)
      throw new IllegalArgumentException("Chọn khung giờ liền nhau từ 1 đến " + MAX_HOURS + " tiếng.");
    booking.checkDate(date);
    BigDecimal total = BigDecimal.ZERO;
    for (int h = startHour; h < endHour; h++) total = total.add(booking.priceFor(court, h));
    var m = new PlayMatch();
    m.setHost(owner);
    m.setCourt(court);
    m.setPlayDate(date);
    m.setStartHour(startHour);
    m.setEndHour(endHour);
    m.setTotalAmount(total);
    m.setLevel(level);
    m.setSlotsNeeded(players);
    m.setCostPerPerson(share(total, players));
    m.setNote(text(note, 500, "Ghi chú"));
    m.setBankCode(owner.getBankCode());
    m.setBankAccountNo(owner.getBankAccountNo());
    m.setBankAccountName(owner.getBankAccountName());
    m.setStatus("OPEN");
    m.setCreatedAt(booking.now());
    m.setUpdatedAt(booking.now());
    matches.saveAndFlush(m);
    booking.holdForMatch(m, owner);
    announce(m);
    return m;
  }

  /** Gợi ý kèo mới cho mọi khách: một thông báo dẫn tới trang kèo. */
  private void announce(PlayMatch m) {
    var v = view(m);
    String message = "Kèo giao lưu mới: " + v.court().getSport() + " tại " + v.title() + ", " + m.getPlayDate().format(DAY) + " " + v.time()
        + ", trình độ " + m.levelLabel().toLowerCase(Locale.ROOT) + ", cần " + m.getSlotsNeeded() + " người, " + Vnd.format(m.getCostPerPerson()) + "/người. Vào xem và tham gia!";
    notifications.broadcastToCustomers(message.length() > 300 ? message.substring(0, 300) : message, "/matches/" + m.getId(), booking.now());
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
    return open(new Filter(sport, area, date, level, "", null, ""));
  }

  /** Kèo đang nhận người theo bộ lọc; giá trị lọc không hợp lệ thì bỏ qua. */
  @Transactional(readOnly = true)
  public List<View> open(Filter f) {
    var now = booking.now();
    int[] hours = TIME_RANGES.getOrDefault(f.time() == null ? "" : f.time(), new int[] {0, 24});
    BigDecimal maxCost = f.maxCost() == null || f.maxCost().signum() < 0 ? null : f.maxCost();
    String q = f.q() == null ? "" : f.q().strip().toLowerCase(Locale.ROOT).replaceAll("[%_\\\\]", "");
    if (q.length() > 60) q = q.substring(0, 60);
    return matches.open(now.toLocalDate(), now.getHour(), f.sport() == null ? "" : f.sport(), f.area() == null ? "" : f.area(), f.date(),
            f.level() == null || !PlayMatch.LEVELS.containsKey(f.level()) ? "" : f.level(), hours[0], hours[1], maxCost,
            q.isEmpty() ? "" : "%" + q + "%", PageRequest.of(0, 50))
        .stream().map(this::view).filter(View::open).toList();
  }

  @Transactional(readOnly = true)
  public List<View> involving(Account a) {
    return matches.involving(a.getId(), PageRequest.of(0, 30)).stream().map(this::view).toList();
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

  /** The host owes this player money back: they paid and left in time, or the match/booking ended early. */
  public boolean refundDue(View v, PlayMatchMember p) {
    if (!p.moneySent() || p.getRefundedAt() != null || p.isForfeited()) return false;
    return Set.of("LEFT", "EXPIRED").contains(p.getStatus()) || Set.of("CLOSED", "BOOKING_CANCELLED").contains(v.state());
  }

  /** Số chủ kèo phải hoàn cho người chơi này. */
  public static BigDecimal owed(PlayMatch m, PlayMatchMember p) {
    return p.getRefundAmount() != null ? p.getRefundAmount() : m.getCostPerPerson();
  }

  /** Số giờ trước giờ chơi mà rời kèo vẫn được hoàn tiền. */
  public static int cutoffHours(PlayMatch m) {
    return m.ownerHosted() ? AppConstants.REFUND_CUTOFF_HOURS : AppConstants.CUSTOMER_CANCEL_HOURS;
  }

  /** True when leaving now still entitles a paying player to a refund. */
  public boolean refundableLeave(View v) {
    var limit = booking.now().plusHours(cutoffHours(v.match()));
    return v.match().ownerHosted() ? !v.start().isBefore(limit) : limit.isBefore(v.start());
  }

  /** Số được hoàn khi rời kèo đúng hạn: kèo của chủ sân hoàn REFUND_PERCENT%, kèo cũ hoàn đủ. */
  public static BigDecimal leaveRefund(PlayMatch m) {
    return m.ownerHosted() ? BookingService.refundFor(m.getCostPerPerson()) : m.getCostPerPerson();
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

  private LocalDateTime payBy(View v) {
    var due = booking.now().plusMinutes(PAY_MINUTES);
    return due.isBefore(v.start()) ? due : v.start();
  }

  /**
   * Người chơi vào kèo: kèo thu trước thì giữ chỗ và phải chuyển phần tiền sân trong {@link #PAY_MINUTES} phút,
   * chủ kèo xác nhận đã nhận tiền mới chính thức vào kèo; kèo không thu trước thì vào ngay.
   */
  @Transactional
  public PlayMatchMember request(Long matchId, Account actor, String message) {
    var a = player(actor);
    expireOverdue();
    var m = lock(matchId);
    if (isHost(m, a)) throw new IllegalArgumentException("Bạn là chủ kèo này.");
    var v = view(m);
    if (!v.open()) throw new IllegalArgumentException("Kèo không còn nhận người: " + v.stateLabel() + ".");
    var p = members.findByMatchIdAndAccountId(m.getId(), a.getId()).orElse(null);
    if (p != null && (p.holdsSeat() || "PENDING".equals(p.getStatus()))) throw new IllegalArgumentException("Bạn đã giữ chỗ hoặc đã ở trong kèo.");
    if (p != null && "REJECTED".equals(p.getStatus())) throw new IllegalArgumentException("Chủ kèo đã từ chối yêu cầu trước của bạn.");
    if (p != null && refundDue(v, p)) throw new IllegalArgumentException("Chủ kèo chưa xác nhận hoàn tiền lần trước; hãy nhắn chủ kèo trước khi vào lại.");
    if (p == null) {
      p = new PlayMatchMember();
      p.setMatch(m);
      p.setAccount(a);
    }
    p.setMessage(text(message, 300, "Lời nhắn"));
    p.setCreatedAt(booking.now());
    p.setDecidedAt(booking.now());
    p.setPaymentReportedAt(null);
    p.setPaidAt(null);
    p.setRefundedAt(null);
    p.setRefundAmount(null);
    p.setForfeited(false);
    m.setAcceptedCount(m.getAcceptedCount() + 1);
    m.setUpdatedAt(booking.now());
    matches.save(m);
    String who = displayName(a);
    if (m.prepay()) {
      p.setStatus("AWAITING_PAYMENT");
      p.setPaymentDueAt(payBy(v));
      members.saveAndFlush(p);
      notify(m.getHost(), m, who + " giữ chỗ kèo " + describe(v) + " và sẽ chuyển " + Vnd.format(m.getCostPerPerson()) + " trong " + PAY_MINUTES + " phút. Kiểm tra tài khoản rồi xác nhận.");
    } else {
      p.setStatus("ACCEPTED");
      p.setPaymentDueAt(null);
      members.saveAndFlush(p);
      notify(m.getHost(), m, who + " đã vào kèo " + describe(v) + ".");
    }
    return p;
  }

  /** Kèo cũ do khách mở: chủ kèo duyệt yêu cầu còn chờ từ trước. */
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
      p.setStatus("AWAITING_PAYMENT");
      p.setPaymentDueAt(payBy(v));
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
      p.setStatus("AWAITING_PAYMENT");
      p.setPaymentReportedAt(null);
      p.setPaymentDueAt(payBy(v));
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
    notify(p.getAccount(), m, "Chủ kèo báo đã hoàn " + Vnd.format(owed(m, p)) + " cho bạn (kèo " + describe(v) + ").");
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
      p.setRefundAmount(refund ? leaveRefund(m) : null);
      members.save(p);
      notify(m.getHost(), m, refund
          ? who + " đã rời kèo " + describe(v) + " trước giờ chơi từ " + cutoffHours(m) + " tiếng trở lên. Bạn cần hoàn " + Vnd.format(owed(m, p)) + " rồi bấm Đã hoàn tiền."
          : who + " đã rời kèo " + describe(v) + " sát giờ chơi nên không được hoàn tiền.");
      return;
    }
    members.save(p);
    if (seat) notify(m.getHost(), m, who + " đã rời kèo " + describe(v) + ".");
  }

  /** Chủ kèo đóng kèo: người đã chuyển tiền được hoàn toàn bộ; kèo của chủ sân trả lại các giờ đang giữ. */
  @Transactional
  public void close(Long matchId, Account actor) {
    var m = lock(matchId);
    if (!isHost(m, actor)) throw new AccessDeniedException("Chỉ chủ kèo được đóng kèo.");
    if ("CLOSED".equals(m.getStatus())) return;
    m.setStatus("CLOSED");
    m.setUpdatedAt(booking.now());
    matches.save(m);
    if (m.ownerHosted()) booking.releaseMatch(m);
    var v = view(m);
    for (var p : members(m))
      if (p.holdsSeat() || "PENDING".equals(p.getStatus())) {
        if (p.moneySent()) {
          p.setRefundAmount(m.getCostPerPerson());
          members.save(p);
        }
        notify(p.getAccount(), m, "Chủ kèo đã đóng kèo " + describe(v) + "."
            + (p.moneySent() ? " Chủ kèo sẽ hoàn " + Vnd.format(m.getCostPerPerson()) + " cho bạn." : ""));
      }
  }

  /** Public summary for the chat assistant: court, time, level, seats and cost only; no player names or contacts. */
  @Transactional(readOnly = true)
  public CourtAssistantService.Reply suggest(String sport, String area, LocalDate date) {
    var found = open(sport, area, date, "");
    String scope = (sport == null || sport.isEmpty() ? "mọi môn" : sport) + (area == null || area.isEmpty() ? "" : " ở " + area) + (date == null ? "" : " ngày " + date.format(DAY));
    if (found.isEmpty())
      return new CourtAssistantService.Reply("Hiện chưa có kèo giao lưu đang mở cho " + scope + ". Kèo do chủ sân mở; khi có kèo mới Sân Nhà sẽ gửi thông báo gợi ý cho bạn.",
          List.of(new CourtAssistantService.Link("Xem tất cả kèo", "/matches")));
    var text = new StringBuilder("Kèo giao lưu đang mở cho " + scope + " (tối đa 5, sớm nhất trước):");
    var links = new ArrayList<CourtAssistantService.Link>();
    for (var v : found.stream().limit(5).toList()) {
      text.append("\n- ").append(v.title()).append(" (").append(v.court().getSport()).append(", ").append(v.court().getArea())
          .append("): ").append(LocalDate.parse(v.date()).format(DAY)).append(" lúc ").append(v.time()).append(", trình độ ").append(v.match().levelLabel())
          .append(", còn ").append(v.match().remaining()).append(" chỗ, ").append(Vnd.format(v.match().getCostPerPerson())).append("/người")
          .append(v.match().prepay() ? " (chuyển trước cho chủ kèo để giữ chỗ)" : "");
      if (links.size() < 3) links.add(new CourtAssistantService.Link("Kèo " + v.court().getName() + " " + v.time(), "/matches/" + v.match().getId()));
    }
    if (found.size() > 5) text.append("\nCòn ").append(found.size() - 5).append(" kèo khác trong mục Kèo giao lưu.");
    text.append("\nBấm vào kèo để giữ chỗ và chuyển phần tiền sân chia đều cho chủ kèo; chủ kèo xác nhận đã nhận tiền là bạn vào kèo. Sân Nhà không giữ tiền này.");
    return new CourtAssistantService.Reply(text.toString(), links);
  }

  private Line line(PlayMatchMessage x, Account viewer) {
    return new Line(x.getId(), displayName(x.getSender()), x.getSender().getId().equals(viewer.getId()), x.getContent(),
        x.getSentAt().atZone(AppConstants.ZONE).toInstant().toString());
  }

  @Transactional(readOnly = true)
  public List<Line> chat(Long matchId, Account viewer, long after) {
    var m = get(matchId);
    if (!canChat(m, viewer)) throw new AccessDeniedException("Chỉ chủ kèo và người đã giữ chỗ mới xem nhóm chat.");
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
    if (!canChat(m, actor)) throw new AccessDeniedException("Chỉ chủ kèo và người đã giữ chỗ mới nhắn trong nhóm.");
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
