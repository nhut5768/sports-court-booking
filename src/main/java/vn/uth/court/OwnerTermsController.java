package vn.uth.court;
import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
@Controller
public class OwnerTermsController {
 private final OwnerTermsService terms;private final AccountService accounts;
 public OwnerTermsController(OwnerTermsService terms,AccountService accounts){this.terms=terms;this.accounts=accounts;}
 @GetMapping("/terms/owners") String read(@RequestParam(required=false)String version,Model m){
  if(version!=null&&OwnerTerms.ARCHIVED.contains(version))return "owner-terms-"+version;
  if(version!=null&&!OwnerTerms.VERSION.equals(version))throw new NotFoundException("Không tìm thấy phiên bản điều khoản.");
  m.addAttribute("termsVersion",OwnerTerms.VERSION);m.addAttribute("confirm",false);return "owner-terms";
 }
 @GetMapping("/owner/terms") String page(Principal p,Model m){
  if(!accounts.current(p.getName()).isOwner())throw new org.springframework.security.access.AccessDeniedException("Chỉ dành cho chủ sân.");
  m.addAttribute("termsVersion",OwnerTerms.VERSION);m.addAttribute("confirm",true);return "owner-terms";
 }
 @PostMapping("/owner/terms") String accept(Principal p,@RequestParam(defaultValue="false")boolean accepted,
   @RequestParam(defaultValue="")String version,RedirectAttributes flash){
  try{terms.accept(p.getName(),accepted,version);}
  catch(IllegalArgumentException ex){flash.addFlashAttribute("error",ex.getMessage());return "redirect:/owner/terms";}
  return "redirect:"+RoleLoginSuccessHandler.destination(accounts.current(p.getName()));
 }
}
