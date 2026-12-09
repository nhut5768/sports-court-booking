package vn.uth.court;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.*;

/**
 * Phí duy trì tài khoản chủ sân theo tháng. Chủ sân mới trả tháng đầu ngay khi hồ sơ được duyệt
 * rồi mới dùng được tài khoản; từ tháng sau, hệ thống lập phí vào đầu mỗi tháng với hạn nộp
 * theo ngày admin cấu hình. Quá hạn thì admin xem danh sách và tự bấm khóa tài khoản.
 * Trạng thái khoản phí: DUE → REPORTED (chủ sân báo đã chuyển) → PAID (admin xác nhận; sau này
 * có thể do thanh toán QR tự động xác nhận), WAIVED khi số tiền bằng 0, VOID khi hồ sơ bị từ chối.
 * Admin đổi cấu hình thì khoản còn DUE đổi theo; khoản đã báo chuyển hoặc đã thu giữ nguyên.
 * Khoản OPENING (phí mở tài khoản) và MONTHLY (chiết khấu) chỉ còn để tra cứu lịch sử.
 */
@Service
public class FeeService {
 public static final String MAINTENANCE="MAINTENANCE";
 /** Khoản phí lập sau ngày hạn của tháng vẫn có ít nhất từng này ngày để nộp. */
 static final int MIN_DAYS_TO_PAY=3;
 public record Offer(BigDecimal monthlyAmount,int dueDay){}
 public record Row(FeeCharge charge,String ownerName){}
 public record Overdue(FeeCharge charge,String ownerName,String ownerPhone,boolean ownerLocked){}
 public record Dashboard(Page<Row> rows,FeeChargeRepository.Totals totals){}
 public record Detail(FeeCharge charge,String ownerName,boolean ownerLocked,List<FeeChargeItem> items,List<FeeEvent> history,boolean canReport,boolean overdue){}
 private final AccountRepository accounts;private final FeeSettingsRepository settings;
 private final FeeChargeRepository charges;private final FeeChargeItemRepository items;private final FeeEventRepository events;
 private final AdminControlRepository control;private final AdminAuditRepository audit;private final Clock clock;
 public FeeService(AccountRepository accounts,FeeSettingsRepository settings,FeeChargeRepository charges,
   FeeChargeItemRepository items,FeeEventRepository events,AdminControlRepository control,AdminAuditRepository audit,Clock clock){
  this.accounts=accounts;this.settings=settings;this.charges=charges;this.items=items;this.events=events;this.control=control;this.audit=audit;this.clock=clock;
 }
 private void serialize(){control.lockControl().orElseThrow(()->new IllegalStateException("Chưa có schema quản trị."));}
 private Account actor(String email,boolean admin){var a=accounts.findByEmail(email).orElseThrow(()->new AccessDeniedException("Không có quyền."));
  if(a.isLocked()||(admin?!a.isAdmin():!a.isOwner()))throw new AccessDeniedException("Không có quyền.");return a;}
 private Account owner(long id){return accounts.findById(id).filter(Account::isOwner).orElseThrow(()->new NotFoundException("Không tìm thấy chủ sân."));}
 private FeeSettings config(){return settings.findById(1L).orElseThrow(()->new IllegalStateException("Chưa có cấu hình thu phí."));}
 public LocalDateTime now(){return LocalDateTime.now(clock);}
 private static void month(String value){try{if(value==null||!value.matches("[0-9]{4}-(0[1-9]|1[0-2])"))throw new IllegalArgumentException();if(YearMonth.parse(value).getYear()<1000)throw new IllegalArgumentException();}catch(RuntimeException ex){throw new IllegalArgumentException("Tháng cần có dạng YYYY-MM, năm từ 1000 trở lên.");}}
 private static void filter(Long ownerId,String month,String kind,String state){if(!month.isEmpty())month(month);
  if(ownerId!=null&&ownerId<=0||!Set.of("",MAINTENANCE,"OPENING","MONTHLY").contains(kind)||!Set.of("","DUE","REPORTED","PAID","WAIVED","VOID").contains(state))throw new IllegalArgumentException("Bộ lọc phí không hợp lệ.");}
 private Row row(FeeCharge c){return new Row(c,owner(c.ownerId).getName());}
 @Transactional(readOnly=true) public Offer offer(){var s=config();return new Offer(s.monthlyAmount,s.dueDay);}
 @Transactional(readOnly=true) public FeeSettings settings(String email){actor(email,true);return config();}
 @Transactional(readOnly=true) public boolean bankReady(String email,boolean admin){actor(email,admin);return config().isBankReady();}
 /** Lưu cấu hình phí và cập nhật các khoản chưa thanh toán theo cấu hình mới; trả về số khoản đã cập nhật. */
 @Transactional public int configure(String email,BigDecimal monthly,Integer dueDay,String bank,String number,String name){
  if(monthly==null||monthly.signum()<0||monthly.stripTrailingZeros().scale()>0||monthly.compareTo(new BigDecimal("999999999999"))>0)throw new IllegalArgumentException("Phí duy trì tháng phải là số VNĐ nguyên không âm, tối đa 999.999.999.999.");
  if(dueDay==null||dueDay<1||dueDay>28)throw new IllegalArgumentException("Hạn nộp phí là một ngày từ 1 đến 28 trong tháng.");
  bank=bank==null?"":bank.trim();number=number==null?"":number.trim();name=name==null?"":name.trim();
  boolean provided=!bank.isEmpty()||!number.isEmpty()||!name.isEmpty();
  if(provided&&(!AppConstants.BANKS.containsKey(bank)||!number.matches("[0-9]{6,30}")||name.isBlank()||name.length()>100||name.chars().anyMatch(Character::isISOControl)))throw new IllegalArgumentException("Thông tin ngân hàng hệ thống chưa hợp lệ.");
  if(monthly.signum()>0&&!provided)throw new IllegalArgumentException("Cần cấu hình tài khoản ngân hàng hệ thống trước khi bật phí duy trì.");
  serialize();var by=actor(email,true);var s=config();boolean dueDayChanged=s.dueDay!=dueDay;s.monthlyAmount=monthly;s.dueDay=dueDay;s.bankCode=provided?bank:null;s.bankAccountNo=provided?number:null;s.bankAccountName=provided?name:null;
  settings.saveAndFlush(s);int updated=reprice(s,dueDayChanged,by.getId());
  audit.save(new AdminAudit(by.getId(),by.getId(),"FEE_SETTINGS_UPDATED","Cập nhật phí duy trì tháng, hạn nộp và ngân hàng hệ thống; "+updated+" khoản chưa thanh toán đổi theo."));
  return updated;
 }
 /**
  * Khoản phí duy trì còn phải trả (DUE) đổi theo cấu hình mới: số tiền, tài khoản nhận và, khi số tiền hoặc ngày hạn đổi,
  * hạn nộp tính lại với ít nhất {@value #MIN_DAYS_TO_PAY} ngày kể từ lúc đổi. Phí về 0 thì miễn khoản đó. Khoản đã báo chuyển
  * (REPORTED) hoặc đã thu giữ nguyên vì chủ sân có thể đã chuyển theo mức cũ.
  */
 private int reprice(FeeSettings s,boolean dueDayChanged,long by){
  int updated=0;var at=now();
  for(var c:charges.findByKindAndStatusOrderByIdAsc(MAINTENANCE,"DUE")){
   boolean terms=dueDayChanged||c.amount.compareTo(s.monthlyAmount)!=0;
   if(!terms&&Objects.equals(c.bankCode,s.bankCode)&&Objects.equals(c.bankAccountNo,s.bankAccountNo)&&Objects.equals(c.bankAccountName,s.bankAccountName))continue;
   c.amount=s.monthlyAmount;c.bankCode=s.bankCode;c.bankAccountNo=s.bankAccountNo;c.bankAccountName=s.bankAccountName;
   if(terms)c.dueAt=dueAt(YearMonth.parse(c.periodKey),s.dueDay,at);
   if(s.monthlyAmount.signum()==0){
    c.status="WAIVED";var a=accounts.lockForChat(c.ownerId).orElseThrow();
    if("DUE".equals(a.getOpeningFeeStatus())){a.setOpeningFeeStatus("NOT_REQUIRED");accounts.saveAndFlush(a);}
   }
   charges.saveAndFlush(c);
   var e=events.findByChargeIdAndAction(c.id,"UPDATED").orElseGet(FeeEvent::new);e.chargeId=c.id;e.action="UPDATED";e.actorId=by;e.createdAt=at;events.save(e);
   updated++;
  }
  return updated;
 }
 private void event(FeeCharge c,long by,String action){var e=new FeeEvent();e.chargeId=c.id;e.actorId=by;e.action=action;e.createdAt=now();events.save(e);}
 /** Hạn nộp phí của tháng: cuối ngày hạn trong tháng, nhưng khoản lập muộn vẫn được ít nhất {@value #MIN_DAYS_TO_PAY} ngày. */
 static LocalDateTime dueAt(YearMonth month,int dueDay,LocalDateTime now){
  var due=month.atDay(dueDay).atTime(23,59,59);var earliest=now.plusDays(MIN_DAYS_TO_PAY);return due.isBefore(earliest)?earliest:due;
 }
 private FeeCharge charge(Account owner,YearMonth month,FeeSettings s,long by){
  var existing=charges.findByOwnerIdAndKindAndPeriodKey(owner.getId(),MAINTENANCE,month.toString());if(existing.isPresent())return existing.get();
  if(s.monthlyAmount.signum()>0&&!s.isBankReady())throw new IllegalArgumentException("Chưa có tài khoản ngân hàng hệ thống để thu phí. Vui lòng cấu hình trước.");
  var c=new FeeCharge();c.ownerId=owner.getId();c.kind=MAINTENANCE;c.periodKey=month.toString();c.monthKey=month.toString();c.amount=s.monthlyAmount;c.bookingCount=0;
  c.status=s.monthlyAmount.signum()==0?"WAIVED":"DUE";c.createdAt=now();c.dueAt=dueAt(month,s.dueDay,c.createdAt);
  c.bankCode=s.bankCode;c.bankAccountNo=s.bankAccountNo;c.bankAccountName=s.bankAccountName;
  charges.saveAndFlush(c);event(c,by,"CREATED");return c;
 }
 /** Hồ sơ chủ sân mới vừa được duyệt: lập phí duy trì tháng hiện tại, phải trả xong mới dùng được tài khoản. */
 @Transactional public void assessNewOwner(Account a){
  if(!a.isOwner()||!"ASSESSING".equals(a.getOpeningFeeStatus()))return;
  serialize();var c=charge(a,YearMonth.now(clock),config(),a.getId());
  a.setOpeningFeeStatus(switch(c.status){case "WAIVED"->"NOT_REQUIRED";case "PAID"->"PAID";default->"DUE";});accounts.saveAndFlush(a);
 }
 /**
  * Lập phí duy trì tháng hiện tại cho mọi chủ sân đang hoạt động chưa có khoản của tháng này.
  * Gọi lại nhiều lần không lập trùng. Không lập khi phí bằng 0, cho chủ sân bị khóa, chưa được duyệt
  * hoặc chưa trả xong tháng đầu.
  */
 @Transactional public int billCurrentMonth(Long by){
  var s=config();if(s.monthlyAmount.signum()==0)return 0;
  serialize();var month=YearMonth.now(clock);int created=0;
  for(var a:accounts.ownersToBill(MAINTENANCE,month.toString())){
   if(!a.openingFeeSettled()||a.isOwnerApprovalRequired()&&!"APPROVED".equals(a.getOwnerApprovalStatus()))continue;
   charge(a,month,s,by==null?a.getId():by);created++;
  }
  return created;
 }
 @Transactional public int billCurrentMonth(String email){return billCurrentMonth(actor(email,true).getId());}
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Dashboard dashboard(String email,Long ownerId,String month,String kind,String state,int page){
  actor(email,true);filter(ownerId,month,kind,state);return new Dashboard(charges.search(ownerId,month,kind,state,PageRequest.of(Math.max(0,page),15)).map(this::row),charges.totals(ownerId,month,kind,state));
 }
 /** Phí duy trì quá hạn chưa trả (chủ sân báo đã chuyển thì không tính quá hạn, chờ admin đối soát). */
 @Transactional(readOnly=true) public List<Overdue> overdue(String email){
  actor(email,true);
  return charges.overdue(MAINTENANCE,now(),PageRequest.of(0,100)).stream().map(c->{var o=owner(c.ownerId);return new Overdue(c,o.getName(),o.getPhone(),o.isLocked());}).toList();
 }
 @Transactional(readOnly=true) public Page<Row> mine(String email,int page){var a=actor(email,false);return charges.search(a.getId(),"","","",PageRequest.of(Math.max(0,page),15)).map(this::row);}
 /** Phí duy trì chủ sân còn phải trả hoặc đang chờ xác nhận, để nhắc trên trang quản lý. */
 @Transactional(readOnly=true) public List<FeeCharge> open(long ownerId){return charges.findByOwnerIdAndKindAndStatusInOrderByIdAsc(ownerId,MAINTENANCE,List.of("DUE","REPORTED"));}
 @Transactional(readOnly=true) public Detail detail(String email,long id,boolean admin){
  var by=actor(email,admin);var c=charges.findById(id).orElseThrow(()->new NotFoundException("Không tìm thấy khoản phí."));
  if(!admin&&!by.getId().equals(c.ownerId))throw new AccessDeniedException("Không có quyền xem khoản phí này.");
  boolean eligible=!by.isOwnerApprovalRequired()||"APPROVED".equals(by.getOwnerApprovalStatus());var o=owner(c.ownerId);
  return new Detail(c,o.getName(),o.isLocked(),items.findByChargeIdOrderByBookingIdAsc(id),events.findByChargeIdOrderByIdAsc(id),
    !admin&&eligible&&!by.requiresEmailOtp()&&by.hasAcceptedOwnerTerms()&&"DUE".equals(c.status),c.overdueAt(now()));
 }
 @Transactional public void report(String email,long id){
  serialize();var by=actor(email,false);var c=charges.lock(id).orElseThrow(()->new NotFoundException("Không tìm thấy khoản phí."));
  if(!by.getId().equals(c.ownerId))throw new AccessDeniedException("Không có quyền báo chuyển khoản này.");
  if(by.requiresEmailOtp()||!by.hasAcceptedOwnerTerms()||by.isOwnerApprovalRequired()&&!"APPROVED".equals(by.getOwnerApprovalStatus()))throw new AccessDeniedException("Cần hoàn tất OTP, điều khoản và duyệt hồ sơ trước khi thanh toán.");
  if(Set.of("REPORTED","PAID").contains(c.status))return;
  if(!"DUE".equals(c.status)||c.bankCode==null)throw new IllegalArgumentException("Khoản phí không cần thanh toán hoặc chưa có ngân hàng hệ thống.");
  c.status="REPORTED";c.reportedAt=now();event(c,by.getId(),"REPORTED");charges.saveAndFlush(c);
 }
 /** Admin xác nhận đã thu đủ tiền: ngay khi nhận được, không cần chờ chủ sân báo chuyển khoản hay tới hạn nộp. */
 @Transactional public void confirm(String email,long id){
  serialize();var by=actor(email,true);var c=charges.lock(id).orElseThrow(()->new NotFoundException("Không tìm thấy khoản phí."));
  if("PAID".equals(c.status))return;
  if(!Set.of("DUE","REPORTED").contains(c.status))throw new IllegalArgumentException("Khoản phí không cần thu.");
  c.status="PAID";c.confirmedAt=now();c.confirmedBy=by.getId();event(c,by.getId(),"PAID");
  // Khoản đầu tiên (phí tháng đầu, hoặc phí mở tài khoản cũ) mở quyền quản lý sân.
  var a=accounts.lockForChat(c.ownerId).orElseThrow();
  if("DUE".equals(a.getOpeningFeeStatus())){a.setOpeningFeeStatus("PAID");accounts.saveAndFlush(a);}
  charges.saveAndFlush(c);
 }
 @Transactional(readOnly=true) public Optional<Long> ownerOf(long chargeId){return charges.findById(chargeId).map(FeeCharge::getOwnerId);}
 /** SePay báo tiền về tài khoản Sân Nhà với nội dung SN PHI <mã>: ghi nhận đã thu thay admin. */
 @Transactional public AutoPaymentService.Outcome autoPaid(long id,BigDecimal amount){
  serialize();var c=charges.lock(id).orElse(null);
  if(c==null)return AutoPaymentService.Outcome.unmatched(null,"Không có khoản phí mã "+id+".");
  String target="FEE:"+c.id;
  if("PAID".equals(c.status))return AutoPaymentService.Outcome.unmatched(target,"Khoản phí #"+c.id+" đã thu trước đó, khoản này có thể là chuyển trùng.");
  if(!Set.of("DUE","REPORTED").contains(c.status))return AutoPaymentService.Outcome.unmatched(target,"Khoản phí #"+c.id+" không cần thu.");
  if(amount.compareTo(c.amount)<0)return AutoPaymentService.Outcome.unmatched(target,"Chủ sân chuyển thiếu: nhận "+Vnd.format(amount)+", cần "+Vnd.format(c.amount)+".");
  c.status="PAID";c.confirmedAt=now();c.confirmedBy=null;event(c,c.ownerId,"AUTO_PAID");
  var a=accounts.lockForChat(c.ownerId).orElseThrow();
  if("DUE".equals(a.getOpeningFeeStatus())){a.setOpeningFeeStatus("PAID");accounts.saveAndFlush(a);}
  charges.saveAndFlush(c);
  return AutoPaymentService.Outcome.matched(target,"Đã ghi nhận thu phí #"+c.id+" ("+Vnd.format(c.amount)+").");
 }
 @Transactional public void voidRejectedOpening(String email,long ownerId){
  serialize();var by=actor(email,true);var a=accounts.lockForChat(ownerId).filter(Account::isOwner).orElseThrow();
  if(!"REJECTED".equals(a.getOwnerApprovalStatus()))throw new IllegalArgumentException("Chỉ hủy phí khi hồ sơ đã bị từ chối.");
  var c=charges.findByOwnerIdAndKindAndPeriodKey(ownerId,"OPENING","ONCE").orElse(null);
  if(c==null||Set.of("WAIVED","VOID").contains(c.status))return;
  if(!"DUE".equals(c.status))throw new IllegalArgumentException("Khoản phí đã có giao dịch, cần đối soát riêng trước khi từ chối hồ sơ.");
  c.status="VOID";a.setOpeningFeeStatus("VOID");event(c,by.getId(),"VOID");charges.saveAndFlush(c);accounts.saveAndFlush(a);
 }
}
