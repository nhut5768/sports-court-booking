package vn.uth.court;
import org.springframework.stereotype.Service;
import org.springframework.core.env.Environment;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;

@Service
public class GmailOtpMailer implements OtpMailer {
  private final Environment env;
  public GmailOtpMailer(Environment env) { this.env=env; }
  private String value(String key) { return env.getProperty(key, ""); }
  public void checkReady() {
    if (!"smtp.gmail.com".equalsIgnoreCase(value("spring.mail.host"))
        || !"nhut0868103349@gmail.com".equalsIgnoreCase(value("spring.mail.username"))
        || value("spring.mail.password").isBlank()
        || !"587".equals(value("spring.mail.port"))
        || !"true".equalsIgnoreCase(value("spring.mail.properties.mail.smtp.auth"))
        || !"true".equalsIgnoreCase(value("spring.mail.properties.mail.smtp.starttls.enable")))
      throw new IllegalArgumentException("Dịch vụ email chưa sẵn sàng. Vui lòng thử lại sau.");
  }
  public void send(String email, String purpose, String code) {
    checkReady();
    JavaMailSenderImpl sender=new JavaMailSenderImpl();
    sender.setHost("smtp.gmail.com"); sender.setPort(587);
    sender.setUsername(value("spring.mail.username")); sender.setPassword(value("spring.mail.password"));
    var props=sender.getJavaMailProperties();
    props.setProperty("mail.smtp.auth","true");
    props.setProperty("mail.smtp.starttls.enable","true");
    props.setProperty("mail.smtp.starttls.required","true");
    props.setProperty("mail.smtp.ssl.checkserveridentity","true");
    props.setProperty("mail.smtp.connectiontimeout","5000");
    props.setProperty("mail.smtp.timeout","5000");
    props.setProperty("mail.smtp.writetimeout","5000");
    props.setProperty("mail.debug","false");
    try {
      var message=sender.createMimeMessage();
      var helper=new MimeMessageHelper(message,"UTF-8");
      helper.setFrom("nhut0868103349@gmail.com","Sân Nhà");
      helper.setTo(email);
      helper.setSubject("Sân Nhà · " + ("RESET".equals(purpose)?"Đặt lại mật khẩu":"Xác thực email"));
      helper.setText("Mã OTP của bạn: " + code + ". Mã có hiệu lực 5 phút, chỉ dùng một lần. Không chia sẻ mã này.");
      sender.send(message);
    } catch (Exception ex) {
      // Do not propagate SMTP diagnostics, message contents or credentials.
      throw new OtpDeliveryException();
    }
  }
}
