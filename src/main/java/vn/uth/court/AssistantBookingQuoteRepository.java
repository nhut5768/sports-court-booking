package vn.uth.court;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
public interface AssistantBookingQuoteRepository extends JpaRepository<AssistantBookingQuote,String> {
 @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
 @Query("select q from AssistantBookingQuote q where q.id=:id")
 Optional<AssistantBookingQuote> lock(@org.springframework.data.repository.query.Param("id") String id);
}
