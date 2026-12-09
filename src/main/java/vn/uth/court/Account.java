package vn.uth.court;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "accounts")
public class Account {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(unique = true, length = 64)
  private String googleSub;

  public String getGoogleSub() { return googleSub; }
  public void setGoogleSub(String value) { googleSub = value; }

  @Column(nullable = false, length = 100)
  private String name;

  @Column(nullable = false, unique = true, length = 190)
  private String email;

  // Di động Việt Nam 10 số, duy nhất; null với tài khoản cũ có số không hợp lệ
  @Column(unique = true, length = 20)
  private String phone;

  @Column(nullable = false)
  private String password;

  @Column(nullable = false, length = 20)
  private String role;

  @Column(nullable = false, updatable = false)
  private LocalDateTime createdAt;

  @Column(length = 20)
  private String bankCode;

  @Column(length = 30)
  private String bankAccountNo;

  @Column(length = 100)
  private String bankAccountName;

  // Ảnh QR nhận tiền chủ sân tự tải lên (MoMo, VietQR tĩnh…)
  @Column(length = 80)
  private String paymentQr;

  @Column(length = 80)
  private String paymentQrType;

  // Đăng nhập bằng mật khẩu tạm do chủ sân cấp thì phải đổi mật khẩu ngay
  @Column(nullable = false)
  private boolean mustChangePassword;

  @Column(nullable=false)
  private boolean locked;
  @Column(nullable=false)
  private long securityVersion;
  private LocalDateTime deletedAt;
  private Long deletedBy;
  @Column(length=250)
  private String deletionReason;
  public LocalDateTime getDeletedAt(){return deletedAt;}
  public Long getDeletedBy(){return deletedBy;}
  public String getDeletionReason(){return deletionReason;}
  public boolean isDeleted(){return deletedAt!=null;}
  void softDelete(Long actor,String reason){
    deletedAt=LocalDateTime.now(AppConstants.ZONE);deletedBy=actor;deletionReason=reason;locked=true;revokeSessions();
  }
  public boolean isLocked() { return locked || isDeleted(); }
  public void setLocked(boolean value) { locked=value; }
  public long getSecurityVersion() { return securityVersion; }
  public void revokeSessions() { securityVersion++; }
  public boolean isAdmin() { return "ADMIN".equals(role); }

  @Column(nullable=false)
  private boolean emailVerified;
  @Column(nullable=false)
  private boolean emailVerificationRequired;
  public boolean isEmailVerified() { return emailVerified; }
  public void setEmailVerified(boolean value) { emailVerified=value; }
  public boolean isEmailVerificationRequired() { return emailVerificationRequired; }
  public void setEmailVerificationRequired(boolean value) { emailVerificationRequired=value; }
  // Only a successfully consumed San Nha VERIFY OTP may populate this snapshot.
  @Column(length=190)
  private String otpVerifiedEmail;
  public String getOtpVerifiedEmail() { return otpVerifiedEmail; }
  public void setOtpVerifiedEmail(String value) { otpVerifiedEmail=value; }
  public boolean requiresEmailOtp() {
    return (googleSub!=null && !email.equals(otpVerifiedEmail))
        || (emailVerificationRequired && !emailVerified);
  }
  // Existing accounts retain approval without retroactively verifying their email.
  @Column(nullable=false)
  private boolean ownerApprovalRequired;
  @Column(nullable=false,length=20)
  private String ownerApprovalStatus="APPROVED";
  private Long ownerReviewedBy;
  private LocalDateTime ownerReviewedAt;
  @Column(length=250)
  private String ownerReviewReason;
  public boolean isOwnerApprovalRequired(){return ownerApprovalRequired;}
  public void setOwnerApprovalRequired(boolean value){ownerApprovalRequired=value;}
  public String getOwnerApprovalStatus(){return ownerApprovalStatus;}
  public void setOwnerApprovalStatus(String value){ownerApprovalStatus=value;}
  public Long getOwnerReviewedBy(){return ownerReviewedBy;}
  public void setOwnerReviewedBy(Long value){ownerReviewedBy=value;}
  public LocalDateTime getOwnerReviewedAt(){return ownerReviewedAt;}
  public void setOwnerReviewedAt(LocalDateTime value){ownerReviewedAt=value;}
  public String getOwnerReviewReason(){return ownerReviewReason;}
  public void setOwnerReviewReason(String value){ownerReviewReason=value;}
  public boolean canManageCourts(){
    return isOwner()&&!locked&&!requiresEmailOtp()&&hasAcceptedOwnerTerms()&&openingFeeSettled()
        &&(!ownerApprovalRequired||(emailVerified&&"APPROVED".equals(ownerApprovalStatus)));
  }
  @Column(length=40)
  private String ownerTermsVersion;
  private LocalDateTime ownerTermsAcceptedAt;
  public String getOwnerTermsVersion(){return ownerTermsVersion;}
  public void setOwnerTermsVersion(String value){ownerTermsVersion=value;}
  public LocalDateTime getOwnerTermsAcceptedAt(){return ownerTermsAcceptedAt;}
  public void setOwnerTermsAcceptedAt(LocalDateTime value){ownerTermsAcceptedAt=value;}
  public boolean hasAcceptedOwnerTerms(){return OwnerTerms.VERSION.equals(ownerTermsVersion)&&ownerTermsAcceptedAt!=null;}
  @Column(nullable=false,length=24)
  private String openingFeeStatus="EXEMPT_LEGACY";
  public String getOpeningFeeStatus(){return openingFeeStatus;}
  public void setOpeningFeeStatus(String value){openingFeeStatus=value;}
  public boolean openingFeeSettled(){return java.util.Set.of("EXEMPT_LEGACY","NOT_REQUIRED","PAID").contains(openingFeeStatus);}
  /** Trạng thái phí duy trì tháng đầu (cột cũ opening_fee_status): chủ sân mới phải trả trước khi dùng tài khoản. */
  public String openingFeeLabel(){return switch(openingFeeStatus){case "EXEMPT_LEGACY"->"Tài khoản có từ trước — không cần đóng phí tháng đầu";case "ASSESSING"->"Lập phí duy trì tháng đầu khi hồ sơ được duyệt";case "NOT_REQUIRED"->"Không thu phí duy trì tháng đầu";case "PAID"->"Đã thanh toán phí duy trì tháng đầu";case "VOID"->"Không thu phí — hồ sơ bị từ chối";default->"Chưa thanh toán phí duy trì tháng đầu";};}

  @PrePersist
  void onCreate() {
    if (createdAt == null) {
      createdAt = LocalDateTime.now(AppConstants.ZONE);
    }
  }

  public Long getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public void setName(String value) {
    this.name = value;
  }

  public String getEmail() {
    return email;
  }

  public void setEmail(String value) {
    this.email = value;
  }

  public String getPhone() {
    return phone;
  }

  public void setPhone(String value) {
    this.phone = value;
  }

  public String getPassword() {
    return password;
  }

  public void setPassword(String value) {
    this.password = value;
  }

  public String getRole() {
    return role;
  }

  public void setRole(String value) {
    this.role = value;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(LocalDateTime value) {
    this.createdAt = value;
  }

  public String getBankCode() {
    return bankCode;
  }

  public void setBankCode(String value) {
    this.bankCode = value;
  }

  public String getBankAccountNo() {
    return bankAccountNo;
  }

  public void setBankAccountNo(String value) {
    this.bankAccountNo = value;
  }

  public String getBankAccountName() {
    return bankAccountName;
  }

  public void setBankAccountName(String value) {
    this.bankAccountName = value;
  }

  public String getPaymentQr() {
    return paymentQr;
  }

  public void setPaymentQr(String value) {
    this.paymentQr = value;
  }

  public String getPaymentQrType() {
    return paymentQrType;
  }

  public void setPaymentQrType(String value) {
    this.paymentQrType = value;
  }

  public boolean getMustChangePassword() {
    return mustChangePassword;
  }

  public void setMustChangePassword(boolean value) {
    this.mustChangePassword = value;
  }

  public boolean hasBankAccount() {
    return bankCode != null && bankAccountNo != null && bankAccountName != null;
  }

  public boolean hasPaymentQr() {
    return paymentQr != null;
  }

  /** Có ảnh QR tải lên hoặc tài khoản ngân hàng để tạo VietQR. */
  public boolean canReceiveDeposit() {
    return hasPaymentQr() || hasBankAccount();
  }

  public boolean isOwner() {
    return "OWNER".equals(role);
  }
}
