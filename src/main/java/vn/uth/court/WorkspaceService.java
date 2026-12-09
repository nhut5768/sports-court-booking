package vn.uth.court;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;

/** Read-only, scoped workspace queries. No booking/payment state transitions. */
@Service @Transactional(readOnly=true)
public class WorkspaceService {
 @PersistenceContext EntityManager em;
 private final AccountRepository accounts;
 private final Clock clock;
 public WorkspaceService(AccountRepository accounts,Clock clock){this.accounts=accounts;this.clock=clock;}
 public record Point(String label,BigDecimal value){}
 public record OwnerData(long todayCount,long pendingCount,long slotCount,long groupCount,long activeCount,
   List<Booking> pending,List<Booking> upcoming,List<Point> chart,BigDecimal feePaid,BigDecimal feeDue){}
 public record AdminData(long customers,long owners,long pendingOwners,long pendingFees,long bookings,List<Point> chart){}
 private Account actor(String email,String role){var a=accounts.findByEmail(email).orElseThrow(()->new AccessDeniedException("Không có quyền."));if(a.isLocked()||!role.equals(a.getRole()))throw new AccessDeniedException("Không có quyền.");return a;}
 private long count(String jpql,Object... args){var q=em.createQuery(jpql,Long.class);for(int i=0;i<args.length;i+=2)q.setParameter((String)args[i],args[i+1]);return q.getSingleResult();}
 /** One owner's bookings in a date range, optionally one court or venue: fixed JPQL, every filter bound. */
 private static final String OWNER_SCOPE=" from Booking b left join b.court.venue v where b.court.owner.id=:owner and b.playDate between :from and :to"
     +" and (:court is null or b.court.id=:court) and (:venue is null or v.id=:venue)";
 private static final String OWNER_TOTALS="select count(b),count(distinct coalesce(b.groupKey,concat('B',str(b.id)))),coalesce(sum(case when b.status in ('PENDING_DEPOSIT','DEPOSIT_SENT','CONFIRMED') then 1 else 0 end),0)"
     +OWNER_SCOPE+" and (:status is null or b.status=:status)";
 private static final String OWNER_DAILY="select b.playDate,sum(b.amount)"+OWNER_SCOPE+" and b.status='COMPLETED' group by b.playDate order by b.playDate";
 public OwnerData owner(String email,LocalDate from,LocalDate to,Long court,Long venue,String status){
  var a=actor(email,"OWNER");long id=a.getId();var today=LocalDate.now(clock);
  String state=status==null||status.isBlank()?null:status;
  var totals=em.createQuery(OWNER_TOTALS,Object[].class).setParameter("owner",id).setParameter("from",from).setParameter("to",to)
      .setParameter("court",court).setParameter("venue",venue).setParameter("status",state);var row=totals.getSingleResult();
  var daily=em.createQuery(OWNER_DAILY,Object[].class).setParameter("owner",id).setParameter("from",from).setParameter("to",to)
      .setParameter("court",court).setParameter("venue",venue);
  var chart=daily.getResultList().stream().map(r->new Point(r[0].toString(),(BigDecimal)r[1])).toList();
  var pending=em.createQuery("select b from Booking b where b.court.owner.id=:id and b.status='DEPOSIT_SENT' order by b.createdAt",Booking.class).setParameter("id",id).setMaxResults(5).getResultList();
  var upcoming=em.createQuery("select b from Booking b where b.court.owner.id=:id and (b.playDate>:today or (b.playDate=:today and b.startHour>:hour)) and b.status in ('DEPOSIT_SENT','CONFIRMED') order by b.playDate,b.startHour",Booking.class).setParameter("id",id).setParameter("today",today).setParameter("hour",LocalDateTime.now(clock).getHour()).setMaxResults(5).getResultList();
  var fee=em.createQuery("select coalesce(sum(case when c.status='PAID' then c.amount else 0 end),0),coalesce(sum(case when c.status in ('DUE','REPORTED') then c.amount else 0 end),0) from FeeCharge c where c.ownerId=:id and c.monthKey between :from and :to",Object[].class).setParameter("id",id).setParameter("from",YearMonth.from(from).toString()).setParameter("to",YearMonth.from(to).toString()).getSingleResult();
  return new OwnerData(count("select count(b) from Booking b where b.court.owner.id=:id and b.playDate=:today","id",id,"today",today),count("select count(b) from Booking b where b.court.owner.id=:id and b.status='DEPOSIT_SENT'","id",id),((Number)row[0]).longValue(),((Number)row[1]).longValue(),((Number)row[2]).longValue(),pending,upcoming,chart,(BigDecimal)fee[0],(BigDecimal)fee[1]);
 }
 public AdminData admin(String email){
  actor(email,"ADMIN");return new AdminData(count("select count(a) from Account a where a.role='CUSTOMER' and a.deletedAt is null"),count("select count(a) from Account a where a.role='OWNER' and a.deletedAt is null"),count("select count(a) from Account a where a.role='OWNER' and a.ownerApprovalStatus='PENDING' and a.emailVerified=true and a.deletedAt is null and a.locked=false"),count("select count(c) from FeeCharge c where c.status='REPORTED'"),count("select count(b) from Booking b"),feeChart(email,YearMonth.now(clock).minusMonths(5).toString(),YearMonth.now(clock).toString()));
 }
 public List<Point> feeChart(String email,String from,String to){
  actor(email,"ADMIN");YearMonth first,last;try{first=YearMonth.parse(from);last=YearMonth.parse(to);}catch(RuntimeException ex){throw new IllegalArgumentException("Chọn khoảng tháng hợp lệ.");}if(last.isBefore(first)||java.time.temporal.ChronoUnit.MONTHS.between(first,last)>35)throw new IllegalArgumentException("Chọn khoảng thời gian tối đa 36 tháng.");
  return em.createQuery("select c.monthKey,sum(c.amount) from FeeCharge c where c.status='PAID' and c.monthKey between :from and :to group by c.monthKey order by c.monthKey",Object[].class).setParameter("from",from).setParameter("to",to).getResultList().stream().map(r->new Point((String)r[0],(BigDecimal)r[1])).toList();
 }
 public Map<Long,String> auditNames(List<AdminAudit> rows,String email){actor(email,"ADMIN");var ids=new HashSet<Long>();for(var r:rows){ids.add(r.getActorId());if(r.getTargetId()!=null)ids.add(r.getTargetId());}var result=new HashMap<Long,String>();accounts.findAllById(ids).forEach(a->result.put(a.getId(),a.getName()));return result;}
}
