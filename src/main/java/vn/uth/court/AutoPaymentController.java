package vn.uth.court;

import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** Trang bật thanh toán tự động (SePay) của chủ sân và của Sân Nhà cho phí duy trì. */
@Controller
public class AutoPaymentController {
  private final AutoPaymentService payments;
  private final AccountService accounts;
  private final FeeService fees;

  public AutoPaymentController(AutoPaymentService payments, AccountService accounts, FeeService fees) {
    this.payments = payments;
    this.accounts = accounts;
    this.fees = fees;
  }

  private static String webhookUrl() {
    return ServletUriComponentsBuilder.fromCurrentContextPath().path("/api/sepay/webhook").toUriString();
  }

  @GetMapping("/owner/payments")
  String owner(Principal p, Model m) {
    Account owner = accounts.current(p.getName());
    m.addAttribute("status", payments.status(PaymentHook.ownerScope(owner.getId())));
    m.addAttribute("webhookUrl", webhookUrl());
    m.addAttribute("bankReady", owner.hasBankAccount());
    m.addAttribute("bankLabel", owner.hasBankAccount()
        ? AppConstants.BANKS.getOrDefault(owner.getBankCode(), owner.getBankCode()) + " · " + owner.getBankAccountNo() + " · " + owner.getBankAccountName() : null);
    return "owner-payments";
  }

  @PostMapping("/owner/payments/key")
  String ownerKey(Principal p, RedirectAttributes r) {
    Account owner = accounts.current(p.getName());
    r.addFlashAttribute("newKey", payments.issueKey(PaymentHook.ownerScope(owner.getId()), owner.getId()));
    r.addFlashAttribute("success", "Đã tạo khóa kết nối. Sao chép khóa bên dưới vào SePay ngay, khóa chỉ hiện một lần.");
    return "redirect:/owner/payments";
  }

  @PostMapping("/owner/payments/key/delete")
  String ownerRevoke(Principal p, RedirectAttributes r) {
    payments.revoke(PaymentHook.ownerScope(accounts.current(p.getName()).getId()));
    r.addFlashAttribute("success", "Đã tắt thanh toán tự động. Bạn xác nhận tiền và hoàn tiền bằng tay như trước.");
    return "redirect:/owner/payments";
  }

  @GetMapping("/admin/payments")
  String admin(Principal p, Model m) {
    var settings = fees.settings(p.getName());
    m.addAttribute("status", payments.status(PaymentHook.PLATFORM));
    m.addAttribute("webhookUrl", webhookUrl());
    m.addAttribute("bankReady", settings.isBankReady());
    m.addAttribute("bankLabel", settings.isBankReady()
        ? AppConstants.BANKS.getOrDefault(settings.getBankCode(), settings.getBankCode()) + " · " + settings.getBankAccountNo() + " · " + settings.getBankAccountName() : null);
    return "admin-payments";
  }

  @PostMapping("/admin/payments/key")
  String adminKey(Principal p, RedirectAttributes r) {
    fees.settings(p.getName());
    r.addFlashAttribute("newKey", payments.issueKey(PaymentHook.PLATFORM, null));
    r.addFlashAttribute("success", "Đã tạo khóa kết nối cho tài khoản nhận phí. Sao chép khóa bên dưới vào SePay ngay, khóa chỉ hiện một lần.");
    return "redirect:/admin/payments";
  }

  @PostMapping("/admin/payments/key/delete")
  String adminRevoke(Principal p, RedirectAttributes r) {
    fees.settings(p.getName());
    payments.revoke(PaymentHook.PLATFORM);
    r.addFlashAttribute("success", "Đã tắt tự xác nhận phí duy trì. Admin xác nhận từng khoản bằng tay như trước.");
    return "redirect:/admin/payments";
  }
}
