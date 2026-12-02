package vn.uth.court;
public interface OtpMailer {
  void checkReady();
  void send(String email, String purpose, String code);
}
