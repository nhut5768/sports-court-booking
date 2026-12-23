package vn.uth.court;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tự lấp sân bị hủy. Khi một khung giờ được trả lại (khách hoặc chủ sân hủy, đơn quá hạn giữ chỗ), Sân Nhà
 * báo ngay cho người đã bấm "Báo tôi khi trống" khung đó, rồi tới người chơi có hồ sơ hợp (cùng môn, cùng khu
 * vực, rảnh buổi đó, bật nhận báo sân trống), người uy tín cao được báo trước. Ai đặt và thanh toán trước thì được sân.
 */
@Service
public class SlotRefillService {
  public static final int MAX_WATCHES = 10;
  /** Tối đa số người được báo cho một khung giờ vừa trống, để không làm phiền cả hệ thống. */
  public static final int MAX_NOTIFIED = 20;
  /** Mục "Sân vừa trống" hiện các khung giờ trả lại trong khoảng này. */
  public static final int FRESH_HOURS = 24;
  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");

  public record Watch(long id, long courtId, String courtName, LocalDate date, int hour, boolean notified) {
    public String when() { return String.format("%02d:00 %s", hour, date.format(DAY)); }
  }
  public record Freed(long courtId, String courtName, String sport, String area, LocalDate date, int hour, java.math.BigDecimal price, LocalDateTime freedAt) {
    public String when() { return String.format("%02d:00–%02d:00 · %s", hour, hour + 1, date.format(DAY)); }
  }

  private final JdbcTemplate db;
  private final BookingService booking;
  private final ReputationService reputation;
  private final NotificationRepository notifications;

  public SlotRefillService(JdbcTemplate db, BookingService booking, ReputationService reputation, NotificationRepository notifications) {
    this.db = db;
    this.booking = booking;
    this.reputation = reputation;
    this.notifications = notifications;
  }

  // ---------- "Báo tôi khi trống" ----------

  @Transactional
  public void watch(Account viewer, Long courtId, LocalDate date, int hour) {
    if (viewer == null || !"CUSTOMER".equals(viewer.getRole()) || viewer.isLocked())
      throw new AccessDeniedException("Đăng nhập bằng tài khoản khách hàng để nhận báo khi sân trống.");
    Court c = booking.requireCourt(courtId);
    var slot = booking.slots(c, date).stream().filter(s -> s.hour() == hour).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Khung giờ không hợp lệ."));
    if (!"BOOKED".equals(slot.state())) throw new IllegalArgumentException("Chỉ chờ được khung giờ đã có người đặt.");
    Integer exists = db.queryForObject("select count(*) from slot_watches where account_id=? and court_id=? and play_date=? and start_hour=?",
        Integer.class, viewer.getId(), courtId, Date.valueOf(date), hour);
    if (exists != null && exists > 0) return;
    Integer active = db.queryForObject("select count(*) from slot_watches where account_id=? and notified_at is null and play_date>=?",
        Integer.class, viewer.getId(), Date.valueOf(booking.today()));
    if (active != null && active >= MAX_WATCHES)
      throw new IllegalArgumentException("Bạn đang chờ " + MAX_WATCHES + " khung giờ. Bỏ bớt trước khi chờ thêm.");
    db.update("insert into slot_watches(account_id,court_id,play_date,start_hour,created_at) values (?,?,?,?,?)",
        viewer.getId(), courtId, Date.valueOf(date), hour, Timestamp.valueOf(booking.now()));
  }

  @Transactional
  public void unwatch(Account viewer, long watchId) {
    if (viewer == null) throw new AccessDeniedException("Đăng nhập để quản lý khung giờ đang chờ.");
    db.update("delete from slot_watches where id=? and account_id=?", watchId, viewer.getId());
  }

  /** Khung giờ đang chờ của khách, chưa qua ngày. */
  @Transactional(readOnly = true)
  public List<Watch> watches(Account viewer) {
    if (viewer == null) return List.of();
    return db.query("select w.id,w.court_id,c.name,w.play_date,w.start_hour,w.notified_at from slot_watches w join courts c on c.id=w.court_id"
        + " where w.account_id=? and w.play_date>=? order by w.play_date,w.start_hour",
        (rs, i) -> new Watch(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getDate(4).toLocalDate(), rs.getInt(5), rs.getTimestamp(6) != null),
        viewer.getId(), Date.valueOf(booking.today()));
  }

  /** Giờ khách đang chờ trên một sân trong ngày, để trang sân hiện "Đang chờ". */
  @Transactional(readOnly = true)
  public Set<Integer> watchedHours(Account viewer, Long courtId, LocalDate date) {
    if (viewer == null) return Set.of();
    return new HashSet<>(db.queryForList("select start_hour from slot_watches where account_id=? and court_id=? and play_date=? and notified_at is null",
        Integer.class, viewer.getId(), courtId, Date.valueOf(date)));
  }

  // ---------- khung giờ vừa trống ----------

  /** Chạy sau khi giao dịch hủy đơn đã lưu: đơn hủy không bị ảnh hưởng nếu việc báo lỗi. */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void onFreed(BookingService.SlotFreed e) {
    try {
      refill(e.courtId(), e.date(), e.hour(), e.actorId());
    } catch (RuntimeException ex) {
      // Đơn đã hủy xong; lỗi khi báo người khác chỉ ghi log, không làm hỏng thao tác của người hủy.
      org.slf4j.LoggerFactory.getLogger(SlotRefillService.class).warn("Slot refill failed for court {} {} {}h: {}", e.courtId(), e.date(), e.hour(), ex.toString());
    }
  }

  /** Báo cho người chờ và người chơi hợp lịch; trả về số người được báo. */
  @Transactional
  public int refill(Long courtId, LocalDate date, int hour, Long actorId) {
    Court c = booking.requireCourt(courtId);
    if (c.isDeleted() || !c.getActive() || c.getOwner().isDeleted()) return 0;
    LocalDateTime now = booking.now();
    if (!date.atTime(hour, 0).isAfter(now) || date.isAfter(booking.today().plusDays(AppConstants.MAX_BOOKING_DAYS))) return 0;
    // Có thể đã có người đặt lại hoặc chủ sân khóa giờ ngay sau khi hủy.
    var slot = booking.slots(c, date).stream().filter(s -> s.hour() == hour).findFirst();
    if (slot.isEmpty() || !"FREE".equals(slot.get().state())) return 0;

    Set<Long> skip = new HashSet<>();
    if (actorId != null) skip.add(actorId);
    skip.add(c.getOwner().getId());
    List<Long> watchers = db.queryForList("select w.account_id from slot_watches w join accounts a on a.id=w.account_id"
        + " where w.court_id=? and w.play_date=? and w.start_hour=? and w.notified_at is null and a.locked=false and a.deleted_at is null order by w.created_at",
        Long.class, courtId, Date.valueOf(date), hour);
    String bucket = bucket(hour);
    List<Long> fans = db.queryForList("select p.account_id from player_profiles p join accounts a on a.id=p.account_id"
        + " where p.slot_alerts=true and a.role='CUSTOMER' and a.locked=false and a.deleted_at is null"
        + " and concat(',',p.sports,',') like ? and (p.area is null or p.area='' or p.area=?) and concat(',',p.times,',') like ?",
        Long.class, "%," + c.getSport() + ",%", c.getArea(), "%," + bucket + ",%");

    var scores = reputation.of(concat(watchers, fans));
    Comparator<Long> byReputation = Comparator.comparingInt((Long id) -> -scores.get(id).value());
    List<Long> recipients = new ArrayList<>();
    // Người đã bấm chờ đúng khung này được báo trước, rồi tới người chơi hợp lịch; trong mỗi nhóm, uy tín cao trước.
    for (List<Long> group : List.of(watchers.stream().sorted(byReputation).toList(), fans.stream().sorted(byReputation).toList()))
      for (Long id : group) if (!skip.contains(id) && !recipients.contains(id) && recipients.size() < MAX_NOTIFIED) recipients.add(id);

    String when = String.format("%02d:00–%02d:00 ngày %s", hour, hour + 1, date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
    String message = "Sân vừa trống: " + c.venueName() + (c.venueName().equals(c.getName()) ? "" : " · " + c.getName()) + ", " + when
        + " vừa có người hủy. Đặt và thanh toán trước là giữ được sân!";
    String link = "/courts/" + c.getId() + "?date=" + date + "#slots";
    for (Long id : recipients) {
      Notification n = new Notification();
      n.setAccount(refAccount(id));
      n.setMessage(message.length() > 300 ? message.substring(0, 300) : message);
      n.setLink(link);
      n.setCreatedAt(now);
      notifications.save(n);
    }
    db.update("update slot_watches set notified_at=? where court_id=? and play_date=? and start_hour=? and notified_at is null",
        Timestamp.valueOf(now), courtId, Date.valueOf(date), hour);
    db.update("insert into freed_slots(court_id,play_date,start_hour,freed_at,notified) values (?,?,?,?,?)",
        courtId, Date.valueOf(date), hour, Timestamp.valueOf(now), recipients.size());
    return recipients.size();
  }

  @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager em;
  private Account refAccount(Long id) { return em.getReference(Account.class, id); }

  /** Khung giờ được trả lại trong 24 giờ qua, chưa tới giờ chơi và vẫn còn trống. */
  @Transactional(readOnly = true)
  public List<Freed> recentlyFreed(String sport, int limit) {
    LocalDateTime now = booking.now();
    var rows = db.queryForList("select distinct f.court_id,f.play_date,f.start_hour,max(f.freed_at) freed from freed_slots f join courts c on c.id=f.court_id"
        + " where f.freed_at>=? and f.play_date>=? and c.active=true and c.deleted_at is null and (?='' or c.sport=?)"
        + " group by f.court_id,f.play_date,f.start_hour order by freed desc",
        Timestamp.valueOf(now.minusHours(FRESH_HOURS)), Date.valueOf(booking.today()), sport, sport);
    List<Freed> out = new ArrayList<>();
    Map<String, List<BookingService.Slot>> cache = new HashMap<>();
    for (var r : rows) {
      if (out.size() >= limit) break;
      long courtId = ((Number) r.get("court_id")).longValue();
      LocalDate date = ((java.sql.Date) r.get("play_date")).toLocalDate();
      int hour = ((Number) r.get("start_hour")).intValue();
      Court c = booking.requireCourt(courtId);
      var slots = cache.computeIfAbsent(courtId + ":" + date, k -> booking.slots(c, date));
      var slot = slots.stream().filter(s -> s.hour() == hour && "FREE".equals(s.state())).findFirst();
      if (slot.isEmpty()) continue;
      String name = c.venueName().equals(c.getName()) ? c.getName() : c.venueName() + " · " + c.getName();
      out.add(new Freed(courtId, name, c.getSport(), c.getArea(), date, hour, slot.get().price(), ((Timestamp) r.get("freed")).toLocalDateTime()));
    }
    return out;
  }

  /** Buổi của một giờ, cùng cách chia với bộ lọc kèo giao lưu. */
  public static String bucket(int hour) { return hour < 12 ? "morning" : hour < 17 ? "afternoon" : "evening"; }

  private static List<Long> concat(List<Long> a, List<Long> b) { var l = new ArrayList<>(a); l.addAll(b); return l; }
}
