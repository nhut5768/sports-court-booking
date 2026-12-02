package vn.uth.court;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class BookingPolicyController {
 @GetMapping("/policies/booking") String policy(Model model){
  model.addAttribute("policy",AssistantLookupService.policyText());
  return "booking-policy";
 }
}
