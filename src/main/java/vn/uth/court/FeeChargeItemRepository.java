package vn.uth.court;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
interface FeeChargeItemRepository extends JpaRepository<FeeChargeItem,Long>{List<FeeChargeItem> findByChargeIdOrderByBookingIdAsc(Long id);}
