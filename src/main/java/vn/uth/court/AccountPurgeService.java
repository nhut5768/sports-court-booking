package vn.uth.court;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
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
  Map.entry("play_matches","Kèo giao lưu"),Map.entry("play_match_members","Người chơi trong kèo"),Map.entry("play_match_messages","Tin nhắn nhóm kèo"),
  Map.entry("reviews","Đánh giá"),Map.entry("notifications","Thông báo của các bên liên quan"),
  Map.entry("court_conversations","Hội thoại của các bên liên quan"),Map.entry("court_chat_messages","Tin nhắn"),
  Map.entry("admin_audit","Nhật ký cũ liên quan"),
  Map.entry("community_posts","Bài viết cộng đồng"),Map.entry("community_post_media","Ảnh và video trong bài viết"),
  Map.entry("community_comments","Bình luận cộng đồng"),Map.entry("community_post_likes","Lượt thích bài viết"),
  Map.entry("community_reports","Báo cáo nội dung cộng đồng"),
  Map.entry("slot_watches","Khung giờ đang chờ báo trống"),Map.entry("freed_slots","Lịch sử khung giờ vừa trống của sân"),
  Map.entry("player_profiles","Hồ sơ người chơi"),Map.entry("team_requests","Tin ghép đội"),
  Map.entry("team_invites","Lời mời ghép đội"),Map.entry("team_messages","Tin nhắn nhóm ghép đội"),Map.entry("player_ratings","Đánh giá người chơi"));
 private final JdbcTemplate db;
 private final NamedParameterJdbcTemplate named;
 private final AccountSessions sessions;
 private final ImageStorageService storage;
 public AccountPurgeService(JdbcTemplate db,AccountSessions sessions,ImageStorageService storage){this.db=db;this.named=new NamedParameterJdbcTemplate(db);this.sessions=sessions;this.storage=storage;}
 private Set<String> privateKeys(long id){
  var courts=db.queryForList("select id from courts where owner_id=?",Long.class,id);
  var keys=storage.privateKeys(id,courts);
  keys.addAll(db.queryForList("select concat('courts/',court_id,'/',stored_name) from court_images where court_id in (select id from courts where owner_id=?)",String.class,id));
  keys.addAll(db.queryForList("select concat('payment-qr/',id,'/',payment_qr) from accounts where id=? and payment_qr is not null",String.class,id));
  keys.addAll(db.queryForList("select object_key from stored_uploads where object_key like ?",String.class,"payment-qr/"+id+"/%"));
  for(Long court:courts)keys.addAll(db.queryForList("select object_key from stored_uploads where object_key like ?",String.class,"courts/"+court+"/%"));
  keys.addAll(db.queryForList("select concat('posts/',m.post_id,'/',m.stored_name) from community_post_media m join community_posts p on p.id=m.post_id where p.author_id=?",String.class,id));
  return keys;
 }
 /** One table removed by a deletion: fixed SQL, with the account id always bound as :id. */
 private record Scope(String table,String count,String ids,String delete){}
 private static Scope scope(String table,String where){
  return new Scope(table,"select count(*) from "+table+" where "+where,"select id from "+table+" where "+where,"delete from "+table+" where id=:key");
 }
 private static final String COURTS="select id from courts where owner_id=:id";
 private static final String BOOKINGS="select id from bookings where customer_id=:id or court_id in ("+COURTS+")";
 private static final String CONVERSATIONS="select id from court_conversations where customer_id=:id or owner_id=:id or court_id in ("+COURTS+")";
 private static final String CHARGES="select id from fee_charges where owner_id=:id";
 private static final String MATCHES="select id from play_matches where host_id=:id or court_id in ("+COURTS+") or booking_id in ("+BOOKINGS+")";
 private static final String POSTS="select id from community_posts where author_id=:id";
 /** The account's comments, every comment on its posts and every reply to its comments. */
 private static final String COMMENTS="select id from community_comments where author_id=:id or post_id in ("+POSTS+") or parent_id in (select id from community_comments where author_id=:id)";
 /** Explicit dependency order: children before the rows they reference. */
 private static final String REQUESTS="select id from team_requests where author_id=:id";
 private static final String INVITES="select id from team_invites where from_id=:id or to_id=:id or request_id in ("+REQUESTS+")";
 private static final List<Scope> SCOPE=List.of(
  scope("player_ratings","rater_id=:id or rated_id=:id or invite_id in ("+INVITES+") or match_id in ("+MATCHES+")"),
  scope("team_messages","sender_id=:id or request_id in ("+REQUESTS+")"),
  scope("team_invites","id in ("+INVITES+")"),
  scope("team_requests","author_id=:id"),
  scope("player_profiles","account_id=:id"),
  scope("slot_watches","account_id=:id or court_id in ("+COURTS+")"),
  scope("freed_slots","court_id in ("+COURTS+")"),
  scope("community_reports","reporter_id=:id or post_id in ("+POSTS+") or comment_id in ("+COMMENTS+")"),
  scope("community_post_likes","account_id=:id or post_id in ("+POSTS+")"),
  scope("community_comments","id in ("+COMMENTS+")"),
  scope("community_post_media","post_id in ("+POSTS+")"),
  scope("community_posts","author_id=:id"),
  scope("assistant_booking_quotes","customer_id=:id or court_id in ("+COURTS+") or booking_id in ("+BOOKINGS+")"),
  scope("court_chat_messages","conversation_id in ("+CONVERSATIONS+") or sender_id=:id"),
  scope("court_conversations","id in ("+CONVERSATIONS+")"),
  scope("notifications","account_id=:id or booking_id in ("+BOOKINGS+")"),
  scope("reviews","customer_id=:id or booking_id in ("+BOOKINGS+") or court_id in ("+COURTS+")"),
  scope("fee_charge_items","charge_id in ("+CHARGES+") or booking_id in ("+BOOKINGS+") or court_id in ("+COURTS+")"),
  scope("fee_events","charge_id in ("+CHARGES+") or actor_id=:id"),
  scope("fee_charges","owner_id=:id"),
  scope("play_match_messages","match_id in ("+MATCHES+") or sender_id=:id"),
  scope("play_match_members","match_id in ("+MATCHES+") or account_id=:id"),
  scope("blocked_slots","court_id in ("+COURTS+") or match_id in ("+MATCHES+")"),
  scope("play_matches","id in ("+MATCHES+")"),
  scope("bookings","id in ("+BOOKINGS+")"),
  scope("price_rules","court_id in ("+COURTS+")"),
  scope("court_images","court_id in ("+COURTS+")"),
  scope("courts","owner_id=:id"),
  scope("venues","owner_id=:id"),
  scope("email_otp","account_id=:id"),
  scope("owner_documents","owner_id=:id"),
  scope("admin_audit","target_id=:id or actor_id=:id"),
  scope("accounts","id=:id"));
 public Map<String,Long> preview(long id){
  var result=new LinkedHashMap<String,Long>();
  var params=Map.of("id",id);
  for(var table:SCOPE)result.put(table.table(),named.queryForObject(table.count(),params,Long.class));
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
  // Other people's posts keep their words but lose the link to this account's courts and bookings.
  var params=Map.of("id",id);
  named.update("update community_posts set court_id=null,played_booking_id=null where author_id<>:id and (court_id in ("+COURTS+") or played_booking_id in ("+BOOKINGS+"))",params);
  // Materialize IDs before deleting: avoids MySQL's target-table subquery restriction.
  for(var table:SCOPE){
   var ids=named.queryForList(table.ids(),params,Object.class);
   for(Object key:ids)named.update(table.delete(),Map.of("key",key));
  }
  db.update("insert into admin_audit(actor_id,target_id,action,detail,created_at) values (?,null,'ACCOUNT_DELETED','permanent deletion',CURRENT_TIMESTAMP)",actor);
 }
}
