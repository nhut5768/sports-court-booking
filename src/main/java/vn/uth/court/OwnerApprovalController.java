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
 public OwnerApprovalController(OwnerApprovalService approvals,OwnerDocumentService files){this.approvals=approvals;this.files=files;}
 private final OwnerDocumentService files;
 @GetMapping("/owner/application") String mine(Principal p,Model m){
  m.addAttribute("entry",approvals.mine(p.getName()));m.addAttribute("documents",approvals.documents(p.getName(),0,false));
  m.addAttribute("documentKinds",OwnerDocumentService.KINDS);return "owner-application";
 }
 @PostMapping("/owner/application/documents") String upload(Principal p,@RequestParam String kind,@RequestParam(name="file",required=false) org.springframework.web.multipart.MultipartFile file,RedirectAttributes flash){
  try{files.replace(p.getName(),kind,file);flash.addFlashAttribute("success","Đã cập nhật "+OwnerDocumentService.KINDS.get(kind)+".");}
  catch(IllegalArgumentException ex){flash.addFlashAttribute("error",ex.getMessage());}
  return "redirect:/owner/application";
 }
 @PostMapping("/owner/application/resubmit") String resubmit(Principal p,RedirectAttributes flash){
  try{approvals.resubmit(p.getName());flash.addFlashAttribute("success","Đã gửi lại hồ sơ, vui lòng chờ admin duyệt.");}
  catch(IllegalArgumentException ex){flash.addFlashAttribute("error",ex.getMessage());}
  return "redirect:/owner/application";
 }
 @GetMapping("/owner/application/documents/{kind}") org.springframework.http.ResponseEntity<byte[]> ownFile(Principal p,@PathVariable String kind){
  var a=approvals.mine(p.getName());return serve(files.read(p.getName(),a.id(),kind));
 }
 @GetMapping("/admin/owners/{id}/documents/{kind}") org.springframework.http.ResponseEntity<byte[]> adminFile(Principal p,@PathVariable long id,@PathVariable String kind){
  return serve(files.read(p.getName(),id,kind));
 }
 /** Personal documents: never cached, never sniffed, PDFs shown sandboxed. */
 private static org.springframework.http.ResponseEntity<byte[]> serve(OwnerDocumentService.File f){
  return org.springframework.http.ResponseEntity.ok()
   .contentType(org.springframework.http.MediaType.parseMediaType(f.contentType()))
   .header("Cache-Control","private, no-store").header("X-Content-Type-Options","nosniff")
   .header("Content-Security-Policy","sandbox; default-src 'none'; img-src 'self'; style-src 'unsafe-inline'")
   .header("Content-Disposition",org.springframework.http.ContentDisposition.inline().filename(f.downloadName()).build().toString())
   .body(f.content());
 }
 @GetMapping("/admin/owners") String list(Principal p,@RequestParam(defaultValue="PENDING")String state,@RequestParam(defaultValue="0")int page,Model m){
  m.addAttribute("entries",approvals.list(p.getName(),state,page));m.addAttribute("state",state);return "admin-owners";
 }
 @GetMapping("/admin/owners/{id}") String detail(Principal p,@PathVariable long id,Model m){
  m.addAttribute("entry",approvals.detail(p.getName(),id));m.addAttribute("history",approvals.history(p.getName(),id));
  m.addAttribute("documents",approvals.documents(p.getName(),id,true));m.addAttribute("documentKinds",OwnerDocumentService.KINDS);return "admin-owner";
 }
 @PostMapping("/admin/owners/{id}/decision") String decide(Principal p,@PathVariable long id,@RequestParam String decision,@RequestParam(defaultValue="")String reason,RedirectAttributes flash){
  try{approvals.decide(p.getName(),id,decision,reason);flash.addFlashAttribute("success","Hồ sơ đã được xử lý.");}
  catch(IllegalArgumentException ex){flash.addFlashAttribute("error",ex.getMessage());}
  return "redirect:/admin/owners/"+id;
 }
}
