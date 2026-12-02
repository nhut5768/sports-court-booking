package vn.uth.court;
import java.time.*;
import java.security.SecureRandom;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;
@Service
public class EmailOtpService {
 public static final String GENERIC="Nếu tài khoản phù hợp và gửi thư thành công, bạn sẽ nhận được OTP. Nếu chưa nhận được, việc gửi có thể đã thất bại; vui lòng thử lại sau. Tài khoản chỉ dùng Google hãy chọn Đăng nhập Google.";
 private final AccountRepository accounts;
 private final EmailOtpRepository codes;
 private final OtpMailer mail;
 private final PasswordEncoder encoder;
 private final OtpRateService rates;
 private final Clock clock;
 private final SecureRandom random=new SecureRandom();
 public EmailOtpService(AccountRepository accounts,EmailOtpRepository codes,OtpMailer mail,PasswordEncoder encoder,OtpRateService rates,Clock clock){
  this.accounts=accounts;this.codes=codes;this.mail=mail;this.encoder=encoder;this.rates=rates;this.clock=clock;
 }
 static String email(String value){
  if(value==null||value.length()>190||!value.trim().matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))throw new IllegalArgumentException("Nhập email hợp lệ.");
  return value.trim().toLowerCase(Locale.ROOT);
 }
 private void purpose(String value){if(!"RESET".equals(value)&&!"VERIFY".equals(value))throw new IllegalArgumentException("Yêu cầu không hợp lệ.");}
 @Transactional
 public void send(String rawEmail,String purpose,String ip){
  purpose(purpose);String email=email(rawEmail);
  rates.acquire("ip:"+ip,20);rates.acquire("email:"+email,5);
  mail.checkReady(); // Uniform service availability response, including unknown addresses.
  // Lock on the first entity read so a concurrent email change cannot leave a stale snapshot.
  var account=accounts.lockByEmail(email).orElse(null);
  if(account==null)return;
  if(account.isLocked()||account.isAdmin()||("RESET".equals(purpose)&&account.getPassword().startsWith("{google-only}"))||("VERIFY".equals(purpose)&&account.isEmailVerified()&&!account.requiresEmailOtp()))return;
  var latest=codes.findFirstByAccountIdOrderBySentAtDesc(account.getId()).orElse(null);
  if(latest!=null&&clock.instant().isBefore(latest.sentAt.plusSeconds(60)))return;
  var otp=codes.findByAccountIdAndPurpose(account.getId(),purpose).orElseGet(EmailOtp::new);
  String code;
  do { code=String.format(Locale.ROOT,"%06d",random.nextInt(1000000)); }
  while(otp.codeHash!=null&&encoder.matches(code,otp.codeHash));
  otp.accountId=account.getId();otp.email=account.getEmail();otp.purpose=purpose;
  otp.codeHash=encoder.encode(code);otp.attempts=0;otp.consumed=false;
  otp.sentAt=clock.instant();otp.expiresAt=otp.sentAt.plusSeconds(300);
  codes.saveAndFlush(otp);
  mail.send(account.getEmail(),purpose,code); // Failure rolls back replacement, never reports success.
 }
 @Transactional(noRollbackFor=IllegalArgumentException.class)
 public void confirm(String rawEmail,String purpose,String code,String password,String confirm){
  purpose(purpose);String email=email(rawEmail);
  var account=accounts.lockByEmail(email).orElse(null);
  if(account==null)throw invalid();
  var otp=codes.findByAccountIdAndPurpose(account.getId(),purpose).orElse(null);
  if(account.isLocked()||account.isAdmin()||otp==null||otp.consumed||otp.attempts>=5||!clock.instant().isBefore(otp.expiresAt)||!account.getEmail().equals(otp.email))throw invalid();
  if(code==null||!code.matches("[0-9]{6}")||!encoder.matches(code,otp.codeHash)) {otp.attempts++;codes.saveAndFlush(otp);throw invalid();}
  if("RESET".equals(purpose)){
   if(account.getPassword().startsWith("{google-only}"))throw invalid();
   AccountService.checkNewPassword(password,confirm);
   account.setPassword(encoder.encode(password));account.setMustChangePassword(false);account.revokeSessions();
  }else {
   account.setEmailVerified(true);
   account.setOtpVerifiedEmail(account.getEmail());
  }
  otp.consumed=true;codes.saveAndFlush(otp);accounts.saveAndFlush(account);
 }
 private IllegalArgumentException invalid(){return new IllegalArgumentException("Mã không hợp lệ, đã hết hạn hoặc đã dùng. Vui lòng yêu cầu mã mới.");}
}
