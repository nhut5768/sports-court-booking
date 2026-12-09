package vn.uth.court;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {
  boolean existsByDedupKey(String dedupKey);
  List<PaymentTransaction> findTop50ByScopeKeyOrderByIdDesc(String scopeKey);
  long countByScopeKeyAndOutcome(String scopeKey, String outcome);
}
