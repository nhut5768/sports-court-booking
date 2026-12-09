package vn.uth.court;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
@Entity @Table(name="fee_charges",uniqueConstraints=@UniqueConstraint(columnNames={"owner_id","kind","period_key"}))
public class FeeCharge {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @Column(nullable=false,updatable=false) Long ownerId;
 @Column(nullable=false,length=20,updatable=false) String kind;
 @Column(nullable=false,length=20,updatable=false) String periodKey;
 @Column(nullable=false,length=7,updatable=false) String monthKey;
 /** Khoản còn DUE đổi theo cấu hình phí mới (FeeService.configure); đã báo chuyển hoặc đã thu thì giữ nguyên. */
 @Column(nullable=false,precision=18,scale=0) BigDecimal amount;
 @Column(nullable=false,precision=18,scale=0,updatable=false) BigDecimal revenue=BigDecimal.ZERO;
 @Column(nullable=false,precision=5,scale=2,updatable=false) BigDecimal rate=BigDecimal.ZERO;
 @Column(nullable=false,updatable=false) int bookingCount;
 @Column(nullable=false,length=20) String status;
 @Column(nullable=false,updatable=false) LocalDateTime createdAt;
 LocalDateTime reportedAt;LocalDateTime confirmedAt;Long confirmedBy;
 /** Hạn nộp của phí duy trì; khoản cũ (mở tài khoản, chiết khấu) không có hạn. */
 LocalDateTime dueAt;
 @Column(length=20) String bankCode;
 @Column(length=30) String bankAccountNo;
 @Column(length=100) String bankAccountName;
 public Long getId(){return id;}public Long getOwnerId(){return ownerId;}
 public String getKind(){return kind;}public String getPeriodKey(){return periodKey;}public String getMonthKey(){return monthKey;}
 public BigDecimal getAmount(){return amount;}public BigDecimal getRevenue(){return revenue;}public BigDecimal getRate(){return rate;}
 public int getBookingCount(){return bookingCount;}public String getStatus(){return status;}
 public LocalDateTime getCreatedAt(){return createdAt;}public LocalDateTime getReportedAt(){return reportedAt;}
 public LocalDateTime getConfirmedAt(){return confirmedAt;}public Long getConfirmedBy(){return confirmedBy;}
 public LocalDateTime getDueAt(){return dueAt;}
 public boolean overdueAt(LocalDateTime now){return "DUE".equals(status)&&dueAt!=null&&now.isAfter(dueAt);}
 public String getBankCode(){return bankCode;}public String getBankAccountNo(){return bankAccountNo;}public String getBankAccountName(){return bankAccountName;}
 public String transferNote(){return "SN PHI "+id;}
 public String qrUrl(){return bankCode==null||amount.signum()==0||"VOID".equals(status)?null:VietQr.url(bankCode,bankAccountNo,bankAccountName,amount,transferNote());}
 public String kindLabel(){return switch(kind){case FeeService.MAINTENANCE->"Phí duy trì tháng";case "OPENING"->"Phí mở tài khoản (cũ)";default->"Chiết khấu tháng (cũ)";};}
 public String statusLabel(){return switch(status){case "DUE"->"Còn phải thu";case "REPORTED"->"Chờ xác nhận";case "PAID"->"Đã xác nhận thanh toán";case "VOID"->"Đã hủy do hồ sơ bị từ chối";default->"Không phát sinh phí";};}
}
