package vn.uth.court;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlayMatchMemberRepository extends JpaRepository<PlayMatchMember, Long> {
  List<PlayMatchMember> findByMatchIdOrderByCreatedAtAsc(Long matchId);
  Optional<PlayMatchMember> findByMatchIdAndAccountId(Long matchId, Long accountId);
  List<PlayMatchMember> findByStatusAndPaymentDueAtBefore(String status, java.time.LocalDateTime now);
}
