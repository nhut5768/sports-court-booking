package vn.uth.court;
import jakarta.persistence.*;
import java.time.Instant;
@Entity
@Table(name="email_otp", uniqueConstraints=@UniqueConstraint(columnNames={"account_id","purpose"}))
class EmailOtp {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @Column(name="account_id",nullable=false) Long accountId;
 @Column(nullable=false,length=20) String purpose;
 @Column(nullable=false,length=190) String email;
 @Column(nullable=false,length=100) String codeHash;
 @Column(nullable=false) Instant expiresAt;
 @Column(nullable=false) Instant sentAt;
 @Column(nullable=false) int attempts;
 @Column(nullable=false) boolean consumed;
}
