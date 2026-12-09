package vn.uth.court;

import java.math.BigDecimal;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * SePay gọi vào đây mỗi khi tài khoản đã liên kết có biến động. Xác thực bằng khóa trong header
 * "Authorization: Apikey …". Trả {"success": true} cho mọi giao dịch đã ghi nhận (kể cả không khớp)
 * để SePay không gửi lại; lỗi máy chủ thì SePay tự gửi lại và giao dịch trùng được bỏ qua.
 */
@RestController
public class SePayWebhookController {
  private static final Logger log = LoggerFactory.getLogger(SePayWebhookController.class);
  private final AutoPaymentService payments;

  public SePayWebhookController(AutoPaymentService payments) {
    this.payments = payments;
  }

  @PostMapping(path = "/api/sepay/webhook", consumes = "application/json")
  ResponseEntity<Map<String, Object>> receive(@RequestHeader(name = "Authorization", required = false) String authorization,
      @RequestBody Map<String, Object> body) {
    var hook = payments.authenticate(authorization).orElse(null);
    if (hook == null) return ResponseEntity.status(401).body(Map.of("success", false, "message", "Khóa không hợp lệ."));
    AutoPaymentService.Event event;
    try {
      event = new AutoPaymentService.Event(text(body.get("id")), text(body.get("gateway")), text(body.get("transactionDate")),
          text(body.get("accountNumber")), text(body.get("content")), text(body.get("transferType")), amount(body.get("transferAmount")),
          text(body.get("referenceCode")));
    } catch (NumberFormatException e) {
      return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Số tiền không hợp lệ."));
    }
    String recorded;
    try {
      var outcome = payments.receive(hook, event);
      log.info("SePay {} tx {}: {} {}", hook.getScopeKey(), event.id(), outcome.outcome(), outcome.target());
      recorded = outcome.outcome();
    } catch (IllegalArgumentException e) {
      return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
    } catch (DataIntegrityViolationException e) {
      // SePay gửi lại cùng giao dịch song song: lần kia đã ghi nhận, trả 200 để SePay thôi gửi lại
      recorded = PaymentTransaction.IGNORED;
    }
    return ResponseEntity.ok(Map.of("success", true, "outcome", recorded));
  }

  private static String text(Object value) {
    return value == null ? null : String.valueOf(value);
  }

  private static BigDecimal amount(Object value) {
    if (value == null) return null;
    return value instanceof Number n ? new BigDecimal(n.toString()) : new BigDecimal(String.valueOf(value).trim());
  }
}
