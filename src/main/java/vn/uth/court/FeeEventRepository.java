package vn.uth.court;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
interface FeeEventRepository extends JpaRepository<FeeEvent,Long>{List<FeeEvent> findByChargeIdOrderByIdAsc(Long id);long countByChargeIdAndAction(Long id,String action);java.util.Optional<FeeEvent> findByChargeIdAndAction(Long id,String action);}
