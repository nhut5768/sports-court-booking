package vn.uth.court;

import java.util.concurrent.ConcurrentHashMap;
import jakarta.servlet.http.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.*;

@Component
public class AccountSessions implements HttpSessionListener {
 private final ConcurrentHashMap<HttpSession,Long> sessions=new ConcurrentHashMap<>();
 public void track(HttpSession session,Long id){sessions.put(session,id);}
 public long count(long id){return sessions.values().stream().filter(value->value==id).count();}
 @Override public void sessionDestroyed(HttpSessionEvent event){sessions.remove(event.getSession());}
 @TransactionalEventListener(phase=TransactionPhase.AFTER_COMMIT)
 public void deleted(AdminAccountService.Deleted event){
  sessions.forEach((session,id)->{
   if(id==event.accountId()){
    sessions.remove(session);
    try{session.invalidate();}catch(IllegalStateException ignored){}
   }
  });
 }
 @org.springframework.context.annotation.Bean
 public org.springframework.boot.web.servlet.ServletListenerRegistrationBean<AccountSessions> accountSessionListener(){
  return new org.springframework.boot.web.servlet.ServletListenerRegistrationBean<>(this);
 }
}
