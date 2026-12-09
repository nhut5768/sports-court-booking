package vn.uth.court;
import java.util.*;
import java.math.BigDecimal;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.*;
interface FeeChargeRepository extends JpaRepository<FeeCharge,Long> {
 List<FeeCharge> findByOwnerIdAndStatusIn(Long ownerId,Collection<String> statuses);
 Optional<FeeCharge> findByOwnerIdAndKindAndPeriodKey(Long ownerId,String kind,String periodKey);
 List<FeeCharge> findByKindAndStatusOrderByIdAsc(String kind,String status);
 List<FeeCharge> findByOwnerIdAndKindAndStatusInOrderByIdAsc(Long ownerId,String kind,Collection<String> statuses);
 @Query("select c from FeeCharge c where c.kind=:kind and c.status='DUE' and c.dueAt<:now order by c.dueAt,c.id")
 List<FeeCharge> overdue(@Param("kind")String kind,@Param("now")java.time.LocalDateTime now,Pageable pageable);
 @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE) @Query("select c from FeeCharge c where c.id=:id")
 Optional<FeeCharge> lock(@Param("id")long id);
 String FILTER=" where (:ownerId is null or c.ownerId=:ownerId) and (:month='' or c.monthKey=:month) and (:kind='' or c.kind=:kind) and (:state='' or c.status=:state) ";
 @Query("select c from FeeCharge c"+FILTER+"order by c.id desc")
 Page<FeeCharge> search(@Param("ownerId")Long ownerId,@Param("month")String month,@Param("kind")String kind,@Param("state")String state,Pageable pageable);
 interface Totals {
  BigDecimal getMaintenanceCollected();BigDecimal getLegacyCollected();BigDecimal getCollected();
  BigDecimal getAwaiting();BigDecimal getReceivable();
 }
 @Query("select coalesce(sum(case when c.kind='MAINTENANCE' and c.status='PAID' then c.amount else 0 end),0) as maintenanceCollected, "
   +"coalesce(sum(case when c.kind<>'MAINTENANCE' and c.status='PAID' then c.amount else 0 end),0) as legacyCollected, "
   +"coalesce(sum(case when c.status='PAID' then c.amount else 0 end),0) as collected, "
   +"coalesce(sum(case when c.status='REPORTED' then c.amount else 0 end),0) as awaiting, "
   +"coalesce(sum(case when c.status in ('DUE','REPORTED') then c.amount else 0 end),0) as receivable from FeeCharge c"+FILTER)
 Totals totals(@Param("ownerId")Long ownerId,@Param("month")String month,@Param("kind")String kind,@Param("state")String state);
}
