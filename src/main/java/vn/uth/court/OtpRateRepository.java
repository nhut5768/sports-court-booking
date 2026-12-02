package vn.uth.court;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
interface OtpRateRepository extends JpaRepository<OtpRate,String> {
 @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
 @Query("select r from OtpRate r where r.id=:id") OtpRate lock(@Param("id") String id);
}
