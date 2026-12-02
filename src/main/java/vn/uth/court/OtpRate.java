package vn.uth.court;
import jakarta.persistence.*;
import java.time.Instant;
@Entity @Table(name="otp_rate")
class OtpRate {
 @Id @Column(length=64) String id;
 @Column(nullable=false) Instant windowStart;
 @Column(nullable=false) int requests;
}
