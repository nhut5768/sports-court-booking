package vn.uth.court;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface PlayMatchRepository extends JpaRepository<PlayMatch, Long> {
  Optional<PlayMatch> findByBookingId(Long bookingId);

  @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
  @Query("select m from PlayMatch m where m.id = :id")
  Optional<PlayMatch> lockById(@Param("id") Long id);

  /** Open matches whose anchor hour has not started, with seats left; playability of the whole group is rechecked in the service. */
  @Query("""
      select m from PlayMatch m join m.booking b join b.court c
      where m.status = 'OPEN' and m.acceptedCount < m.slotsNeeded
        and b.status in ('DEPOSIT_SENT','CONFIRMED')
        and (b.playDate > :today or (b.playDate = :today and b.startHour > :hour))
        and (:sport = '' or c.sport = :sport)
        and (:area = '' or c.area = :area)
        and (:date is null or b.playDate = :date)
        and (:level = '' or m.level = :level or m.level = 'ANY')
      order by b.playDate asc, b.startHour asc, m.id asc
      """)
  List<PlayMatch> open(@Param("today") LocalDate today, @Param("hour") int hour, @Param("sport") String sport,
      @Param("area") String area, @Param("date") LocalDate date, @Param("level") String level, Pageable page);

  @Query("""
      select distinct m from PlayMatch m left join PlayMatchMember p on p.match = m and p.account.id = :accountId
      where m.host.id = :accountId or p.id is not null
      order by m.createdAt desc
      """)
  List<PlayMatch> involving(@Param("accountId") Long accountId, Pageable page);
}
