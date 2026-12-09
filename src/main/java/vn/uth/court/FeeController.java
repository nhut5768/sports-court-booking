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
 private final FeeService fees;private final AccountService accounts;private final Clock clock;private final WorkspaceService workspace;private final AutoPaymentService autoPayments;
 public FeeController(FeeService fees,AccountService accounts,Clock clock,WorkspaceService workspace,AutoPaymentService autoPayments){this.fees=fees;this.accounts=accounts;this.clock=clock;this.workspace=workspace;this.autoPayments=autoPayments;}
 @GetMapping("/admin/revenue") String revenue(Principal p,@RequestParam(required=false)Long ownerId,@RequestParam(defaultValue="")String month,
   @RequestParam(defaultValue="")String kind,@RequestParam(defaultValue="")String state,@RequestParam(defaultValue="0")int page,
   @RequestParam(required=false)String fromMonth,@RequestParam(required=false)String toMonth,Model m){
  String first=fromMonth==null?YearMonth.now(clock).minusMonths(5).toString():fromMonth,last=toMonth==null?YearMonth.now(clock).toString():toMonth;
  m.addAttribute("chart",workspace.feeChart(p.getName(),first,last));m.addAttribute("fromMonth",first);m.addAttribute("toMonth",last);
  var d=fees.dashboard(p.getName(),ownerId,month,kind,state,page);m.addAttribute("rows",d.rows());m.addAttribute("totals",d.totals());
  m.addAttribute("ownerId",ownerId);m.addAttribute("month",month);m.addAttribute("kind",kind);m.addAttribute("state",state);
  m.addAttribute("bankReady",fees.bankReady(p.getName(),true));m.addAttribute("offer",fees.offer());m.addAttribute("overdue",fees.overdue(p.getName()));
  m.addAttribute("currentMonth",YearMonth.now(clock).toString());return "admin-revenue";
 }
 @GetMapping("/admin/revenue/settings") String settings(Principal p,Model m){m.addAttribute("settings",fees.settings(p.getName()));m.addAttribute("banks",AppConstants.BANKS);return "fee-settings";}
 @PostMapping("/admin/revenue/settings") String settingsPost(Principal p,@RequestParam BigDecimal monthlyAmount,@RequestParam Integer dueDay,
   @RequestParam(defaultValue="")String bankCode,@RequestParam(defaultValue="")String bankAccountNo,@RequestParam(defaultValue="")String bankAccountName,RedirectAttributes r){
  try{int updated=fees.configure(p.getName(),monthlyAmount,dueDay,bankCode,bankAccountNo,bankAccountName);
   r.addFlashAttribute("success",updated==0?"Đã lưu cấu hình phí.":"Đã lưu cấu hình phí và cập nhật "+updated+" khoản chưa thanh toán theo mức mới.");}
  catch(IllegalArgumentException ex){r.addFlashAttribute("error",ex.getMessage());}
  return "redirect:/admin/revenue/settings";
 }
 @PostMapping("/admin/revenue/bill") String bill(Principal p,RedirectAttributes r){
  try{int created=fees.billCurrentMonth(p.getName());r.addFlashAttribute("success",created==0?"Không có chủ sân nào cần lập thêm phí tháng này.":"Đã lập phí duy trì tháng này cho "+created+" chủ sân.");}
  catch(IllegalArgumentException ex){r.addFlashAttribute("error",ex.getMessage());}
  return "redirect:/admin/revenue";
 }
 @GetMapping("/owner/fees") String mine(Principal p,@RequestParam(defaultValue="0")int page,Model m){
  m.addAttribute("account",accounts.current(p.getName()));m.addAttribute("rows",fees.mine(p.getName(),page));
  m.addAttribute("bankReady",fees.bankReady(p.getName(),false));m.addAttribute("offer",fees.offer());m.addAttribute("now",fees.now());return "owner-fees";
 }
 @GetMapping("/admin/revenue/charges/{id}") String adminDetail(Principal p,@PathVariable long id,Model m){return detail(p,id,true,m);}
 @GetMapping("/owner/fees/{id}") String ownerDetail(Principal p,@PathVariable long id,Model m){return detail(p,id,false,m);}
 /** Trạng thái khoản phí cho trang chờ thanh toán tự cập nhật khi tiền về. */
 @GetMapping(path="/owner/fees/{id}/state",produces="application/json") @org.springframework.web.bind.annotation.ResponseBody
 java.util.Map<String,String> state(Principal p,@PathVariable long id){return java.util.Map.of("state",fees.detail(p.getName(),id,false).charge().getStatus());}
 private String detail(Principal p,long id,boolean admin,Model m){m.addAttribute("detail",fees.detail(p.getName(),id,admin));m.addAttribute("admin",admin);m.addAttribute("autoPay",!admin&&autoPayments.platformEnabled());return "fee-detail";}
 @PostMapping("/owner/fees/{id}/report") String report(Principal p,@PathVariable long id,RedirectAttributes r){return act(()->fees.report(p.getName(),id),"/owner/fees/"+id,r);}
 @PostMapping("/admin/revenue/charges/{id}/confirm") String confirm(Principal p,@PathVariable long id,@RequestParam(defaultValue="")String from,RedirectAttributes r){
  return act(()->fees.confirm(p.getName(),id),"list".equals(from)?"/admin/revenue":"/admin/revenue/charges/"+id,r);
 }
 private String act(Runnable action,String url,RedirectAttributes r){try{action.run();r.addFlashAttribute("success","Đã ghi nhận. Vui lòng kiểm tra trạng thái khoản phí.");}catch(IllegalArgumentException ex){r.addFlashAttribute("error",ex.getMessage());}return "redirect:"+url;}
}
