package vn.uth.court;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PlayMatchMemberRepository extends JpaRepository<PlayMatchMember, Long> {
  List<PlayMatchMember> findByMatchIdOrderByCreatedAtAsc(Long matchId);
  Optional<PlayMatchMember> findByMatchIdAndAccountId(Long matchId, Long accountId);
  List<PlayMatchMember> findByStatusAndPaymentDueAtBefore(String status, java.time.LocalDateTime now);
  long countByMatchIdAndStatus(Long matchId, String status);

  /** Người chơi đã báo chuyển tiền, chờ chủ kèo này xác nhận; báo sớm nhất trước. */
  @Query("select p from PlayMatchMember p join fetch p.match m join fetch p.account where m.host.id = :hostId and p.status = 'PAYMENT_SENT' order by p.paymentReportedAt asc, p.id asc")
  List<PlayMatchMember> paymentsSentForHost(@Param("hostId") Long hostId);

  /** Khoản hoàn tiền của người chơi trong kèo do chủ kèo này mở, hạn gần nhất trước. */
  @Query("select p from PlayMatchMember p join fetch p.match m where m.host.id = :hostId and p.refundStatus in :states order by p.refundDueAt asc, p.id asc")
  List<PlayMatchMember> openRefundsForHost(@Param("hostId") Long hostId, @Param("states") java.util.Collection<String> states);

  @Query("select p from PlayMatchMember p join fetch p.match m where m.host.id = :hostId and p.refundStatus in :states order by p.refundedAt desc, p.id desc")
  List<PlayMatchMember> settledRefundsForHost(@Param("hostId") Long hostId, @Param("states") java.util.Collection<String> states, Pageable page);
}
