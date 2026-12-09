package vn.uth.court;

import java.util.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.data.domain.*;

@Service
public class AdminAccountService {
 public record AccountView(long id,String name,String email,String phone,String role,boolean locked,
     boolean google,boolean mustChangePassword,LocalDateTime createdAt,boolean deleted,LocalDateTime deletedAt,Long deletedBy,String deletionReason) {}
 public record Stats(long customers,long owners,long locked) {}
 private final AccountRepository accounts;
 private final AccountPurgeService purge;
 private final AdminControlRepository control;
 private final AdminAuditRepository audit;
 private final PasswordEncoder passwords;
 private final BookingRepository bookings;
 private final FeeChargeRepository fees;
 private final CourtRepository courts;
 private final org.springframework.context.ApplicationEventPublisher events;
 public AdminAccountService(AccountRepository accounts,AdminControlRepository control,
     AdminAuditRepository audit,PasswordEncoder passwords,BookingRepository bookings,FeeChargeRepository fees,
     CourtRepository courts,org.springframework.context.ApplicationEventPublisher events,AccountPurgeService purge){
  this.purge=purge;
  this.accounts=accounts;this.control=control;this.audit=audit;this.passwords=passwords;
  this.bookings=bookings;this.fees=fees;this.courts=courts;this.events=events;
 }
 private Account admin(String email){
  var a=accounts.findByEmail(email).orElseThrow(()->new AccessDeniedException("Không có quyền quản trị."));
  if(!a.isAdmin()||a.isLocked())throw new AccessDeniedException("Không có quyền quản trị.");return a;
 }
 private void serialize(){control.lockControl().orElseThrow(()->new IllegalStateException("Chưa khởi tạo schema quản trị."));}
 private Account target(long id){return accounts.lockForChat(id).orElseThrow(()->new NotFoundException("Không tìm thấy tài khoản."));}
 private AccountView view(Account a){return new AccountView(a.getId(),a.getName(),a.getEmail(),a.getPhone(),a.getRole(),a.isLocked(),
     a.getGoogleSub()!=null,a.getMustChangePassword(),a.getCreatedAt(),a.isDeleted(),a.getDeletedAt(),a.getDeletedBy(),a.getDeletionReason());}
 @Transactional(readOnly=true) public Stats stats(String actor){admin(actor);return new Stats(accounts.countByRole("CUSTOMER"),accounts.countByRole("OWNER"),accounts.countByLockedTrue());}
 @Transactional(readOnly=true) public Page<AccountView> list(String actor,String q,String role,String state,int page){
  admin(actor);if(q==null||q.length()>100||!Set.of("","ADMIN","OWNER","CUSTOMER").contains(role)||!Set.of("","active","locked","deleted","present").contains(state))
    throw new IllegalArgumentException("Bộ lọc không hợp lệ.");
  return accounts.adminSearch(q.trim(),role,state,PageRequest.of(Math.max(0,page),15)).map(this::view);
 }
 @Transactional(readOnly=true) public AccountView detail(String actor,long id){
  admin(actor);return view(accounts.findById(id).orElseThrow(()->new NotFoundException("Không tìm thấy tài khoản.")));
 }
 @Transactional(readOnly=true) public Page<AdminAudit> journal(String actor,int page){admin(actor);return audit.findAllByOrderByIdDesc(PageRequest.of(Math.max(0,page),20));}
 private void log(Account actor,Account target,String action,String detail){audit.save(new AdminAudit(actor.getId(),target.getId(),action,detail));}
 static String email(String value){
  if(value==null)throw new IllegalArgumentException("Nhập email hợp lệ.");
  String e=value.trim().toLowerCase(Locale.ROOT);
  if(e.length()>190||!e.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))throw new IllegalArgumentException("Nhập email hợp lệ.");return e;
 }
 static String name(String value){
  if(value==null||value.trim().length()<2||value.trim().length()>100)throw new IllegalArgumentException("Tên cần 2–100 ký tự.");
  return value.trim();
 }
 static String phone(String value){return value==null||value.isBlank()?null:Phones.require(value);}
 static void password(String value){
  if(value==null||value.length()<12||value.length()>64||value.getBytes(StandardCharsets.UTF_8).length>72)
    throw new IllegalArgumentException("Mật khẩu khởi tạo cần 12–64 ký tự và tối đa 72 byte UTF-8.");
 }
 private void unique(String email,String phone,Long except){
  accounts.findByEmailIgnoreCase(email).filter(a->!Objects.equals(a.getId(),except)).ifPresent(a->{throw new IllegalArgumentException("Email đã được sử dụng.");});
  if(phone!=null)accounts.findByPhone(phone).filter(a->!Objects.equals(a.getId(),except)).ifPresent(a->{throw new IllegalArgumentException("Số điện thoại đã được sử dụng.");});
 }
 @Transactional public void update(String actor,long id,String name,String email,String phone){
  serialize();var by=admin(actor);var a=target(id);String e=email(email),p=phone(phone);
  requireNotDeleted(a);
  if(a.getGoogleSub()!=null&&!e.equals(a.getEmail()))throw new IllegalArgumentException("Không đổi email tài khoản đã liên kết Google.");
  unique(e,p,a.getId());a.setName(name(name));
  if(!e.equals(a.getEmail())&&a.isOwnerApprovalRequired()){
   a.setEmailVerified(false);a.setOtpVerifiedEmail(null);a.setEmailVerificationRequired(true);
  }
  a.setEmail(e);a.setPhone(p);a.revokeSessions();
  log(by,a,"PROFILE_UPDATED","fields=name,email,phone; sessions revoked");
 }
 private void protect(Account by,Account a,boolean locking){
  if(by.getId().equals(a.getId())&&locking)throw new IllegalArgumentException("Không được tự khóa tài khoản quản trị.");
  if(a.isAdmin()&&!a.isLocked()&&locking&&accounts.countByRoleAndLockedFalse("ADMIN")<=1)
    throw new IllegalArgumentException("Phải giữ ít nhất một quản trị viên đang hoạt động.");
 }
 @Transactional public void lock(String actor,long id,boolean locked){
  serialize();var by=admin(actor);var a=target(id);protect(by,a,locked);
  requireNotDeleted(a);
  if(a.isLocked()==locked)return;
  a.setLocked(locked);a.revokeSessions();log(by,a,locked?"ACCOUNT_LOCKED":"ACCOUNT_UNLOCKED","sessions revoked");
 }
 private void requireNotDeleted(Account a){if(a.isDeleted())throw new IllegalArgumentException("Tài khoản đã xóa; không thể sửa thông tin hoặc mở khóa.");}
 public record Deleted(long accountId) {}
 @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
 void delete(String actor,long id,String confirmationEmail){executeDelete(actor,id,confirmationEmail,null);}
 @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
 public void deleteConfirmed(String actor,long id,String confirmationEmail,Map<String,Long> expected){
  if(expected==null)throw new IllegalArgumentException("Mở lại trang tài khoản và xem số liệu trước khi xác nhận xóa.");
  executeDelete(actor,id,confirmationEmail,expected);
 }
 private void executeDelete(String actor,long id,String confirmationEmail,Map<String,Long> expected){
  serialize();var by=admin(actor);var a=target(id);
  if(by.getId().equals(a.getId())||a.isAdmin()||!Set.of("CUSTOMER","OWNER").contains(a.getRole()))
   throw new IllegalArgumentException("Không được xóa chính mình hoặc tài khoản ADMIN.");
  if(!a.getEmail().equals(confirmationEmail))throw new IllegalArgumentException("Nhập đúng email tài khoản để xác nhận xóa vĩnh viễn.");
  // Lock the owner's courts as well: a concurrent booking must finish before checking obligations.
  var owned=courts.lockForAccountDeletion(id);
  if(expected!=null&&!expected.equals(purge.preview(id)))throw new IllegalArgumentException("Dữ liệu đã thay đổi. Tải lại trang và xem lại số liệu trước khi xác nhận xóa.");
  var pending=bookings.unfinishedForAccount(id);
  if(!pending.isEmpty())throw new IllegalArgumentException("Chưa thể xóa: còn đơn chưa hoàn tất: "+
   pending.stream().limit(10).map(b->"#"+b.getId()+" ("+b.statusLabel()+")").collect(java.util.stream.Collectors.joining(", "))+".");
  if(a.isOwner()){
   var due=fees.findByOwnerIdAndStatusIn(id,List.of("DUE","REPORTED"));
   if(!due.isEmpty())throw new IllegalArgumentException("Chưa thể xóa: phí chưa xử lý: "+due.stream().limit(10)
    .map(f->"#"+f.id+" ("+f.kindLabel()+", "+f.statusLabel()+", "+f.amount+" VNĐ)").collect(java.util.stream.Collectors.joining(", "))+".");
   long unassessed=bookings.unassessedFeeBookings(id);
   if(unassessed>0)throw new IllegalArgumentException("Chưa thể xóa: còn "+unassessed+" đơn hoàn tất chưa chốt phí tháng. Cần đối soát phí trước.");
   if(!a.openingFeeSettled()&&!"VOID".equals(a.getOpeningFeeStatus()))throw new IllegalArgumentException("Chưa thể xóa: phí duy trì tháng đầu chưa xử lý ("+a.getOpeningFeeStatus()+").");
  }
  purge.delete(a,by.getId());
  events.publishEvent(new Deleted(id));
 }
 @Transactional(readOnly=true) public java.util.Map<String,Long> deletionPreview(String actor,long id){admin(actor);return purge.preview(id);}
 @Transactional public long bootstrap(String name,String email,String phone,String password){
  serialize();if(accounts.countByRole("ADMIN")!=0)throw new IllegalArgumentException("Đã có quản trị viên; không khởi tạo lại.");
  String e=email(email),p=phone(phone);password(password);unique(e,p,null);
  var a=new Account();a.setName(name(name));a.setEmail(e);a.setPhone(p);a.setRole("ADMIN");a.setPassword(passwords.encode(password));
  accounts.saveAndFlush(a);log(a,a,"ADMIN_BOOTSTRAPPED","first administrator");return a.getId();
 }
}
