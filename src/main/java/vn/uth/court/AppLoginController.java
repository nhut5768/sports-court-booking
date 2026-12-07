package vn.uth.court;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

/** Google sign-in for the Android app; see {@link AppLoginHandoff}. */
@Controller
public class AppLoginController {
 /** Android package of the Sân Nhà app (mobile/android/app/build.gradle.kts). */
 static final String APP_PACKAGE = "vn.uth.sannha_app";

 private final AppLoginHandoff handoff;
 private final AccountRepository accounts;
 private final RoleLoginSuccessHandler success;
 private final HttpSessionSecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

 AppLoginController(AppLoginHandoff handoff, AccountRepository accounts, RoleLoginSuccessHandler success) {
  this.handoff = handoff;
  this.accounts = accounts;
  this.success = success;
 }

 /** In the browser tab the app opened: remember the app's challenge, then sign in with Google. */
 @GetMapping("/app/login/google")
 void start(@RequestParam(required = false) String challenge, HttpServletRequest req, HttpServletResponse res)
     throws IOException {
  if (!AppLoginHandoff.validChallenge(challenge)) {
   res.sendError(HttpServletResponse.SC_BAD_REQUEST);
   return;
  }
  req.getSession().setAttribute(AppLoginHandoff.CHALLENGE, challenge);
  res.setHeader("Cache-Control", "no-store");
  res.sendRedirect(req.getContextPath() + "/oauth2/authorization/google");
 }

 /** In the browser tab, after Google: a button (and an automatic try) to go back to the app. */
 @GetMapping("/app/login/done")
 String done(@RequestParam(required = false) String code, Model model, HttpServletResponse res) {
  res.setHeader("Cache-Control", "no-store");
  boolean valid = code != null && code.matches("[A-Za-z0-9_-]{43}");
  model.addAttribute("appLink", valid
      ? "intent://login?code=" + code + "#Intent;scheme=sannha;package=" + APP_PACKAGE + ";end"
      : null);
  return "app-login-done";
 }

 /** In the app's web view: trade the one-time code and the app's verifier for a session. */
 @GetMapping("/app/login/exchange")
 void exchange(@RequestParam(required = false) String code, @RequestParam(required = false) String verifier,
     @RequestHeader(value = AppLoginHandoff.HEADER, required = false) String app,
     HttpServletRequest req, HttpServletResponse res) throws IOException {
  res.setHeader("Cache-Control", "no-store");
  if (!AppLoginHandoff.HEADER_VALUE.equals(app)) {
   res.sendError(HttpServletResponse.SC_BAD_REQUEST);
   return;
  }
  Account account = handoff.consume(code, verifier).flatMap(accounts::findById).orElse(null);
  if (account == null || account.isLocked() || !"CUSTOMER".equals(account.getRole())) {
   res.sendRedirect(req.getContextPath() + "/login?google_error=app");
   return;
  }
  var previous = req.getSession(false);
  if (previous != null) previous.invalidate(); // fresh session: no fixation, no leftover login
  req.getSession(true);
  var principal = new AccountPasswordPrincipal(account);
  var auth = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
  auth.setDetails(AppLoginHandoff.GOOGLE_APP);
  var context = SecurityContextHolder.createEmptyContext();
  context.setAuthentication(auth);
  SecurityContextHolder.setContext(context);
  contexts.saveContext(context, req, res);
  success.onAuthenticationSuccess(req, res, auth);
 }
}
