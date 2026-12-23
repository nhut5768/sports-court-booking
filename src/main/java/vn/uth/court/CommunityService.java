package vn.uth.court;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Cộng đồng Sân Nhà: bài viết có tiêu đề, giới thiệu và tối đa 4 ảnh hoặc 1 video; thích, bình luận
 * (trả lời một cấp), báo cáo. Bài gắn với đơn đã chơi xong của chính người đăng mang nhãn "Đã chơi tại".
 */
@Service
public class CommunityService {
  public static final int MAX_TITLE = 100;
  public static final int MAX_BODY = 1000;
  public static final int MAX_COMMENT = 500;
  public static final int MAX_IMAGES = 4;
  public static final int MAX_POSTS_PER_DAY = 5;
  public static final int MAX_COMMENTS_PER_HOUR = 30;
  public static final int HIDE_AFTER_REPORTS = 3;
  public static final int PAGE_SIZE = 10;
  /** Bảng tin: :sport rỗng nghĩa là mọi môn. Câu SQL cố định, mọi giá trị đi qua tham số. */
  private static final String FEED_NEW_SQL = "select p.id from community_posts p"
      + " where p.status='VISIBLE' and (:sport='' or p.sport=:sport)"
      + " order by p.id desc limit :limit offset :offset";
  private static final String FEED_HOT_SQL = "select p.id from community_posts p"
      + " left join community_post_likes l on l.post_id=p.id and l.created_at>=:since"
      + " where p.status='VISIBLE' and (:sport='' or p.sport=:sport)"
      + " group by p.id order by count(l.id) desc, p.id desc limit :limit offset :offset";
  static final Set<Integer> LIKE_MILESTONES = Set.of(1, 10, 50, 100, 500);
  static final Map<String, String> TABS = new LinkedHashMap<>();
  static {
    TABS.put("new", "Mới nhất");
    TABS.put("hot", "Nổi bật tuần");
  }

  private final JdbcTemplate db;
  private final NamedParameterJdbcTemplate named;
  private final ImageStorageService storage;
  private final BookingService booking;
  private final AccountRepository accounts;
  private final NotificationRepository notifications;

  public CommunityService(JdbcTemplate db, ImageStorageService storage, BookingService booking,
      AccountRepository accounts, NotificationRepository notifications) {
    this.db = db;
    this.named = new NamedParameterJdbcTemplate(db);
    this.storage = storage;
    this.booking = booking;
    this.accounts = accounts;
    this.notifications = notifications;
  }

  public record Media(Long postId, String storedName, String contentType, boolean video) {
    public String url() { return "/media/posts/" + postId + "/" + storedName; }
  }

  public record Post(Long id, Long authorId, String authorName, String authorRole, String title, String body,
      String sport, Long courtId, String courtName, String courtArea, LocalDate playedDate, String status,
      LocalDateTime createdAt, long likes, long comments, boolean liked, List<Media> media) {
    public boolean ownerPost() { return "OWNER".equals(authorRole); }
    public boolean played() { return playedDate != null && courtName != null; }
    public boolean visible() { return "VISIBLE".equals(status); }
    public boolean hasVideo() { return media.stream().anyMatch(Media::video); }
    public Media cover() { return media.isEmpty() ? null : media.get(0); }
    /** Vài dòng đầu của phần giới thiệu cho thẻ bài trên bảng tin. */
    public String excerpt() { return body.length() <= 180 ? body : body.substring(0, 177).stripTrailing() + "..."; }
  }

  public record Comment(Long id, Long postId, Long parentId, Long authorId, String authorName, String authorRole,
      String body, String status, LocalDateTime createdAt, List<Comment> replies) {
    public boolean ownerComment() { return "OWNER".equals(authorRole); }
  }

  /** Đơn đã chơi xong có thể gắn vào bài để mang nhãn "Đã chơi tại". */
  public record PlayedOption(Long bookingId, String courtName, String sport, LocalDate playDate, int startHour) {
    public String label() {
      return courtName + " · " + String.format("%02d:00", startHour) + " "
          + playDate.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }
  }

  public record CourtOption(Long id, String name, String sport) {}

  public record Page(List<Post> posts, boolean hasMore) {}

  public record Activity(String message, String link, LocalDateTime createdAt, boolean unread) {}

  public record Reported(String kind, Long id, Long postId, String title, String authorName, String status,
      long reports, LocalDateTime createdAt) {}

  // ---------- quyền ----------

  /** Thích, bình luận, báo cáo: khách hoặc chủ sân đang hoạt động. */
  Account member(Account viewer) {
    var a = viewer == null ? null : accounts.findById(viewer.getId()).orElse(null);
    if (a == null || a.isLocked() || a.requiresEmailOtp())
      throw new AccessDeniedException("Đăng nhập bằng tài khoản đang hoạt động để tham gia cộng đồng.");
    if (!"CUSTOMER".equals(a.getRole()) && !"OWNER".equals(a.getRole()))
      throw new AccessDeniedException("Chỉ khách và chủ sân tham gia cộng đồng.");
    return a;
  }

  /**
   * Đăng bài: khách đang hoạt động (member() đã chặn tài khoản còn phải xác thực email), hoặc chủ sân đã được duyệt.
   * Khách tạo trước khi có OTP email vẫn đăng được, như khi họ đặt sân.
   */
  Account author(Account viewer) {
    var a = member(viewer);
    if (a.isOwner() && !a.canManageCourts())
      throw new AccessDeniedException("Chủ sân cần được duyệt hồ sơ trước khi đăng bài.");
    return a;
  }

  public boolean canPost(Account viewer) {
    try { author(viewer); return true; } catch (AccessDeniedException e) { return false; }
  }

  // ---------- đọc ----------

  public Page feed(String tab, String sport, Account viewer, int page) {
    int p = Math.max(0, Math.min(page, 200));
    var params = new MapSqlParams().put("sport", sport).put("limit", PAGE_SIZE + 1).put("offset", p * PAGE_SIZE);
    List<Long> ids;
    if ("hot".equals(tab)) {
      params.put("since", Timestamp.valueOf(booking.now().minusDays(7)));
      ids = named.queryForList(FEED_HOT_SQL, params.map, Long.class);
    } else {
      ids = named.queryForList(FEED_NEW_SQL, params.map, Long.class);
    }
    boolean more = ids.size() > PAGE_SIZE;
    return new Page(load(more ? ids.subList(0, PAGE_SIZE) : ids, viewer), more);
  }

  /** Ba bài nhiều lượt thích nhất trong 7 ngày (bài phải có ít nhất một lượt thích trong tuần). */
  public List<Post> weekTop(String sport, Account viewer) {
    var params = new MapSqlParams().put("sport", sport).put("since", Timestamp.valueOf(booking.now().minusDays(7)));
    var ids = named.queryForList("select p.id from community_posts p join community_post_likes l on l.post_id=p.id and l.created_at>=:since"
        + " where p.status='VISIBLE' and (:sport='' or p.sport=:sport)"
        + " group by p.id order by count(l.id) desc, p.id desc limit 3", params.map, Long.class);
    return load(ids, viewer);
  }

  /** Bài đang hiện ai cũng xem được; bài đã ẩn chỉ người đăng và quản trị viên xem được. */
  public Post get(Long id, Account viewer) {
    var posts = load(List.of(id), viewer);
    if (posts.isEmpty()) throw new NotFoundException("Không tìm thấy bài viết.");
    var post = posts.get(0);
    if (!post.visible() && !canModerate(post, viewer)) throw new NotFoundException("Không tìm thấy bài viết.");
    return post;
  }

  private boolean canModerate(Post post, Account viewer) {
    return viewer != null && (viewer.isAdmin() || viewer.getId().equals(post.authorId()));
  }

  public boolean canDelete(Post post, Account viewer) { return canModerate(post, viewer); }

  private List<Post> load(List<Long> ids, Account viewer) {
    if (ids.isEmpty()) return List.of();
    var params = Map.of("ids", ids);
    var media = new HashMap<Long, List<Media>>();
    named.query("select post_id,stored_name,content_type,video from community_post_media where post_id in (:ids) order by post_id,sort_order,id",
        params, rs -> {
          long postId = rs.getLong("post_id");
          media.computeIfAbsent(postId, k -> new ArrayList<>())
              .add(new Media(postId, rs.getString("stored_name"), rs.getString("content_type"), rs.getBoolean("video")));
        });
    Set<Long> liked = viewer == null ? Set.of() : new HashSet<>(named.queryForList(
        "select post_id from community_post_likes where account_id=:viewer and post_id in (:ids)",
        Map.of("viewer", viewer.getId(), "ids", ids), Long.class));
    var rows = named.query("select p.id,p.author_id,a.name author_name,a.role author_role,p.title,p.body,p.sport,p.court_id,"
        + "c.name court_name,c.area court_area,b.play_date,p.status,p.created_at,"
        + "(select count(*) from community_post_likes l where l.post_id=p.id) likes,"
        + "(select count(*) from community_comments m where m.post_id=p.id and m.status='VISIBLE') comments"
        + " from community_posts p join accounts a on a.id=p.author_id left join courts c on c.id=p.court_id"
        + " left join bookings b on b.id=p.played_booking_id where p.id in (:ids)", params,
        (rs, n) -> new Post(rs.getLong("id"), rs.getLong("author_id"), rs.getString("author_name"),
            rs.getString("author_role"), rs.getString("title"), rs.getString("body"), rs.getString("sport"),
            (Long) rs.getObject("court_id", Long.class), rs.getString("court_name"), rs.getString("court_area"),
            rs.getObject("play_date", LocalDate.class), rs.getString("status"),
            rs.getTimestamp("created_at").toLocalDateTime(), rs.getLong("likes"), rs.getLong("comments"),
            liked.contains(rs.getLong("id")), media.getOrDefault(rs.getLong("id"), List.of())));
    // Giữ đúng thứ tự của danh sách id (mới nhất hoặc nổi bật).
    var byId = new HashMap<Long, Post>();
    for (var post : rows) byId.put(post.id(), post);
    return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
  }

  /** Bình luận đang hiện của một bài, trả lời xếp dưới bình luận gốc. */
  public List<Comment> comments(Long postId) {
    var rows = db.query("select m.id,m.post_id,m.parent_id,m.author_id,a.name author_name,a.role author_role,m.body,m.status,m.created_at"
        + " from community_comments m join accounts a on a.id=m.author_id where m.post_id=? and m.status='VISIBLE' order by m.id",
        (rs, n) -> new Comment(rs.getLong("id"), rs.getLong("post_id"), (Long) rs.getObject("parent_id", Long.class),
            rs.getLong("author_id"), rs.getString("author_name"), rs.getString("author_role"), rs.getString("body"),
            rs.getString("status"), rs.getTimestamp("created_at").toLocalDateTime(), new ArrayList<>()), postId);
    var top = new LinkedHashMap<Long, Comment>();
    for (var c : rows) if (c.parentId() == null) top.put(c.id(), c);
    for (var c : rows) if (c.parentId() != null && top.containsKey(c.parentId())) top.get(c.parentId()).replies().add(c);
    return List.copyOf(top.values());
  }

  /** Đơn đã chơi xong của khách, mới nhất trước, để gắn vào bài. */
  public List<PlayedOption> playedOptions(Account viewer) {
    if (viewer == null || !"CUSTOMER".equals(viewer.getRole())) return List.of();
    return db.query("select b.id,c.name,c.sport,b.play_date,b.start_hour from bookings b join courts c on c.id=b.court_id"
        + " where b.customer_id=? and b.status='COMPLETED' and b.no_show=false order by b.play_date desc,b.start_hour desc limit 20",
        (rs, n) -> new PlayedOption(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getObject(4, LocalDate.class), rs.getInt(5)),
        viewer.getId());
  }

  /** Sân của chủ sân để gắn vào bài của chủ sân. */
  public List<CourtOption> ownCourts(Account viewer) {
    if (viewer == null || !viewer.isOwner()) return List.of();
    return db.query("select id,name,sport from courts where owner_id=? and deleted_at is null order by name",
        (rs, n) -> new CourtOption(rs.getLong(1), rs.getString(2), rs.getString(3)), viewer.getId());
  }

  /** Thông báo cộng đồng gần đây của người xem (bình luận, trả lời, lượt thích). */
  public List<Activity> activity(Account viewer) {
    if (viewer == null) return List.of();
    return db.query("select message,link,created_at,read_at from notifications where account_id=? and link like '/community/%'"
        + " order by id desc limit 5",
        (rs, n) -> new Activity(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toLocalDateTime(), rs.getTimestamp(4) == null),
        viewer.getId());
  }

  // ---------- ghi ----------

  public record Draft(String title, String body, String sport, Long bookingId, Long courtId) {}

  @Transactional
  public Long create(Account viewer, Draft draft, List<MultipartFile> files) {
    var a = author(viewer);
    String title = clean(draft.title(), MAX_TITLE, "Tiêu đề");
    String body = clean(draft.body(), MAX_BODY, "Phần giới thiệu");
    LocalDateTime now = booking.now();
    Long today = db.queryForObject("select count(*) from community_posts where author_id=? and created_at>=?",
        Long.class, a.getId(), Timestamp.valueOf(now.minusDays(1)));
    if (today >= MAX_POSTS_PER_DAY)
      throw new IllegalArgumentException("Mỗi tài khoản đăng tối đa " + MAX_POSTS_PER_DAY + " bài trong 24 giờ.");

    String sport = draft.sport() == null ? "" : draft.sport().strip();
    Long courtId = null;
    Long playedBooking = null;
    if (draft.bookingId() != null) {
      var played = playedOptions(a).stream().filter(o -> o.bookingId().equals(draft.bookingId())).findFirst()
          .orElseThrow(() -> new IllegalArgumentException("Chỉ gắn được đơn đã chơi xong của chính bạn."));
      playedBooking = played.bookingId();
      courtId = db.queryForObject("select court_id from bookings where id=?", Long.class, playedBooking);
      sport = played.sport();
    } else if (draft.courtId() != null) {
      var court = ownCourts(a).stream().filter(c -> c.id().equals(draft.courtId())).findFirst()
          .orElseThrow(() -> new IllegalArgumentException("Chủ sân chỉ gắn được sân của mình."));
      courtId = court.id();
      sport = court.sport();
    }
    if (!AppConstants.SPORTS.contains(sport)) throw new IllegalArgumentException("Chọn môn thể thao của bài viết.");

    var uploads = new ArrayList<MultipartFile>();
    if (files != null) for (var f : files) if (f != null && !f.isEmpty()) uploads.add(f);
    var prepared = new ArrayList<ImageStorageService.PostMedia>();
    for (var f : uploads) prepared.add(storage.preparePostMedia(f));
    long videos = prepared.stream().filter(ImageStorageService.PostMedia::video).count();
    if (videos > 1 || (videos == 1 && prepared.size() > 1))
      throw new IllegalArgumentException("Mỗi bài có tối đa 4 ảnh hoặc 1 video, không kèm cả hai.");
    if (prepared.size() > MAX_IMAGES) throw new IllegalArgumentException("Mỗi bài có tối đa 4 ảnh.");

    var key = new GeneratedKeyHolder();
    final Long court = courtId, played = playedBooking;
    final String s = sport;
    db.update(con -> {
      PreparedStatement ps = con.prepareStatement("insert into community_posts(author_id,title,body,sport,court_id,played_booking_id,status,created_at)"
          + " values (?,?,?,?,?,?,'VISIBLE',?)", new String[] {"id"});
      ps.setLong(1, a.getId());
      ps.setString(2, title);
      ps.setString(3, body);
      ps.setString(4, s);
      ps.setObject(5, court);
      ps.setObject(6, played);
      ps.setTimestamp(7, Timestamp.valueOf(now));
      return ps;
    }, key);
    Long id = key.getKey().longValue();
    var written = new ArrayList<String>();
    try {
      for (int i = 0; i < prepared.size(); i++) {
        var m = prepared.get(i);
        storage.writePostMedia(id, m.storedName(), uploads.get(i));
        written.add(m.storedName());
        db.update("insert into community_post_media(post_id,stored_name,content_type,video,sort_order) values (?,?,?,?,?)",
            id, m.storedName(), m.contentType(), m.video(), i);
      }
    } catch (RuntimeException e) {
      // Bài không được lưu: bỏ luôn các tệp đã ghi.
      for (String name : written) {
        try { storage.deletePostMedia(id, name); } catch (RuntimeException ignored) { /* đã ghi nhận lỗi gốc */ }
      }
      throw e;
    }
    return id;
  }

  /** Bấm tim: lần đầu là thích, bấm lại là bỏ thích. Trả về trạng thái mới và số lượt thích. */
  @Transactional
  public Map<String, Object> toggleLike(Long postId, Account viewer) {
    var a = member(viewer);
    var post = get(postId, a);
    if (!post.visible()) throw new IllegalArgumentException("Bài viết đang bị ẩn.");
    boolean liked;
    if (db.update("delete from community_post_likes where post_id=? and account_id=?", postId, a.getId()) > 0) {
      liked = false;
    } else {
      try {
        db.update("insert into community_post_likes(post_id,account_id,created_at) values (?,?,?)",
            postId, a.getId(), Timestamp.valueOf(booking.now()));
        liked = true;
      } catch (DuplicateKeyException e) {
        liked = true; // bấm hai lần cùng lúc: vẫn chỉ một lượt thích
      }
    }
    long likes = db.queryForObject("select count(*) from community_post_likes where post_id=?", Long.class, postId);
    if (liked && LIKE_MILESTONES.contains((int) Math.min(likes, Integer.MAX_VALUE)) && !post.authorId().equals(a.getId())) {
      notify(post.authorId(), "/community/" + postId,
          likes == 1 ? a.getName() + " đã thích bài \"" + post.title() + "\"."
              : "Bài \"" + post.title() + "\" đã có " + likes + " lượt thích.");
    }
    return Map.of("liked", liked, "likes", likes);
  }

  @Transactional
  public Long comment(Long postId, Long parentId, String text, Account viewer) {
    var a = member(viewer);
    var post = get(postId, a);
    if (!post.visible()) throw new IllegalArgumentException("Bài viết đang bị ẩn.");
    String body = clean(text, MAX_COMMENT, "Bình luận");
    LocalDateTime now = booking.now();
    Long recent = db.queryForObject("select count(*) from community_comments where author_id=? and created_at>=?",
        Long.class, a.getId(), Timestamp.valueOf(now.minusHours(1)));
    if (recent >= MAX_COMMENTS_PER_HOUR) throw new IllegalArgumentException("Bạn bình luận hơi nhanh, thử lại sau ít phút.");
    Long parent = null;
    Long parentAuthor = null;
    if (parentId != null) {
      var row = db.queryForList("select id,parent_id,author_id from community_comments where id=? and post_id=? and status='VISIBLE'", parentId, postId);
      if (row.isEmpty()) throw new IllegalArgumentException("Bình luận bạn trả lời không còn nữa.");
      // Chỉ một cấp trả lời: trả lời một câu trả lời thì gắn vào bình luận gốc.
      Object root = row.get(0).get("parent_id");
      parent = root == null ? parentId : ((Number) root).longValue();
      parentAuthor = ((Number) row.get(0).get("author_id")).longValue();
    }
    var key = new GeneratedKeyHolder();
    final Long p = parent;
    db.update(con -> {
      PreparedStatement ps = con.prepareStatement("insert into community_comments(post_id,parent_id,author_id,body,status,created_at)"
          + " values (?,?,?,?,'VISIBLE',?)", new String[] {"id"});
      ps.setLong(1, postId);
      ps.setObject(2, p);
      ps.setLong(3, a.getId());
      ps.setString(4, body);
      ps.setTimestamp(5, Timestamp.valueOf(now));
      return ps;
    }, key);
    Long id = key.getKey().longValue();
    String link = "/community/" + postId + "#comment-" + id;
    if (!post.authorId().equals(a.getId()))
      notify(post.authorId(), link, a.getName() + " bình luận bài \"" + post.title() + "\": " + body);
    if (parentAuthor != null && !parentAuthor.equals(a.getId()) && !parentAuthor.equals(post.authorId()))
      notify(parentAuthor, link, a.getName() + " trả lời bình luận của bạn: " + body);
    return id;
  }

  /** Người viết bình luận, người đăng bài hoặc quản trị viên xóa được bình luận (kèm các câu trả lời). */
  @Transactional
  public Long deleteComment(Long commentId, Account viewer) {
    var row = db.queryForList("select m.post_id,m.author_id,p.author_id post_author from community_comments m"
        + " join community_posts p on p.id=m.post_id where m.id=?", commentId);
    if (row.isEmpty()) throw new NotFoundException("Không tìm thấy bình luận.");
    long postId = ((Number) row.get(0).get("post_id")).longValue();
    long author = ((Number) row.get(0).get("author_id")).longValue();
    long postAuthor = ((Number) row.get(0).get("post_author")).longValue();
    if (viewer == null || !(viewer.isAdmin() || viewer.getId() == author || viewer.getId() == postAuthor))
      throw new AccessDeniedException("Bạn không xóa được bình luận này.");
    db.update("delete from community_comments where id=?", commentId);
    return postId;
  }

  /** Người đăng hoặc quản trị viên xóa bài; ảnh, video được dọn sau khi giao dịch hoàn tất. */
  @Transactional
  public void deletePost(Long postId, Account viewer) {
    var post = get(postId, viewer);
    if (!canDelete(post, viewer)) throw new AccessDeniedException("Bạn không xóa được bài viết này.");
    for (var m : post.media())
      db.update("insert into account_file_cleanup(object_key) values (?)", "posts/" + postId + "/" + m.storedName());
    db.update("delete from community_posts where id=?", postId);
  }

  /** Báo cáo bài viết. Từ 3 người báo cáo trở lên thì bài tự ẩn chờ quản trị viên xem. */
  @Transactional
  public boolean reportPost(Long postId, Account viewer) {
    var a = member(viewer);
    var post = get(postId, a);
    if (post.authorId().equals(a.getId())) throw new IllegalArgumentException("Bạn không cần báo cáo bài của chính mình.");
    try {
      db.update("insert into community_reports(post_id,reporter_id,created_at) values (?,?,?)", postId, a.getId(), Timestamp.valueOf(booking.now()));
    } catch (DuplicateKeyException e) {
      return false;
    }
    long reports = db.queryForObject("select count(*) from community_reports where post_id=?", Long.class, postId);
    if (reports >= HIDE_AFTER_REPORTS)
      db.update("update community_posts set status='HIDDEN',hidden_reason='REPORTED' where id=? and status='VISIBLE'", postId);
    return true;
  }

  @Transactional
  public Long reportComment(Long commentId, Account viewer) {
    var a = member(viewer);
    var row = db.queryForList("select post_id,author_id from community_comments where id=? and status='VISIBLE'", commentId);
    if (row.isEmpty()) throw new NotFoundException("Không tìm thấy bình luận.");
    long postId = ((Number) row.get(0).get("post_id")).longValue();
    if (((Number) row.get(0).get("author_id")).longValue() == a.getId())
      throw new IllegalArgumentException("Bạn không cần báo cáo bình luận của chính mình.");
    try {
      db.update("insert into community_reports(comment_id,reporter_id,created_at) values (?,?,?)", commentId, a.getId(), Timestamp.valueOf(booking.now()));
    } catch (DuplicateKeyException e) {
      return postId;
    }
    long reports = db.queryForObject("select count(*) from community_reports where comment_id=?", Long.class, commentId);
    if (reports >= HIDE_AFTER_REPORTS) db.update("update community_comments set status='HIDDEN' where id=?", commentId);
    return postId;
  }

  // ---------- quản trị ----------

  /** Bài và bình luận đã bị báo cáo hoặc đang ẩn, nhiều báo cáo trước. */
  public List<Reported> moderation() {
    var list = new ArrayList<Reported>();
    list.addAll(db.query("select p.id,p.title,a.name,p.status,p.created_at,(select count(*) from community_reports r where r.post_id=p.id) reports"
        + " from community_posts p join accounts a on a.id=p.author_id"
        + " where p.status='HIDDEN' or exists (select 1 from community_reports r where r.post_id=p.id)",
        (rs, n) -> new Reported("POST", rs.getLong(1), rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(6),
            rs.getTimestamp(5).toLocalDateTime())));
    list.addAll(db.query("select m.id,m.post_id,m.body,a.name,m.status,m.created_at,(select count(*) from community_reports r where r.comment_id=m.id) reports"
        + " from community_comments m join accounts a on a.id=m.author_id"
        + " where m.status='HIDDEN' or exists (select 1 from community_reports r where r.comment_id=m.id)",
        (rs, n) -> new Reported("COMMENT", rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getLong(7),
            rs.getTimestamp(6).toLocalDateTime())));
    list.sort(Comparator.comparingLong(Reported::reports).reversed().thenComparing(Reported::createdAt, Comparator.reverseOrder()));
    return list;
  }

  /** Quản trị viên ẩn hoặc cho hiện lại; cho hiện lại thì xóa các báo cáo cũ. */
  @Transactional
  public void moderate(String kind, Long id, boolean visible, Account admin) {
    if (admin == null || !admin.isAdmin()) throw new AccessDeniedException("Chỉ quản trị viên kiểm duyệt nội dung.");
    boolean post = switch (kind) {
      case "POST" -> true;
      case "COMMENT" -> false;
      default -> throw new IllegalArgumentException("Loại nội dung không hợp lệ.");
    };
    String sql;
    if (post) sql = visible ? "update community_posts set status='VISIBLE',hidden_reason=null where id=?"
        : "update community_posts set status='HIDDEN',hidden_reason='ADMIN' where id=?";
    else sql = visible ? "update community_comments set status='VISIBLE' where id=?"
        : "update community_comments set status='HIDDEN' where id=?";
    if (db.update(sql, id) == 0) throw new NotFoundException("Không tìm thấy nội dung.");
    if (visible) db.update(post ? "delete from community_reports where post_id=?" : "delete from community_reports where comment_id=?", id);
  }

  // ---------- tiện ích ----------

  private static String clean(String value, int max, String label) {
    String v = value == null ? "" : value.strip().replace("\r\n", "\n");
    if (v.isEmpty()) throw new IllegalArgumentException(label + " không được để trống.");
    if (v.codePointCount(0, v.length()) > max) throw new IllegalArgumentException(label + " tối đa " + max + " ký tự.");
    return v;
  }

  private void notify(Long accountId, String link, String message) {
    var to = accounts.findById(accountId).orElse(null);
    if (to == null) return;
    var n = new Notification();
    n.setAccount(to);
    n.setLink(link.length() > 120 ? link.substring(0, 120) : link);
    n.setMessage(message.length() > 300 ? message.substring(0, 297) + "..." : message);
    n.setCreatedAt(booking.now());
    notifications.save(n);
  }

  /** Tham số có tên, cho phép giá trị null. */
  private static final class MapSqlParams {
    final Map<String, Object> map = new HashMap<>();
    MapSqlParams put(String k, Object v) { map.put(k, v); return this; }
  }
}
