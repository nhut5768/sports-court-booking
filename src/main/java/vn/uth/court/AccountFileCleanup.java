package vn.uth.court;

import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;

/** A failed cleanup stays queued for retry; rolled back deletions never become visible. */
@Component
public class AccountFileCleanup {
 private final JdbcTemplate db;
 private final ImageStorageService storage;
 private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(AccountFileCleanup.class);
 public AccountFileCleanup(JdbcTemplate db,ImageStorageService storage){this.db=db;this.storage=storage;}
 @Scheduled(fixedDelay=30000,initialDelay=30000)
 public void clean(){
  for(var row:db.queryForList("select id,object_key from account_file_cleanup order by id limit 100")){
   try{
    String key=(String)row.get("object_key");
    String[] parts=key.split("/");
    if(parts.length!=3)throw new IllegalArgumentException("Invalid private upload key");
    long id=Long.parseLong(parts[1]);
    // Never remove an object that has a current reference.
    Long used=db.queryForObject("select count(*) from court_images where stored_name=?",Long.class,parts[2]);
    used+=db.queryForObject("select count(*) from accounts where payment_qr=?",Long.class,parts[2]);
    used+=db.queryForObject("select count(*) from community_post_media where stored_name=?",Long.class,parts[2]);
    if(used==0){
     if(parts[0].equals("courts"))storage.delete(id,parts[2]);
     else if(parts[0].equals("payment-qr"))storage.deletePaymentQr(id,parts[2]);
     else if(parts[0].equals("posts"))storage.deletePostMedia(id,parts[2]);
     else throw new IllegalArgumentException("Invalid private upload namespace");
     db.update("delete from stored_uploads where object_key=?",key);
    }
    db.update("delete from account_file_cleanup where id=?",row.get("id"));
   }catch(RuntimeException ex){LOG.warn("Private upload cleanup deferred for job {}",row.get("id"));}
  }
 }
}
