package vn.uth.court;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;

/** Checks persisted lock, role and revocation version on every authenticated request. */
public class AccountSessionFilter extends OncePerRequestFilter {
 public static final String VERSION="sanNhaAccountVersion";
 public static final String ACCOUNT_ID="sanNhaAccountId";
 private final AccountRepository accounts;
 public AccountSessionFilter(AccountRepository accounts){this.accounts=accounts;}
 @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException {
  var auth=SecurityContextHolder.getContext().getAuthentication();
  if(auth!=null&&auth.isAuthenticated()&&!(auth instanceof AnonymousAuthenticationToken)){
   var a=accounts.findByEmail(auth.getName()).orElse(null);
   var session=req.getSession(false);
   Object version=session==null?null:session.getAttribute(VERSION);
   Object accountId=session==null?null:session.getAttribute(ACCOUNT_ID);
   boolean role=a!=null&&auth.getAuthorities().stream().anyMatch(g->g.getAuthority().equals("ROLE_"+a.getRole()));
   boolean identity=!(auth instanceof org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken)
       || (a!=null && auth.getPrincipal() instanceof org.springframework.security.oauth2.core.oidc.user.OidcUser oidc
           && java.util.Objects.equals(a.getGoogleSub(),oidc.getSubject()));
   if(a==null||a.isLocked()||!role||!identity
       ||(auth.getPrincipal() instanceof AccountIdentity principal && !principal.accountId().equals(a.getId()))
       ||(accountId!=null&&!a.getId().equals(accountId))
       ||(version!=null&&!Long.valueOf(a.getSecurityVersion()).equals(version))){
    SecurityContextHolder.clearContext();
    if(session!=null)session.invalidate();
    res.setHeader("Cache-Control","no-store");
    if(req.getRequestURI().startsWith(req.getContextPath()+"/api/"))res.setStatus(401);
    else res.sendRedirect(req.getContextPath()+"/login?session_expired");
    return;
   }
   req.getSession().setAttribute(VERSION,a.getSecurityVersion());
   req.getSession().setAttribute(ACCOUNT_ID,a.getId());
   String path=req.getRequestURI().substring(req.getContextPath().length());
   if(a.requiresEmailOtp()&&!openBeforeEmailOtp(path)) {
    res.setHeader("Cache-Control","no-store");
    if(path.startsWith("/api/"))res.setStatus(403);
    else res.sendRedirect(req.getContextPath()+"/email/verify");
    return;
   }
  }
  var current=SecurityContextHolder.getContext().getAuthentication();
  if(current!=null&&current.isAuthenticated()&&!(current instanceof AnonymousAuthenticationToken)){
   var owner=accounts.findByEmail(current.getName()).orElse(null);
   String path=req.getRequestURI().substring(req.getContextPath().length());
   if(owner!=null&&owner.isOwner()&&!owner.hasAcceptedOwnerTerms()
       &&(path.equals("/owner")||path.startsWith("/owner/"))&&!path.equals("/owner/terms")){
    res.setHeader("Cache-Control","no-store");
    if(!"GET".equals(req.getMethod()))res.setStatus(403);
    else res.sendRedirect(req.getContextPath()+"/owner/terms");
    return;
   }
   if(owner!=null&&owner.isOwner()&&!owner.canManageCourts()
       &&(path.equals("/owner")||path.startsWith("/owner/"))&&!path.equals("/owner/application")&&!path.startsWith("/owner/application/")&&!path.equals("/owner/terms")&&!path.equals("/owner/fees")&&!path.startsWith("/owner/fees/")){
    res.setHeader("Cache-Control","no-store");
    if(!"GET".equals(req.getMethod()))res.setStatus(403);
    else res.sendRedirect(req.getContextPath()+(!owner.openingFeeSettled()&&(!owner.isOwnerApprovalRequired()||"APPROVED".equals(owner.getOwnerApprovalStatus()))?"/owner/fees":"/owner/application"));
    return;
   }
  }
  chain.doFilter(req,res);
 }
 /** Trang xác thực email, điều khoản, đăng xuất và tài nguyên tĩnh vẫn mở khi tài khoản còn chờ OTP email. */
 static boolean openBeforeEmailOtp(String path){
  return java.util.Set.of("/email/verify","/email/send","/email/confirm","/terms/owners","/logout","/favicon.ico","/sw.js","/offline.html").contains(path)
   ||path.startsWith("/css/")||path.startsWith("/vendor/")||path.startsWith("/images/")||path.startsWith("/fonts/");
 }
}
