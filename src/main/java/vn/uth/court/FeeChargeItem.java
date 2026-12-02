package vn.uth.court;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
@Entity @Table(name="fee_charge_items",uniqueConstraints=@UniqueConstraint(columnNames="booking_id"))
public class FeeChargeItem {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @Column(nullable=false,updatable=false) Long chargeId;
 @Column(nullable=false,updatable=false) Long bookingId;
 @Column(nullable=false,updatable=false) Long courtId;
 @Column(nullable=false,updatable=false) LocalDate playDate;
 @Column(nullable=false,updatable=false,precision=18,scale=0) BigDecimal amount;
 public Long getBookingId(){return bookingId;}public Long getCourtId(){return courtId;}public LocalDate getPlayDate(){return playDate;}public BigDecimal getAmount(){return amount;}
}
