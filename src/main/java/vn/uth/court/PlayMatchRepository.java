package vn.uth.court;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface PlayMatchRepository extends JpaRepository<PlayMatch, Long> {
  Optional<PlayMatch> findByBookingId(Long bookingId);
  List<PlayMatch> findByTeamRequestIdOrderByIdDesc(Long teamRequestId);

  @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
  @Query("select m from PlayMatch m where m.id = :id")
  Optional<PlayMatch> lockById(@Param("id") Long id);

  /**
   * Kèo đang mở chưa tới giờ chơi, còn chỗ, theo bộ lọc của khách; kèo cũ của khách còn cần đơn còn hiệu lực.
   * fromHour/toHour lọc giờ bắt đầu (buổi), maxCost là phần tiền tối đa mỗi người, q là từ khóa đã chuẩn hóa dạng %từ%.
   */
  @Query("""
      select m from PlayMatch m join m.court c left join c.venue v left join m.booking b
      where m.status = 'OPEN' and m.privateGroup = false and m.acceptedCount < m.slotsNeeded
        and (b is null or b.status in ('DEPOSIT_SENT','CONFIRMED'))
        and (m.playDate > :today or (m.playDate = :today and m.startHour > :hour))
        and (:sport = '' or c.sport = :sport)
        and (:area = '' or c.area = :area)
        and (:date is null or m.playDate = :date)
        and (:level = '' or m.level = :level or m.level = 'ANY')
        and m.startHour >= :fromHour and m.startHour < :toHour
        and (:maxCost is null or m.costPerPerson <= :maxCost)
        and (:q = '' or lower(c.name) like :q or lower(c.address) like :q or lower(coalesce(v.name, '')) like :q)
      order by m.playDate asc, m.startHour asc, m.id asc
      """)
  List<PlayMatch> open(@Param("today") LocalDate today, @Param("hour") int hour, @Param("sport") String sport,
      @Param("area") String area, @Param("date") LocalDate date, @Param("level") String level,
      @Param("fromHour") int fromHour, @Param("toHour") int toHour, @Param("maxCost") java.math.BigDecimal maxCost,
      @Param("q") String q, Pageable page);

  @Query("""
      select distinct m from PlayMatch m left join PlayMatchMember p on p.match = m and p.account.id = :accountId
      where m.host.id = :accountId or p.id is not null
      order by m.createdAt desc
      """)
  List<PlayMatch> involving(@Param("accountId") Long accountId, Pageable page);
}
