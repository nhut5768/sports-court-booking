package vn.uth.court;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
  long countByAccountIdAndReadAtIsNull(Long accountId);

  @Query(
      """
      select n from Notification n left join fetch n.booking
      where n.account.id = :accountId
      order by n.createdAt desc, n.id desc
      limit 10
      """)
  List<Notification> recentFor(@Param("accountId") Long accountId);

  @Modifying
  @Query(
      """
      update Notification n set n.readAt = :now
      where n.account.id = :accountId and n.booking.id = :bookingId and n.readAt is null
      """)
  int markRead(
      @Param("accountId") Long accountId,
      @Param("bookingId") Long bookingId,
      @Param("now") LocalDateTime now);

  /** Một thông báo cho mọi khách đang hoạt động (gợi ý kèo mới), ghi bằng một câu lệnh. */
  @Modifying
  @Query(
      value =
          """
          insert into notifications(account_id, message, link, created_at)
          select a.id, :message, :link, :now from accounts a
          where a.role = 'CUSTOMER' and a.locked = false and a.deleted_at is null
          """,
      nativeQuery = true)
  int broadcastToCustomers(
      @Param("message") String message,
      @Param("link") String link,
      @Param("now") LocalDateTime now);

  /** Id thông báo mới nhất của tài khoản (0 nếu chưa có): mốc để thông báo nổi chỉ hiện cái đến sau. */
  @Query("select coalesce(max(n.id), 0) from Notification n where n.account.id = :accountId")
  long latestId(@Param("accountId") Long accountId);

  /** Tối đa 5 thông báo chưa đọc đến sau mốc, mới nhất trước. */
  @Query(
      """
      select n from Notification n left join fetch n.booking b left join fetch b.court c
      where n.account.id = :accountId and n.id > :after and n.readAt is null
      order by n.id desc
      limit 5
      """)
  List<Notification> unreadAfter(@Param("accountId") Long accountId, @Param("after") long after);

  @Modifying
  @Query("update Notification n set n.readAt = :now where n.id = :id and n.account.id = :accountId and n.readAt is null")
  int markOneRead(@Param("accountId") Long accountId, @Param("id") Long id, @Param("now") LocalDateTime now);

  @Modifying
  @Query(
      "update Notification n set n.readAt = :now where n.account.id = :accountId and n.readAt is null")
  int markAllRead(@Param("accountId") Long accountId, @Param("now") LocalDateTime now);
}
