package vn.uth.court;

import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.user.*;

public class AccountOidcPrincipal extends DefaultOidcUser implements AccountIdentity {
 private final Long id;
 private final String email;
 public AccountOidcPrincipal(Account account,OidcUser google){
  super(List.of(new SimpleGrantedAuthority("ROLE_"+account.getRole())),google.getIdToken(),google.getUserInfo());
  id=account.getId();email=account.getEmail();
 }
 @Override public Long accountId(){return id;}
 @Override public String getName(){return email;}
}
