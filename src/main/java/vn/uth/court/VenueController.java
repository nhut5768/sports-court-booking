package vn.uth.court;

import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class VenueController {
  private final VenueService service;
  private final AccountService accounts;
  public VenueController(VenueService service,AccountService accounts){this.service=service;this.accounts=accounts;}
  @PostMapping("/owner/venues/{id}")
  String update(@PathVariable Long id,@RequestParam String name,@RequestParam String address,@RequestParam String area,Principal p,RedirectAttributes r){
    service.update(id,name,address,area,accounts.current(p.getName()));
    r.addFlashAttribute("success","Đã cập nhật thông tin chung của địa điểm.");return "redirect:/owner";
  }
}
