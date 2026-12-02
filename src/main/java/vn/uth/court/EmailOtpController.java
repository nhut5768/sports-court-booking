package vn.uth.court;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
@Controller
public class EmailOtpController {
 private final EmailOtpService otp;
 private final AccountService accounts;
 public EmailOtpController(EmailOtpService otp,AccountService accounts){this.otp=otp;this.accounts=accounts;}
 private boolean resetRequest(HttpServletRequest request){
  return request.getRequestURI().substring(request.getContextPath().length()).startsWith("/password/");
 }
 @GetMapping({"/password/forgot","/email/verify"})
 String page(HttpServletRequest request,Principal user,Model model){
  model.addAttribute("reset",resetRequest(request));
  boolean locked=!resetRequest(request)&&user!=null;
  model.addAttribute("emailLocked",locked);
  if(locked||(user!=null&&!model.containsAttribute("email")))model.addAttribute("email",user.getName());
  var session=request.getSession(false);
  if(locked&&session!=null){
   Object error=session.getAttribute(RoleLoginSuccessHandler.OTP_ERROR);
   if(error!=null){model.addAttribute("error",error);session.removeAttribute(RoleLoginSuccessHandler.OTP_ERROR);}
  }
  return "email-otp";
 }
 @PostMapping({"/password/forgot","/email/send"})
 String send(@RequestParam(defaultValue="") String email,Principal user,HttpServletRequest request,RedirectAttributes flash){
  boolean reset=resetRequest(request);
  if(!reset&&user!=null)email=user.getName();
  try{otp.send(email,reset?"RESET":"VERIFY",request.getRemoteAddr());flash.addFlashAttribute("notice",EmailOtpService.GENERIC);}
  catch(OtpDeliveryException ex){flash.addFlashAttribute(reset?"notice":"error",reset?EmailOtpService.GENERIC:ex.getMessage());}
  catch(IllegalArgumentException ex){flash.addFlashAttribute("error",ex.getMessage());}
  flash.addFlashAttribute("email",email.length()<=190?email:"");
  return "redirect:"+(reset?"/password/forgot":"/email/verify");
 }
 @PostMapping({"/password/reset","/email/confirm"})
 String confirm(@RequestParam(defaultValue="") String email,@RequestParam String code,
   @RequestParam(defaultValue="") String password,@RequestParam(defaultValue="") String confirm,
   Principal user,HttpServletRequest request,RedirectAttributes flash){
  boolean reset=resetRequest(request);
  if(!reset&&user!=null)email=user.getName();
  try{
   otp.confirm(email,reset?"RESET":"VERIFY",code,password,confirm);
   flash.addFlashAttribute("success",reset?"Đã đổi mật khẩu. Vui lòng đăng nhập lại.":"Email đã được xác thực.");
   return "redirect:"+(!reset&&user!=null?RoleLoginSuccessHandler.destination(accounts.current(user.getName())):"/login");
  }
  catch(IllegalArgumentException ex){flash.addFlashAttribute("error",ex.getMessage());}
  flash.addFlashAttribute("email",email.length()<=190?email:"");
  return "redirect:"+(reset?"/password/forgot":"/email/verify");
 }
 @ModelAttribute
 void noCache(jakarta.servlet.http.HttpServletResponse response){response.setHeader("Cache-Control","no-store");}
}
