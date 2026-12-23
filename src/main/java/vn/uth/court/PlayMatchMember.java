package vn.uth.court;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Chỗ của người chơi trong kèo: giữ chỗ chờ chuyển tiền (AWAITING_PAYMENT), báo đã chuyển (PAYMENT_SENT),
 * chủ kèo xác nhận (ACCEPTED). PENDING/REJECTED chỉ còn ở kèo cũ do khách mở và duyệt.
 */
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
  /** Số người đi cùng người chơi; mỗi người chiếm thêm một chỗ và trả thêm một phần tiền sân. */
  @Column(nullable = false) @org.hibernate.annotations.ColumnDefault("0") private int guests;
  /** Người chơi đặt chụp hình / quay video highlight: trả thêm phí dịch vụ của kèo, một lần cho cả nhóm. */
  @Column(nullable = false) @org.hibernate.annotations.ColumnDefault("false") private boolean mediaService;
  /** Link video/ảnh highlight chủ sân gửi sau buổi chơi (Drive, YouTube...); chỉ người chơi này và chủ sân thấy. */
  @Column(length = 500) private String mediaLink;
  /** Kèo nhóm: người bấm đặt sân (trưởng nhóm), được chuyển thay phần còn thiếu và hủy đặt sân. */
  @Column(nullable = false) @org.hibernate.annotations.ColumnDefault("false") private boolean organizer;
  /** Kèo đấu đội: tên đội (không bắt buộc) và số người đội trưởng khai. */
  @Column(length = 60) private String teamName;
  private Integer teamPlayers;
  /** Kèo nhóm: lúc đã báo trưởng nhóm rằng người này quá hạn chuyển tiền. */
  private LocalDateTime graceNotifiedAt;
  private LocalDateTime mediaSentAt;
  /** Số chủ kèo phải hoàn khi người chơi rời sớm hoặc kèo bị đóng; null với kèo cũ (hoàn đủ phần đã chuyển). */
  @Column(precision = 12, scale = 0) private BigDecimal refundAmount;
  /** Như đơn đặt sân: WAITING_ACCOUNT, REQUESTED, REFUNDED, NOT_RECEIVED (hằng số trong {@link Booking}). */
  @Column(length = 20) private String refundStatus;
  @Column(length = 20) private String refundBankCode;
  @Column(length = 30) private String refundAccountNo;
  @Column(length = 100) private String refundAccountName;
  private LocalDateTime refundRequestedAt;
  private LocalDateTime refundDueAt;

  public Long getId() { return id; }
  public PlayMatch getMatch() { return match; }
  public void setMatch(PlayMatch v) { match = v; }
  public Account getAccount() { return account; }
  public void setAccount(Account v) { account = v; }
  public String displayName() { return PlayMatchService.displayName(account); }
  public int getGuests() { return guests; }
  public void setGuests(int v) { guests = v; }
  public boolean isMediaService() { return mediaService; }
  public void setMediaService(boolean v) { mediaService = v; }
  public String getTeamName() { return teamName; }
  public void setTeamName(String v) { teamName = v; }
  public Integer getTeamPlayers() { return teamPlayers; }
  public void setTeamPlayers(Integer v) { teamPlayers = v; }
  /** "FC Bình · 5 người (đội trưởng Bình)". */
  public String teamLabel() {
    String name = teamName != null ? teamName : "Đội của " + displayName();
    return name + (teamPlayers != null ? " · " + teamPlayers + " người" : "") + (teamName != null ? " (đội trưởng " + displayName() + ")" : "");
  }
  public boolean isOrganizer() { return organizer; }
  public void setOrganizer(boolean v) { organizer = v; }
  public LocalDateTime getGraceNotifiedAt() { return graceNotifiedAt; }
  public void setGraceNotifiedAt(LocalDateTime v) { graceNotifiedAt = v; }
  public String getMediaLink() { return mediaLink; }
  public void setMediaLink(String v) { mediaLink = v; }
  public LocalDateTime getMediaSentAt() { return mediaSentAt; }
  public void setMediaSentAt(LocalDateTime v) { mediaSentAt = v; }
  public boolean mediaDelivered() { return mediaSentAt != null; }
  /** Số chỗ người chơi này chiếm: bản thân cộng người đi cùng. */
  public int seats() { return 1 + guests; }
  /** Tên kèm số người đi cùng, ví dụ "Bình +2". */
  public String partyLabel() {
    if (teamPlayers != null) return teamLabel();
    return guests == 0 ? displayName() : displayName() + " +" + guests;
  }

  /** Nhãn trạng thái hoàn tiền, như đơn đặt sân. */
  public static String refundStatusLabel(String state, boolean overdue) {
    if (state == null) return "";
    return switch (state) {
      case Booking.REFUND_WAITING_ACCOUNT -> "Chờ người chơi nhập tài khoản nhận hoàn tiền";
      case Booking.REFUND_REQUESTED -> overdue ? "Quá hạn hoàn tiền" : "Chờ chủ kèo hoàn tiền";
      case Booking.REFUND_DONE -> "Đã hoàn tiền";
      case Booking.REFUND_NOT_RECEIVED -> "Chủ kèo báo chưa nhận được thanh toán";
      default -> state;
    };
  }

  public String refundStatusLabel(LocalDateTime now) { return refundStatusLabel(refundStatus, refundOverdue(now)); }
  public String getStatus() { return status; }
  public void setStatus(String v) { status = v; }
  public String statusLabel() {
    return switch (status) {
      case "PENDING" -> "Chờ chủ kèo duyệt";
      case "AWAITING_PAYMENT" -> "Đang giữ chỗ, chờ chuyển tiền";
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
  public String getRefundStatus() { return refundStatus; }
  public void setRefundStatus(String v) { refundStatus = v; }
  public String getRefundBankCode() { return refundBankCode; }
  public String getRefundAccountNo() { return refundAccountNo; }
  public String getRefundAccountName() { return refundAccountName; }
  public void setRefundAccount(String bank, String number, String name) { refundBankCode = bank; refundAccountNo = number; refundAccountName = name; }
  public LocalDateTime getRefundRequestedAt() { return refundRequestedAt; }
  public void setRefundRequestedAt(LocalDateTime v) { refundRequestedAt = v; }
  public LocalDateTime getRefundDueAt() { return refundDueAt; }
  public void setRefundDueAt(LocalDateTime v) { refundDueAt = v; }
  /** Chủ kèo đã quá hạn hoàn tiền đã yêu cầu. */
  public boolean refundOverdue(LocalDateTime now) { return Booking.REFUND_REQUESTED.equals(refundStatus) && refundDueAt != null && now.isAfter(refundDueAt); }
  public BigDecimal getRefundAmount() { return refundAmount; }
  public void setRefundAmount(BigDecimal v) { refundAmount = v; }
  public boolean isForfeited() { return forfeited; }
  public void setForfeited(boolean v) { forfeited = v; }
  public String getMessage() { return message; }
  public void setMessage(String v) { message = v; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime v) { createdAt = v; }
  public LocalDateTime getDecidedAt() { return decidedAt; }
  public void setDecidedAt(LocalDateTime v) { decidedAt = v; }
}
