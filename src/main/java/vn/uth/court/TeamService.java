package vn.uth.court;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ghép đội và tìm đối thủ. Người chơi có hồ sơ (môn, trình độ, khu vực, buổi hay rảnh) và đăng tin tìm đồng đội
 * hoặc tìm đội đối thủ. Sân Nhà chấm "độ hợp" bằng luật cố định (cùng môn là bắt buộc; trình độ, khu vực, buổi,
 * độ uy tín cộng điểm) để gợi ý người chơi, tin khác, kèo đang mở và sân còn trống. Hai bên đồng ý lời mời thì
 * thấy số điện thoại của nhau; sau buổi chơi, mỗi bên đánh giá 👍/👎 để tính uy tín.
 */
@Service
public class TeamService {
  public static final Map<String, String> KINDS = new LinkedHashMap<>();
  static {
    KINDS.put("TEAMMATES", "Tìm đồng đội");
    KINDS.put("OPPONENT", "Set kèo đấu đội");
  }
  public static final List<String> LEVEL_ORDER = List.of("BEGINNER", "INTERMEDIATE", "ADVANCED", "EXPERT");
  public static final int MAX_OPEN_REQUESTS = 5;
  public static final int MAX_PLAYERS = 20;
  public static final int MAX_NOTE = 300;
  public static final int MAX_BIO = 300;
  public static final int SUGGESTIONS = 10;
  /** Tin mới tự gợi ý cho tối đa chừng này người hợp nhất (độ hợp từ AUTO_INVITE_PERCENT). */
  public static final int AUTO_SUGGEST = 5;
  public static final int AUTO_SUGGEST_PERCENT = 60;
  /** Điểm tối đa của độ hợp: trình độ 30 + khu vực 25 + buổi 20 + uy tín 15. */
  public static final int MAX_SCORE = 90;
  public static final int RATE_DAYS = 14;
  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

  public record Profile(long accountId, List<String> sports, String level, String area, List<String> times, String bio,
      boolean openToMatch, boolean slotAlerts) {
    public String levelLabel() { return PlayMatch.LEVELS.getOrDefault(level, level); }
    public String timesLabel() { return String.join(", ", times.stream().map(t -> PlayMatchService.TIMES.getOrDefault(t, t)).toList()); }
  }
  public record ProfileForm(List<String> sports, String level, String area, List<String> times, String bio, boolean openToMatch, boolean slotAlerts) {}
  public record Request(long id, long authorId, String authorName, String kind, String sport, String level, String area, LocalDate date,
      String timeSlot, int players, String note, String status, LocalDateTime createdAt) {
    public String kindLabel() { return KINDS.getOrDefault(kind, kind); }
    public String levelLabel() { return PlayMatch.LEVELS.getOrDefault(level, level); }
    public String timeLabel() { return PlayMatchService.TIMES.getOrDefault(timeSlot, timeSlot); }
    public String dateLabel() { return date.format(DAY); }
    public String need() { return "TEAMMATES".equals(kind) ? "Cần thêm " + players + " người" : "Đội " + players + " người"; }
  }
  public record Draft(String kind, String sport, String level, String area, LocalDate date, String timeSlot, int players, String note) {}
  /** Một gợi ý kèm độ hợp (0–100%) và lý do để người dùng hiểu vì sao được gợi ý. */
  public record Fit(int percent, List<String> reasons) {}
  public record Player(long accountId, String name, Profile profile, String tier, String tierLabel, Fit fit, String inviteStatus) {}
  public record RelatedRequest(Request request, String tierLabel, Fit fit) {}
  public record MatchFit(PlayMatchService.View match, Fit fit) {}
  public record FreeCourt(long courtId, String name, String area, List<String> hours) {}
  public record Invite(long id, long requestId, long fromId, String fromName, long toId, String toName, String status, String message,
      LocalDateTime createdAt, String phone, Integer teamPlayers) {
    public boolean pending() { return "PENDING".equals(status); }
    public boolean accepted() { return "ACCEPTED".equals(status); }
    public String statusLabel() { return switch (status) { case "ACCEPTED" -> "Đã đồng ý"; case "DECLINED" -> "Đã từ chối"; default -> "Đang chờ"; }; }
  }
  /** Một người cần đánh giá sau buổi chơi chung (qua kèo hoặc lời mời đã đồng ý). */
  public record PendingRating(String source, long refId, long ratedId, String ratedName, String context) {}

  private final JdbcTemplate db;
  private final BookingService booking;
  private final ReputationService reputation;
  private final PlayMatchService matches;
  private final NotificationRepository notifications;
  @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager em;

  public TeamService(JdbcTemplate db, BookingService booking, ReputationService reputation, PlayMatchService matches, NotificationRepository notifications) {
    this.db = db;
    this.booking = booking;
    this.reputation = reputation;
    this.matches = matches;
    this.notifications = notifications;
  }

  // ---------- quyền ----------

  private static void customer(Account a) {
    if (a == null || !"CUSTOMER".equals(a.getRole()) || a.isLocked() || a.requiresEmailOtp())
      throw new AccessDeniedException("Ghép đội dành cho tài khoản khách hàng đang hoạt động.");
  }

  // ---------- hồ sơ người chơi ----------

  @Transactional(readOnly = true)
  public Optional<Profile> profile(Long accountId) {
    var list = db.query("select account_id,sports,level,area,times,bio,open_to_match,slot_alerts from player_profiles where account_id=?",
        (rs, i) -> new Profile(rs.getLong(1), split(rs.getString(2)), rs.getString(3), rs.getString(4), split(rs.getString(5)), rs.getString(6),
            rs.getBoolean(7), rs.getBoolean(8)), accountId);
    return list.stream().findFirst();
  }

  @Transactional
  public Profile saveProfile(Account a, ProfileForm f) {
    customer(a);
    List<String> sports = f.sports() == null ? List.of() : f.sports().stream().filter(AppConstants.SPORTS::contains).distinct().toList();
    if (sports.isEmpty()) throw new IllegalArgumentException("Chọn ít nhất một môn bạn chơi.");
    String level = f.level() != null && PlayMatch.LEVELS.containsKey(f.level()) ? f.level() : "ANY";
    String area = blank(f.area()) ? null : f.area().strip();
    if (area != null && !AppConstants.AREAS.contains(area)) throw new IllegalArgumentException("Chọn khu vực trong danh sách.");
    List<String> times = f.times() == null ? List.of() : f.times().stream().filter(PlayMatchService.TIMES::containsKey).distinct().toList();
    if (times.isEmpty()) throw new IllegalArgumentException("Chọn ít nhất một buổi bạn hay rảnh.");
    String bio = text(f.bio(), MAX_BIO, "Giới thiệu");
    Timestamp now = Timestamp.valueOf(booking.now());
    int updated = db.update("update player_profiles set sports=?,level=?,area=?,times=?,bio=?,open_to_match=?,slot_alerts=?,updated_at=? where account_id=?",
        String.join(",", sports), level, area, String.join(",", times), bio, f.openToMatch(), f.slotAlerts(), now, a.getId());
    if (updated == 0)
      db.update("insert into player_profiles(account_id,sports,level,area,times,bio,open_to_match,slot_alerts,updated_at) values (?,?,?,?,?,?,?,?,?)",
          a.getId(), String.join(",", sports), level, area, String.join(",", times), bio, f.openToMatch(), f.slotAlerts(), now);
    return profile(a.getId()).orElseThrow();
  }

  // ---------- tin ghép đội ----------

  private static final String REQUEST_SELECT = "select r.id,r.author_id,a.name,r.kind,r.sport,r.level,r.area,r.play_date,r.time_slot,r.players,r.note,r.status,r.created_at"
      + " from team_requests r join accounts a on a.id=r.author_id";

  private static Request request(java.sql.ResultSet rs) throws java.sql.SQLException {
    String given = AssistantLookupService.givenName(rs.getString(3));
    return new Request(rs.getLong(1), rs.getLong(2), given == null ? "Người chơi" : given, rs.getString(4), rs.getString(5), rs.getString(6),
        rs.getString(7), rs.getDate(8).toLocalDate(), rs.getString(9), rs.getInt(10), rs.getString(11), rs.getString(12), rs.getTimestamp(13).toLocalDateTime());
  }

  @Transactional(readOnly = true)
  public Request get(long id) {
    return db.query(REQUEST_SELECT + " where r.id=?", (rs, i) -> request(rs), id).stream().findFirst()
        .orElseThrow(() -> new NotFoundException("Không tìm thấy tin ghép đội."));
  }

  public boolean isOpen(Request r) { return "OPEN".equals(r.status()) && !r.date().isBefore(booking.today()); }

  @Transactional
  public long create(Account a, Draft d) {
    customer(a);
    if (d.kind() == null || !KINDS.containsKey(d.kind())) throw new IllegalArgumentException("Chọn tìm đồng đội hay tìm đội đối thủ.");
    if (d.sport() == null || !AppConstants.SPORTS.contains(d.sport())) throw new IllegalArgumentException("Chọn môn thể thao.");
    String level = d.level() != null && PlayMatch.LEVELS.containsKey(d.level()) ? d.level() : "ANY";
    String area = blank(d.area()) ? null : d.area().strip();
    if (area != null && !AppConstants.AREAS.contains(area)) throw new IllegalArgumentException("Chọn khu vực trong danh sách.");
    if (d.date() == null || d.date().isBefore(booking.today()) || d.date().isAfter(booking.today().plusDays(AppConstants.MAX_BOOKING_DAYS)))
      throw new IllegalArgumentException("Chọn ngày chơi từ hôm nay đến " + AppConstants.MAX_BOOKING_DAYS + " ngày tới.");
    if (d.timeSlot() == null || !PlayMatchService.TIMES.containsKey(d.timeSlot())) throw new IllegalArgumentException("Chọn buổi chơi.");
    if (d.players() < 1 || d.players() > MAX_PLAYERS) throw new IllegalArgumentException("Số người từ 1 đến " + MAX_PLAYERS + ".");
    String note = text(d.note(), MAX_NOTE, "Ghi chú");
    Integer open = db.queryForObject("select count(*) from team_requests where author_id=? and status='OPEN' and play_date>=?", Integer.class,
        a.getId(), Date.valueOf(booking.today()));
    if (open != null && open >= MAX_OPEN_REQUESTS) throw new IllegalArgumentException("Bạn đang có " + MAX_OPEN_REQUESTS + " tin mở. Đóng bớt tin cũ trước khi đăng thêm.");
    var keys = new GeneratedKeyHolder();
    db.update(con -> {
      PreparedStatement ps = con.prepareStatement("insert into team_requests(author_id,kind,sport,level,area,play_date,time_slot,players,note,status,created_at)"
          + " values (?,?,?,?,?,?,?,?,?,'OPEN',?)", Statement.RETURN_GENERATED_KEYS);
      ps.setLong(1, a.getId()); ps.setString(2, d.kind()); ps.setString(3, d.sport()); ps.setString(4, level); ps.setString(5, area);
      ps.setDate(6, Date.valueOf(d.date())); ps.setString(7, d.timeSlot()); ps.setInt(8, d.players()); ps.setString(9, note);
      ps.setTimestamp(10, Timestamp.valueOf(booking.now()));
      return ps;
    }, keys);
    long id = Objects.requireNonNull(keys.getKey()).longValue();
    // Gợi ý ngay cho vài người hợp nhất: họ nhận thông báo và tự quyết định có xin ghép hay không.
    Request r = get(id);
    String message = "Có người " + r.kindLabel().toLowerCase(Locale.ROOT) + " " + r.sport() + " hợp với bạn: " + r.dateLabel() + ", "
        + r.timeLabel().toLowerCase(Locale.ROOT) + (r.area() == null ? "" : ", " + r.area()) + ". Vào xem và xin ghép!";
    if (opponent(r)) {
      String challenge = "Có đội " + r.players() + " người set kèo đấu đội " + r.sport() + " hợp với đội bạn: " + r.dateLabel() + ", "
          + r.timeLabel().toLowerCase(Locale.ROOT) + (r.area() == null ? "" : ", " + r.area()) + ". Vào xem và thách đấu!";
      for (RelatedRequest o : relatedRequests(r).stream().filter(o -> o.fit().percent() >= AUTO_SUGGEST_PERCENT).limit(AUTO_SUGGEST).toList())
        notifyAccount(o.request().authorId(), challenge, "/teammates/" + id);
      return id;
    }
    for (Player p : suggestPlayers(r, a).stream().filter(p -> p.fit().percent() >= AUTO_SUGGEST_PERCENT).limit(AUTO_SUGGEST).toList())
      notifyAccount(p.accountId(), message, "/teammates/" + id);
    return id;
  }

  @Transactional
  public void close(long id, Account a) {
    Request r = get(id);
    if (a == null || r.authorId() != a.getId()) throw new AccessDeniedException("Chỉ người đăng tin được đóng tin.");
    db.update("update team_requests set status='CLOSED' where id=?", id);
  }

  @Transactional(readOnly = true)
  public List<Request> open(String sport, String area, LocalDate date, String kind) {
    LocalDate from = date == null || date.isBefore(booking.today()) ? booking.today() : date;
    LocalDate to = date == null ? booking.today().plusDays(AppConstants.MAX_BOOKING_DAYS) : date;
    return db.query(REQUEST_SELECT + " where r.status='OPEN' and r.play_date>=? and r.play_date<=? and (?='' or r.sport=?) and (?='' or r.area=?)"
        + " and (?='' or r.kind=?) and a.locked=false and a.deleted_at is null order by r.play_date,r.id desc limit 50",
        (rs, i) -> request(rs), Date.valueOf(from), Date.valueOf(to), nz(sport), nz(sport), nz(area), nz(area), nz(kind), nz(kind));
  }

  @Transactional(readOnly = true)
  public List<Request> mine(Account a) {
    if (a == null) return List.of();
    return db.query(REQUEST_SELECT + " where r.author_id=? and r.play_date>=? order by r.play_date,r.id desc", (rs, i) -> request(rs),
        a.getId(), Date.valueOf(booking.today().minusDays(RATE_DAYS)));
  }

  // ---------- chấm độ hợp ----------

  /** Khoảng cách trình độ; -1 nếu một bên là "Mọi trình độ". */
  static int levelGap(String a, String b) {
    int i = LEVEL_ORDER.indexOf(a), j = LEVEL_ORDER.indexOf(b);
    return i < 0 || j < 0 ? -1 : Math.abs(i - j);
  }

  /**
   * Độ hợp giữa một tin và một người/tin khác cùng môn. Trình độ: cùng mức 30, lệch một mức 15, có bên "mọi trình độ" 15.
   * Khu vực: cùng khu 25, tin không ghi khu 10, người không ghi khu 5. Buổi: rảnh đúng buổi 20. Uy tín: −10 đến +15.
   */
  static Fit fit(String level, String area, String time, String otherLevel, String otherArea, Collection<String> otherTimes,
      ReputationService.Score score) {
    int points = 0;
    List<String> reasons = new ArrayList<>();
    int gap = levelGap(level, otherLevel);
    if (gap == 0) { points += 30; reasons.add("Cùng trình độ"); }
    else if (gap == 1) { points += 15; reasons.add("Trình độ gần nhau"); }
    else if (gap < 0) { points += 15; reasons.add("Trình độ linh hoạt"); }
    if (blank(area)) points += 10;
    else if (area.equals(otherArea)) { points += 25; reasons.add("Cùng khu " + area); }
    else if (blank(otherArea)) points += 5;
    if (otherTimes.contains(time)) { points += 20; reasons.add("Rảnh " + PlayMatchService.TIMES.getOrDefault(time, time).toLowerCase(Locale.ROOT)); }
    if (score != null) {
      points += score.rankBonus();
      if ("TOP".equals(score.tier()) || "GOOD".equals(score.tier())) reasons.add(score.label());
    }
    return new Fit(Math.max(0, Math.min(100, Math.round(100f * points / MAX_SCORE))), reasons);
  }

  /** Người chơi bật "nhận gợi ý ghép đội", cùng môn, xếp theo độ hợp. */
  @Transactional(readOnly = true)
  public List<Player> suggestPlayers(Request r, Account viewer) {
    var rows = db.query("select p.account_id,a.name,p.sports,p.level,p.area,p.times,p.bio,p.open_to_match,p.slot_alerts from player_profiles p"
        + " join accounts a on a.id=p.account_id where p.open_to_match=true and a.role='CUSTOMER' and a.locked=false and a.deleted_at is null"
        + " and p.account_id<>? and concat(',',p.sports,',') like ? limit 300",
        (rs, i) -> Map.entry(rs.getString(2), new Profile(rs.getLong(1), split(rs.getString(3)), rs.getString(4), rs.getString(5), split(rs.getString(6)),
            rs.getString(7), rs.getBoolean(8), rs.getBoolean(9))),
        r.authorId(), "%," + r.sport() + ",%");
    var scores = reputation.of(rows.stream().map(e -> e.getValue().accountId()).toList());
    Map<Long, String> invited = new HashMap<>();
    db.query("select from_id,to_id,status from team_invites where request_id=?", rs -> {
      long other = rs.getLong(1) == r.authorId() ? rs.getLong(2) : rs.getLong(1);
      invited.put(other, rs.getString(3));
    }, r.id());
    List<Player> out = new ArrayList<>();
    for (var e : rows) {
      Profile p = e.getValue();
      var s = scores.get(p.accountId());
      String given = AssistantLookupService.givenName(e.getKey());
      out.add(new Player(p.accountId(), given == null ? "Người chơi" : given, p, s.tier(), s.label(),
          fit(r.level(), r.area(), r.timeSlot(), p.level(), p.area(), p.times(), s), invited.get(p.accountId())));
    }
    out.sort(Comparator.comparingInt((Player p) -> -p.fit().percent()).thenComparing(Player::accountId));
    return out.stream().limit(SUGGESTIONS).toList();
  }

  /** Tin khác cùng môn, cùng ngày, cùng loại (đội tìm đối thủ gặp đội tìm đối thủ; nhóm thiếu người gộp với nhau). */
  @Transactional(readOnly = true)
  public List<RelatedRequest> relatedRequests(Request r) {
    var list = db.query(REQUEST_SELECT + " where r.status='OPEN' and r.id<>? and r.author_id<>? and r.sport=? and r.kind=? and r.play_date=?"
        + " and a.locked=false and a.deleted_at is null limit 100", (rs, i) -> request(rs), r.id(), r.authorId(), r.sport(), r.kind(), Date.valueOf(r.date()));
    var scores = reputation.of(list.stream().map(Request::authorId).toList());
    List<RelatedRequest> out = new ArrayList<>();
    for (Request o : list) {
      var s = scores.get(o.authorId());
      Fit f = fit(r.level(), r.area(), r.timeSlot(), o.level(), o.area(), List.of(o.timeSlot()), s);
      if (opponent(r) && o.players() == r.players()) {
        List<String> reasons = new ArrayList<>(f.reasons());
        reasons.add("Cùng quân số " + r.players() + " người");
        f = new Fit(f.percent(), reasons);
      }
      out.add(new RelatedRequest(o, s.label(), f));
    }
    out.sort(Comparator.comparingInt((RelatedRequest x) -> -x.fit().percent()).thenComparingInt(x -> Math.abs(x.request().players() - r.players())));
    return out.stream().limit(5).toList();
  }

  /** Kèo giao lưu đang mở cùng môn, cùng ngày và buổi. */
  @Transactional(readOnly = true)
  public List<MatchFit> matchingMatches(Request r) {
    var open = matches.open(new PlayMatchService.Filter(r.sport(), "", r.date(), "", r.timeSlot(), null, ""));
    List<MatchFit> out = new ArrayList<>();
    for (var v : open) if (v.match().isTeamMatch() == opponent(r)) out.add(new MatchFit(v, fit(r.level(), r.area(), r.timeSlot(), v.match().getLevel(), v.court().getArea(), List.of(r.timeSlot()), null)));
    out.sort(Comparator.comparingInt((MatchFit x) -> -x.fit().percent()));
    return out.stream().limit(3).toList();
  }

  /** Sân cùng môn (ưu tiên cùng khu) còn giờ trống trong buổi của tin. */
  @Transactional(readOnly = true)
  public List<FreeCourt> freeCourts(Request r) {
    List<Long> ids = db.queryForList("select id from courts where sport=? and active=true and deleted_at is null"
        + " order by case when area=? then 0 else 1 end, id limit 40", Long.class, r.sport(), nz(r.area()));
    List<FreeCourt> out = new ArrayList<>();
    for (Long id : ids) {
      if (out.size() >= 6) break;
      Court c = booking.requireCourt(id);
      if (!c.getActive()) continue;
      List<String> hours = booking.slots(c, r.date()).stream()
          .filter(s -> "FREE".equals(s.state()) && SlotRefillService.bucket(s.hour()).equals(r.timeSlot()))
          .map(s -> String.format("%02d:00", s.hour())).toList();
      if (hours.isEmpty()) continue;
      String name = c.venueName().equals(c.getName()) ? c.getName() : c.venueName() + " · " + c.getName();
      out.add(new FreeCourt(c.getId(), name, c.getArea(), hours.subList(0, Math.min(4, hours.size()))));
    }
    return out;
  }

  // ---------- lời mời ----------

  /** Chủ tin mời một người chơi (to), hoặc người khác xin ghép vào tin (to = chủ tin). */
  @Transactional
  public void invite(long requestId, Account from, long toId, String message) {
    invite(requestId, from, toId, message, null);
  }

  /**
   * Như trên. Tin set kèo đấu đội chỉ gặp một đội khác: người đăng không mời từng người chơi, đội khác "thách đấu" bằng cách
   * xin ghép và khai số người của đội mình (mặc định lấy từ tin set kèo của họ cùng môn, cùng ngày).
   */
  @Transactional
  public void invite(long requestId, Account from, long toId, String message, Integer teamPlayers) {
    customer(from);
    Request r = get(requestId);
    if (!isOpen(r)) throw new IllegalArgumentException("Tin này đã đóng hoặc đã qua ngày chơi.");
    boolean author = r.authorId() == from.getId();
    if (author && opponent(r))
      throw new IllegalArgumentException("Set kèo đấu đội chỉ gặp một đội khác: bấm “Thách đấu” ở tin của đội đó, hoặc chờ đội khác thách đấu bạn.");
    Integer team = null;
    if (opponent(r)) {
      team = teamPlayers != null ? teamPlayers : ownTeamSize(from, r);
      if (team == null || team < 1 || team > MAX_PLAYERS) throw new IllegalArgumentException("Nhập số người của đội bạn (1 đến " + MAX_PLAYERS + ").");
    }
    if (!author && toId != r.authorId()) throw new AccessDeniedException("Chỉ xin ghép được với người đăng tin.");
    if (toId == from.getId()) throw new IllegalArgumentException("Không tự mời chính mình.");
    if (author) {
      Integer profile = db.queryForObject("select count(*) from player_profiles p join accounts a on a.id=p.account_id where p.account_id=? and p.open_to_match=true"
          + " and a.locked=false and a.deleted_at is null", Integer.class, toId);
      if (profile == null || profile == 0) throw new IllegalArgumentException("Người này không nhận lời mời ghép đội.");
    }
    Integer existing = db.queryForObject("select count(*) from team_invites where request_id=? and ((from_id=? and to_id=?) or (from_id=? and to_id=?))",
        Integer.class, requestId, from.getId(), toId, toId, from.getId());
    if (existing != null && existing > 0) throw new IllegalArgumentException("Hai bạn đã có lời mời trong tin này.");
    Integer pending = db.queryForObject("select count(*) from team_invites where request_id=? and status='PENDING'", Integer.class, requestId);
    if (pending != null && pending >= 30) throw new IllegalArgumentException("Tin này đang có nhiều lời mời chờ trả lời.");
    try {
      db.update("insert into team_invites(request_id,from_id,to_id,status,message,team_players,created_at) values (?,?,?,'PENDING',?,?,?)",
          requestId, from.getId(), toId, text(message, 200, "Lời nhắn"), team, Timestamp.valueOf(booking.now()));
    } catch (DuplicateKeyException e) {
      throw new IllegalArgumentException("Hai bạn đã có lời mời trong tin này.");
    }
    String name = Optional.ofNullable(AssistantLookupService.givenName(from.getName())).orElse("Một người chơi");
    notifyAccount(toId, opponent(r)
        ? name + " (đội " + team + " người) thách đấu tin set kèo " + r.sport() + " " + r.dateLabel() + " của bạn. Vào xem và nhận lời!"
        : author
        ? name + " mời bạn ghép đội " + r.sport() + " " + r.dateLabel() + ", " + r.timeLabel().toLowerCase(Locale.ROOT) + ". Vào xem và trả lời!"
        : name + " xin ghép vào tin " + r.kindLabel().toLowerCase(Locale.ROOT) + " " + r.sport() + " " + r.dateLabel() + " của bạn. Vào xem và trả lời!",
        "/teammates/" + requestId);
  }

  @Transactional
  public void decide(long inviteId, Account viewer, boolean accept) {
    if (viewer == null) throw new AccessDeniedException("Đăng nhập để trả lời lời mời.");
    var rows = db.queryForList("select request_id,from_id,to_id,status from team_invites where id=?", inviteId);
    if (rows.isEmpty()) throw new NotFoundException("Không tìm thấy lời mời.");
    var row = rows.get(0);
    long requestId = ((Number) row.get("request_id")).longValue(), fromId = ((Number) row.get("from_id")).longValue(), toId = ((Number) row.get("to_id")).longValue();
    if (toId != viewer.getId()) throw new AccessDeniedException("Chỉ người nhận được trả lời lời mời.");
    if (!"PENDING".equals(row.get("status"))) throw new IllegalArgumentException("Lời mời này đã được trả lời.");
    Request r = get(requestId);
    if (accept && !isOpen(r)) throw new IllegalArgumentException("Tin này đã đóng hoặc đã qua ngày chơi.");
    if (accept && accepted(r) >= capacity(r))
      throw new IllegalArgumentException(opponent(r) ? "Tin này đã có đội đối thủ." : "Tin này đã đủ người.");
    db.update("update team_invites set status=?,decided_at=? where id=? and status='PENDING'", accept ? "ACCEPTED" : "DECLINED",
        Timestamp.valueOf(booking.now()), inviteId);
    String name = Optional.ofNullable(AssistantLookupService.givenName(viewer.getName())).orElse("Người chơi");
    notifyAccount(fromId, accept
        ? name + (opponent(r) ? " đã nhận kèo đấu đội " : " đã đồng ý ghép đội ") + r.sport() + " " + r.dateLabel()
          + ". Mở tin để vào nhóm chat, xem số điện thoại và đặt sân."
        : name + (opponent(r) ? " đã từ chối kèo đấu đội " : " đã từ chối lời mời ghép đội ") + r.sport() + " " + r.dateLabel() + ".", "/teammates/" + requestId);
    if (!accept) return;
    if (accepted(r) >= capacity(r)) fill(r, opponent(r) ? "đã có đội đối thủ" : "đã đủ người");
    if (opponent(r)) {
      // Đội vừa được nhận kèo cũng thôi tìm đối thủ: tin set kèo của họ cùng môn, cùng ngày đóng lại.
      long other = fromId == r.authorId() ? toId : fromId;
      for (Request own : db.query(REQUEST_SELECT + " where r.author_id=? and r.kind='OPPONENT' and r.status='OPEN' and r.sport=? and r.play_date=?",
          (rs, i) -> request(rs), other, r.sport(), Date.valueOf(r.date())))
        fill(own, "đã có đội đối thủ");
    }
  }

  private static boolean opponent(Request r) { return "OPPONENT".equals(r.kind()); }

  /** Số lời mời đã đồng ý được nhận: tìm đồng đội nhận đúng số người cần, set kèo nhận một đội. */
  private static int capacity(Request r) { return opponent(r) ? 1 : r.players(); }

  private int accepted(Request r) {
    Integer n = db.queryForObject("select count(*) from team_invites where request_id=? and status='ACCEPTED'", Integer.class, r.id());
    return n == null ? 0 : n;
  }

  /** Số người đội của người thách đấu, lấy từ tin set kèo đang mở của họ cùng môn, cùng ngày. */
  private Integer ownTeamSize(Account a, Request r) {
    List<Integer> own = db.queryForList("select players from team_requests where author_id=? and kind='OPPONENT' and status='OPEN' and sport=? and play_date=?"
        + " order by id desc", Integer.class, a.getId(), r.sport(), Date.valueOf(r.date()));
    return own.isEmpty() ? null : own.get(0);
  }

  /** Tin đã đủ (đủ người / đã có đối thủ): đóng tin, từ chối các lời mời còn chờ và báo người đã gửi. */
  private void fill(Request r, String why) {
    db.update("update team_requests set status='CLOSED' where id=? and status='OPEN'", r.id());
    var waiting = db.queryForList("select from_id,to_id from team_invites where request_id=? and status='PENDING'", r.id());
    db.update("update team_invites set status='DECLINED',decided_at=? where request_id=? and status='PENDING'", Timestamp.valueOf(booking.now()), r.id());
    for (var w : waiting) {
      long from = ((Number) w.get("from_id")).longValue(), to = ((Number) w.get("to_id")).longValue();
      notifyAccount(from == r.authorId() ? to : from, "Tin " + r.kindLabel().toLowerCase(Locale.ROOT) + " " + r.sport() + " " + r.dateLabel() + " " + why
          + " nên lời mời giữa bạn và " + r.authorName() + " đã tự đóng.", "/teammates/" + r.id());
    }
  }

  /** Lời mời của tin: chủ tin thấy tất cả, người khác chỉ thấy lời mời của mình. Số điện thoại chỉ hiện khi đã đồng ý. */
  @Transactional(readOnly = true)
  public List<Invite> invites(Request r, Account viewer) {
    if (viewer == null) return List.of();
    boolean author = r.authorId() == viewer.getId();
    return db.query("select i.id,i.request_id,i.from_id,f.name,i.to_id,t.name,i.status,i.message,i.created_at,f.phone,t.phone,i.team_players from team_invites i"
        + " join accounts f on f.id=i.from_id join accounts t on t.id=i.to_id where i.request_id=? and (?=true or i.from_id=? or i.to_id=?) order by i.id",
        (rs, i) -> {
          long from = rs.getLong(3), to = rs.getLong(5);
          boolean accepted = "ACCEPTED".equals(rs.getString(7));
          String otherPhone = from == viewer.getId() ? rs.getString(11) : to == viewer.getId() ? rs.getString(10) : null;
          return new Invite(rs.getLong(1), rs.getLong(2), from, given(rs.getString(4)), to, given(rs.getString(6)), rs.getString(7), rs.getString(8),
              rs.getTimestamp(9).toLocalDateTime(), accepted ? otherPhone : null, rs.getObject(12, Integer.class));
        }, r.id(), author, viewer.getId(), viewer.getId());
  }

  /** Lời mời đang chờ bạn trả lời, ở mọi tin. */
  @Transactional(readOnly = true)
  public List<Invite> inbox(Account viewer) {
    if (viewer == null) return List.of();
    return db.query("select i.id,i.request_id,i.from_id,f.name,i.to_id,t.name,i.status,i.message,i.created_at,i.team_players from team_invites i"
        + " join accounts f on f.id=i.from_id join accounts t on t.id=i.to_id join team_requests r on r.id=i.request_id"
        + " where i.to_id=? and i.status='PENDING' and r.status='OPEN' and r.play_date>=? order by i.id desc",
        (rs, i) -> new Invite(rs.getLong(1), rs.getLong(2), rs.getLong(3), given(rs.getString(4)), rs.getLong(5), given(rs.getString(6)),
            rs.getString(7), rs.getString(8), rs.getTimestamp(9).toLocalDateTime(), null, rs.getObject(10, Integer.class)), viewer.getId(), Date.valueOf(booking.today()));
  }

  // ---------- đánh giá sau buổi chơi ----------

  /** Người đã chơi cùng bạn trong 14 ngày qua mà bạn chưa đánh giá. */
  @Transactional(readOnly = true)
  public List<PendingRating> pendingRatings(Account viewer) {
    if (viewer == null) return List.of();
    LocalDate today = booking.today();
    int hour = booking.now().getHour();
    List<PendingRating> out = new ArrayList<>();
    // Lời mời đã đồng ý, ngày chơi đã qua.
    db.query("select i.id,case when i.from_id=? then i.to_id else i.from_id end other,case when i.from_id=? then t.name else f.name end,r.sport,r.play_date"
        + " from team_invites i join team_requests r on r.id=i.request_id join accounts f on f.id=i.from_id join accounts t on t.id=i.to_id"
        + " where i.status='ACCEPTED' and (i.from_id=? or i.to_id=?) and r.play_date<? and r.play_date>=?"
        + " and not exists (select 1 from player_ratings g where g.invite_id=i.id and g.rater_id=?) order by r.play_date desc",
        rs -> {
          out.add(new PendingRating("invite", rs.getLong(1), rs.getLong(2), given(rs.getString(3)),
              "Ghép đội " + rs.getString(4) + " " + rs.getDate(5).toLocalDate().format(DAY)));
        }, viewer.getId(), viewer.getId(), viewer.getId(), viewer.getId(), Date.valueOf(today), Date.valueOf(today.minusDays(RATE_DAYS)), viewer.getId());
    // Cùng vào một kèo giao lưu đã chơi xong (cả hai đã được xác nhận chỗ).
    db.query("select m.id,o.account_id,a.name,c.sport,m.play_date from play_matches m join courts c on c.id=m.court_id"
        + " join play_match_members me on me.match_id=m.id and me.account_id=? and me.status='ACCEPTED'"
        + " join play_match_members o on o.match_id=m.id and o.account_id<>? and o.status='ACCEPTED' join accounts a on a.id=o.account_id"
        + " where (m.play_date<? or (m.play_date=? and m.end_hour<=?)) and m.play_date>=?"
        + " and not exists (select 1 from player_ratings g where g.match_id=m.id and g.rater_id=? and g.rated_id=o.account_id) order by m.play_date desc limit 30",
        rs -> {
          out.add(new PendingRating("match", rs.getLong(1), rs.getLong(2), given(rs.getString(3)),
              "Kèo " + rs.getString(4) + " " + rs.getDate(5).toLocalDate().format(DAY)));
        }, viewer.getId(), viewer.getId(), Date.valueOf(today), Date.valueOf(today), hour, Date.valueOf(today.minusDays(RATE_DAYS)), viewer.getId());
    return out;
  }

  @Transactional
  public void rate(Account viewer, String source, long refId, long ratedId, boolean positive) {
    customer(viewer);
    boolean allowed = pendingRatings(viewer).stream().anyMatch(p -> p.source().equals(source) && p.refId() == refId && p.ratedId() == ratedId);
    if (!allowed) throw new IllegalArgumentException("Bạn chỉ đánh giá được người đã chơi cùng, mỗi người một lần.");
    try {
      db.update("insert into player_ratings(rater_id,rated_id,match_id,invite_id,positive,created_at) values (?,?,?,?,?,?)",
          viewer.getId(), ratedId, "match".equals(source) ? refId : null, "invite".equals(source) ? refId : null, positive, Timestamp.valueOf(booking.now()));
    } catch (DuplicateKeyException e) {
      throw new IllegalArgumentException("Bạn đã đánh giá người này rồi.");
    }
  }

  // ---------- nhóm: thành viên, chat nhóm, đặt sân chia tiền ----------

  public static final int MAX_MESSAGE = 1000;
  /** Nhóm chat còn hiện bấy nhiêu ngày sau ngày chơi. */
  public static final int CHAT_DAYS_AFTER = 7;

  public record Member(long accountId, String name, boolean author) {}

  private static final String MESSAGES_AFTER = "select m.id,a.name,m.sender_id,m.content,m.created_at from team_messages m"
      + " join accounts a on a.id=m.sender_id where m.request_id=? and m.id>? order by m.id limit 100";
  private static final String MESSAGES_LATEST = "select m.id,a.name,m.sender_id,m.content,m.created_at from team_messages m"
      + " join accounts a on a.id=m.sender_id where m.request_id=? order by m.id desc limit 50";

  /** Thành viên nhóm: chủ tin và những người có lời mời đã đồng ý (mọi lời mời đều có chủ tin ở một đầu). */
  public List<Member> members(Request r) {
    Map<Long, Member> out = new LinkedHashMap<>();
    out.put(r.authorId(), new Member(r.authorId(), r.authorName(), true));
    db.query("select a.id,a.name from team_invites i join accounts a on a.id=(case when i.from_id=? then i.to_id else i.from_id end)"
        + " where i.request_id=? and i.status='ACCEPTED' and a.deleted_at is null order by i.decided_at,i.id",
        rs -> { out.putIfAbsent(rs.getLong(1), new Member(rs.getLong(1), given(rs.getString(2)), false)); }, r.authorId(), r.id());
    return new ArrayList<>(out.values());
  }

  public boolean isMember(Request r, Account a) {
    return a != null && members(r).stream().anyMatch(x -> x.accountId() == a.getId());
  }

  /** Nhóm có từ hai người (đã có người đồng ý ghép). */
  public boolean hasGroup(Request r) { return members(r).size() >= 2; }

  private Request groupOf(long requestId, Account viewer) {
    Request r = get(requestId);
    if (!isMember(r, viewer) || !hasGroup(r)) throw new AccessDeniedException("Chỉ thành viên nhóm (chủ tin và người đã đồng ý ghép) mới vào nhóm chat.");
    return r;
  }

  /** Nhóm chat ghép đội của người xem, cho khung Chat Sân Nhà; nhóm hết hiện sau ngày chơi {@link #CHAT_DAYS_AFTER} ngày. */
  @Transactional(readOnly = true)
  public List<PlayMatchService.Group> chats(Account viewer) {
    if (viewer == null) return List.of();
    List<Long> ids = db.queryForList("select distinct r.id from team_requests r join team_invites i on i.request_id=r.id and i.status='ACCEPTED'"
        + " where (r.author_id=? or i.from_id=? or i.to_id=?) and r.play_date>=? order by r.id desc limit 20", Long.class,
        viewer.getId(), viewer.getId(), viewer.getId(), Date.valueOf(booking.today().minusDays(CHAT_DAYS_AFTER)));
    List<PlayMatchService.Group> out = new ArrayList<>();
    for (Long id : ids) {
      Request r = get(id);
      if (!isMember(r, viewer)) continue;
      String state = matches.latestForTeam(r.id()).filter(v -> !"CLOSED".equals(v.state())).map(PlayMatchService.View::stateLabel)
          .orElse(members(r).size() + " người");
      out.add(new PlayMatchService.Group(r.id(), r.kindLabel() + " " + r.sport() + (blank(r.area()) ? "" : " · " + r.area()),
          r.dateLabel() + " · " + r.timeLabel(), r.authorId() == viewer.getId(), state));
    }
    return out;
  }

  @Transactional(readOnly = true)
  public List<PlayMatchService.Line> messages(long requestId, Account viewer, long after) {
    groupOf(requestId, viewer);
    List<PlayMatchService.Line> rows = after > 0
        ? db.query(MESSAGES_AFTER, (rs, i) -> line(rs, viewer), requestId, after)
        : new ArrayList<>(db.query(MESSAGES_LATEST, (rs, i) -> line(rs, viewer), requestId));
    if (after <= 0) Collections.reverse(rows);
    return rows;
  }

  private static PlayMatchService.Line line(java.sql.ResultSet rs, Account viewer) throws java.sql.SQLException {
    return new PlayMatchService.Line(rs.getLong(1), given(rs.getString(2)), rs.getLong(3) == viewer.getId(), rs.getString(4),
        rs.getTimestamp(5).toLocalDateTime().atZone(AppConstants.ZONE).toInstant().toString());
  }

  @Transactional
  public PlayMatchService.Line post(long requestId, Account viewer, String content) {
    Request r = groupOf(requestId, viewer);
    if (r.date().isBefore(booking.today().minusDays(CHAT_DAYS_AFTER))) throw new IllegalArgumentException("Nhóm chat này đã đóng.");
    String body = text(content, MAX_MESSAGE, "Tin nhắn");
    if (body == null) throw new IllegalArgumentException("Tin nhắn trống.");
    return insertMessage(requestId, viewer, body);
  }

  private PlayMatchService.Line insertMessage(long requestId, Account sender, String body) {
    var at = booking.now();
    var key = new GeneratedKeyHolder();
    db.update(c -> {
      PreparedStatement ps = c.prepareStatement("insert into team_messages(request_id,sender_id,content,created_at) values (?,?,?,?)", Statement.RETURN_GENERATED_KEYS);
      ps.setLong(1, requestId);
      ps.setLong(2, sender.getId());
      ps.setString(3, body);
      ps.setTimestamp(4, Timestamp.valueOf(at));
      return ps;
    }, key);
    return new PlayMatchService.Line(Objects.requireNonNull(key.getKey()).longValue(), given(sender.getName()), true, body,
        at.atZone(AppConstants.ZONE).toInstant().toString());
  }

  /** Lượt đặt sân chia tiền gần nhất của nhóm (đang giữ, đã chốt hoặc đã hủy). */
  @Transactional(readOnly = true)
  public Optional<PlayMatchService.View> groupBooking(Request r) { return matches.latestForTeam(r.id()); }

  /**
   * Một thành viên đặt sân cho cả nhóm: giữ sân và chia đều tiền sân cho mọi thành viên, mỗi người chuyển phần mình cho chủ sân
   * (xem {@link PlayMatchService#createForTeam}). Tin ghép đội đóng lại (không nhận thêm người) và nhóm chat nhận một dòng báo.
   */
  @Transactional
  public long bookForGroup(long requestId, Account viewer, long courtId, int startHour, int hours) {
    customer(viewer);
    Request r = groupOf(requestId, viewer);
    if (r.date().isBefore(booking.today())) throw new IllegalArgumentException("Ngày chơi của tin đã qua.");
    if (matches.activeForTeam(r.id()).isPresent()) throw new IllegalArgumentException("Nhóm đang có sân giữ hoặc đã chốt; hủy lượt đó trước khi đặt sân khác.");
    Court c = booking.requireCourt(courtId);
    if (!r.sport().equals(c.getSport())) throw new IllegalArgumentException("Chọn sân " + r.sport() + " cho đúng môn của nhóm.");
    if (hours < 1 || hours > PlayMatchService.MAX_HOURS) throw new IllegalArgumentException("Chọn từ 1 đến " + PlayMatchService.MAX_HOURS + " tiếng.");
    List<Account> group = members(r).stream().map(x -> em.find(Account.class, x.accountId())).filter(Objects::nonNull).toList();
    Account organizer = em.find(Account.class, viewer.getId());
    PlayMatch m = matches.createForTeam(organizer, r.id(), group, courtId, r.date(), startHour, startHour + hours);
    db.update("update team_requests set status='CLOSED' where id=?", r.id());
    insertMessage(r.id(), organizer, "📅 Mình đã giữ " + c.getName() + " " + r.dateLabel() + " " + startHour + "h–" + (startHour + hours) + "h cho nhóm, "
        + Vnd.format(m.getTotalAmount()) + " chia " + group.size() + " người = " + Vnd.format(m.getCostPerPerson()) + "/người. Mọi người vào trang đặt sân quét QR chuyển phần mình cho chủ sân trong "
        + PlayMatchService.PAY_MINUTES + " phút nhé.");
    return m.getId();
  }

  // ---------- tiện ích ----------

  private void notifyAccount(long accountId, String message, String link) {
    Notification n = new Notification();
    n.setAccount(em.getReference(Account.class, accountId));
    n.setMessage(message.length() > 300 ? message.substring(0, 300) : message);
    n.setLink(link);
    n.setCreatedAt(booking.now());
    notifications.save(n);
  }

  private static String given(String name) { String g = AssistantLookupService.givenName(name); return g == null ? "Người chơi" : g; }
  private static boolean blank(String s) { return s == null || s.isBlank(); }
  private static String nz(String s) { return s == null ? "" : s; }
  static List<String> split(String csv) { return csv == null || csv.isBlank() ? List.of() : List.of(csv.split(",")); }

  private static String text(String value, int max, String field) {
    if (value == null || value.isBlank()) return null;
    String v = value.strip();
    if (v.length() > max) throw new IllegalArgumentException(field + " tối đa " + max + " ký tự.");
    if (v.chars().anyMatch(ch -> Character.isISOControl(ch) && ch != '\n')) throw new IllegalArgumentException(field + " có ký tự không hợp lệ.");
    return v;
  }
}
