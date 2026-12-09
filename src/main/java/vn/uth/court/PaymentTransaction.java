package vn.uth.court;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Một biến động số dư SePay gửi về và kết quả tự khớp: đã khớp, không khớp (cần người xem) hoặc bỏ qua. */
@Entity
@Table(name = "payment_transactions")
public class PaymentTransaction {
  public static final String MATCHED = "MATCHED", UNMATCHED = "UNMATCHED", IGNORED = "IGNORED";

  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
  @Column(nullable = false, length = 80, unique = true) private String dedupKey;
  @Column(nullable = false, length = 30) private String scopeKey;
  @Column(nullable = false, length = 40) private String providerTxId;
  @Column(nullable = false, length = 3) private String direction;
  @Column(nullable = false, precision = 18, scale = 0) private BigDecimal amount;
  @Column(length = 50) private String gateway;
  @Column(length = 40) private String accountNumber;
  @Column(length = 500) private String content;
  @Column(length = 100) private String referenceCode;
  @Column(length = 30) private String transactionDate;
  @Column(nullable = false, length = 20) private String outcome;
  @Column(length = 60) private String target;
  @Column(length = 300) private String detail;
  @Column(nullable = false) private LocalDateTime receivedAt;

  public Long getId() { return id; }
  public String getDedupKey() { return dedupKey; }
  public void setDedupKey(String v) { dedupKey = v; }
  public String getScopeKey() { return scopeKey; }
  public void setScopeKey(String v) { scopeKey = v; }
  public String getProviderTxId() { return providerTxId; }
  public void setProviderTxId(String v) { providerTxId = v; }
  public String getDirection() { return direction; }
  public void setDirection(String v) { direction = v; }
  public BigDecimal getAmount() { return amount; }
  public void setAmount(BigDecimal v) { amount = v; }
  public String getGateway() { return gateway; }
  public void setGateway(String v) { gateway = v; }
  public String getAccountNumber() { return accountNumber; }
  public void setAccountNumber(String v) { accountNumber = v; }
  public String getContent() { return content; }
  public void setContent(String v) { content = v; }
  public String getReferenceCode() { return referenceCode; }
  public void setReferenceCode(String v) { referenceCode = v; }
  public String getTransactionDate() { return transactionDate; }
  public void setTransactionDate(String v) { transactionDate = v; }
  public String getOutcome() { return outcome; }
  public void setOutcome(String v) { outcome = v; }
  public String getTarget() { return target; }
  public void setTarget(String v) { target = v; }
  public String getDetail() { return detail; }
  public void setDetail(String v) { detail = v; }
  public LocalDateTime getReceivedAt() { return receivedAt; }
  public void setReceivedAt(LocalDateTime v) { receivedAt = v; }
  public boolean incoming() { return "IN".equals(direction); }
  public String outcomeLabel() {
    return switch (outcome) {
      case MATCHED -> "Đã tự xác nhận";
      case UNMATCHED -> "Cần kiểm tra";
      default -> "Bỏ qua";
    };
  }
  /** Trang của đơn, kèo hoặc khoản phí mà giao dịch khớp, để mở nhanh; null nếu không có. */
  public String targetUrl(boolean admin) {
    if (target == null) return null;
    String[] p = target.split(":");
    return switch (p[0]) {
      case "BOOKING" -> "/owner/bookings/" + p[1];
      case "MATCH" -> "/matches/" + p[1];
      case "FEE" -> (admin ? "/admin/revenue/charges/" : "/owner/fees/") + p[1];
      default -> null;
    };
  }
}
