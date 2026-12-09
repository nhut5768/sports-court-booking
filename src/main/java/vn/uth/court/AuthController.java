package vn.uth.court;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class AuthController {
  private final AccountService accounts;
  @ModelAttribute("ownerTermsVersion") String ownerTermsVersion(){return OwnerTerms.VERSION;}
  @ModelAttribute("ownerFeeOffer") FeeService.Offer ownerFeeOffer(jakarta.servlet.http.HttpServletRequest request){
    return request.getRequestURI().endsWith("/register/owner")?accounts.ownerFeeOffer():null;
  }
  private final org.springframework.beans.factory.ObjectProvider<org.springframework.security.oauth2.client.registration.ClientRegistrationRepository> clients;

  private final EmailOtpService otp;
  private final AccountRepository accountRepository;

  public AuthController(AccountService accounts, org.springframework.beans.factory.ObjectProvider<org.springframework.security.oauth2.client.registration.ClientRegistrationRepository> clients,
      EmailOtpService otp, AccountRepository accountRepository) {
    this.accounts = accounts;
    this.clients = clients;
    this.otp = otp;
    this.accountRepository = accountRepository;
  }

  /** Email vừa đăng ký trong phiên này, đang chờ nhập OTP ngay trên trang đăng ký. */
  static final String PENDING_EMAIL = "sanNhaRegisterPendingEmail";

  /** Tài khoản vừa tạo: gửi OTP ngay và chuyển trang đăng ký sang bước nhập mã, không cần đăng nhập trước. */
  private String startVerification(String email, HttpServletRequest request, RedirectAttributes flash) {
    String normalized = email.trim().toLowerCase(java.util.Locale.ROOT);
    request.getSession().setAttribute(PENDING_EMAIL, normalized);
    sendCode(normalized, request, flash);
    return "redirect:/register/verify";
  }

  private void sendCode(String email, HttpServletRequest request, RedirectAttributes flash) {
    try {
      otp.send(email, "VERIFY", request.getRemoteAddr());
    } catch (IllegalArgumentException e) {
      flash.addFlashAttribute("error", "Chưa gửi được mã: " + e.getMessage() + " Bấm “Gửi lại mã” sau ít phút.");
    }
  }

  /** Tài khoản đang chờ xác thực của phiên; rỗng nếu không có hoặc đã xác thực xong. */
  private java.util.Optional<Account> pending(HttpSession session) {
    Object email = session == null ? null : session.getAttribute(PENDING_EMAIL);
    var account = email == null ? java.util.Optional.<Account>empty() : accountRepository.findByEmail(email.toString());
    if (account.isEmpty() || !account.get().requiresEmailOtp()) {
      if (session != null) session.removeAttribute(PENDING_EMAIL);
      return java.util.Optional.empty();
    }
    return account;
  }

  @GetMapping("/register/verify")
  String verifyStep(HttpServletRequest request, Model m) {
    var account = pending(request.getSession(false)).orElse(null);
    if (account == null) return "redirect:/register";
    m.addAttribute("verifyEmail", account.getEmail());
    m.addAttribute("form", new RegistrationForm());
    return account.isOwner() ? "register-owner" : "register";
  }

  @PostMapping("/register/verify")
  String verify(@RequestParam(defaultValue = "") String code, HttpServletRequest request, RedirectAttributes flash) {
    var account = pending(request.getSession(false)).orElse(null);
    if (account == null) return "redirect:/register";
    try {
      otp.confirm(account.getEmail(), "VERIFY", code.trim(), "", "");
    } catch (IllegalArgumentException e) {
      flash.addFlashAttribute("error", e.getMessage());
      return "redirect:/register/verify";
    }
    request.getSession().removeAttribute(PENDING_EMAIL);
    return "redirect:/login?" + (account.isOwner() ? "owner_verified" : "verified");
  }

  @PostMapping("/register/resend")
  String resend(HttpServletRequest request, RedirectAttributes flash) {
    var account = pending(request.getSession(false)).orElse(null);
    if (account == null) return "redirect:/register";
    sendCode(account.getEmail(), request, flash);
    if (!flash.getFlashAttributes().containsKey("error"))
      flash.addFlashAttribute("notice", "Đã gửi lại mã nếu lần gửi trước cách đây hơn 60 giây. Kiểm tra hộp thư và mục Spam.");
    return "redirect:/register/verify";
  }

  @GetMapping("/login")
  String login(Model model) {
    model.addAttribute("googleEnabled", GoogleOAuthConfig.googleEnabled(clients.getIfAvailable()));
    return "login";
  }

  @GetMapping("/account/password")
  String changePassword(Principal p, Model m) {
    m.addAttribute("forced", accounts.current(p.getName()).getMustChangePassword());
    return "change-password";
  }

  @PostMapping("/account/password")
  String changePasswordPost(
      @RequestParam String current,
      @RequestParam String password,
      @RequestParam String confirm,
      Principal p,
      RedirectAttributes r) {
    try {
      accounts.changePassword(p.getName(), current, password, confirm);
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
      return "redirect:/account/password";
    }
    r.addFlashAttribute("success", "Đã đổi mật khẩu.");
    return "redirect:/account";
  }

  @PostMapping("/account/phone")
  String savePhone(@RequestParam String phone, Principal p, RedirectAttributes r) {
    try {
      accounts.updatePhone(p.getName(), phone);
      r.addFlashAttribute("success", "Đã cập nhật số điện thoại.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    } catch (org.springframework.dao.DataIntegrityViolationException e) {
      r.addFlashAttribute("error", "Số điện thoại đã được dùng cho tài khoản khác.");
    }
    return "redirect:/account";
  }

  @GetMapping({"/register","/register/customer"})
  String register(Model m) {
    m.addAttribute("form", new RegistrationForm());
    return "register";
  }

  @PostMapping({"/register","/register/customer"})
  String registerPost(@Valid @ModelAttribute("form") RegistrationForm f, BindingResult r, HttpServletRequest request, RedirectAttributes flash) {
    if (r.hasErrors()) {
      return "register";
    }
    try {
      accounts.register(f);
    } catch (IllegalArgumentException e) {
      r.reject("register", e.getMessage());
      return "register";
    } catch (org.springframework.dao.DataIntegrityViolationException e) {
      r.reject("register", "Email hoặc số điện thoại đã được đăng ký.");
      return "register";
    }
    return startVerification(f.getEmail(), request, flash);
  }

  @GetMapping("/register/owner")
  String ownerRegister(Model m) {
    m.addAttribute("form",new RegistrationForm());return "register-owner";
  }
  @PostMapping("/register/owner")
  String ownerRegisterPost(@Valid @ModelAttribute("form") RegistrationForm f,BindingResult r,
      @RequestParam(name="idFront",required=false) MultipartFile idFront,@RequestParam(name="idBack",required=false) MultipartFile idBack,
      @RequestParam(name="businessLicense",required=false) MultipartFile license, HttpServletRequest request, RedirectAttributes flash) {
    if(!OwnerTerms.VERSION.equals(f.getOwnerTermsVersion()))f.setOwnerTermsAccepted(false);
    if(r.hasErrors())return "register-owner";
    var files=new java.util.HashMap<String,MultipartFile>();
    files.put(OwnerDocumentService.ID_FRONT,idFront);files.put(OwnerDocumentService.ID_BACK,idBack);files.put(OwnerDocumentService.LICENSE,license);
    try { accounts.registerOwner(f,files); }
    catch(IllegalArgumentException e){r.reject("register",e.getMessage());return "register-owner";}
    catch(org.springframework.dao.DataIntegrityViolationException e){r.reject("register","Email hoặc số điện thoại đã được đăng ký.");return "register-owner";}
    return startVerification(f.getEmail(), request, flash);
  }

  @GetMapping("/account")
  String account(Principal p, Model m) {
    m.addAttribute("account", accounts.current(p.getName()));
    m.addAttribute("banks", AppConstants.BANKS);
    return "account";
  }

  @PostMapping("/account/bank")
  String saveBank(
      @RequestParam String bankCode,
      @RequestParam String bankAccountNo,
      @RequestParam String bankAccountName,
      Principal p,
      RedirectAttributes r) {
    try {
      accounts.updateBank(p.getName(), bankCode, bankAccountNo, bankAccountName);
      r.addFlashAttribute("success", "Đã lưu tài khoản nhận thanh toán.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/account#bank";
  }

  @PostMapping("/account/payment-qr")
  String savePaymentQr(
      @RequestParam("qr") MultipartFile qr, Principal p, RedirectAttributes r) {
    try {
      accounts.updatePaymentQr(p.getName(), qr);
      r.addFlashAttribute("success", "Đã lưu ảnh QR nhận thanh toán.");
    } catch (IllegalArgumentException e) {
      r.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/account#bank";
  }

  @PostMapping("/account/payment-qr/delete")
  String deletePaymentQr(Principal p, RedirectAttributes r) {
    accounts.removePaymentQr(p.getName());
    r.addFlashAttribute("success", "Đã xóa ảnh QR nhận thanh toán.");
    return "redirect:/account#bank";
  }
}
