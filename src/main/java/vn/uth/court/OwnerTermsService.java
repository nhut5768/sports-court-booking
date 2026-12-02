package vn.uth.court;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;
@Service
public class OwnerTermsService {
 private final AccountRepository accounts;private final Clock clock;
 public OwnerTermsService(AccountRepository accounts,Clock clock){this.accounts=accounts;this.clock=clock;}
 @Transactional public void accept(String email,boolean accepted,String version){
  OwnerTerms.require(accepted,version);
  var a=accounts.lockByEmail(email).filter(Account::isOwner).filter(owner->!owner.isLocked())
      .orElseThrow(()->new AccessDeniedException("Chỉ chủ sân được xác nhận cam kết này."));
  if(a.requiresEmailOtp())throw new AccessDeniedException("Vui lòng xác thực email trước.");
  if(a.hasAcceptedOwnerTerms())return;
  a.setOwnerTermsVersion(OwnerTerms.VERSION);a.setOwnerTermsAcceptedAt(LocalDateTime.now(clock));
  accounts.saveAndFlush(a);
 }
}
