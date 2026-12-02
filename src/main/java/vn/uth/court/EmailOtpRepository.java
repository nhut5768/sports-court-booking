package vn.uth.court;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
interface EmailOtpRepository extends JpaRepository<EmailOtp,Long> {
 Optional<EmailOtp> findByAccountIdAndPurpose(Long accountId,String purpose);
 Optional<EmailOtp> findFirstByAccountIdOrderBySentAtDesc(Long accountId);
}
