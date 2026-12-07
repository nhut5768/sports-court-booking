package vn.uth.court;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
@Component
public class RoleLoginSuccessHandler implements AuthenticationSuccessHandler {
 private final AccountRepository accounts;
 private final EmailOtpService otp;
 private final AccountSessions sessions;
 private final AppLoginHandoff handoff;
 static final String OTP_ERROR="sanNhaOtpSendError";
 public RoleLoginSuccessHandler(AccountRepository accounts,EmailOtpService otp,AccountSessions sessions,AppLoginHandoff handoff){this.accounts=accounts;this.otp=otp;this.sessions=sessions;this.handoff=handoff;}
 static boolean googleLogin(Authentication auth){
  return auth instanceof org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken
      ||AppLoginHandoff.GOOGLE_APP.equals(auth.getDetails());
 }
 static String destination(Account a){
  if(a.isOwner()&&a.requiresEmailOtp())return "/email/verify";
  if(a.isOwner()&&!a.hasAcceptedOwnerTerms())return "/owner/terms";
  if(a.isOwner()&&!a.openingFeeSettled()&&(!a.isOwnerApprovalRequired()||"APPROVED".equals(a.getOwnerApprovalStatus())))return "/owner/fees";
  if(a.isOwner()&&!a.canManageCourts())return "/owner/application";
  return a.getMustChangePassword()?"/account/password":a.isAdmin()?"/admin":a.isOwner()?"/owner":"/";
 }
 @Override public void onAuthenticationSuccess(HttpServletRequest req,HttpServletResponse res,Authentication auth)throws IOException {
  var a=accounts.findByEmail(auth.getName()).orElse(null);
  if(a==null||a.isLocked()||(auth.getPrincipal() instanceof AccountIdentity identity && !identity.accountId().equals(a.getId()))){
   org.springframework.security.core.context.SecurityContextHolder.clearContext();
   req.getSession().invalidate();res.sendRedirect(req.getContextPath()+"/login?error");return;
  }
  // Google sign-in started by the Android app: hand the account to the app, keep the browser signed out.
  Object challenge=req.getSession().getAttribute(AppLoginHandoff.CHALLENGE);
  if(challenge!=null&&auth instanceof org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken){
   String code=handoff.issue(a.getId(),challenge.toString());
   org.springframework.security.core.context.SecurityContextHolder.clearContext();
   req.getSession().invalidate();
   res.setHeader("Cache-Control","no-store");
   res.sendRedirect(req.getContextPath()+"/app/login/done?code="+code);return;
  }
  req.getSession().setAttribute(AccountSessionFilter.VERSION,a.getSecurityVersion());
  req.getSession().setAttribute(AccountSessionFilter.ACCOUNT_ID,a.getId());
  sessions.track(req.getSession(),a.getId());
  // Close the race where deletion committed between the first lookup and tracking.
  if(accounts.findById(a.getId()).isEmpty()){
   org.springframework.security.core.context.SecurityContextHolder.clearContext();
   req.getSession().invalidate();res.sendRedirect(req.getContextPath()+"/login?error");return;
  }
  if(googleLogin(auth) && a.requiresEmailOtp()){
   try { otp.send(a.getEmail(),"VERIFY",req.getRemoteAddr()); }
   catch(IllegalArgumentException ex){req.getSession().setAttribute(OTP_ERROR,ex.getMessage());}
   res.setHeader("Cache-Control","no-store");
   res.sendRedirect(req.getContextPath()+"/email/verify");return;
  }
  String path=destination(a);
  if(path.equals("/")&&Boolean.TRUE.equals(req.getSession().getAttribute("assistantResume")))path="/?assistant=1";
  res.sendRedirect(req.getContextPath()+path);
 }
}
