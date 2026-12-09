package vn.uth.court;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Việc đang chờ chủ sân hoặc quản trị viên xử lý, đếm gọn cho số trên menu và danh sách "Việc cần làm".
 * Chỉ đếm, không tải danh sách: trang chi tiết của từng mục tự tải dữ liệu của nó.
 */
@Service
public class WorkspaceTasks {
  @PersistenceContext private EntityManager em;
  private final BookingService bookings;

  public WorkspaceTasks(BookingService bookings) { this.bookings = bookings; }

  /** Việc của chủ sân; nhóm đơn nhiều giờ được đếm là một đơn. */
  public record Owner(long payments, long refunds, long refundsOverdue, long matchPayments, long matchRefunds,
      long matchRefundsOverdue, long feesDue, long feesOverdue, boolean bankMissing, boolean autoPayOff) {
    public long allRefunds() { return refunds + matchRefunds; }
    public long overdueRefunds() { return refundsOverdue + matchRefundsOverdue; }
    public long total() { return payments + allRefunds() + matchPayments + feesDue + (bankMissing ? 1 : 0); }
  }

  public record Admin(long owners, long feeReports, long feesOverdue) {
    public long fees() { return feeReports + feesOverdue; }
    public long total() { return owners + fees(); }
  }

  private static final String GROUP = "count(distinct coalesce(b.groupKey, concat('B', str(b.id))))";
  private static final String OPEN_REFUND = "('" + Booking.REFUND_WAITING_ACCOUNT + "','" + Booking.REFUND_REQUESTED + "')";

  private long count(String jpql, Object... args) {
    var q = em.createQuery(jpql, Long.class);
    for (int i = 0; i < args.length; i += 2) q.setParameter((String) args[i], args[i + 1]);
    return q.getSingleResult();
  }

  @Transactional(readOnly = true)
  public Owner owner(Account owner) {
    long id = owner.getId();
    LocalDateTime now = bookings.now();
    long payments = count("select " + GROUP + " from Booking b where b.court.owner.id=:id and b.status='DEPOSIT_SENT'", "id", id);
    long refunds = count("select " + GROUP + " from Booking b where b.court.owner.id=:id and b.refundStatus in " + OPEN_REFUND, "id", id);
    long refundsOverdue = count("select " + GROUP + " from Booking b where b.court.owner.id=:id and b.refundStatus='" + Booking.REFUND_REQUESTED
        + "' and b.refundDueAt<:now", "id", id, "now", now);
    long matchPayments = count("select count(p) from PlayMatchMember p where p.match.host.id=:id and p.status='PAYMENT_SENT'", "id", id);
    long matchRefunds = count("select count(p) from PlayMatchMember p where p.match.host.id=:id and p.refundStatus in " + OPEN_REFUND, "id", id);
    long matchRefundsOverdue = count("select count(p) from PlayMatchMember p where p.match.host.id=:id and p.refundStatus='" + Booking.REFUND_REQUESTED
        + "' and p.refundDueAt<:now", "id", id, "now", now);
    long feesDue = count("select count(c) from FeeCharge c where c.ownerId=:id and c.kind='MAINTENANCE' and c.status='DUE'", "id", id);
    long feesOverdue = count("select count(c) from FeeCharge c where c.ownerId=:id and c.kind='MAINTENANCE' and c.status='DUE' and c.dueAt<:now",
        "id", id, "now", now);
    boolean bankMissing = !owner.canReceiveDeposit();
    // Gợi ý bật xác nhận tự động: chỉ khi đã có tài khoản nhận tiền, và không tính vào số việc đang chờ
    boolean autoPayOff = !bankMissing
        && count("select count(h) from PaymentHook h where h.scopeKey=:s", "s", PaymentHook.ownerScope(id)) == 0;
    return new Owner(payments, refunds, refundsOverdue, matchPayments, matchRefunds, matchRefundsOverdue, feesDue, feesOverdue, bankMissing, autoPayOff);
  }

  @Transactional(readOnly = true)
  public Admin admin() {
    long owners = count("select count(a) from Account a where a.role='OWNER' and a.ownerApprovalStatus='PENDING' and a.emailVerified=true"
        + " and a.deletedAt is null and a.locked=false");
    long reports = count("select count(c) from FeeCharge c where c.status='REPORTED'");
    long overdue = count("select count(c) from FeeCharge c where c.kind='MAINTENANCE' and c.status='DUE' and c.dueAt<:now", "now", bookings.now());
    return new Admin(owners, reports, overdue);
  }
}
