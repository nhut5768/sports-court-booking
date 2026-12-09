package vn.uth.court;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentHookRepository extends JpaRepository<PaymentHook, Long> {
  Optional<PaymentHook> findByKeyHash(String keyHash);
  Optional<PaymentHook> findByScopeKey(String scopeKey);
  boolean existsByScopeKey(String scopeKey);
}
