package vn.uth.court;
import java.security.Principal;
import java.math.BigDecimal;
import java.time.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
@Controller
public class FeeController {
 private final FeeService fees;private final AccountService accounts;private final Clock clock;private final WorkspaceService workspace;
 public FeeController(FeeService fees,AccountService accounts,Clock clock,WorkspaceService workspace){this.fees=fees;this.accounts=accounts;this.clock=clock;this.workspace=workspace;}
 @GetMapping("/admin/revenue") String revenue(Principal p,@RequestParam(required=false)Long ownerId,@RequestParam(defaultValue="")String month,
   @RequestParam(defaultValue="")String kind,@RequestParam(defaultValue="")String state,@RequestParam(defaultValue="0")int page,
   @RequestParam(required=false)String fromMonth,@RequestParam(required=false)String toMonth,Model m){
  String first=fromMonth==null?YearMonth.now(clock).minusMonths(5).toString():fromMonth,last=toMonth==null?YearMonth.now(clock).toString():toMonth;
  m.addAttribute("chart",workspace.feeChart(p.getName(),first,last));m.addAttribute("fromMonth",first);m.addAttribute("toMonth",last);
  var d=fees.dashboard(p.getName(),ownerId,month,kind,state,page);m.addAttribute("rows",d.rows());m.addAttribute("totals",d.totals());
  m.addAttribute("ownerId",ownerId);m.addAttribute("month",month);m.addAttribute("kind",kind);m.addAttribute("state",state);
  m.addAttribute("bankReady",fees.bankReady(p.getName(),true));m.addAttribute("previousMonth",YearMonth.now(clock).minusMonths(1).toString());return "admin-revenue";
 }
 @GetMapping("/admin/revenue/settings") String settings(Principal p,Model m){m.addAttribute("settings",fees.settings(p.getName()));m.addAttribute("banks",AppConstants.BANKS);return "fee-settings";}
 @PostMapping("/admin/revenue/settings") String settingsPost(Principal p,@RequestParam BigDecimal openingAmount,@RequestParam BigDecimal commissionRate,
   @RequestParam(defaultValue="")String bankCode,@RequestParam(defaultValue="")String bankAccountNo,@RequestParam(defaultValue="")String bankAccountName,RedirectAttributes r){
  return act(()->fees.configure(p.getName(),openingAmount,commissionRate,bankCode,bankAccountNo,bankAccountName),"/admin/revenue/settings",r);
 }
 @GetMapping("/admin/revenue/preview") String preview(Principal p,@RequestParam long ownerId,@RequestParam String month,Model m){m.addAttribute("preview",fees.previewAdmin(p.getName(),ownerId,month));return "fee-preview";}
 @PostMapping("/admin/revenue/close") String close(Principal p,@RequestParam long ownerId,@RequestParam String month,RedirectAttributes r){
  try{return "redirect:/admin/revenue/charges/"+fees.closeMonth(p.getName(),ownerId,month);}catch(IllegalArgumentException ex){r.addFlashAttribute("error",ex.getMessage());return "redirect:/admin/revenue";}
 }
 @GetMapping("/owner/fees") String mine(Principal p,@RequestParam(defaultValue="0")int page,@RequestParam(required=false)String month,Model m){
  m.addAttribute("account",accounts.current(p.getName()));m.addAttribute("rows",fees.mine(p.getName(),page));
  m.addAttribute("bankReady",fees.bankReady(p.getName(),false));m.addAttribute("preview",fees.previewOwner(p.getName(),month==null?YearMonth.now(clock).minusMonths(1).toString():month));return "owner-fees";
 }
 @GetMapping("/admin/revenue/charges/{id}") String adminDetail(Principal p,@PathVariable long id,Model m){return detail(p,id,true,m);}
 @GetMapping("/owner/fees/{id}") String ownerDetail(Principal p,@PathVariable long id,Model m){return detail(p,id,false,m);}
 private String detail(Principal p,long id,boolean admin,Model m){m.addAttribute("detail",fees.detail(p.getName(),id,admin));m.addAttribute("admin",admin);return "fee-detail";}
 @PostMapping("/owner/fees/{id}/report") String report(Principal p,@PathVariable long id,RedirectAttributes r){return act(()->fees.report(p.getName(),id),"/owner/fees/"+id,r);}
 @PostMapping("/admin/revenue/charges/{id}/confirm") String confirm(Principal p,@PathVariable long id,RedirectAttributes r){return act(()->fees.confirm(p.getName(),id),"/admin/revenue/charges/"+id,r);}
 private String act(Runnable action,String url,RedirectAttributes r){try{action.run();r.addFlashAttribute("success","Đã ghi nhận. Vui lòng kiểm tra trạng thái khoản phí.");}catch(IllegalArgumentException ex){r.addFlashAttribute("error",ex.getMessage());}return "redirect:"+url;}
}
