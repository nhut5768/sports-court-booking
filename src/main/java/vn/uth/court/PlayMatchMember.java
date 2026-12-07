package vn.uth.court;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** A request to join a match: PENDING until the host ACCEPTS or REJECTS it; an accepted player may LEAVE. */
@Entity
@Table(name = "play_match_members")
public class PlayMatchMember {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "match_id") private PlayMatch match;
  @ManyToOne(optional = false, fetch = FetchType.EAGER) private Account account;
  @Column(nullable = false, length = 20) private String status;
  @Column(length = 300) private String message;
  @Column(nullable = false) private LocalDateTime createdAt;
  private LocalDateTime decidedAt;
  private LocalDateTime paymentDueAt;
  private LocalDateTime paymentReportedAt;
  private LocalDateTime paidAt;
  private LocalDateTime refundedAt;
  @Column(nullable = false) private boolean forfeited;

  public Long getId() { return id; }
  public PlayMatch getMatch() { return match; }
  public void setMatch(PlayMatch v) { match = v; }
  public Account getAccount() { return account; }
  public void setAccount(Account v) { account = v; }
  public String displayName() { return PlayMatchService.displayName(account); }
  public String getStatus() { return status; }
  public void setStatus(String v) { status = v; }
  public String statusLabel() {
    return switch (status) {
      case "PENDING" -> "Chờ chủ kèo duyệt";
      case "AWAITING_PAYMENT" -> "Chờ chuyển tiền";
      case "PAYMENT_SENT" -> "Đã báo chuyển, chờ chủ kèo xác nhận";
      case "ACCEPTED" -> "Đã tham gia";
      case "EXPIRED" -> "Hết hạn chuyển tiền";
      case "REJECTED" -> "Chưa được nhận";
      case "LEFT" -> "Đã rời kèo";
      default -> status;
    };
  }
  /** Seat counted against slotsNeeded. */
  public boolean holdsSeat() { return java.util.Set.of("AWAITING_PAYMENT", "PAYMENT_SENT", "ACCEPTED").contains(status); }
  /** The player reported transferring their share. */
  public boolean moneySent() { return paymentReportedAt != null; }
  public LocalDateTime getPaymentDueAt() { return paymentDueAt; }
  public void setPaymentDueAt(LocalDateTime v) { paymentDueAt = v; }
  public LocalDateTime getPaymentReportedAt() { return paymentReportedAt; }
  public void setPaymentReportedAt(LocalDateTime v) { paymentReportedAt = v; }
  public LocalDateTime getPaidAt() { return paidAt; }
  public void setPaidAt(LocalDateTime v) { paidAt = v; }
  public LocalDateTime getRefundedAt() { return refundedAt; }
  public void setRefundedAt(LocalDateTime v) { refundedAt = v; }
  public boolean isForfeited() { return forfeited; }
  public void setForfeited(boolean v) { forfeited = v; }
  public String getMessage() { return message; }
  public void setMessage(String v) { message = v; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime v) { createdAt = v; }
  public LocalDateTime getDecidedAt() { return decidedAt; }
  public void setDecidedAt(LocalDateTime v) { decidedAt = v; }
}
