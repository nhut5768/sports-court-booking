package vn.uth.court;

import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

public class AccountPasswordPrincipal extends User implements AccountIdentity {
 private final Long id;
 public AccountPasswordPrincipal(Account account){
  super(account.getEmail(),account.getPassword(),!account.isLocked(),true,true,true,
      List.of(new SimpleGrantedAuthority("ROLE_"+account.getRole())));
  id=account.getId();
 }
 @Override public Long accountId(){return id;}
}
