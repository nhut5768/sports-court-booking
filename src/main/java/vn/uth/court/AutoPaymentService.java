package vn.uth.court;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Thanh toán tự động qua webhook SePay. Mỗi chủ sân liên kết tài khoản ngân hàng nhận tiền của mình
 * với SePay và dán khóa Sân Nhà cấp; Sân Nhà làm tương tự cho tài khoản nhận phí duy trì. Mỗi biến
 * động số dư được đọc mã trong nội dung chuyển khoản (mã có sẵn trong mọi mã QR của Sân Nhà) rồi tự
 * xác nhận tiền đặt sân, tiền kèo, phí duy trì, hoặc ghi nhận chủ sân đã hoàn tiền. Đơn khách ngoài
 * không có mã chuyển khoản nên vẫn do chủ sân ghi tay.
 */
@Service
public class AutoPaymentService {
  /** Kết quả tự khớp một giao dịch. */
  public record Outcome(String outcome, String target, String detail) {
    public static Outcome matched(String target, String detail) { return new Outcome(PaymentTransaction.MATCHED, target, detail); }
    public static Outcome unmatched(String target, String detail) { return new Outcome(PaymentTransaction.UNMATCHED, target, detail); }
    public static Outcome ignored(String target, String detail) { return new Outcome(PaymentTransaction.IGNORED, target, detail); }
  }

  /** Các trường SePay gửi trong webhook (https://docs.sepay.vn/tich-hop-webhooks.html). */
  public record Event(String id, String gateway, String transactionDate, String accountNumber, String content,
      String transferType, BigDecimal transferAmount, String referenceCode) {}

  /** Trạng thái kết nối của một chủ sân hoặc của Sân Nhà, cho trang cài đặt. */
  public record Status(PaymentHook hook, List<PaymentTransaction> recent, long needsReview) {
    public boolean enabled() { return hook != null; }
  }

  private static final Pattern FEE = Pattern.compile("\\bSN PHI (\\d{1,18})\\b");
  private static final Pattern MATCH_PAY = Pattern.compile("\\bSANNHA KEO (\\d{1,18}) (\\d{1,18})\\b");
  private static final Pattern MATCH_REFUND = Pattern.compile("\\bHOAN KEO (\\d{1,18}) (\\d{1,18})\\b");
  private static final Pattern BOOKING_GROUP = Pattern.compile("\\bSANNHA G([0-9A-F]{32})\\b");
  private static final Pattern BOOKING_ONE = Pattern.compile("\\bSANNHA (\\d{1,18})\\b");
  private static final Pattern REFUND_GROUP = Pattern.compile("\\bHOAN SANNHA G([0-9A-F]{32})\\b");
  private static final Pattern REFUND_ONE = Pattern.compile("\\bHOAN SANNHA (\\d{1,18})\\b");
  private static final SecureRandom RANDOM = new SecureRandom();

  private final PaymentHookRepository hooks;
  private final PaymentTransactionRepository transactions;
  private final BookingService bookings;
  private final PlayMatchService matches;
  private final FeeService fees;
  private final NotificationRepository notifications;
  private final AccountRepository accounts;
  private final Clock clock;

  public AutoPaymentService(PaymentHookRepository hooks, PaymentTransactionRepository transactions, BookingService bookings,
      PlayMatchService matches, FeeService fees, NotificationRepository notifications, AccountRepository accounts, Clock clock) {
    this.hooks = hooks;
    this.transactions = transactions;
    this.bookings = bookings;
    this.matches = matches;
    this.fees = fees;
    this.notifications = notifications;
    this.accounts = accounts;
    this.clock = clock;
  }

  private LocalDateTime now() { return LocalDateTime.now(clock); }

  static String hash(String key) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Tạo (hoặc thay) khóa webhook; trả về khóa gốc đúng một lần, chỉ mã băm được lưu. */
  @Transactional
  public String issueKey(String scopeKey, Long ownerId) {
    byte[] raw = new byte[30];
    RANDOM.nextBytes(raw);
    String key = "sn_" + Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    PaymentHook hook = hooks.findByScopeKey(scopeKey).orElseGet(PaymentHook::new);
    hook.setScopeKey(scopeKey);
    hook.setOwnerId(ownerId);
    hook.setKeyHash(hash(key));
    hook.setKeyHint(key.substring(key.length() - 4));
    hook.setCreatedAt(now());
    hook.setLastEventAt(null);
    hooks.saveAndFlush(hook);
    return key;
  }

  @Transactional
  public void revoke(String scopeKey) {
    hooks.findByScopeKey(scopeKey).ifPresent(h -> { hooks.delete(h); hooks.flush(); });
  }

  @Transactional(readOnly = true)
  public Status status(String scopeKey) {
    return new Status(hooks.findByScopeKey(scopeKey).orElse(null), transactions.findTop50ByScopeKeyOrderByIdDesc(scopeKey),
        transactions.countByScopeKeyAndOutcome(scopeKey, PaymentTransaction.UNMATCHED));
  }

  /** Chủ sân đã bật xác nhận tự động: trang thanh toán của khách báo tiền sẽ được xác nhận ngay khi về. */
  @Transactional(readOnly = true)
  public boolean enabledFor(Long ownerId) {
    return ownerId != null && hooks.existsByScopeKey(PaymentHook.ownerScope(ownerId));
  }

  @Transactional(readOnly = true)
  public boolean platformEnabled() {
    return hooks.existsByScopeKey(PaymentHook.PLATFORM);
  }

  /** Khóa trong header "Authorization: Apikey <khóa>" thuộc kết nối nào; rỗng nếu không hợp lệ. */
  @Transactional(readOnly = true)
  public Optional<PaymentHook> authenticate(String authorization) {
    if (authorization == null) return Optional.empty();
    String value = authorization.trim();
    int space = value.indexOf(' ');
    if (space < 0 || !value.substring(0, space).equalsIgnoreCase("Apikey")) return Optional.empty();
    String key = value.substring(space + 1).trim();
    if (key.length() < 20 || key.length() > 100) return Optional.empty();
    return hooks.findByKeyHash(hash(key));
  }

  /** Nội dung chuyển khoản chuẩn hóa: chữ hoa, mọi ký tự khác chữ và số thành một dấu cách. */
  static String normalize(String content) {
    if (content == null) return "";
    String plain = java.text.Normalizer.normalize(content, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace('đ', 'd').replace('Đ', 'D');
    return plain.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", " ").trim();
  }

  /**
   * Ghi nhận một giao dịch SePay gửi về và tự khớp. Giao dịch đã nhận (SePay gửi lại) thì bỏ qua.
   * Bản ghi giao dịch được lưu trước để hai lần gửi đồng thời không cùng xác nhận một khoản.
   */
  @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
  public Outcome receive(PaymentHook hook, Event e) {
    if (e.id() == null || e.id().isBlank() || e.id().length() > 40 || e.transferAmount() == null || e.transferAmount().signum() <= 0
        || !("in".equalsIgnoreCase(e.transferType()) || "out".equalsIgnoreCase(e.transferType())))
      throw new IllegalArgumentException("Thiếu mã giao dịch, số tiền hoặc chiều giao dịch.");
    String dedup = hook.getScopeKey() + ":" + e.id().trim();
    if (transactions.existsByDedupKey(dedup)) return Outcome.ignored(null, "Giao dịch đã nhận trước đó.");
    PaymentHook live = hooks.findById(hook.getId()).orElseThrow();
    live.setLastEventAt(now());
    PaymentTransaction tx = new PaymentTransaction();
    tx.setDedupKey(dedup);
    tx.setScopeKey(hook.getScopeKey());
    tx.setProviderTxId(e.id().trim());
    tx.setDirection("in".equalsIgnoreCase(e.transferType()) ? "IN" : "OUT");
    tx.setAmount(e.transferAmount().setScale(0, java.math.RoundingMode.DOWN));
    tx.setGateway(cut(e.gateway(), 50));
    tx.setAccountNumber(cut(e.accountNumber(), 40));
    tx.setContent(cut(e.content(), 500));
    tx.setReferenceCode(cut(e.referenceCode(), 100));
    tx.setTransactionDate(cut(e.transactionDate(), 30));
    tx.setOutcome(PaymentTransaction.IGNORED);
    tx.setReceivedAt(now());
    transactions.saveAndFlush(tx);
    Outcome result = route(live, tx);
    tx.setOutcome(result.outcome());
    tx.setTarget(result.target());
    tx.setDetail(cut(result.detail(), 300));
    transactions.saveAndFlush(tx);
    return result;
  }

  private Outcome route(PaymentHook hook, PaymentTransaction tx) {
    String text = normalize(tx.getContent());
    BigDecimal amount = tx.getAmount();
    Matcher m;
    if (hook.isPlatformScope()) {
      if (!tx.incoming()) return Outcome.ignored(null, "Tiền ra khỏi tài khoản Sân Nhà, không cần khớp.");
      if ((m = FEE.matcher(text)).find()) {
        Outcome o = fees.autoPaid(Long.parseLong(m.group(1)), amount);
        if (PaymentTransaction.MATCHED.equals(o.outcome())) notifyFeePaid(o.target(), amount);
        return o;
      }
      return Outcome.unmatched(null, "Không thấy mã SN PHI trong nội dung chuyển khoản.");
    }
    Long ownerId = hook.getOwnerId();
    if (tx.incoming()) {
      if ((m = MATCH_PAY.matcher(text)).find()) return matches.autoPaid(ownerId, Long.parseLong(m.group(1)), Long.parseLong(m.group(2)), amount);
      Long booking = (m = BOOKING_GROUP.matcher(text)).find() ? bookings.bookingIdForNote(null, m.group(1))
          : (m = BOOKING_ONE.matcher(text)).find() ? bookings.bookingIdForNote(Long.parseLong(m.group(1)), null) : null;
      if (booking != null) return bookings.autoPaid(ownerId, booking, amount);
      return text.contains("SANNHA")
          ? Outcome.unmatched(null, "Có mã Sân Nhà nhưng không tìm thấy đơn hoặc kèo tương ứng.")
          : Outcome.ignored(null, "Không có mã Sân Nhà trong nội dung: tiền khác vào tài khoản, không cần khớp.");
    }
    if ((m = MATCH_REFUND.matcher(text)).find()) return matches.autoRefunded(ownerId, Long.parseLong(m.group(1)), Long.parseLong(m.group(2)), amount);
    Long refund = (m = REFUND_GROUP.matcher(text)).find() ? bookings.bookingIdForNote(null, m.group(1))
        : (m = REFUND_ONE.matcher(text)).find() ? bookings.bookingIdForNote(Long.parseLong(m.group(1)), null) : null;
    if (refund != null) return bookings.autoRefunded(ownerId, refund, amount);
    return text.contains("HOAN") && text.contains("SANNHA") || text.contains("HOAN KEO")
        ? Outcome.unmatched(null, "Có mã hoàn tiền nhưng không tìm thấy đơn hoặc kèo tương ứng.")
        : Outcome.ignored(null, "Tiền ra không phải khoản hoàn của Sân Nhà, không cần khớp.");
  }

  private void notifyFeePaid(String target, BigDecimal amount) {
    long id = Long.parseLong(target.substring(target.indexOf(':') + 1));
    fees.ownerOf(id).flatMap(accounts::findById).ifPresent(owner -> {
      Notification n = new Notification();
      n.setAccount(owner);
      n.setLink("/owner/fees/" + id);
      n.setMessage("Sân Nhà đã nhận " + Vnd.format(amount) + " phí duy trì (khoản #" + id + "). Cảm ơn bạn!");
      n.setCreatedAt(now());
      notifications.save(n);
    });
  }

  private static String cut(String value, int max) {
    if (value == null) return null;
    String v = value.strip();
    return v.length() > max ? v.substring(0, max) : v;
  }
}
