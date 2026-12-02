package vn.uth.court;

import jakarta.persistence.*;

@Entity
@Table(name="account_file_cleanup")
class AccountFileCleanupJob {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @Column(nullable=false,length=160) String objectKey;
}
