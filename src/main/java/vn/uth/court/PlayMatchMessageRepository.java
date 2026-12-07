package vn.uth.court;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlayMatchMessageRepository extends JpaRepository<PlayMatchMessage, Long> {
  /** Newest first; the caller reverses for display. */
  List<PlayMatchMessage> findByMatchIdOrderByIdDesc(Long matchId, Pageable page);
  List<PlayMatchMessage> findByMatchIdAndIdGreaterThanOrderByIdAsc(Long matchId, Long after, Pageable page);
}
