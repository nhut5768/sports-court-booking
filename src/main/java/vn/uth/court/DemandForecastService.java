package vn.uth.court;

import java.sql.Date;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dự báo nhu cầu đặt sân cho chủ sân, từ lịch sử 3 tuần gần nhất của chính các sân đó: tỉ lệ kín của từng
 * (thứ, giờ) là trung bình có trọng số, tuần gần đây nặng hơn (tuần trước 3 phần, 2 tuần trước 2 phần, 3 tuần trước 1 phần).
 * Đây là thống kê theo lịch sử, không phải mô hình học máy; dữ liệu ít thì báo chưa đủ để dự báo.
 */
@Service
public class DemandForecastService {
  public static final int WEEKS = 3;
  public static final int DAYS_AHEAD = 7;
  /** Dưới số lượt đặt này trong 3 tuần thì chưa dự báo. */
  public static final int MIN_BOOKINGS = 10;
  public static final int HIGH = 70, LOW = 25;
  public static final List<String> WEEKDAYS = List.of("T2", "T3", "T4", "T5", "T6", "T7", "CN");

  /** Một ô của bản đồ nhiệt: tỉ lệ kín dự kiến 0–100. */
  public record Cell(int percent) {
    public String level() { return percent >= HIGH ? "high" : percent >= 40 ? "mid" : percent >= LOW ? "low" : "quiet"; }
  }
  public record Row(int hour, List<Cell> cells) {
    public String label() { return String.format("%02d:00", hour); }
  }
  /** Một giờ trong 7 ngày tới: dự kiến bao nhiêu % sân kín, hiện đã đặt bao nhiêu sân. */
  public record Hour(int hour, int expected, int booked, int courts) {
    public String label() { return String.format("%02d:00", hour); }
    public int free() { return Math.max(0, courts - booked); }
  }
  public record Day(LocalDate date, String weekday, List<Hour> busy, List<Hour> quiet, int expectedBookings, int bookedNow) {}
  public record Forecast(boolean enoughData, int historyBookings, int courtCount, List<Row> heatmap, List<Day> days, List<String> tips) {}
  public record Option(Long id, String name) {}

  private static final String PAST_BOOKINGS = "select play_date,start_hour from bookings where court_id in (:ids)"
      + " and play_date>=:from and play_date<:to and status<>'CANCELLED'";
  private static final String PAST_MATCHES = "select play_date,start_hour from blocked_slots where match_id is not null"
      + " and court_id in (:ids) and play_date>=:from and play_date<:to";
  private static final String HELD_BOOKINGS = "select play_date,start_hour from bookings where court_id in (:ids)"
      + " and play_date>=:from and play_date<:to and active_slot_key is not null";
  private static final String HELD_BLOCKS = "select play_date,start_hour from blocked_slots where court_id in (:ids)"
      + " and play_date>=:from and play_date<:to";

  private final JdbcTemplate db;
  private final NamedParameterJdbcTemplate named;
  private final BookingService booking;

  public DemandForecastService(JdbcTemplate db, BookingService booking) {
    this.db = db;
    this.named = new NamedParameterJdbcTemplate(db);
    this.booking = booking;
  }

  @Transactional(readOnly = true)
  public List<Option> courts(Account owner) {
    return db.query("select c.id,c.name,v.name from courts c left join venues v on v.id=c.venue_id where c.owner_id=? and c.deleted_at is null order by c.id",
        (rs, i) -> {
          String court = rs.getString(2);
          String venue = rs.getString(3);
          return new Option(rs.getLong(1), venue == null || venue.equals(court) ? court : venue + " · " + court);
        },
        owner.getId());
  }

  @Transactional(readOnly = true)
  public Forecast forecast(Account owner, Long courtId) {
    List<Long> courtIds = courts(owner).stream().map(Option::id).filter(id -> courtId == null || id.equals(courtId)).toList();
    if (courtIds.isEmpty()) return new Forecast(false, 0, 0, List.of(), List.of(), List.of("Bạn chưa có sân nào để dự báo."));
    int open = 24, close = 0;
    for (Long id : courtIds) {
      Court c = booking.requireCourt(id);
      open = Math.min(open, c.getOpenHour());
      close = Math.max(close, c.getCloseHour());
    }
    LocalDate today = booking.today();
    LocalDate from = today.minusWeeks(WEEKS);
    // Lượt đặt đã giữ sân (kể cả đã chơi xong); bỏ đơn hủy và đơn quá hạn giữ chỗ. Lịch khóa cho kèo giao lưu cũng tính là kín.
    Map<String, Object> params = Map.of("ids", courtIds, "from", Date.valueOf(from), "to", Date.valueOf(today));
    double[][] weighted = new double[7][24];
    int[] history = {0};
    RowCallbackHandler past = rs -> { add(weighted, rs.getDate(1).toLocalDate(), rs.getInt(2), today); history[0]++; };
    named.query(PAST_BOOKINGS, params, past);
    named.query(PAST_MATCHES, params, past);
    // Tổng trọng số của 3 tuần = 3+2+1 = 6 (mỗi thứ xuất hiện đúng một lần mỗi tuần).
    double totalWeight = WEEKS * (WEEKS + 1) / 2.0;
    int courts = courtIds.size();
    int[][] percent = new int[7][24];
    for (int d = 0; d < 7; d++)
      for (int h = 0; h < 24; h++)
        percent[d][h] = (int) Math.round(Math.min(100, 100.0 * weighted[d][h] / (totalWeight * courts)));
    List<Row> heatmap = new ArrayList<>();
    for (int h = open; h < close; h++) {
      List<Cell> cells = new ArrayList<>();
      for (int d = 0; d < 7; d++) cells.add(new Cell(percent[d][h]));
      heatmap.add(new Row(h, cells));
    }
    boolean enough = history[0] >= MIN_BOOKINGS;

    // 7 ngày tới: so dự kiến với số sân đã đặt hiện tại.
    Map<String, Object> next = Map.of("ids", courtIds, "from", Date.valueOf(today), "to", Date.valueOf(today.plusDays(DAYS_AHEAD)));
    Map<String, Integer> bookedNow = new HashMap<>();
    RowCallbackHandler held = rs -> bookedNow.merge(rs.getDate(1).toLocalDate() + ":" + rs.getInt(2), 1, Integer::sum);
    named.query(HELD_BOOKINGS, next, held);
    named.query(HELD_BLOCKS, next, held);
    List<Day> days = new ArrayList<>();
    int nowHour = booking.now().getHour();
    for (int i = 0; i < DAYS_AHEAD; i++) {
      LocalDate date = today.plusDays(i);
      int d = date.getDayOfWeek().getValue() - 1;
      List<Hour> hours = new ArrayList<>();
      int expected = 0, booked = 0;
      for (int h = open; h < close; h++) {
        if (i == 0 && h <= nowHour) continue;
        int b = Math.min(courts, bookedNow.getOrDefault(date + ":" + h, 0));
        hours.add(new Hour(h, percent[d][h], b, courts));
        expected += Math.round(percent[d][h] * courts / 100f);
        booked += b;
      }
      List<Hour> busy = hours.stream().filter(x -> x.expected() >= HIGH).sorted(Comparator.comparingInt((Hour x) -> -x.expected())).limit(3).toList();
      List<Hour> quiet = hours.stream().filter(x -> x.expected() < LOW && x.free() > 0).sorted(Comparator.comparingInt(Hour::expected)).limit(3).toList();
      days.add(new Day(date, WEEKDAYS.get(d), busy, quiet, expected, booked));
    }

    List<String> tips = new ArrayList<>();
    if (!enough) {
      tips.add("Mới có " + history[0] + " lượt đặt trong " + WEEKS + " tuần qua, cần ít nhất " + MIN_BOOKINGS + " lượt để dự báo đáng tin. Bảng dưới vẫn hiện số liệu hiện có.");
    } else {
      int[] peak = peak(percent, open, close, true), low = peak(percent, open, close, false);
      tips.add("Khung đông nhất: " + WEEKDAYS.get(peak[0]) + " " + String.format("%02d:00", peak[1]) + " (khoảng " + percent[peak[0]][peak[1]]
          + "% sân kín). Giữ giá giờ cao điểm, có thể tăng nhẹ nếu khung này luôn kín.");
      tips.add("Khung vắng nhất: " + WEEKDAYS.get(low[0]) + " " + String.format("%02d:00", low[1]) + " (khoảng " + percent[low[0]][low[1]]
          + "%). Thử mở kèo giao lưu hoặc giảm giá giờ thấp điểm để kéo khách.");
      long quietSoon = days.stream().mapToLong(x -> x.quiet().size()).sum();
      if (quietSoon > 0) tips.add("7 ngày tới có " + quietSoon + " khung dự kiến vắng mà vẫn còn sân trống, xem danh sách bên dưới.");
    }
    return new Forecast(enough, history[0], courts, heatmap, days, tips);
  }

  private static void add(double[][] weighted, LocalDate date, int hour, LocalDate today) {
    if (hour < 0 || hour > 23) return;
    long weeksAgo = (ChronoUnit.DAYS.between(date, today) - 1) / 7; // 0 = tuần vừa qua
    if (weeksAgo < 0 || weeksAgo >= WEEKS) return;
    weighted[date.getDayOfWeek().getValue() - 1][hour] += WEEKS - weeksAgo;
  }

  private static int[] peak(int[][] percent, int open, int close, boolean highest) {
    int[] best = {0, open};
    for (int d = 0; d < 7; d++)
      for (int h = open; h < close; h++)
        if (highest ? percent[d][h] > percent[best[0]][best[1]] : percent[d][h] < percent[best[0]][best[1]]) best = new int[] {d, h};
    return best;
  }

  static String weekday(DayOfWeek d) { return WEEKDAYS.get(d.getValue() - 1); }
}
