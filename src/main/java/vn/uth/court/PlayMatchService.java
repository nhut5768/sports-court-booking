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
  /** Số người đi cùng tối đa của một người chơi. */
  public static final int MAX_GUESTS = 5;
  /** Phí chụp hình / quay video highlight (thuê máy và người quay chụp trong giờ chơi), một lần cho cả nhóm của người chơi. */
  public static final BigDecimal MEDIA_FEE = BigDecimal.valueOf(200_000);
  /** Số giờ sau buổi chơi chủ sân phải gửi link video/ảnh; quá hạn người chơi được yêu cầu hoàn phí dịch vụ. */
  public static final int MEDIA_DELIVERY_HOURS = 48;
  /** Kèo nhóm: thêm bấy nhiêu phút sau hạn chuyển tiền của một người để trưởng nhóm chuyển thay, rồi mới hủy giữ sân. */
  public static final int GROUP_GRACE_MINUTES = 15;
  /** Kèo đấu đội: luôn 2 chỗ, mỗi chỗ một đội; số người mỗi đội từ 1 đến MAX_SLOTS. */
  public static final int TEAM_SLOTS = 2;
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
      case "CLOSED" -> m.isPrivateGroup() ? "Đã hủy đặt sân" : "Chủ kèo đã đóng kèo";
      case "BOOKING_CANCELLED" -> "Đơn sân không còn hiệu lực";
      case "ENDED" -> "Đã tới giờ chơi";
      case "FULL" -> m.isTeamMatch() ? "Đã đủ " + TEAM_SLOTS + " đội" : "Đã đủ người";
      default -> m.isTeamMatch() ? "Còn " + m.remaining() + " chỗ đội" : "Còn " + m.remaining() + " chỗ";
    };
    if (m.isPrivateGroup() && Set.of("OPEN", "FULL").contains(state)) {
      // Kèo nhóm không nhận người ngoài: trạng thái là tiến độ chuyển tiền của các thành viên.
      long paid = members.countByMatchIdAndStatus(m.getId(), "ACCEPTED");
      state = "GROUP";
      label = paid >= m.getSlotsNeeded() ? "Đã chốt sân cho nhóm" : "Nhóm đang chuyển tiền: " + paid + "/" + m.getSlotsNeeded() + " người";
    }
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
    return createForOwner(actor, courtId, date, startHour, endHour, level, players, note, false);
  }

  /** Như trên; {@code media} = sân nhận đặt chụp hình / quay video highlight ({@link #MEDIA_FEE}) cho kèo này. */
  @Transactional
  public PlayMatch createForOwner(Account actor, Long courtId, LocalDate date, int startHour, int endHour, String level, int players, String note,
      boolean media) {
    return createForOwner(actor, courtId, date, startHour, endHour, level, players, note, media, false);
  }

  /**
   * Như trên; {@code teams} = kèo đấu đội: {@code players} là số người mỗi đội, kèo có {@link #TEAM_SLOTS} chỗ (mỗi chỗ một đội)
   * và tiền sân chia đôi, đội trưởng mỗi đội chuyển phần của đội.
   */
  @Transactional
  public PlayMatch createForOwner(Account actor, Long courtId, LocalDate date, int startHour, int endHour, String level, int players, String note,
      boolean media, boolean teams) {
    var owner = actor == null ? null : accounts.findById(actor.getId()).orElse(null);
    if (owner == null || !owner.isOwner() || owner.isLocked() || !owner.canManageCourts())
      throw new AccessDeniedException("Chỉ chủ sân đang hoạt động được mở kèo giao lưu.");
    var court = booking.requireCourt(courtId);
    booking.requireOwner(court, owner);
    if (!owner.hasBankAccount())
      throw new IllegalArgumentException("Cập nhật tài khoản nhận tiền trong Cài đặt trước khi mở kèo: người chơi chuyển phần tiền sân vào tài khoản này.");
    if (!PlayMatch.LEVELS.containsKey(level)) throw new IllegalArgumentException("Trình độ chưa hợp lệ.");
    if (teams && (players < 1 || players > MAX_SLOTS)) throw new IllegalArgumentException("Số người mỗi đội từ 1 đến " + MAX_SLOTS + ".");
    if (!teams && (players < MIN_PLAYERS || players > MAX_SLOTS)) throw new IllegalArgumentException("Số người chơi từ " + MIN_PLAYERS + " đến " + MAX_SLOTS + ".");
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
    int slots = teams ? TEAM_SLOTS : players;
    m.setSlotsNeeded(slots);
    m.setCostPerPerson(share(total, slots));
    m.setTeamMatch(teams);
    m.setTeamSize(teams ? players : null);
    m.setNote(text(note, 500, "Ghi chú"));
    m.setMediaFee(media ? MEDIA_FEE : null);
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

  // ---------- kèo riêng của nhóm ghép đội: đặt sân chia tiền ----------

  /** Một chỗ trong kèo nhóm, kèm thông tin chuyển khoản khi người xem là trưởng nhóm (để chuyển thay). */
  public record GroupSeat(PlayMatchMember member, Payment payment) {
    public String name() { return member.displayName(); }
    public boolean paid() { return "ACCEPTED".equals(member.getStatus()); }
  }

  /**
   * Nhóm ghép đội đặt sân chia tiền: giữ các giờ [startHour, endHour) trên sân như kèo của chủ sân, chia đều tiền sân cho
   * mọi thành viên; mỗi người có {@link #PAY_MINUTES} phút chuyển phần mình vào tài khoản chủ sân, quá hạn thì trưởng nhóm
   * có thêm {@link #GROUP_GRACE_MINUTES} phút để chuyển thay, không thì việc giữ sân bị hủy và ai đã chuyển được hoàn đủ.
   */
  @Transactional
  public PlayMatch createForTeam(Account organizer, long teamRequestId, List<Account> group, Long courtId, LocalDate date, int startHour, int endHour) {
    if (group.size() < 2) throw new IllegalArgumentException("Nhóm cần ít nhất 2 người đã đồng ý ghép mới đặt sân chia tiền được.");
    if (group.stream().noneMatch(a -> a.getId().equals(organizer.getId()))) throw new AccessDeniedException("Chỉ thành viên nhóm được đặt sân cho nhóm.");
    var court = booking.requireCourt(courtId);
    if (court.isDeleted() || !court.getActive()) throw new IllegalArgumentException("Sân này đang tạm ngừng nhận đặt.");
    var owner = court.getOwner();
    if (owner == null || owner.isLocked() || !owner.canManageCourts() || !owner.hasBankAccount())
      throw new IllegalArgumentException("Sân này chưa nhận chia tiền qua Sân Nhà. Chọn sân khác, hoặc một người đặt sân như bình thường.");
    if (startHour < 0 || endHour > 24 || endHour <= startHour || endHour - startHour > MAX_HOURS)
      throw new IllegalArgumentException("Chọn khung giờ liền nhau từ 1 đến " + MAX_HOURS + " tiếng.");
    booking.checkDate(date);
    BigDecimal total = BigDecimal.ZERO;
    for (int h = startHour; h < endHour; h++) total = total.add(booking.priceFor(court, h));
    var now = booking.now();
    var m = new PlayMatch();
    m.setHost(owner);
    m.setCourt(court);
    m.setPlayDate(date);
    m.setStartHour(startHour);
    m.setEndHour(endHour);
    m.setTotalAmount(total);
    m.setLevel("ANY");
    m.setSlotsNeeded(group.size());
    m.setAcceptedCount(group.size());
    m.setCostPerPerson(share(total, group.size()));
    m.setNote("Nhóm ghép đội đặt sân chia tiền (" + group.size() + " người).");
    m.setBankCode(owner.getBankCode());
    m.setBankAccountNo(owner.getBankAccountNo());
    m.setBankAccountName(owner.getBankAccountName());
    m.setPrivateGroup(true);
    m.setTeamRequestId(teamRequestId);
    m.setStatus("OPEN");
    m.setCreatedAt(now);
    m.setUpdatedAt(now);
    matches.saveAndFlush(m);
    booking.holdForMatch(m, owner);
    var v = view(m);
    var due = payBy(v);
    for (Account a : group) {
      var p = new PlayMatchMember();
      p.setMatch(m);
      p.setAccount(a);
      p.setOrganizer(a.getId().equals(organizer.getId()));
      p.setStatus("AWAITING_PAYMENT");
      p.setCreatedAt(now);
      p.setDecidedAt(now);
      p.setPaymentDueAt(due);
      members.save(p);
      notify(a, m, (p.isOrganizer() ? "Bạn đã giữ " : displayName(organizer) + " đã giữ ") + describe(v) + " cho nhóm, " + Vnd.format(total) + " chia "
          + group.size() + " người. Chuyển " + Vnd.format(m.getCostPerPerson()) + " cho chủ sân trước " + due.format(WHEN) + " để chốt sân.");
    }
    members.flush();
    notify(owner, m, "Nhóm ghép đội " + group.size() + " người giữ " + describe(v) + ", mỗi người chuyển " + Vnd.format(m.getCostPerPerson())
        + " vào tài khoản của bạn. Xác nhận khi người chơi báo chuyển (hoặc bật SePay để tự xác nhận).");
    return m;
  }

  /** Kèo nhóm đang hiệu lực (chưa hủy, chưa qua giờ chơi) của một tin ghép đội. */
  @Transactional(readOnly = true)
  public Optional<PlayMatch> activeForTeam(long teamRequestId) {
    return matches.findByTeamRequestIdOrderByIdDesc(teamRequestId).stream()
        .filter(m -> !"CLOSED".equals(m.getStatus()) && startOf(m).isAfter(booking.now())).findFirst();
  }

  /** Kèo nhóm gần nhất của tin (kể cả đã hủy hoặc đã chơi), để hiện trên trang tin. */
  @Transactional(readOnly = true)
  public Optional<View> latestForTeam(long teamRequestId) {
    return matches.findByTeamRequestIdOrderByIdDesc(teamRequestId).stream().findFirst().map(this::view);
  }

  /** Mọi người trong nhóm đã chuyển đủ: báo cả nhóm và chủ sân rằng sân đã chốt. */
  private void groupPaid(PlayMatch m) {
    if (m.isTeamMatch()) { teamsReady(m); return; }
    if (!m.isPrivateGroup()) return;
    var all = members(m);
    if (all.isEmpty() || !all.stream().allMatch(x -> "ACCEPTED".equals(x.getStatus()))) return;
    var v = view(m);
    for (var x : all) notify(x.getAccount(), m, "Cả nhóm đã chuyển đủ tiền. Sân " + describe(v) + " đã chốt cho nhóm, hẹn gặp ở sân!");
    notify(m.getHost(), m, "Nhóm ghép đội đã chuyển đủ " + Vnd.format(m.getCostPerPerson().multiply(BigDecimal.valueOf(all.size())))
        + " cho " + describe(v) + ". Sân đã chốt cho nhóm.");
  }

  /** Kèo đấu đội: cả hai đội đã chuyển phần của đội thì báo hai đội trưởng và chủ sân là kèo đã chốt. */
  private void teamsReady(PlayMatch m) {
    var teams = members(m).stream().filter(x -> "ACCEPTED".equals(x.getStatus())).toList();
    if (teams.size() < TEAM_SLOTS) return;
    var v = view(m);
    String vs = teams.get(0).teamLabel() + " gặp " + teams.get(1).teamLabel();
    for (var x : teams) notify(x.getAccount(), m, "Kèo đấu đội " + describe(v) + " đã đủ " + TEAM_SLOTS + " đội: " + vs + ". Hẹn gặp ở sân!");
    notify(m.getHost(), m, "Kèo đấu đội " + describe(v) + " đã đủ " + TEAM_SLOTS + " đội và đã nhận đủ tiền: " + vs + ".");
  }

  /** Chỗ của từng thành viên kèo nhóm; trưởng nhóm thấy mã chuyển khoản của người chưa chuyển để chuyển thay. */
  @Transactional(readOnly = true)
  public List<GroupSeat> groupSeats(PlayMatch m, Account viewer) {
    if (!m.isPrivateGroup()) return List.of();
    boolean organizer = membership(m, viewer).map(PlayMatchMember::isOrganizer).orElse(false);
    return members(m).stream().filter(PlayMatchMember::holdsSeat)
        .map(p -> new GroupSeat(p, organizer && !p.getAccount().getId().equals(viewer.getId()) ? payment(m, p) : null)).toList();
  }

  /** Trưởng nhóm báo đã chuyển thay phần của một thành viên (chủ sân vẫn xác nhận, hoặc SePay tự xác nhận). */
  @Transactional
  public void reportPaymentFor(Long matchId, Long memberId, Account actor) {
    expireOverdue();
    var m = lock(matchId);
    if (!m.isPrivateGroup() || !membership(m, actor).map(PlayMatchMember::isOrganizer).orElse(false))
      throw new AccessDeniedException("Chỉ trưởng nhóm được chuyển thay.");
    var p = member(m, memberId);
    if (!"AWAITING_PAYMENT".equals(p.getStatus())) throw new IllegalArgumentException("Người này không còn khoản cần chuyển.");
    p.setStatus("PAYMENT_SENT");
    p.setPaymentReportedAt(booking.now());
    members.save(p);
    var v = view(m);
    notifyToConfirm(m, displayName(actor) + " báo đã chuyển thay " + Vnd.format(due(m, p)) + " phần của " + displayName(p.getAccount())
        + " cho " + describe(v) + ". Kiểm tra tài khoản rồi xác nhận.");
    notify(p.getAccount(), m, displayName(actor) + " đã chuyển thay phần tiền sân của bạn cho " + describe(v) + ".");
  }

  /**
   * Trưởng nhóm hủy đặt sân. Chưa chốt (còn người chưa chuyển): ai đã chuyển được hoàn đủ. Đã chốt: hủy trước giờ chơi từ
   * {@link AppConstants#REFUND_CUTOFF_HOURS} tiếng thì mỗi người được hoàn {@link AppConstants#REFUND_PERCENT}%, muộn hơn thì không hoàn.
   */
  @Transactional
  public void cancelGroup(Long matchId, Account actor) {
    var m = lock(matchId);
    if (!m.isPrivateGroup() || !membership(m, actor).map(PlayMatchMember::isOrganizer).orElse(false))
      throw new AccessDeniedException("Chỉ trưởng nhóm được hủy đặt sân cho nhóm.");
    if ("CLOSED".equals(m.getStatus())) throw new IllegalArgumentException("Đặt sân này đã hủy.");
    var v = view(m);
    if (!v.start().isAfter(booking.now())) throw new IllegalArgumentException("Đã tới giờ chơi, không hủy được nữa.");
    boolean settled = members(m).stream().filter(PlayMatchMember::holdsSeat).allMatch(x -> "ACCEPTED".equals(x.getStatus()));
    boolean early = !v.start().isBefore(booking.now().plusHours(AppConstants.REFUND_CUTOFF_HOURS));
    closeGroup(m, settled ? (early ? "PARTIAL" : "NONE") : "FULL",
        displayName(actor) + " đã hủy đặt sân " + describe(v) + " của nhóm.");
  }

  /**
   * Đóng kèo nhóm, trả lại giờ sân và lập khoản hoàn cho người đã chuyển: FULL hoàn đủ, PARTIAL hoàn
   * {@link AppConstants#REFUND_PERCENT}%, NONE không hoàn (mất tiền).
   */
  private void closeGroup(PlayMatch m, String refund, String why) {
    m.setStatus("CLOSED");
    m.setUpdatedAt(booking.now());
    matches.save(m);
    booking.releaseMatch(m);
    var v = view(m);
    for (var p : members(m)) {
      if (!p.holdsSeat()) continue;
      String extra = "";
      if (p.moneySent()) {
        if ("NONE".equals(refund)) {
          p.setForfeited(true);
          extra = " Hủy sát giờ chơi nên số tiền đã chuyển không được hoàn.";
        } else {
          p.setRefundAmount("PARTIAL".equals(refund) ? BookingService.refundFor(due(m, p)) : due(m, p));
          p.setRefundStatus(Booking.REFUND_WAITING_ACCOUNT);
          p.setRefundRequestedAt(booking.now());
          extra = " Bạn được hoàn " + Vnd.format(p.getRefundAmount()) + ": mở trang đặt sân và nhập tài khoản nhận hoàn tiền, chủ sân chuyển trong vòng "
              + AppConstants.REFUND_DEADLINE_HOURS + " giờ.";
        }
        members.save(p);
      }
      notify(p.getAccount(), m, why + extra);
    }
    notify(m.getHost(), m, why + " Các giờ sân đã được mở lại." + ("NONE".equals(refund) ? "" : " Hoàn tiền cho người đã chuyển khi họ nhập tài khoản."));
  }

  /** Kèo nhóm chỉ thành viên và chủ sân xem được; kèo thường ai cũng xem được. */
  @Transactional(readOnly = true)
  public boolean canView(PlayMatch m, Account a) {
    return !m.isPrivateGroup() || isHost(m, a) || membership(m, a).isPresent();
  }

  /** Gợi ý kèo mới cho mọi khách: một thông báo dẫn tới trang kèo. */
  private void announce(PlayMatch m) {
    var v = view(m);
    String message = m.isTeamMatch()
        ? "Kèo đấu đội mới: " + v.court().getSport() + " tại " + v.title() + ", " + m.getPlayDate().format(DAY) + " " + v.time()
          + ", trình độ " + m.levelLabel().toLowerCase(Locale.ROOT) + ", tìm " + TEAM_SLOTS + " đội " + m.getTeamSize() + " người, " + Vnd.format(m.getCostPerPerson()) + "/đội"
        : "Kèo giao lưu mới: " + v.court().getSport() + " tại " + v.title() + ", " + m.getPlayDate().format(DAY) + " " + v.time()
        + ", trình độ " + m.levelLabel().toLowerCase(Locale.ROOT) + ", cần " + m.getSlotsNeeded() + " người, " + Vnd.format(m.getCostPerPerson()) + "/người"
        + (m.offersMedia() ? ", có quay/chụp highlight" : "") + ". Vào xem và tham gia!";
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
      if (m.isPrivateGroup()) {
        if (!"CLOSED".equals(m.getStatus()) && groupOverdue(m, p)) released++;
        continue;
      }
      release(m, p);
      p.setStatus("EXPIRED");
      p.setDecidedAt(booking.now());
      members.save(p);
      String where = describe(view(m));
      notify(p.getAccount(), m, "Quá " + PAY_MINUTES + " phút chưa báo chuyển tiền nên chỗ của bạn trong kèo " + where + " đã được trả lại.");
      notify(m.getHost(), m, displayName(p.getAccount()) + " không chuyển tiền đúng hạn; kèo " + where + " có lại " + p.seats() + " chỗ trống.");
      released++;
    }
    return released;
  }

  /**
   * Kèo nhóm: một người quá hạn chuyển tiền. Lần đầu báo trưởng nhóm còn {@link #GROUP_GRACE_MINUTES} phút để chuyển thay;
   * hết thời gian đó (hoặc đã tới giờ chơi) thì hủy giữ sân và hoàn đủ cho ai đã chuyển. Trả về true khi đã hủy.
   */
  private boolean groupOverdue(PlayMatch m, PlayMatchMember p) {
    var now = booking.now();
    var v = view(m);
    var cutoff = p.getPaymentDueAt().plusMinutes(GROUP_GRACE_MINUTES);
    if (now.isAfter(cutoff) || !v.start().isAfter(now)) {
      closeGroup(m, "FULL", "Quá hạn mà " + displayName(p.getAccount()) + " chưa chuyển phần tiền sân nên việc giữ " + describe(v) + " cho nhóm đã bị hủy.");
      return true;
    }
    if (p.getGraceNotifiedAt() == null) {
      p.setGraceNotifiedAt(now);
      members.save(p);
      members(m).stream().filter(PlayMatchMember::isOrganizer).findFirst().ifPresent(o -> notify(o.getAccount(), m,
          (o.getId().equals(p.getId()) ? "Bạn" : displayName(p.getAccount())) + " chưa chuyển " + Vnd.format(due(m, p)) + " cho " + describe(v) + ". Bạn còn " + GROUP_GRACE_MINUTES
              + " phút (tới " + cutoff.format(WHEN) + ") để chuyển thay, mã QR có trên trang đặt sân; quá hạn việc giữ sân bị hủy."));
    }
    return false;
  }

  private void release(PlayMatch m, PlayMatchMember p) {
    m.setAcceptedCount(Math.max(0, m.getAcceptedCount() - p.seats()));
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
        .filter(m -> !m.isPrivateGroup() && canChat(m, a)).map(this::view).filter(v -> !"ENDED".equals(v.state()))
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

  /**
   * Trạng thái hoàn tiền của người chơi, như đơn đặt sân (hằng số REFUND_* của {@link Booking}).
   * Khoản chủ kèo còn nợ từ trước khi có luồng này (kèo cũ) được coi là đang chờ người chơi nhập tài khoản.
   */
  public String refundState(View v, PlayMatchMember p) {
    if (p.getRefundStatus() != null) return p.getRefundStatus();
    if (!p.moneySent() || p.getRefundedAt() != null || p.isForfeited()) return null;
    boolean owed = Set.of("LEFT", "EXPIRED").contains(p.getStatus()) || (p.holdsSeat() && Set.of("CLOSED", "BOOKING_CANCELLED").contains(v.state()));
    return owed ? Booking.REFUND_WAITING_ACCOUNT : null;
  }

  /** Khoản hoàn tiền còn mở: chờ người chơi nhập tài khoản hoặc chờ chủ kèo chuyển. */
  public boolean refundDue(View v, PlayMatchMember p) {
    String s = refundState(v, p);
    return Booking.REFUND_WAITING_ACCOUNT.equals(s) || Booking.REFUND_REQUESTED.equals(s);
  }

  public String refundLabel(View v, PlayMatchMember p) {
    return PlayMatchMember.refundStatusLabel(refundState(v, p), p.refundOverdue(booking.now()));
  }

  /** Mã QR để chủ kèo chuyển đúng số tiền hoàn vào tài khoản người chơi đã nhập. */
  public static String refundQr(PlayMatch m, PlayMatchMember p) {
    if (!Booking.REFUND_REQUESTED.equals(p.getRefundStatus()) || p.getRefundAccountNo() == null) return null;
    return VietQr.url(p.getRefundBankCode(), p.getRefundAccountNo(), p.getRefundAccountName(), owed(m, p), "HOAN KEO " + m.getId() + " " + p.getId());
  }

  /** Khoản hoàn tiền kèo đang mở của chủ kèo, hạn gần nhất trước. */
  @Transactional(readOnly = true)
  public List<PlayMatchMember> openRefundsForHost(Account host) {
    return members.openRefundsForHost(host.getId(), List.of(Booking.REFUND_WAITING_ACCOUNT, Booking.REFUND_REQUESTED));
  }

  /** Một khoản người chơi báo đã chuyển, chủ kèo xác nhận ngay trên trang kèo của mình. */
  public record PaymentTask(PlayMatchMember member, View view, BigDecimal amount, String note) {
    public String who() { return member.partyLabel(); }
  }

  /** Mọi khoản đang chờ chủ kèo xác nhận, trên mọi kèo của họ, báo sớm nhất trước. */
  @Transactional(readOnly = true)
  public List<PaymentTask> paymentsToConfirm(Account host) {
    Map<Long, View> views = new HashMap<>();
    return members.paymentsSentForHost(host.getId()).stream()
        .map(p -> {
          var pay = payment(p.getMatch(), p);
          return new PaymentTask(p, views.computeIfAbsent(p.getMatch().getId(), k -> view(p.getMatch())), due(p.getMatch(), p),
              pay == null ? null : pay.note());
        })
        .toList();
  }

  @Transactional(readOnly = true)
  public List<PlayMatchMember> settledRefundsForHost(Account host) {
    return members.settledRefundsForHost(host.getId(), List.of(Booking.REFUND_DONE, Booking.REFUND_NOT_RECEIVED), PageRequest.of(0, 30));
  }

  private static final java.time.format.DateTimeFormatter WHEN = java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy");

  /** Số chủ kèo phải hoàn cho người chơi này. */
  public static BigDecimal owed(PlayMatch m, PlayMatchMember p) {
    return p.getRefundAmount() != null ? p.getRefundAmount() : due(m, p);
  }

  /**
   * Số người chơi phải trả: mỗi chỗ (bản thân và người đi cùng) một phần tiền sân, cộng phí chụp hình / quay highlight
   * nếu người chơi đã đặt. Thanh toán, tự xác nhận tiền và hoàn tiền đều tính từ số này.
   */
  public static BigDecimal due(PlayMatch m, PlayMatchMember p) {
    return m.getCostPerPerson().multiply(BigDecimal.valueOf(p.seats())).add(mediaCharge(m, p));
  }

  /** Phí chụp hình / quay highlight người chơi này phải trả (0 nếu không đặt). */
  public static BigDecimal mediaCharge(PlayMatch m, PlayMatchMember p) {
    return p.isMediaService() && m.offersMedia() ? m.getMediaFee() : BigDecimal.ZERO;
  }

  /** Giờ kết thúc buổi chơi của kèo (endHour có thể là 24). */
  public static LocalDateTime endOf(PlayMatch m) { return m.getPlayDate().atStartOfDay().plusHours(m.getEndHour()); }

  /** Hạn chủ sân gửi link video/ảnh highlight: {@link #MEDIA_DELIVERY_HOURS} giờ sau khi buổi chơi kết thúc. */
  public static LocalDateTime mediaDeadline(PlayMatch m) { return endOf(m).plusHours(MEDIA_DELIVERY_HOURS); }

  /**
   * Trạng thái giao video/ảnh của người chơi đã đặt dịch vụ, null nếu không áp dụng:
   * PENDING (chờ chủ sân gửi), DELIVERED (đã gửi link), OVERDUE (quá hạn chưa gửi), CLAIMED (đã yêu cầu hoàn phí).
   */
  public String mediaState(PlayMatch m, PlayMatchMember p) {
    // Kèo bị đóng thì người chơi được hoàn toàn bộ (gồm phí dịch vụ) qua luồng đóng kèo, không còn chuyện giao video.
    if (p == null || !p.isMediaService() || !m.offersMedia() || !"ACCEPTED".equals(p.getStatus()) || "CLOSED".equals(m.getStatus())) return null;
    if (p.mediaDelivered()) return "DELIVERED";
    if (p.getRefundStatus() != null) return "CLAIMED";
    return booking.now().isAfter(mediaDeadline(m)) ? "OVERDUE" : "PENDING";
  }

  /** Nhãn video/ảnh highlight của người xem trên danh sách Kèo của bạn: state như mediaState, link khi đã gửi. */
  public record MediaBadge(String state, String link) {
    public boolean delivered() { return "DELIVERED".equals(state); }
    public boolean overdue() { return "OVERDUE".equals(state); }
  }

  /** Theo từng kèo người xem có đặt quay/chụp: đã có video (kèm link), đang chờ, hay quá hạn. Đã yêu cầu hoàn phí thì không gắn nhãn. */
  @Transactional(readOnly = true)
  public Map<Long, MediaBadge> mediaBadges(List<View> views, Account viewer) {
    Map<Long, MediaBadge> out = new HashMap<>();
    if (viewer == null) return out;
    for (var v : views) {
      var m = v.match();
      if (!m.offersMedia()) continue;
      membership(m, viewer).ifPresent(p -> {
        String s = mediaState(m, p);
        if (s != null && !"CLAIMED".equals(s)) out.put(m.getId(), new MediaBadge(s, p.getMediaLink()));
      });
    }
    return out;
  }

  /** Số người chơi còn chờ video/ảnh của từng kèo đã bắt đầu (chưa gửi, chưa yêu cầu hoàn phí), cho bảng kèo của chủ sân. */
  @Transactional(readOnly = true)
  public Map<Long, Long> mediaToSend(List<View> views) {
    Map<Long, Long> out = new HashMap<>();
    for (var v : views) {
      var m = v.match();
      if (!m.offersMedia() || booking.now().isBefore(startOf(m))) continue;
      long n = members(m).stream().map(p -> mediaState(m, p)).filter(s -> "PENDING".equals(s) || "OVERDUE".equals(s)).count();
      if (n > 0) out.put(m.getId(), n);
    }
    return out;
  }

  /** Link http(s) hợp lệ, có tên miền; chặn javascript:, data:... */
  static String mediaLink(String raw) {
    String v = raw == null ? "" : raw.strip();
    if (v.isEmpty()) throw new IllegalArgumentException("Dán link video/ảnh highlight (Google Drive, YouTube, Google Photos...).");
    if (v.length() > 500) throw new IllegalArgumentException("Link tối đa 500 ký tự.");
    java.net.URI u;
    try {
      u = new java.net.URI(v);
    } catch (java.net.URISyntaxException e) {
      throw new IllegalArgumentException("Link chưa hợp lệ. Dán đầy đủ link bắt đầu bằng https://");
    }
    String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
    if (!Set.of("http", "https").contains(scheme) || u.getHost() == null || !u.getHost().contains("."))
      throw new IllegalArgumentException("Link chưa hợp lệ. Dán đầy đủ link bắt đầu bằng https://");
    return v;
  }

  /** Chủ sân gửi (hoặc sửa) link video/ảnh highlight cho người chơi đã đặt dịch vụ; người chơi nhận thông báo. */
  @Transactional
  public void sendMedia(Long matchId, Long memberId, Account actor, String link) {
    var m = lock(matchId);
    if (!isHost(m, actor)) throw new AccessDeniedException("Chỉ chủ sân của kèo được gửi video/ảnh.");
    var p = member(m, memberId);
    if (!p.isMediaService() || !m.offersMedia() || !"ACCEPTED".equals(p.getStatus()))
      throw new IllegalArgumentException("Người chơi này không đặt chụp hình / quay video highlight.");
    if (booking.now().isBefore(startOf(m))) throw new IllegalArgumentException("Buổi chơi chưa bắt đầu; gửi link sau khi quay chụp xong.");
    if (!p.mediaDelivered() && p.getRefundStatus() != null)
      throw new IllegalArgumentException("Người chơi đã yêu cầu hoàn phí quay/chụp vì quá hạn nhận video.");
    String url = mediaLink(link);
    boolean update = p.mediaDelivered();
    p.setMediaLink(url);
    p.setMediaSentAt(booking.now());
    members.save(p);
    notify(p.getAccount(), m, (update ? "Chủ sân đã cập nhật link" : "Video/ảnh highlight") + " kèo " + describe(view(m))
        + (update ? " video/ảnh highlight." : " đã sẵn sàng.") + " Mở trang kèo để xem.");
  }

  /**
   * Quá {@link #MEDIA_DELIVERY_HOURS} giờ sau buổi chơi mà chủ sân chưa gửi video/ảnh: người chơi yêu cầu hoàn phí dịch vụ
   * qua luồng hoàn tiền của kèo (chủ sân hoàn trong {@link AppConstants#REFUND_DEADLINE_HOURS} giờ, SePay tự ghi nhận được).
   */
  @Transactional
  public void claimMediaRefund(Long matchId, Account actor, BookingService.RefundAccount to) {
    var m = lock(matchId);
    var p = membership(m, actor).orElseThrow(() -> new IllegalArgumentException("Bạn không ở trong kèo này."));
    String state = mediaState(m, p);
    if (state == null) throw new IllegalArgumentException("Bạn không đặt chụp hình / quay video highlight trong kèo này.");
    if ("DELIVERED".equals(state)) throw new IllegalArgumentException("Chủ sân đã gửi video/ảnh cho bạn.");
    if ("CLAIMED".equals(state)) throw new IllegalArgumentException("Bạn đã yêu cầu hoàn phí quay/chụp.");
    if ("PENDING".equals(state))
      throw new IllegalArgumentException("Chủ sân có hạn tới " + mediaDeadline(m).format(WHEN) + " để gửi video/ảnh; sau hạn này mới yêu cầu hoàn phí được.");
    if (p.getPaidAt() == null) throw new IllegalArgumentException("Chủ sân chưa xác nhận nhận tiền của bạn nên chưa có khoản để hoàn.");
    if (to == null) throw new IllegalArgumentException("Nhập tài khoản ngân hàng nhận hoàn tiền.");
    var at = booking.now();
    p.setRefundAmount(mediaCharge(m, p));
    p.setRefundAccount(to.bankCode(), to.accountNo(), to.accountName());
    p.setRefundStatus(Booking.REFUND_REQUESTED);
    p.setRefundRequestedAt(at);
    p.setRefundDueAt(at.plusHours(AppConstants.REFUND_DEADLINE_HOURS));
    members.save(p);
    notify(m.getHost(), m, displayName(p.getAccount()) + " chưa nhận được video/ảnh highlight kèo " + describe(view(m)) + " sau "
        + MEDIA_DELIVERY_HOURS + " giờ và yêu cầu hoàn " + Vnd.format(p.getRefundAmount()) + " phí quay/chụp. Hãy hoàn trước " + p.getRefundDueAt().format(WHEN) + ".");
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

  /** Số người chơi này được hoàn khi rời đúng hạn, tính trên toàn bộ phần đã trả cho cả nhóm. */
  public static BigDecimal leaveRefund(PlayMatch m, PlayMatchMember p) {
    return m.ownerHosted() ? BookingService.refundFor(due(m, p)) : due(m, p);
  }

  /** Transfer details for a player whose seat waits for payment, else null. */
  public Payment payment(PlayMatch m, PlayMatchMember p) {
    if (p == null || !m.prepay() || !Set.of("AWAITING_PAYMENT", "PAYMENT_SENT").contains(p.getStatus())) return null;
    String note = "SANNHA KEO " + m.getId() + " " + p.getId();
    return new Payment(AppConstants.BANKS.getOrDefault(m.getBankCode(), m.getBankCode()), m.getBankAccountNo(), m.getBankAccountName(),
        due(m, p), note, VietQr.url(m.getBankCode(), m.getBankAccountNo(), m.getBankAccountName(), due(m, p), note), p.getPaymentDueAt());
  }

  private Account player(Account a) {
    var actual = a == null ? null : accounts.findById(a.getId()).orElse(null);
    if (actual == null || actual.isLocked() || actual.requiresEmailOtp() || !actual.isEmailVerified())
      throw new AccessDeniedException("Tài khoản cần xác thực email và đang hoạt động.");
    if (!"CUSTOMER".equals(actual.getRole())) throw new AccessDeniedException("Chỉ tài khoản khách hàng được tham gia kèo.");
    return actual;
  }

  private void notify(Account to, PlayMatch m, String message) {
    notify(to, m, message, "/matches/" + m.getId());
  }

  /** Báo chủ kèo có khoản cần xác nhận: mở thẳng hộp "Chờ bạn xác nhận tiền" đầu trang kèo. */
  private void notifyToConfirm(PlayMatch m, String message) {
    notify(m.getHost(), m, message, "/matches/" + m.getId() + CONFIRM_ANCHOR);
  }

  /** Neo của hộp xác nhận tiền trên trang kèo. */
  public static final String CONFIRM_ANCHOR = "#xac-nhan-tien";

  private void notify(Account to, PlayMatch m, String message, String link) {
    var n = new Notification();
    n.setAccount(to);
    n.setLink(link);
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
    return request(matchId, actor, message, 0);
  }

  /** Vào kèo kèm {@code guests} người đi cùng: cả nhóm chiếm 1 + guests chỗ và trả từng ấy phần tiền sân. */
  @Transactional
  public PlayMatchMember request(Long matchId, Account actor, String message, int guests) {
    return request(matchId, actor, message, guests, false);
  }

  /** Như trên; {@code media} = đặt thêm chụp hình / quay video highlight, trả thêm phí dịch vụ của kèo. */
  @Transactional
  public PlayMatchMember request(Long matchId, Account actor, String message, int guests, boolean media) {
    return request(matchId, actor, message, guests, media, null, null);
  }

  /** Như trên; kèo đấu đội thì người vào là đội trưởng, khai tên đội (không bắt buộc) và số người của đội. */
  @Transactional
  public PlayMatchMember request(Long matchId, Account actor, String message, int guests, boolean media, String teamName, Integer teamPlayers) {
    var a = player(actor);
    if (guests < 0 || guests > MAX_GUESTS) throw new IllegalArgumentException("Mỗi người được dẫn tối đa " + MAX_GUESTS + " người đi cùng.");
    expireOverdue();
    var m = lock(matchId);
    if (isHost(m, a)) throw new IllegalArgumentException("Bạn là chủ kèo này.");
    if (m.isPrivateGroup()) throw new IllegalArgumentException("Đây là sân đặt riêng của một nhóm ghép đội, không nhận người ngoài.");
    var v = view(m);
    if (!v.open()) throw new IllegalArgumentException("Kèo không còn nhận người: " + v.stateLabel() + ".");
    if (media && !m.offersMedia()) throw new IllegalArgumentException("Kèo này không có dịch vụ chụp hình / quay video highlight.");
    if (m.isTeamMatch()) {
      if (guests > 0) throw new IllegalArgumentException("Kèo đấu đội tính theo đội: đội trưởng nhận một chỗ cho cả đội, không thêm người đi cùng.");
      if (teamPlayers == null || teamPlayers < 1 || teamPlayers > MAX_SLOTS) throw new IllegalArgumentException("Nhập số người của đội bạn (1 đến " + MAX_SLOTS + ").");
    }
    var p = members.findByMatchIdAndAccountId(m.getId(), a.getId()).orElse(null);
    if (p != null && (p.holdsSeat() || "PENDING".equals(p.getStatus()))) throw new IllegalArgumentException("Bạn đã giữ chỗ hoặc đã ở trong kèo.");
    if (p != null && "REJECTED".equals(p.getStatus())) throw new IllegalArgumentException("Chủ kèo đã từ chối yêu cầu trước của bạn.");
    if (p != null && refundDue(v, p)) throw new IllegalArgumentException("Khoản hoàn tiền lần trước của bạn chưa xong; chờ chủ kèo hoàn tiền trước khi vào lại.");
    if (1 + guests > m.remaining())
      throw new IllegalArgumentException("Kèo chỉ còn " + m.remaining() + " chỗ, không đủ cho bạn và " + guests + " người đi cùng.");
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
    p.setRefundStatus(null);
    p.setRefundAccount(null, null, null);
    p.setRefundRequestedAt(null);
    p.setRefundDueAt(null);
    p.setForfeited(false);
    p.setGuests(guests);
    p.setTeamName(m.isTeamMatch() ? text(teamName, 60, "Tên đội") : null);
    p.setTeamPlayers(m.isTeamMatch() ? teamPlayers : null);
    p.setMediaService(media);
    p.setMediaLink(null);
    p.setMediaSentAt(null);
    m.setAcceptedCount(m.getAcceptedCount() + p.seats());
    m.setUpdatedAt(booking.now());
    matches.save(m);
    String who = (m.isTeamMatch() ? p.teamLabel() : displayName(a) + (guests > 0 ? " (cùng " + guests + " người đi cùng)" : ""))
        + (media ? ", có đặt chụp hình / quay highlight," : "");
    if (m.prepay()) {
      p.setStatus("AWAITING_PAYMENT");
      p.setPaymentDueAt(payBy(v));
      members.saveAndFlush(p);
      notify(m.getHost(), m, who + " giữ chỗ kèo " + describe(v) + " và sẽ chuyển " + Vnd.format(due(m, p)) + " trong " + PAY_MINUTES + " phút. Kiểm tra tài khoản rồi xác nhận.");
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
    m.setAcceptedCount(m.getAcceptedCount() + p.seats());
    m.setUpdatedAt(booking.now());
    matches.save(m);
    if (m.prepay()) {
      p.setStatus("AWAITING_PAYMENT");
      p.setPaymentDueAt(payBy(v));
      members.save(p);
      notify(p.getAccount(), m, "Chủ kèo " + describe(v) + " đã nhận bạn. Chuyển " + Vnd.format(due(m, p)) + " trong " + PAY_MINUTES + " phút để giữ chỗ.");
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
    notifyToConfirm(m, displayName(p.getAccount()) + " báo đã chuyển " + Vnd.format(due(m, p)) + " cho kèo " + describe(view(m)) + ". Kiểm tra tài khoản rồi xác nhận.");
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
      groupPaid(m);
    } else {
      p.setStatus("AWAITING_PAYMENT");
      p.setPaymentReportedAt(null);
      p.setPaymentDueAt(payBy(v));
      p.setGraceNotifiedAt(null);
      members.save(p);
      notify(p.getAccount(), m, "Chủ kèo chưa nhận được tiền cho kèo " + describe(v) + ". Kiểm tra lại giao dịch và báo chuyển trong " + PAY_MINUTES + " phút.");
    }
  }

  /** SePay báo tiền về tài khoản chủ kèo với nội dung SANNHA KEO <kèo> <người chơi>: người chơi vào kèo luôn. */
  @Transactional
  public AutoPaymentService.Outcome autoPaid(Long ownerId, Long matchId, Long memberId, BigDecimal amount) {
    var m = matches.lockById(matchId).orElse(null);
    if (m == null || !m.getHost().getId().equals(ownerId))
      return AutoPaymentService.Outcome.ignored(null, "Mã kèo #" + matchId + " không thuộc kèo của bạn.");
    String target = "MATCH:" + m.getId();
    var p = members.findById(memberId).filter(x -> x.getMatch().getId().equals(m.getId())).orElse(null);
    if (p == null) return AutoPaymentService.Outcome.unmatched(target, "Kèo #" + m.getId() + " không có người chơi mã " + memberId + ".");
    var v = view(m);
    String who = displayName(p.getAccount());
    if (!Set.of("AWAITING_PAYMENT", "PAYMENT_SENT").contains(p.getStatus())) {
      String why = "ACCEPTED".equals(p.getStatus())
          ? who + " đã được xác nhận vào kèo trước đó, khoản này có thể là chuyển trùng."
          : who + " không còn giữ chỗ trong kèo khi tiền về. Liên hệ người chơi để hoàn lại " + Vnd.format(amount) + ".";
      notify(m.getHost(), m, "Nhận " + Vnd.format(amount) + " cho kèo " + describe(v) + " nhưng cần bạn kiểm tra: " + why);
      return AutoPaymentService.Outcome.unmatched(target, why);
    }
    BigDecimal due = due(m, p);
    if (amount.compareTo(due) < 0) {
      String why = who + " chuyển thiếu: nhận " + Vnd.format(amount) + ", cần " + Vnd.format(due) + ".";
      notify(m.getHost(), m, "Kèo " + describe(v) + ": " + why + " Kiểm tra với người chơi trước khi xác nhận.");
      return AutoPaymentService.Outcome.unmatched(target, why);
    }
    var at = booking.now();
    if (p.getPaymentReportedAt() == null) p.setPaymentReportedAt(at);
    p.setStatus("ACCEPTED");
    p.setPaidAt(at);
    members.save(p);
    notify(p.getAccount(), m, "Chủ kèo đã nhận " + Vnd.format(due) + " của bạn. Bạn chính thức tham gia kèo " + describe(v) + ".");
    notify(m.getHost(), m, "Đã tự xác nhận nhận " + Vnd.format(amount) + " của " + who + " cho kèo " + describe(v) + ".");
    groupPaid(m);
    return AutoPaymentService.Outcome.matched(target, "Đã xác nhận " + who + " vào kèo #" + m.getId() + ".");
  }

  /** SePay báo chủ kèo chuyển tiền ra với nội dung HOAN KEO <kèo> <người chơi>: ghi nhận đã hoàn. */
  @Transactional
  public AutoPaymentService.Outcome autoRefunded(Long ownerId, Long matchId, Long memberId, BigDecimal amount) {
    var m = matches.lockById(matchId).orElse(null);
    if (m == null || !m.getHost().getId().equals(ownerId))
      return AutoPaymentService.Outcome.ignored(null, "Mã kèo #" + matchId + " không thuộc kèo của bạn.");
    String target = "MATCH:" + m.getId();
    var p = members.findById(memberId).filter(x -> x.getMatch().getId().equals(m.getId())).orElse(null);
    if (p == null) return AutoPaymentService.Outcome.unmatched(target, "Kèo #" + m.getId() + " không có người chơi mã " + memberId + ".");
    if (Booking.REFUND_DONE.equals(p.getRefundStatus()))
      return AutoPaymentService.Outcome.ignored(target, "Khoản hoàn của người chơi này đã ghi nhận trước đó.");
    if (!Booking.REFUND_REQUESTED.equals(p.getRefundStatus()))
      return AutoPaymentService.Outcome.unmatched(target, "Người chơi chưa có khoản hoàn đang chờ (chưa nhập tài khoản nhận?).");
    BigDecimal owed = owed(m, p);
    if (amount.compareTo(owed) < 0)
      return AutoPaymentService.Outcome.unmatched(target, "Chuyển hoàn thiếu: đã chuyển " + Vnd.format(amount) + ", cần hoàn " + Vnd.format(owed) + ".");
    p.setRefundAmount(owed);
    p.setRefundStatus(Booking.REFUND_DONE);
    p.setRefundedAt(booking.now());
    members.save(p);
    notify(p.getAccount(), m, "Chủ kèo đã hoàn " + Vnd.format(owed) + " cho kèo " + describe(view(m)) + " vào tài khoản " + p.getRefundAccountNo() + ". Vui lòng kiểm tra tài khoản.");
    return AutoPaymentService.Outcome.matched(target, "Đã ghi nhận hoàn " + Vnd.format(owed) + " cho người chơi kèo #" + m.getId() + ".");
  }

  /** Người chơi nhập tài khoản nhận hoàn tiền (chủ kèo đóng kèo hoặc khoản hoàn từ trước); chủ kèo có 48 giờ kể từ lúc này. */
  @Transactional
  public void provideRefundAccount(Long matchId, Account actor, BookingService.RefundAccount to) {
    if (to == null) throw new IllegalArgumentException("Nhập tài khoản ngân hàng nhận hoàn tiền.");
    var m = lock(matchId);
    var v = view(m);
    var p = membership(m, actor).filter(x -> Booking.REFUND_WAITING_ACCOUNT.equals(refundState(v, x)))
        .orElseThrow(() -> new IllegalArgumentException("Bạn không có khoản hoàn tiền đang chờ tài khoản."));
    var at = booking.now();
    p.setRefundAmount(owed(m, p));
    p.setRefundAccount(to.bankCode(), to.accountNo(), to.accountName());
    p.setRefundStatus(Booking.REFUND_REQUESTED);
    if (p.getRefundRequestedAt() == null) p.setRefundRequestedAt(at);
    p.setRefundDueAt(at.plusHours(AppConstants.REFUND_DEADLINE_HOURS));
    members.save(p);
    notify(m.getHost(), m, displayName(p.getAccount()) + " đã nhập tài khoản nhận hoàn " + Vnd.format(p.getRefundAmount()) + " cho kèo " + describe(v)
        + ". Hãy hoàn tiền trước " + p.getRefundDueAt().format(WHEN) + ".");
  }

  /** Chủ kèo đã chuyển khoản hoàn lại cho người chơi. */
  @Transactional
  public void markRefunded(Long matchId, Long memberId, Account actor) {
    settleRefund(matchId, memberId, actor, Booking.REFUND_DONE);
  }

  /** Chủ kèo kiểm tra không thấy tiền người chơi chuyển nên không có gì để hoàn. */
  @Transactional
  public void markRefundNotReceived(Long matchId, Long memberId, Account actor) {
    settleRefund(matchId, memberId, actor, Booking.REFUND_NOT_RECEIVED);
  }

  private void settleRefund(Long matchId, Long memberId, Account actor, String outcome) {
    var m = lock(matchId);
    if (!isHost(m, actor)) throw new AccessDeniedException("Chỉ chủ kèo được xác nhận hoàn tiền.");
    var p = member(m, memberId);
    var v = view(m);
    if (outcome.equals(p.getRefundStatus())) return;
    if (Booking.REFUND_DONE.equals(outcome) && !Booking.REFUND_REQUESTED.equals(p.getRefundStatus()))
      throw new IllegalArgumentException("Người chơi chưa nhập tài khoản nhận hoàn tiền hoặc không có khoản cần hoàn.");
    if (Booking.REFUND_NOT_RECEIVED.equals(outcome) && (!refundDue(v, p) || p.getPaidAt() != null))
      throw new IllegalArgumentException("Bạn đã xác nhận nhận tiền của người chơi này nên cần hoàn tiền.");
    p.setRefundAmount(owed(m, p));
    p.setRefundStatus(outcome);
    p.setRefundedAt(booking.now());
    members.save(p);
    notify(p.getAccount(), m, Booking.REFUND_DONE.equals(outcome)
        ? "Chủ kèo đã hoàn " + Vnd.format(p.getRefundAmount()) + " cho kèo " + describe(v) + " vào tài khoản " + p.getRefundAccountNo() + ". Vui lòng kiểm tra tài khoản."
        : "Chủ kèo báo chưa nhận được tiền bạn chuyển cho kèo " + describe(v) + " nên không có khoản hoàn. Nếu bạn đã chuyển, hãy liên hệ chủ kèo hoặc Sân Nhà.");
  }

  @Transactional
  public void leave(Long matchId, Account actor) {
    leave(matchId, actor, null);
  }

  /**
   * Rời kèo như hủy đơn đặt sân: đã chuyển tiền và rời trước giờ chơi đủ sớm thì phải nhập tài khoản nhận hoàn,
   * chủ kèo hoàn trong 48 giờ; rời muộn thì không hoàn.
   */
  @Transactional
  public PlayMatchMember leave(Long matchId, Account actor, BookingService.RefundAccount refundTo) {
    expireOverdue();
    var m = lock(matchId);
    if (m.isPrivateGroup())
      throw new IllegalArgumentException("Sân đặt chung cho cả nhóm nên không rời riêng được. Không đi được thì báo nhóm; trưởng nhóm có thể hủy đặt sân cho cả nhóm.");
    var p = membership(m, actor).filter(x -> x.holdsSeat() || "PENDING".equals(x.getStatus()))
        .orElseThrow(() -> new IllegalArgumentException("Bạn chưa ở trong kèo này."));
    var v = view(m);
    boolean seat = p.holdsSeat();
    String who = displayName(p.getAccount());
    if (p.moneySent()) {
      boolean refund = refundableLeave(v);
      if (refund && refundTo == null)
        throw new IllegalArgumentException("Nhập tài khoản ngân hàng để nhận hoàn " + Vnd.format(leaveRefund(m, p)) + ".");
      if (seat) release(m, p);
      p.setStatus("LEFT");
      p.setDecidedAt(booking.now());
      p.setForfeited(!refund);
      if (refund) {
        var at = booking.now();
        p.setRefundAmount(leaveRefund(m, p));
        p.setRefundAccount(refundTo.bankCode(), refundTo.accountNo(), refundTo.accountName());
        p.setRefundStatus(Booking.REFUND_REQUESTED);
        p.setRefundRequestedAt(at);
        p.setRefundDueAt(at.plusHours(AppConstants.REFUND_DEADLINE_HOURS));
      }
      members.save(p);
      notify(m.getHost(), m, refund
          ? who + " rời kèo " + describe(v) + " và yêu cầu hoàn " + Vnd.format(p.getRefundAmount()) + ". Hãy chuyển khoản hoàn lại trước " + p.getRefundDueAt().format(WHEN) + "."
          : who + " đã rời kèo " + describe(v) + " sát giờ chơi nên không được hoàn tiền.");
      return p;
    }
    if (seat) release(m, p);
    p.setStatus("LEFT");
    p.setDecidedAt(booking.now());
    members.save(p);
    if (seat) notify(m.getHost(), m, who + " đã rời kèo " + describe(v) + ".");
    return p;
  }

  /** Chủ kèo đóng kèo như chủ sân hủy đơn: người đã chuyển tiền được hoàn toàn bộ sau khi nhập tài khoản; kèo của chủ sân trả lại các giờ đang giữ. */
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
          p.setRefundAmount(due(m, p));
          p.setRefundStatus(Booking.REFUND_WAITING_ACCOUNT);
          p.setRefundRequestedAt(booking.now());
          members.save(p);
        }
        notify(p.getAccount(), m, "Chủ kèo đã đóng kèo " + describe(v) + "."
            + (p.moneySent() ? " Bạn được hoàn " + Vnd.format(due(m, p)) + ": mở kèo và nhập tài khoản nhận hoàn tiền, chủ kèo sẽ chuyển trong vòng "
                + AppConstants.REFUND_DEADLINE_HOURS + " giờ." : ""));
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
