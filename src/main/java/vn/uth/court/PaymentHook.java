package vn.uth.court;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Khóa webhook SePay của Sân Nhà (PLATFORM) hoặc của một chủ sân (OWNER:id); chỉ lưu mã băm SHA-256. */
@Entity
@Table(name = "payment_hooks")
public class PaymentHook {
  public static final String PLATFORM = "PLATFORM";
  public static String ownerScope(Long ownerId) { return "OWNER:" + ownerId; }

  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
  @Column(nullable = false, length = 30, unique = true) private String scopeKey;
  private Long ownerId;
  /** V35 tạo cột CHAR(64) (mã băm hex luôn đủ 64 ký tự); khai báo đúng kiểu để Hibernate validate trên MySQL khớp. */
  @JdbcTypeCode(SqlTypes.CHAR) @Column(nullable = false, length = 64, unique = true) private String keyHash;
  @Column(nullable = false, length = 8) private String keyHint;
  @Column(nullable = false) private LocalDateTime createdAt;
  private LocalDateTime lastEventAt;

  public Long getId() { return id; }
  public String getScopeKey() { return scopeKey; }
  public void setScopeKey(String v) { scopeKey = v; }
  public Long getOwnerId() { return ownerId; }
  public void setOwnerId(Long v) { ownerId = v; }
  public String getKeyHash() { return keyHash; }
  public void setKeyHash(String v) { keyHash = v; }
  public String getKeyHint() { return keyHint; }
  public void setKeyHint(String v) { keyHint = v; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime v) { createdAt = v; }
  public LocalDateTime getLastEventAt() { return lastEventAt; }
  public void setLastEventAt(LocalDateTime v) { lastEventAt = v; }
  public boolean isPlatformScope() { return PLATFORM.equals(scopeKey); }
}
