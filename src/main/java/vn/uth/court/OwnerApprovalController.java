package vn.uth.court;
import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
@Controller
public class OwnerApprovalController {
 private final OwnerApprovalService approvals;
 @ModelAttribute("currentOwnerTermsVersion") String currentOwnerTermsVersion(){return OwnerTerms.VERSION;}
 public OwnerApprovalController(OwnerApprovalService approvals){this.approvals=approvals;}
 @GetMapping("/owner/application") String mine(Principal p,Model m){m.addAttribute("entry",approvals.mine(p.getName()));return "owner-application";}
 @GetMapping("/admin/owners") String list(Principal p,@RequestParam(defaultValue="PENDING")String state,@RequestParam(defaultValue="0")int page,Model m){
  m.addAttribute("entries",approvals.list(p.getName(),state,page));m.addAttribute("state",state);return "admin-owners";
 }
 @GetMapping("/admin/owners/{id}") String detail(Principal p,@PathVariable long id,Model m){
  m.addAttribute("entry",approvals.detail(p.getName(),id));m.addAttribute("history",approvals.history(p.getName(),id));return "admin-owner";
 }
 @PostMapping("/admin/owners/{id}/decision") String decide(Principal p,@PathVariable long id,@RequestParam String decision,@RequestParam(defaultValue="")String reason,RedirectAttributes flash){
  try{approvals.decide(p.getName(),id,decision,reason);flash.addFlashAttribute("success","Hồ sơ đã được xử lý.");}
  catch(IllegalArgumentException ex){flash.addFlashAttribute("error",ex.getMessage());}
  return "redirect:/admin/owners/"+id;
 }
}
