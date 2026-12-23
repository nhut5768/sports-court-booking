package vn.uth.court;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "bookings")
public class Booking {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(length=36) private String groupKey;
  @Column(length=100,unique=true) private String requestKey;
  // Nguồn đơn: khách đặt trên app hoặc chủ sân tự ghi cho khách ngoài (V34)
  public static final String SOURCE_ONLINE = "ONLINE", SOURCE_WALK_IN = "WALK_IN";
  @Column(nullable=false,length=20) @org.hibernate.annotations.ColumnDefault("'ONLINE'") private String source = SOURCE_ONLINE;
  @Column(length=100) private String walkInName;
  @Column(length=20) private String walkInPhone;
  @Column(length=200) private String walkInNote;
  public String getSource(){return source;}
  public void setSource(String v){source=v;}
  public String getWalkInName(){return walkInName;}
  public String getWalkInPhone(){return walkInPhone;}
  public String getWalkInNote(){return walkInNote;}
  public void setWalkIn(String name,String phone,String note){source=SOURCE_WALK_IN;walkInName=name;walkInPhone=phone;walkInNote=note;}
  /** Đơn chủ sân tự ghi cho khách đặt ngoài app: không có tài khoản khách, không thông báo, không hoàn tiền qua app. */
  public boolean walkIn(){return SOURCE_WALK_IN.equals(source);}
  /** Tên khách hiển thị cho chủ sân: khách ngoài lấy tên chủ sân đã ghi. */
  public String customerName(){return walkIn()?walkInName:customer.getName();}
  public String customerPhone(){return walkIn()?walkInPhone:customer.getPhone();}
  public String customerEmail(){return walkIn()?null:customer.getEmail();}
  public String getGroupKey(){return groupKey;}
  public void setGroupKey(String v){groupKey=v;}
  public String getRequestKey(){return requestKey;}
  public void setRequestKey(String v){requestKey=v;}

  @ManyToOne(optional = false, fetch = FetchType.EAGER)
  private Court court;

  @ManyToOne(optional = false, fetch = FetchType.EAGER)
  private Account customer;

  @Column(nullable = false)
  private LocalDate playDate;

  @Column(nullable = false)
  private int startHour;

  @Column(nullable = false, precision = 12, scale = 0)
  private BigDecimal amount;

  @Column(nullable = false, length = 20)
  private String status;

  @Column(unique = true, length = 80)
  private String activeSlotKey;

  @Column(nullable = false)
  private LocalDateTime createdAt;

  // null với đơn cũ được tạo trước khi áp dụng đặt cọc
  @Column(precision = 12, scale = 0)
  private BigDecimal depositAmount;

  private LocalDateTime committedAt;

  private LocalDateTime depositSentAt;

  private LocalDateTime depositConfirmedAt;

  @Column(nullable = false)
  private boolean depositForfeited;

  // Chủ sân đánh dấu khách không đến (xem V37): đơn vẫn hoàn tất, khách bị trừ điểm uy tín.
  @Column(nullable = false) @org.hibernate.annotations.ColumnDefault("false") private boolean noShow;
  public boolean isNoShow() { return noShow; }
  public void setNoShow(boolean v) { noShow = v; }

  // Đơn chờ cọc giữ khung giờ đến thời điểm này, quá hạn thì tự hủy
  private LocalDateTime holdUntil;
  // Hoàn tiền khi đơn đã thanh toán bị hủy (xem V30)
  @Column(precision = 12, scale = 0) private BigDecimal refundAmount;
  @Column(length = 20) private String refundStatus;
  @Column(length = 20) private String refundBankCode;
  @Column(length = 30) private String refundAccountNo;
  @Column(length = 100) private String refundAccountName;
  private LocalDateTime refundRequestedAt;
  private LocalDateTime refundDueAt;
  private LocalDateTime refundDoneAt;
  public static final String REFUND_WAITING_ACCOUNT = "WAITING_ACCOUNT", REFUND_REQUESTED = "REQUESTED",
      REFUND_DONE = "REFUNDED", REFUND_NOT_RECEIVED = "NOT_RECEIVED";
  public BigDecimal getRefundAmount() { return refundAmount; }
  public void setRefundAmount(BigDecimal v) { refundAmount = v; }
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
  public LocalDateTime getRefundDoneAt() { return refundDoneAt; }
  public void setRefundDoneAt(LocalDateTime v) { refundDoneAt = v; }
  /** Chủ sân còn phải chuyển hoàn (hoặc khách còn phải nhập tài khoản nhận). */
  public boolean refundOpen() { return REFUND_REQUESTED.equals(refundStatus) || REFUND_WAITING_ACCOUNT.equals(refundStatus); }
  public boolean refundOverdue() { return REFUND_REQUESTED.equals(refundStatus) && refundDueAt != null && LocalDateTime.now(AppConstants.ZONE).isAfter(refundDueAt); }
  /** Đơn trả trước toàn bộ tiền sân; đơn cũ chỉ cọc một phần. */
  public boolean paidInFull() { return depositAmount != null && depositAmount.compareTo(amount) >= 0; }
  public String refundLabel() {
    if (refundStatus == null) return "";
    return switch (refundStatus) {
      case REFUND_WAITING_ACCOUNT -> "Chờ khách nhập tài khoản nhận hoàn tiền";
      case REFUND_REQUESTED -> refundOverdue() ? "Quá hạn hoàn tiền" : "Chờ chủ sân hoàn tiền";
      case REFUND_DONE -> "Đã hoàn tiền";
      case REFUND_NOT_RECEIVED -> "Chủ sân báo chưa nhận được thanh toán";
      default -> refundStatus;
    };
  }

  public Long getId() {
    return id;
  }

  public Court getCourt() {
    return court;
  }

  public void setCourt(Court value) {
    this.court = value;
  }

  public Account getCustomer() {
    return customer;
  }

  public void setCustomer(Account value) {
    this.customer = value;
  }

  public LocalDate getPlayDate() {
    return playDate;
  }

  public void setPlayDate(LocalDate value) {
    this.playDate = value;
  }

  public int getStartHour() {
    return startHour;
  }

  public void setStartHour(int value) {
    this.startHour = value;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public void setAmount(BigDecimal value) {
    this.amount = value;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String value) {
    this.status = value;
  }

  public String getActiveSlotKey() {
    return activeSlotKey;
  }

  public void setActiveSlotKey(String value) {
    this.activeSlotKey = value;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(LocalDateTime value) {
    this.createdAt = value;
  }

  public BigDecimal getDepositAmount() {
    return depositAmount;
  }

  public void setDepositAmount(BigDecimal value) {
    this.depositAmount = value;
  }

  public LocalDateTime getCommittedAt() {
    return committedAt;
  }

  public void setCommittedAt(LocalDateTime value) {
    this.committedAt = value;
  }

  public LocalDateTime getDepositSentAt() {
    return depositSentAt;
  }

  public void setDepositSentAt(LocalDateTime value) {
    this.depositSentAt = value;
  }

  public LocalDateTime getDepositConfirmedAt() {
    return depositConfirmedAt;
  }

  public void setDepositConfirmedAt(LocalDateTime value) {
    this.depositConfirmedAt = value;
  }

  public LocalDateTime getHoldUntil() {
    return holdUntil;
  }

  public void setHoldUntil(LocalDateTime value) {
    this.holdUntil = value;
  }

  public boolean getDepositForfeited() {
    return depositForfeited;
  }

  public void setDepositForfeited(boolean value) {
    this.depositForfeited = value;
  }

  /** Đơn còn giữ khung giờ: chờ cọc, chờ xác nhận cọc hoặc đã xác nhận. */
  public boolean isActive() {
    return AppConstants.ACTIVE_STATUSES.contains(status);
  }

  /** Khách đã báo chuyển cọc; hủy từ đây sẽ mất cọc. */
  public boolean depositPaid() {
    return depositSentAt != null;
  }

  /** Chủ sân cần kiểm tra tiền cọc: khách đã báo chuyển nhưng chưa được xác nhận. */
  public boolean needsDepositCheck() {
    return depositSentAt != null
        && depositConfirmedAt == null
        && ("DEPOSIT_SENT".equals(status) || depositForfeited);
  }

  public BigDecimal remainingAmount() {
    return depositAmount == null ? amount : amount.subtract(depositAmount);
  }

  public String transferNote() {
    return groupKey==null ? "SANNHA " + id : "SANNHA G" + groupKey.replace("-", "");
  }

  public String statusLabel() {
    return switch (status) {
      case "PENDING_DEPOSIT" -> paidInFull() ? "Chờ thanh toán" : "Chờ đặt cọc";
      case "DEPOSIT_SENT" -> paidInFull() ? "Chờ xác nhận thanh toán" : "Chờ xác nhận cọc";
      case "CONFIRMED" -> walkIn() ? (depositAmount == null ? "Thu tại sân" : "Đã thu tiền")
          : depositAmount == null ? "Đã xác nhận" : paidInFull() ? "Đã thanh toán" : "Đã cọc";
      case "CANCELLED" -> "Đã hủy";
      case "COMPLETED" -> "Hoàn tất / đã thu";
      default -> status;
    };
  }
  public boolean isHoldOverdue(){return "PENDING_DEPOSIT".equals(status)&&holdUntil!=null&&!LocalDateTime.now(AppConstants.ZONE).isBefore(holdUntil);}
}
