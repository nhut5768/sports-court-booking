package vn.uth.court;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/** A customer's open invitation to play on a court they already booked ("kèo giao lưu"). */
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
  /** First hour of the booking group the match is anchored to. */
  @OneToOne(optional = false, fetch = FetchType.EAGER) private Booking booking;
  @ManyToOne(optional = false, fetch = FetchType.EAGER) private Account host;
  @Column(nullable = false, length = 20) private String level;
  @Column(nullable = false) private int slotsNeeded;
  @Column(nullable = false) private int acceptedCount;
  @Column(nullable = false, precision = 12, scale = 0) private BigDecimal costPerPerson;
  @Column(length = 500) private String note;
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
