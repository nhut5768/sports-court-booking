package vn.uth.court;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.*;
@Service
public class FeeService {
 public record Offer(BigDecimal openingAmount,BigDecimal commissionRate){}
 public record Row(FeeCharge charge,String ownerName){}
 public record Dashboard(Page<Row> rows,FeeChargeRepository.Totals totals){}
 public record Preview(long ownerId,String month,BigDecimal revenue,BigDecimal rate,BigDecimal amount,int bookingCount,Long chargeId){}
 public record Detail(FeeCharge charge,String ownerName,List<FeeChargeItem> items,List<FeeEvent> history,boolean canReport){}
 private final AccountRepository accounts;private final BookingRepository bookings;private final FeeSettingsRepository settings;
 private final FeeChargeRepository charges;private final FeeChargeItemRepository items;private final FeeEventRepository events;
 private final AdminControlRepository control;private final AdminAuditRepository audit;private final Clock clock;
 public FeeService(AccountRepository accounts,BookingRepository bookings,FeeSettingsRepository settings,FeeChargeRepository charges,
   FeeChargeItemRepository items,FeeEventRepository events,AdminControlRepository control,AdminAuditRepository audit,Clock clock){
  this.accounts=accounts;this.bookings=bookings;this.settings=settings;this.charges=charges;this.items=items;this.events=events;this.control=control;this.audit=audit;this.clock=clock;
 }
 private void serialize(){control.lockControl().orElseThrow(()->new IllegalStateException("Chưa có schema quản trị."));}
 private Account actor(String email,boolean admin){var a=accounts.findByEmail(email).orElseThrow(()->new AccessDeniedException("Không có quyền."));
  if(a.isLocked()||(admin?!a.isAdmin():!a.isOwner()))throw new AccessDeniedException("Không có quyền.");return a;}
 private Account owner(long id){return accounts.findById(id).filter(Account::isOwner).orElseThrow(()->new NotFoundException("Không tìm thấy chủ sân."));}
 private FeeSettings config(){return settings.findById(1L).orElseThrow(()->new IllegalStateException("Chưa có cấu hình thu phí."));}
 private LocalDateTime now(){return LocalDateTime.now(clock);}
 private YearMonth month(String value){try{if(value==null||!value.matches("[0-9]{4}-(0[1-9]|1[0-2])"))throw new IllegalArgumentException();var result=YearMonth.parse(value);if(result.getYear()<1000)throw new IllegalArgumentException();return result;}catch(RuntimeException ex){throw new IllegalArgumentException("Tháng cần có dạng YYYY-MM, năm từ 1000 trở lên.");}}
 private void filter(Long ownerId,String month,String kind,String state){if(!month.isEmpty())month(month);
  if(ownerId!=null&&ownerId<=0||!Set.of("","OPENING","MONTHLY").contains(kind)||!Set.of("","DUE","REPORTED","PAID","WAIVED","VOID").contains(state))throw new IllegalArgumentException("Bộ lọc phí không hợp lệ.");}
 private Row row(FeeCharge c){return new Row(c,owner(c.ownerId).getName());}
 @Transactional(readOnly=true) public Offer offer(){var s=config();return new Offer(s.openingAmount,s.commissionRate);}
 @Transactional(readOnly=true) public FeeSettings settings(String email){actor(email,true);return config();}
 @Transactional(readOnly=true) public boolean bankReady(String email,boolean admin){actor(email,admin);return config().isBankReady();}
 @Transactional public void configure(String email,BigDecimal opening,BigDecimal rate,String bank,String number,String name){
  if(opening==null||opening.signum()<0||opening.stripTrailingZeros().scale()>0||opening.compareTo(new BigDecimal("999999999999"))>0)throw new IllegalArgumentException("Phí mở tài khoản phải là số VNĐ nguyên không âm, tối đa 999.999.999.999.");
  if(rate==null||rate.compareTo(new BigDecimal("5"))<0||rate.compareTo(new BigDecimal("10"))>0||rate.stripTrailingZeros().scale()>2)throw new IllegalArgumentException("Chiết khấu phải từ 5 đến 10%, tối đa hai chữ số thập phân.");
  bank=bank==null?"":bank.trim();number=number==null?"":number.trim();name=name==null?"":name.trim();
  boolean provided=!bank.isEmpty()||!number.isEmpty()||!name.isEmpty();
  if(provided&&(!AppConstants.BANKS.containsKey(bank)||!number.matches("[0-9]{6,30}")||name.isBlank()||name.length()>100||name.chars().anyMatch(Character::isISOControl)))throw new IllegalArgumentException("Thông tin ngân hàng hệ thống chưa hợp lệ.");
  if(opening.signum()>0&&!provided)throw new IllegalArgumentException("Cần cấu hình tài khoản ngân hàng hệ thống trước khi bật phí mở tài khoản.");
  serialize();var by=actor(email,true);var s=config();s.openingAmount=opening;s.commissionRate=rate;s.bankCode=provided?bank:null;s.bankAccountNo=provided?number:null;s.bankAccountName=provided?name:null;
  settings.saveAndFlush(s);audit.save(new AdminAudit(by.getId(),by.getId(),"FEE_SETTINGS_UPDATED","Cập nhật cấu hình phí, tỷ lệ và ngân hàng hệ thống."));
 }
 private void event(FeeCharge c,long by,String action){var e=new FeeEvent();e.chargeId=c.id;e.actorId=by;e.action=action;e.createdAt=now();events.save(e);}
 private FeeCharge create(Account owner,String kind,String period,String month,BigDecimal amount,BigDecimal revenue,BigDecimal rate,int count,FeeSettings s,long by){
  if(amount.signum()>0&&!s.isBankReady())throw new IllegalArgumentException("Chưa có tài khoản ngân hàng hệ thống để thu phí. Vui lòng cấu hình trước.");
  var c=new FeeCharge();c.ownerId=owner.getId();c.kind=kind;c.periodKey=period;c.monthKey=month;c.amount=amount;c.revenue=revenue;c.rate=rate;c.bookingCount=count;
  c.status=amount.signum()==0?"WAIVED":"DUE";c.createdAt=now();c.bankCode=s.bankCode;c.bankAccountNo=s.bankAccountNo;c.bankAccountName=s.bankAccountName;
  charges.saveAndFlush(c);event(c,by,"CREATED");return c;
 }
 @Transactional public void assessNewOwner(Account a){
  if(!a.isOwner()||!"ASSESSING".equals(a.getOpeningFeeStatus()))return;
  serialize();var s=config();var c=create(a,"OPENING","ONCE",YearMonth.now(clock).toString(),s.openingAmount,BigDecimal.ZERO,BigDecimal.ZERO,0,s,a.getId());
  a.setOpeningFeeStatus(c.amount.signum()==0?"NOT_REQUIRED":"DUE");accounts.saveAndFlush(a);
 }
 public static BigDecimal commission(BigDecimal revenue,BigDecimal rate){return revenue.multiply(rate).divide(new BigDecimal("100"),0,RoundingMode.HALF_UP);}
 private Preview preview(long ownerId,String value){
  owner(ownerId);var m=month(value);var closed=charges.findByOwnerIdAndKindAndPeriodKey(ownerId,"MONTHLY",value).orElse(null);
  if(closed!=null)return new Preview(ownerId,value,closed.revenue,closed.rate,closed.amount,closed.bookingCount,closed.id);
  var rows=bookings.completedForOwner(ownerId,m.atDay(1),m.atEndOfMonth());var total=rows.stream().map(Booking::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add);var rate=config().commissionRate;
  return new Preview(ownerId,value,total,rate,commission(total,rate),rows.size(),null);
 }
 @Transactional(readOnly=true) public Preview previewAdmin(String email,long ownerId,String value){actor(email,true);return preview(ownerId,value);}
 @Transactional(readOnly=true) public Preview previewOwner(String email,String value){return preview(actor(email,false).getId(),value);}
 @Transactional public long closeMonth(String email,long ownerId,String value){
  var m=month(value);if(!m.isBefore(YearMonth.now(clock)))throw new IllegalArgumentException("Chỉ chốt kỳ tháng đã kết thúc.");
  serialize();var by=actor(email,true);var a=accounts.lockForChat(ownerId).filter(Account::isOwner).orElseThrow(()->new NotFoundException("Không tìm thấy chủ sân."));
  var existing=charges.findByOwnerIdAndKindAndPeriodKey(ownerId,"MONTHLY",value).orElse(null);if(existing!=null)return existing.id;
  var rows=bookings.completedForOwner(ownerId,m.atDay(1),m.atEndOfMonth());var revenue=rows.stream().map(Booking::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
  if(revenue.signum()<0)throw new IllegalArgumentException("Dữ liệu doanh thu không hợp lệ.");var s=config();
  var c=create(a,"MONTHLY",value,value,commission(revenue,s.commissionRate),revenue,s.commissionRate,rows.size(),s,by.getId());
  for(var b:rows){var line=new FeeChargeItem();line.chargeId=c.id;line.bookingId=b.getId();line.courtId=b.getCourt().getId();line.playDate=b.getPlayDate();line.amount=b.getAmount();items.save(line);}return c.id;
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Dashboard dashboard(String email,Long ownerId,String month,String kind,String state,int page){
  actor(email,true);filter(ownerId,month,kind,state);return new Dashboard(charges.search(ownerId,month,kind,state,PageRequest.of(Math.max(0,page),15)).map(this::row),charges.totals(ownerId,month,kind,state));
 }
 @Transactional(readOnly=true) public Page<Row> mine(String email,int page){var a=actor(email,false);return charges.search(a.getId(),"","","",PageRequest.of(Math.max(0,page),15)).map(this::row);}
 @Transactional(readOnly=true) public Detail detail(String email,long id,boolean admin){
  var by=actor(email,admin);var c=charges.findById(id).orElseThrow(()->new NotFoundException("Không tìm thấy khoản phí."));
  if(!admin&&!by.getId().equals(c.ownerId))throw new AccessDeniedException("Không có quyền xem khoản phí này.");
  boolean eligible=!by.isOwnerApprovalRequired()||"APPROVED".equals(by.getOwnerApprovalStatus());
  return new Detail(c,owner(c.ownerId).getName(),items.findByChargeIdOrderByBookingIdAsc(id),events.findByChargeIdOrderByIdAsc(id),!admin&&eligible&&!by.requiresEmailOtp()&&by.hasAcceptedOwnerTerms()&&"DUE".equals(c.status));
 }
 @Transactional public void report(String email,long id){
  serialize();var by=actor(email,false);var c=charges.lock(id).orElseThrow(()->new NotFoundException("Không tìm thấy khoản phí."));
  if(!by.getId().equals(c.ownerId))throw new AccessDeniedException("Không có quyền báo chuyển khoản này.");
  if(by.requiresEmailOtp()||!by.hasAcceptedOwnerTerms()||by.isOwnerApprovalRequired()&&!"APPROVED".equals(by.getOwnerApprovalStatus()))throw new AccessDeniedException("Cần hoàn tất OTP, điều khoản và duyệt hồ sơ trước khi thanh toán.");
  if(Set.of("REPORTED","PAID").contains(c.status))return;
  if(!"DUE".equals(c.status)||c.bankCode==null)throw new IllegalArgumentException("Khoản phí không cần thanh toán hoặc chưa có ngân hàng hệ thống.");
  c.status="REPORTED";c.reportedAt=now();event(c,by.getId(),"REPORTED");charges.saveAndFlush(c);
 }
 @Transactional public void confirm(String email,long id){
  serialize();var by=actor(email,true);var c=charges.lock(id).orElseThrow(()->new NotFoundException("Không tìm thấy khoản phí."));
  if("PAID".equals(c.status))return;
  if(!"REPORTED".equals(c.status))throw new IllegalArgumentException("Chủ sân chưa báo đã chuyển khoản hoặc khoản phí không cần thu.");
  c.status="PAID";c.confirmedAt=now();c.confirmedBy=by.getId();event(c,by.getId(),"PAID");
  if("OPENING".equals(c.kind)){var a=accounts.lockForChat(c.ownerId).orElseThrow();a.setOpeningFeeStatus("PAID");accounts.saveAndFlush(a);}
  charges.saveAndFlush(c);
 }
 @Transactional public void voidRejectedOpening(String email,long ownerId){
  serialize();var by=actor(email,true);var a=accounts.lockForChat(ownerId).filter(Account::isOwner).orElseThrow();
  if(!"REJECTED".equals(a.getOwnerApprovalStatus()))throw new IllegalArgumentException("Chỉ hủy phí mở khi hồ sơ đã bị từ chối.");
  var c=charges.findByOwnerIdAndKindAndPeriodKey(ownerId,"OPENING","ONCE").orElse(null);
  if(c==null||Set.of("WAIVED","VOID").contains(c.status))return;
  if(!"DUE".equals(c.status))throw new IllegalArgumentException("Khoản phí đã có giao dịch, cần đối soát riêng trước khi từ chối hồ sơ.");
  c.status="VOID";a.setOpeningFeeStatus("VOID");event(c,by.getId(),"VOID");charges.saveAndFlush(c);accounts.saveAndFlush(a);
 }
}
