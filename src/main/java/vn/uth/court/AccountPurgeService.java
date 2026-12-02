package vn.uth.court;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Explicit dependency order, including logical references without foreign keys. */
@Service
public class AccountPurgeService {
 public static final Map<String,String> LABELS=Map.ofEntries(
  Map.entry("accounts","Tài khoản và hồ sơ"),Map.entry("email_otp","OTP và token"),
  Map.entry("assistant_booking_quotes","Phiếu xác nhận đặt sân AI"),
  Map.entry("google_links","Liên kết Google"),Map.entry("sessions","Phiên đăng nhập đang theo dõi"),
  Map.entry("venues","Địa điểm"),Map.entry("courts","Sân con (kể cả sân đã xóa mềm)"),
  Map.entry("price_rules","Bảng giá"),Map.entry("blocked_slots","Lịch khóa sân"),
  Map.entry("court_images","Thông tin ảnh sân"),Map.entry("private_uploads","File ảnh riêng"),
  Map.entry("bookings","Đơn đặt và thông tin thanh toán/cọc"),Map.entry("fee_charges","Khoản phí của tài khoản"),
  Map.entry("fee_charge_items","Chi tiết đối soát phí liên quan"),Map.entry("fee_events","Sự kiện phí"),
  Map.entry("reviews","Đánh giá"),Map.entry("notifications","Thông báo của các bên liên quan"),
  Map.entry("court_conversations","Hội thoại của các bên liên quan"),Map.entry("court_chat_messages","Tin nhắn"),
  Map.entry("admin_audit","Nhật ký cũ liên quan"));
 private final JdbcTemplate db;
 private final AccountSessions sessions;
 private final ImageStorageService storage;
 public AccountPurgeService(JdbcTemplate db,AccountSessions sessions,ImageStorageService storage){this.db=db;this.sessions=sessions;this.storage=storage;}
 private Set<String> privateKeys(long id){
  var courts=db.queryForList("select id from courts where owner_id=?",Long.class,id);
  var keys=storage.privateKeys(id,courts);
  keys.addAll(db.queryForList("select concat('courts/',court_id,'/',stored_name) from court_images where court_id in (select id from courts where owner_id=?)",String.class,id));
  keys.addAll(db.queryForList("select concat('payment-qr/',id,'/',payment_qr) from accounts where id=? and payment_qr is not null",String.class,id));
  keys.addAll(db.queryForList("select object_key from stored_uploads where object_key like ?",String.class,"payment-qr/"+id+"/%"));
  for(Long court:courts)keys.addAll(db.queryForList("select object_key from stored_uploads where object_key like ?",String.class,"courts/"+court+"/%"));
  return keys;
 }
 private LinkedHashMap<String,String> scope(long id){
  String c="select id from courts where owner_id="+id;
  String b="select id from bookings where customer_id="+id+" or court_id in ("+c+")";
  String t="select id from court_conversations where customer_id="+id+" or owner_id="+id+" or court_id in ("+c+")";
  String f="select id from fee_charges where owner_id="+id;
  var m=new LinkedHashMap<String,String>();
  m.put("assistant_booking_quotes","customer_id="+id+" or court_id in ("+c+") or booking_id in ("+b+")");
  m.put("court_chat_messages","conversation_id in ("+t+") or sender_id="+id);
  m.put("court_conversations","id in ("+t+")");
  m.put("notifications","account_id="+id+" or booking_id in ("+b+")");
  m.put("reviews","customer_id="+id+" or booking_id in ("+b+") or court_id in ("+c+")");
  m.put("fee_charge_items","charge_id in ("+f+") or booking_id in ("+b+") or court_id in ("+c+")");
  m.put("fee_events","charge_id in ("+f+") or actor_id="+id);
  m.put("fee_charges","owner_id="+id);
  m.put("bookings","id in ("+b+")");
  m.put("blocked_slots","court_id in ("+c+")");
  m.put("price_rules","court_id in ("+c+")");
  m.put("court_images","court_id in ("+c+")");
  m.put("courts","owner_id="+id);
  m.put("venues","owner_id="+id);
  m.put("email_otp","account_id="+id);
  m.put("admin_audit","target_id="+id+" or actor_id="+id);
  m.put("accounts","id="+id);
  return m;
 }
 public Map<String,Long> preview(long id){
  var result=new LinkedHashMap<String,Long>();
  scope(id).forEach((table,where)->result.put(table,db.queryForObject("select count(*) from "+table+" where "+where,Long.class)));
  result.put("private_uploads",(long)privateKeys(id).size());
  result.put("google_links",db.queryForObject("select count(*) from accounts where id=? and google_sub is not null",Long.class,id));
  result.put("sessions",sessions.count(id));
  return result;
 }
 public void delete(Account a,long actor){
  long id=a.getId();
  Long unknownFees=db.queryForObject("select count(*) from fee_charges where owner_id=? and status not in ('PAID','WAIVED','VOID')",Long.class,id);
  if(unknownFees>0)throw new IllegalArgumentException("Còn khoản phí chưa xử lý; cần đối soát trước khi xóa.");
  // A customer's history also participates in the other owner's reconciliation.
  Long unsettled=db.queryForObject("select count(*) from bookings b left join fee_charge_items i on i.booking_id=b.id left join fee_charges f on f.id=i.charge_id where b.customer_id=? and ((b.status='COMPLETED' and b.amount>0 and i.id is null) or (f.id is not null and f.status not in ('PAID','WAIVED','VOID')) or (b.status='CANCELLED' and (b.deposit_sent_at is not null or b.deposit_confirmed_at is not null) and (b.deposit_forfeited=false or b.deposit_confirmed_at is null)))",Long.class,id);
  if(unsettled>0)throw new IllegalArgumentException("Chưa thể xóa: còn đơn cần đối soát phí hoặc tiền cọc chưa xử lý.");
  Long cancelled=db.queryForObject("select count(*) from bookings b join courts c on c.id=b.court_id where c.owner_id=? and b.status='CANCELLED' and (b.deposit_sent_at is not null or b.deposit_confirmed_at is not null) and (b.deposit_forfeited=false or b.deposit_confirmed_at is null)",Long.class,id);
  if(cancelled>0)throw new IllegalArgumentException("Chưa thể xóa: tiền cọc của đơn đã hủy chưa được xử lý.");
  if(db.queryForObject("select count(*) from courts c join venues v on v.id=c.venue_id where v.owner_id=? and c.owner_id<>?",Long.class,id,id)>0)
   throw new IllegalArgumentException("Địa điểm đang chứa sân của chủ khác. Cần sửa quan hệ sở hữu trước khi xóa.");
  // Capture exact private paths before deleting metadata. Queue is committed atomically.
  for(String key:privateKeys(id))db.update("insert into account_file_cleanup(object_key) values (?)",key);
  db.update("update fee_charges set confirmed_by=null where confirmed_by=?",id);
  db.update("update accounts set owner_reviewed_by=null where owner_reviewed_by=?",id);
  db.update("update accounts set deleted_by=null where deleted_by=?",id);
  db.update("update courts set deleted_by=null where deleted_by=?",id);
  // Materialize IDs before deleting: avoids MySQL's target-table subquery restriction.
  scope(id).forEach((table,where)->{
   var ids=db.queryForList("select id from "+table+" where "+where,Object.class);
   for(Object key:ids)db.update("delete from "+table+" where id=?",key);
  });
  db.update("insert into admin_audit(actor_id,target_id,action,detail,created_at) values (?,null,'ACCOUNT_DELETED','permanent deletion',CURRENT_TIMESTAMP)",actor);
 }
}
