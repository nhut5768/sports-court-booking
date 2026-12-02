package vn.uth.court;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity @Table(name="assistant_booking_quotes")
public class AssistantBookingQuote {
 @Id @Column(length=36) String id;
 @Column(nullable=false) long customerId;
 @Column(nullable=false) long courtId;
 @Column(nullable=false,length=4000) String snapshot;
 @Column(nullable=false) LocalDateTime expiresAt;
 @Column(nullable=false,length=16) String state="OPEN";
 Long bookingId;
 @Column(length=36) String replacementId;
}
