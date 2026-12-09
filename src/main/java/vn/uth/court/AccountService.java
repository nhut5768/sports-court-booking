package vn.uth.court;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AccountService {
  @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager entityManager;
  private final AccountRepository accounts;
  private final PasswordEncoder encoder;
  private final ImageStorageService storage;
  private final FeeService fees;
  public FeeService.Offer ownerFeeOffer(){return fees.offer();}

  public AccountService(
      AccountRepository accounts,
      PasswordEncoder encoder,
      ImageStorageService storage,FeeService fees,OwnerDocumentService documents) {
    this.fees=fees;this.documents=documents;
    this.accounts = accounts;
    this.encoder = encoder;
    this.storage = storage;
  }

  @Transactional
  public void changePassword(String email, String current, String password, String confirm) {
    Account a = lockedCurrent(email);
    if (current == null || !encoder.matches(current, a.getPassword())) {
      throw new IllegalArgumentException("Mật khẩu hiện tại không đúng.");
    }
    checkNewPassword(password, confirm);
    if (encoder.matches(password, a.getPassword())) {
      throw new IllegalArgumentException("Mật khẩu mới phải khác mật khẩu hiện tại.");
    }
    a.setPassword(encoder.encode(password));
    a.setMustChangePassword(false);
    accounts.saveAndFlush(a);
  }

  static void checkNewPassword(String password, String confirm) {
    if (password == null || password.length() < 8 || password.length() > 64) {
      throw new IllegalArgumentException("Mật khẩu mới cần 8–64 ký tự.");
    }
    if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
      throw new IllegalArgumentException(
          "Mật khẩu quá dài khi mã hóa UTF-8; vui lòng dùng mật khẩu ngắn hơn.");
    }
    if (!password.equals(confirm)) {
      throw new IllegalArgumentException("Mật khẩu nhập lại không khớp.");
    }
  }

  /** Tìm tài khoản theo email hoặc số điện thoại (dùng cho đăng nhập). */
  public Optional<Account> findByLogin(String login) {
    if (login == null || login.isBlank()) {
      return Optional.empty();
    }
    String id = login.trim();
    if (id.contains("@")) {
      return accounts.findByEmail(id.toLowerCase(Locale.ROOT));
    }
    String phone = Phones.normalize(id);
    return Phones.valid(phone) ? accounts.findByPhone(phone) : Optional.empty();
  }

  @Transactional
  public void updatePhone(String email, String rawPhone) {
    Account a = lockedCurrent(email);
    String phone = Phones.require(rawPhone);
    if (phone.equals(a.getPhone())) {
      return;
    }
    if (accounts.existsByPhone(phone)) {
      throw new IllegalArgumentException("Số điện thoại đã được dùng cho tài khoản khác.");
    }
    a.setPhone(phone);
    accounts.saveAndFlush(a);
  }

  @Transactional
  public void updatePaymentQr(String email, MultipartFile file) {
    Account a = lockedCurrent(email);
    if (!a.isOwner()) {
      throw new IllegalArgumentException("Chỉ chủ sân cần mã QR nhận thanh toán.");
    }
    ImageStorageService.StoredImage stored = storage.save(file);
    storage.writePaymentQr(a.getId(), stored.storedName(), file);
    String old = a.getPaymentQr();
    a.setPaymentQr(stored.storedName());
    a.setPaymentQrType(stored.contentType());
    accounts.saveAndFlush(a);
    if (old != null) {
      storage.deletePaymentQr(a.getId(), old);
    }
  }

  @Transactional
  public void removePaymentQr(String email) {
    Account a = lockedCurrent(email);
    if (a.getPaymentQr() == null) {
      return;
    }
    String old = a.getPaymentQr();
    a.setPaymentQr(null);
    a.setPaymentQrType(null);
    accounts.saveAndFlush(a);
    storage.deletePaymentQr(a.getId(), old);
  }

  @Transactional
  public Account register(RegistrationForm f) { return registerNew(f,"CUSTOMER"); }

  private final OwnerDocumentService documents;

  /** A new owner registers with both sides of the citizen ID card and the business licence; all are checked first. */
  @Transactional
  public Account registerOwner(RegistrationForm f,java.util.Map<String,org.springframework.web.multipart.MultipartFile> files) {
    OwnerTerms.require(f.isOwnerTermsAccepted(),f.getOwnerTermsVersion());
    for(String kind:OwnerDocumentService.KINDS.keySet())OwnerDocumentService.validate(kind,files.get(kind));
    Account a=registerNew(f,"OWNER");
    documents.saveAll(a,files);
    return a;
  }

  private Account registerNew(RegistrationForm f,String fixedRole) {
    if (f.getPassword().getBytes(StandardCharsets.UTF_8).length > 72) {
      throw new IllegalArgumentException(
          "Mật khẩu quá dài khi mã hóa UTF-8; vui lòng dùng mật khẩu ngắn hơn.");
    }
    String email = f.getEmail().trim().toLowerCase(Locale.ROOT);
    if (accounts.findByEmailIgnoreCase(email).isPresent()) {
      throw new IllegalArgumentException("Email đã được đăng ký.");
    }
    String phone = Phones.require(f.getPhone());
    if (accounts.existsByPhone(phone)) {
      throw new IllegalArgumentException("Số điện thoại đã được đăng ký.");
    }
    Account a = new Account();
    a.setName(f.getName().trim());
    a.setEmail(email);
    a.setPhone(phone);
    a.setPassword(encoder.encode(f.getPassword()));
    a.setRole(fixedRole);
    if("OWNER".equals(fixedRole)){
      a.setOwnerApprovalRequired(true);
      // phí duy trì tháng đầu được lập khi admin duyệt hồ sơ
      a.setOpeningFeeStatus("ASSESSING");
      a.setOwnerApprovalStatus("PENDING");
      a.setOwnerTermsVersion(OwnerTerms.VERSION);
      a.setOwnerTermsAcceptedAt(java.time.LocalDateTime.now(AppConstants.ZONE));
    }
    a.setEmailVerificationRequired(true);
    a.setMustChangePassword(false);
    accounts.saveAndFlush(a);
    return a;
  }

  @Transactional
  public void updateBank(String email, String bankCode, String accountNo, String accountName) {
    Account a = lockedCurrent(email);
    if (!a.isOwner()) {
      throw new IllegalArgumentException("Chỉ chủ sân cần tài khoản nhận thanh toán.");
    }
    String code = bankCode == null ? "" : bankCode.trim();
    String no = accountNo == null ? "" : accountNo.replaceAll("\\s", "");
    // VietQR yêu cầu tên chủ tài khoản viết hoa, không dấu
    String name =
        Normalizer.normalize(accountName == null ? "" : accountName, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .trim()
            .replaceAll("\\s+", " ")
            .toUpperCase(Locale.ROOT);
    if (!AppConstants.BANKS.containsKey(code)) {
      throw new IllegalArgumentException("Chọn ngân hàng hợp lệ.");
    }
    if (!no.matches("\\d{6,19}")) {
      throw new IllegalArgumentException("Số tài khoản gồm 6–19 chữ số.");
    }
    if (!name.matches("[A-Z ]{2,100}")) {
      throw new IllegalArgumentException("Nhập tên chủ tài khoản đúng như trên ngân hàng.");
    }
    a.setBankCode(code);
    a.setBankAccountNo(no);
    a.setBankAccountName(name);
    accounts.saveAndFlush(a);
  }

  private Account lockedCurrent(String email) {
    var a=accounts.lockByEmail(email)
        .orElseThrow(() -> new IllegalArgumentException("Tài khoản không tồn tại hoặc đã bị khóa/xóa."));
    entityManager.refresh(a);
    if(a.isLocked())throw new IllegalArgumentException("Tài khoản không tồn tại hoặc đã bị khóa/xóa.");
    return a;
  }

  public Account current(String email) {
    return accounts
        .findByEmail(email)
        .filter(a -> !a.isLocked())
        .orElseThrow(() -> new IllegalArgumentException("Tài khoản không tồn tại."));
  }
}
