package vn.uth.court;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Set;
import org.springframework.data.domain.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OwnerApprovalService {
 public record Profile(long id,String name,String email,String phone,boolean emailVerified,
     String state,Long reviewerId,LocalDateTime reviewedAt,String reason,LocalDateTime createdAt,
     String termsVersion,LocalDateTime termsAcceptedAt,String openingFeeLabel,boolean documentsRequired){}
 private final AccountRepository accounts;
 private final AdminAuditRepository audit;
 private final AdminControlRepository control;
 private final Clock clock;
 private final FeeService fees;
 private final OwnerDocumentService documents;
 public OwnerApprovalService(AccountRepository accounts,AdminAuditRepository audit,AdminControlRepository control,Clock clock,FeeService fees,OwnerDocumentService documents){
  this.accounts=accounts;this.audit=audit;this.control=control;this.clock=clock;this.fees=fees;this.documents=documents;
 }
 /** New owners need every verification file before review; legacy owners never submitted any. */
 public boolean documentsRequired(Account a){return a.isOwnerApprovalRequired();}
 @Transactional(readOnly=true) public java.util.Map<String,OwnerDocumentService.Summary> documents(String actor,long id,boolean admin){
  if(admin){admin(actor);return documents.summaries(owner(id).getId());}
  var a=accounts.findByEmail(actor).filter(Account::isOwner).orElseThrow(()->new AccessDeniedException("Chỉ chủ sân được xem hồ sơ này."));
  return documents.summaries(a.getId());
 }
 /** A rejected owner sends the application again after fixing the files. */
 @Transactional public void resubmit(String email){
  control.lockControl().orElseThrow(()->new IllegalStateException("Chưa có schema quản trị."));
  var found=accounts.findByEmail(email).filter(Account::isOwner).orElseThrow(()->new AccessDeniedException("Chỉ chủ sân được gửi hồ sơ."));
  var a=accounts.lockForChat(found.getId()).orElseThrow();
  if(!a.isOwnerApprovalRequired()||!"REJECTED".equals(a.getOwnerApprovalStatus()))throw new IllegalArgumentException("Chỉ gửi lại hồ sơ đã bị từ chối.");
  var missing=documents.missing(a.getId());
  if(!missing.isEmpty())throw new IllegalArgumentException("Còn thiếu: "+String.join(", ",missing)+".");
  a.setOwnerApprovalStatus("PENDING");a.setOwnerReviewedBy(null);a.setOwnerReviewedAt(null);
  audit.save(new AdminAudit(a.getId(),a.getId(),"OWNER_RESUBMITTED","Chủ sân gửi lại hồ sơ sau khi bổ sung giấy tờ."));
  accounts.saveAndFlush(a);
 }
 private Account admin(String email){
  var a=accounts.findByEmail(email).orElseThrow(()->new AccessDeniedException("Không có quyền quản trị."));
  if(!a.isAdmin()||a.isLocked())throw new AccessDeniedException("Không có quyền quản trị.");return a;
 }
 private Account owner(long id){return accounts.findById(id).filter(Account::isOwner).orElseThrow(()->new NotFoundException("Không tìm thấy hồ sơ chủ sân."));}
 private Profile view(Account a){return new Profile(a.getId(),a.getName(),a.getEmail(),a.getPhone(),a.isEmailVerified(),a.getOwnerApprovalStatus(),a.getOwnerReviewedBy(),a.getOwnerReviewedAt(),a.getOwnerReviewReason(),a.getCreatedAt(),a.getOwnerTermsVersion(),a.getOwnerTermsAcceptedAt(),a.openingFeeLabel(),documentsRequired(a));}
 @Transactional(readOnly=true) public Profile mine(String email){
  var a=accounts.findByEmail(email).filter(Account::isOwner).orElseThrow(()->new AccessDeniedException("Chỉ chủ sân được xem hồ sơ này."));return view(a);
 }
 @Transactional(readOnly=true) public Page<Profile> list(String actor,String state,int page){
  admin(actor);if(!Set.of("PENDING","APPROVED","REJECTED").contains(state))throw new IllegalArgumentException("Trạng thái không hợp lệ.");
  var pageable=PageRequest.of(Math.max(0,page),15);
  return ("PENDING".equals(state)?accounts.pendingOwnerApplications(pageable):accounts.findByRoleAndOwnerApprovalStatusAndEmailVerifiedTrueOrderByCreatedAtAsc("OWNER",state,pageable)).map(this::view);
 }
 @Transactional(readOnly=true) public Profile detail(String actor,long id){admin(actor);return view(owner(id));}
 @Transactional(readOnly=true) public Page<AdminAudit> history(String actor,long id){admin(actor);owner(id);return audit.findByTargetIdOrderByIdDesc(id,PageRequest.of(0,50));}
 @Transactional public void decide(String actor,long id,String decision,String reason){
  if(!Set.of("APPROVED","REJECTED").contains(decision))throw new IllegalArgumentException("Quyết định không hợp lệ.");
  String text=reason==null?"":reason.trim();
  if(text.length()>250||("REJECTED".equals(decision)&&text.isBlank()))throw new IllegalArgumentException("Từ chối cần lý do, tối đa 250 ký tự.");
  control.lockControl().orElseThrow(()->new IllegalStateException("Chưa có schema quản trị."));
  var by=admin(actor);
  var a=accounts.lockForChat(id).filter(Account::isOwner).orElseThrow(()->new NotFoundException("Không tìm thấy hồ sơ chủ sân."));
  if(!a.isOwnerApprovalRequired())throw new IllegalArgumentException("Chủ sân cũ tiếp tục hoạt động, không thuộc hồ sơ chờ duyệt.");
  if(!"PENDING".equals(a.getOwnerApprovalStatus())){
   if(decision.equals(a.getOwnerApprovalStatus()))return; // Idempotent repeat: keep original reviewer/history.
   throw new IllegalArgumentException("Hồ sơ đã được xử lý. Vui lòng tải lại trang.");
  }
  if(!a.isEmailVerified()||a.requiresEmailOtp())throw new IllegalArgumentException("Chủ sân cần xác thực email trước khi xét duyệt.");
  if(a.isLocked())throw new IllegalArgumentException("Tài khoản chủ sân đang bị khóa.");
  if(!a.hasAcceptedOwnerTerms())throw new IllegalArgumentException("Chủ sân cần đồng ý điều khoản hiện hành trước khi xét duyệt.");
  if("APPROVED".equals(decision)&&documentsRequired(a)&&!documents.complete(a.getId()))
   throw new IllegalArgumentException("Chưa đủ giấy tờ để duyệt. Còn thiếu: "+String.join(", ",documents.missing(a.getId()))+".");
  a.setOwnerApprovalStatus(decision);a.setOwnerReviewedBy(by.getId());a.setOwnerReviewedAt(LocalDateTime.now(clock));a.setOwnerReviewReason(text);
  if("REJECTED".equals(decision))fees.voidRejectedOpening(actor,id);
  audit.save(new AdminAudit(by.getId(),a.getId(),"OWNER_"+decision,text.isBlank()?"Đã duyệt hồ sơ chủ sân.":text));
  accounts.saveAndFlush(a);
  if("APPROVED".equals(decision))fees.assessNewOwner(a);
 }
}
