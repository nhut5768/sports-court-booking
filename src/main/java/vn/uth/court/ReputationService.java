package vn.uth.court;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Độ uy tín người chơi, tính lại mỗi lần đọc từ dữ liệu có sẵn (không lưu điểm):
 * trận đã chơi xong, lần hủy sát giờ (mất tiền, không được hoàn), lần chủ sân báo không đến,
 * và đánh giá 👍/👎 của người đã chơi cùng (kèo giao lưu hoặc lời mời ghép đã nhận).
 * Người khác chỉ thấy mức (Rất uy tín, Uy tín...), không thấy điểm và chi tiết.
 */
@Service
public class ReputationService {
  public static final int BASE = 70;
  /** Dưới số lần này thì là "Người mới": chưa đủ dữ liệu để xếp mức. */
  public static final int MIN_ACTIVITY = 3;

  public record Score(long accountId, int completed, int noShows, int lateCancels, int thumbsUp, int thumbsDown, int value) {
    public int activity() { return completed + noShows + lateCancels + thumbsUp + thumbsDown; }
    public String tier() {
      if (activity() < MIN_ACTIVITY) return "NEW";
      if (value >= 85) return "TOP";
      if (value >= 70) return "GOOD";
      if (value >= 50) return "OK";
      return "LOW";
    }
    public String label() {
      return switch (tier()) {
        case "TOP" -> "Rất uy tín";
        case "GOOD" -> "Uy tín";
        case "OK" -> "Trung bình";
        case "LOW" -> "Cần cải thiện";
        default -> "Người mới";
      };
    }
    /** Điểm cộng khi xếp hạng gợi ý ghép đội, lấp sân. */
    public int rankBonus() {
      return switch (tier()) {
        case "TOP" -> 15;
        case "GOOD" -> 10;
        case "OK" -> 3;
        case "LOW" -> -10;
        default -> 5;
      };
    }
  }

  private final NamedParameterJdbcTemplate named;

  public ReputationService(JdbcTemplate db) { this.named = new NamedParameterJdbcTemplate(db); }

  /** Công thức: 70, +2 mỗi trận xong (tối đa +20), +2 mỗi 👍 (tối đa +10), −15 mỗi lần không đến, −6 mỗi lần hủy sát giờ, −8 mỗi 👎; giới hạn 0–100. */
  public static int value(int completed, int noShows, int lateCancels, int up, int down) {
    int v = BASE + Math.min(20, 2 * completed) + Math.min(10, 2 * up) - 15 * noShows - 6 * lateCancels - 8 * down;
    return Math.max(0, Math.min(100, v));
  }

  @Transactional(readOnly = true)
  public Score of(Long accountId) { return of(List.of(accountId)).get(accountId); }

  @Transactional(readOnly = true)
  public Map<Long, Score> of(Collection<Long> ids) {
    Map<Long, Score> out = new LinkedHashMap<>();
    if (ids == null || ids.isEmpty()) return out;
    var p = Map.of("ids", new ArrayList<>(new LinkedHashSet<>(ids)));
    Map<Long, Integer> completed = counts("select customer_id k, count(*) n from bookings where customer_id in (:ids) and status='COMPLETED'"
        + " and no_show=false and source<>'WALK_IN' group by customer_id", p);
    Map<Long, Integer> noShows = counts("select customer_id k, count(*) n from bookings where customer_id in (:ids) and no_show=true"
        + " and source<>'WALK_IN' group by customer_id", p);
    // Khách tự hủy đơn đã trả tiền mà không được hoàn: hủy trong vòng 3 tiếng trước giờ chơi.
    Map<Long, Integer> late = counts("select customer_id k, count(*) n from bookings where customer_id in (:ids) and status='CANCELLED'"
        + " and deposit_forfeited=true and refund_amount is null and source<>'WALK_IN' group by customer_id", p);
    Map<Long, Integer> up = counts("select rated_id k, count(*) n from player_ratings where rated_id in (:ids) and positive=true group by rated_id", p);
    Map<Long, Integer> down = counts("select rated_id k, count(*) n from player_ratings where rated_id in (:ids) and positive=false group by rated_id", p);
    for (Long id : ids) {
      int c = completed.getOrDefault(id, 0), n = noShows.getOrDefault(id, 0), l = late.getOrDefault(id, 0);
      int u = up.getOrDefault(id, 0), d = down.getOrDefault(id, 0);
      out.put(id, new Score(id, c, n, l, u, d, value(c, n, l, u, d)));
    }
    return out;
  }

  private Map<Long, Integer> counts(String sql, Map<String, ?> p) {
    Map<Long, Integer> m = new HashMap<>();
    named.query(sql, p, rs -> { m.put(rs.getLong("k"), rs.getInt("n")); });
    return m;
  }
}
