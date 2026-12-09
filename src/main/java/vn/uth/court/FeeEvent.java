package vn.uth.court;
import jakarta.persistence.*;
import java.time.LocalDateTime;
@Entity @Table(name="fee_events",uniqueConstraints=@UniqueConstraint(columnNames={"charge_id","action"}))
public class FeeEvent {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @Column(nullable=false) Long chargeId;
 @Column(nullable=false) Long actorId;
 @Column(nullable=false,length=20) String action;
 @Column(nullable=false) LocalDateTime createdAt;
 public Long getActorId(){return actorId;}public LocalDateTime getCreatedAt(){return createdAt;}
 public String getAction(){return action;}
 public String actionLabel(){return switch(action){case "CREATED"->"Lập khoản phí";case "REPORTED"->"Chủ sân báo đã chuyển";case "AUTO_PAID"->"Tự xác nhận đã thu (SePay)";case "VOID"->"Hủy khoản phí do hồ sơ bị từ chối";case "UPDATED"->"Đổi số tiền, hạn nộp hoặc tài khoản nhận theo mức phí mới";default->"Admin xác nhận đã nhận tiền";};}
}
