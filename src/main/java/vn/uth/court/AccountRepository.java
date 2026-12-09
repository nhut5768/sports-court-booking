package vn.uth.court;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountRepository extends JpaRepository<Account, Long> {
  @org.springframework.data.jpa.repository.Query("select a from Account a where a.role='OWNER' and a.ownerApprovalStatus='PENDING' and a.emailVerified=true and a.locked=false and a.deletedAt is null order by a.createdAt")
  org.springframework.data.domain.Page<Account> pendingOwnerApplications(org.springframework.data.domain.Pageable page);
  org.springframework.data.domain.Page<Account> findByRoleAndOwnerApprovalStatusAndEmailVerifiedTrueOrderByCreatedAtAsc(
      String role,String state,org.springframework.data.domain.Pageable page);
  @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
  @org.springframework.data.jpa.repository.Query("select a from Account a where lower(a.email)=lower(:email)")
  Optional<Account> lockByEmail(@org.springframework.data.repository.query.Param("email") String email);
  @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
  @org.springframework.data.jpa.repository.Query("select a from Account a where a.googleSub=:sub")
  Optional<Account> lockByGoogleSub(@org.springframework.data.repository.query.Param("sub") String sub);
  @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
  @org.springframework.data.jpa.repository.Query("select a from Account a where a.id=:id")
  Optional<Account> lockForChat(@org.springframework.data.repository.query.Param("id") Long id);
  @org.springframework.data.jpa.repository.Query("select a from Account a where a.role='OWNER' and a.locked=false and a.deletedAt is null and exists (select c.id from Court c where c.owner.id=a.id and c.active=true) and (:q='' or lower(a.name) like lower(concat('%',:q,'%'))) order by a.name,a.id")
  org.springframework.data.domain.Page<Account> chatOwners(@org.springframework.data.repository.query.Param("q") String q,org.springframework.data.domain.Pageable page);
  /** Chủ sân đang hoạt động chưa có khoản phí loại này cho kỳ đã cho. */
  @org.springframework.data.jpa.repository.Query("select a from Account a where a.role='OWNER' and a.locked=false and a.deletedAt is null and not exists (select c.id from FeeCharge c where c.ownerId=a.id and c.kind=:kind and c.periodKey=:period) order by a.id")
  java.util.List<Account> ownersToBill(@org.springframework.data.repository.query.Param("kind") String kind,@org.springframework.data.repository.query.Param("period") String period);
  long countByRole(String role);
  long countByLockedTrue();
  long countByRoleAndLockedFalse(String role);
  @org.springframework.data.jpa.repository.Query("select a from Account a where (:q='' or lower(a.name) like lower(concat('%',:q,'%')) or lower(a.email) like lower(concat('%',:q,'%')) or a.phone like concat('%',:q,'%')) and (:role='' or a.role=:role) and (:state='' or (:state='present' and a.deletedAt is null) or (:state='deleted' and a.deletedAt is not null) or (:state='active' and a.deletedAt is null and a.locked=false) or (:state='locked' and a.deletedAt is null and a.locked=true)) order by a.id desc")
  org.springframework.data.domain.Page<Account> adminSearch(
    @org.springframework.data.repository.query.Param("q") String q,
    @org.springframework.data.repository.query.Param("role") String role,
    @org.springframework.data.repository.query.Param("state") String state,
    org.springframework.data.domain.Pageable page);
  Optional<Account> findByEmail(String email);
  Optional<Account> findByEmailIgnoreCase(String email);
  Optional<Account> findByGoogleSub(String googleSub);

  boolean existsByEmail(String email);

  Optional<Account> findByPhone(String phone);

  boolean existsByPhone(String phone);
}
