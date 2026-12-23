package vn.uth.court;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * Kèo giao lưu: chủ sân mở kèo trên sân của mình, người chơi trả phần tiền sân chia đều để vào kèo.
 * Kèo cũ do khách mở từ đơn đặt sân vẫn còn {@link #getBooking()}; kèo của chủ sân không gắn đơn nào.
 */
@Entity
@Table(name = "play_matches")
public class PlayMatch {
  public static final Map<String, String> LEVELS = new java.util.LinkedHashMap<>();
  static {
    LEVELS.put("ANY", "Mọi trình độ");
    LEVELS.put("BEGINNER", "Mới chơi");
    LEVELS.put("INTERMEDIATE", "Trung bình");
    LEVELS.put("ADVANCED", "Khá");
    LEVELS.put("EXPERT", "Giỏi");
  }

  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
  /** Kèo cũ của khách: giờ đầu của nhóm đơn. Kèo của chủ sân: null. */
  @OneToOne(fetch = FetchType.EAGER) private Booking booking;
  @ManyToOne(optional = false, fetch = FetchType.EAGER) private Court court;
  @Column(nullable = false) private LocalDate playDate;
  @Column(nullable = false) private int startHour;
  /** Giờ kết thúc (không gồm), ví dụ 18–20 là hai giờ. */
  @Column(nullable = false) private int endHour;
  /** Tổng tiền sân của cả khung giờ, chia đều cho slotsNeeded người chơi. */
  @Column(nullable = false, precision = 12, scale = 0) private BigDecimal totalAmount;
  @ManyToOne(optional = false, fetch = FetchType.EAGER) private Account host;
  @Column(nullable = false, length = 20) private String level;
  @Column(nullable = false) private int slotsNeeded;
  @Column(nullable = false) private int acceptedCount;
  @Column(nullable = false, precision = 12, scale = 0) private BigDecimal costPerPerson;
  @Column(length = 500) private String note;
  /** Phí chụp hình / quay video highlight khi chủ sân bật dịch vụ cho kèo này; null = không có dịch vụ. */
  @Column(precision = 12, scale = 0) private BigDecimal mediaFee;
  /** Kèo riêng của nhóm ghép đội (đặt sân chia tiền): không hiện công khai, chỉ thành viên nhóm vào được. */
  @Column(nullable = false) @org.hibernate.annotations.ColumnDefault("false") private boolean privateGroup;
  /** Tin ghép đội của nhóm (null nếu không phải kèo nhóm hoặc tin đã bị xóa). */
  @Column(name = "team_request_id") private Long teamRequestId;
  /** Kèo đấu đội: 2 chỗ, mỗi chỗ là một đội; teamSize là số người mỗi đội chủ sân dự kiến. */
  @Column(nullable = false) @org.hibernate.annotations.ColumnDefault("false") private boolean teamMatch;
  @Column(name = "team_size") private Integer teamSize;
  @Column(length = 20) private String bankCode;
  @Column(length = 19) private String bankAccountNo;
  @Column(length = 100) private String bankAccountName;
  /** OPEN or CLOSED; whether the match is still playable also depends on the booking (see PlayMatchService). */
  @Column(nullable = false, length = 20) private String status;
  @Column(nullable = false) private LocalDateTime createdAt;
  @Column(nullable = false) private LocalDateTime updatedAt;

  public Long getId() { return id; }
  public Booking getBooking() { return booking; }
  public void setBooking(Booking v) { booking = v; }
  /** Kèo do chủ sân mở (không gắn đơn của khách). */
  public boolean ownerHosted() { return booking == null; }
  public Court getCourt() { return court; }
  public void setCourt(Court v) { court = v; }
  public LocalDate getPlayDate() { return playDate; }
  public void setPlayDate(LocalDate v) { playDate = v; }
  public int getStartHour() { return startHour; }
  public void setStartHour(int v) { startHour = v; }
  public int getEndHour() { return endHour; }
  public void setEndHour(int v) { endHour = v; }
  public BigDecimal getTotalAmount() { return totalAmount; }
  public void setTotalAmount(BigDecimal v) { totalAmount = v; }
  public Account getHost() { return host; }
  public void setHost(Account v) { host = v; }
  public String getLevel() { return level; }
  public void setLevel(String v) { level = v; }
  public String levelLabel() { return LEVELS.getOrDefault(level, level); }
  public int getSlotsNeeded() { return slotsNeeded; }
  public void setSlotsNeeded(int v) { slotsNeeded = v; }
  public int getAcceptedCount() { return acceptedCount; }
  public void setAcceptedCount(int v) { acceptedCount = v; }
  public int remaining() { return Math.max(0, slotsNeeded - acceptedCount); }
  public BigDecimal getCostPerPerson() { return costPerPerson; }
  public void setCostPerPerson(BigDecimal v) { costPerPerson = v; }
  public String getNote() { return note; }
  public void setNote(String v) { note = v; }
  public boolean isPrivateGroup() { return privateGroup; }
  public void setPrivateGroup(boolean v) { privateGroup = v; }
  public boolean isTeamMatch() { return teamMatch; }
  public void setTeamMatch(boolean v) { teamMatch = v; }
  public Integer getTeamSize() { return teamSize; }
  public void setTeamSize(Integer v) { teamSize = v; }
  public Long getTeamRequestId() { return teamRequestId; }
  public void setTeamRequestId(Long v) { teamRequestId = v; }
  public BigDecimal getMediaFee() { return mediaFee; }
  public void setMediaFee(BigDecimal v) { mediaFee = v; }
  /** Chủ sân nhận đặt chụp hình / quay highlight cho kèo này. */
  public boolean offersMedia() { return mediaFee != null; }
  public String getBankCode() { return bankCode; }
  public void setBankCode(String v) { bankCode = v; }
  public String getBankAccountNo() { return bankAccountNo; }
  public void setBankAccountNo(String v) { bankAccountNo = v; }
  public String getBankAccountName() { return bankAccountName; }
  public void setBankAccountName(String v) { bankAccountName = v; }
  /** Players pay their share to the host before the seat is final. */
  public boolean prepay() { return bankCode != null && costPerPerson != null && costPerPerson.signum() > 0; }
  public String getStatus() { return status; }
  public void setStatus(String v) { status = v; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime v) { createdAt = v; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime v) { updatedAt = v; }
}
