package vn.uth.court;
import jakarta.persistence.*;
import java.math.BigDecimal;
@Entity @Table(name="fee_settings")
public class FeeSettings {
 @Id Long id=1L;
 @Column(nullable=false,precision=18,scale=0) BigDecimal openingAmount=BigDecimal.ZERO;
 @Column(nullable=false,precision=5,scale=2) BigDecimal commissionRate=new BigDecimal("5.00");
 @Column(nullable=false,precision=18,scale=0) BigDecimal monthlyAmount=BigDecimal.ZERO;
 /** Ngày trong tháng (1–28) hạn nộp phí duy trì của tháng đó. */
 @Column(nullable=false) int dueDay=10;
 @Column(length=20) String bankCode;
 @Column(length=30) String bankAccountNo;
 @Column(length=100) String bankAccountName;
 public BigDecimal getMonthlyAmount(){return monthlyAmount;} public int getDueDay(){return dueDay;}
 public String getBankCode(){return bankCode;}public String getBankAccountNo(){return bankAccountNo;}public String getBankAccountName(){return bankAccountName;}
 public boolean isBankReady(){return bankCode!=null&&bankAccountNo!=null&&bankAccountName!=null;}
}
