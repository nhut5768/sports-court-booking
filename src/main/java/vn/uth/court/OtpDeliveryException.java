package vn.uth.court;

/** A sanitized delivery failure; never retains SMTP diagnostics or message contents. */
public class OtpDeliveryException extends IllegalArgumentException {
  public OtpDeliveryException() {
    super("Không thể gửi email lúc này. Vui lòng thử lại sau.");
  }
}
