package vn.uth.court;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import javax.net.ssl.SSLException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;

@Component
public class GoogleOAuthFailureHandler implements AuthenticationFailureHandler {
  private static final Logger log=LoggerFactory.getLogger(GoogleOAuthFailureHandler.class);
  private static final Set<String> SAFE_CODES=Set.of(
      "authorization_request_not_found","invalid_state_parameter","invalid_redirect_uri",
      "invalid_request","unauthorized_client","access_denied","unsupported_response_type",
      "invalid_scope","server_error","temporarily_unavailable","invalid_client","invalid_grant",
      "invalid_token_response","invalid_user_info_response","invalid_id_token","invalid_nonce",
      "invalid_issuer","invalid_audience","invalid_token","missing_signature_verifier",
      "authorization_code_missing","client_registration_not_found","google_identity","google_role",
      "account_locked","google_email_conflict","google_registration_conflict");

  private static String safeCode(Throwable error) {
    String code=error instanceof OAuth2AuthenticationException oauth?oauth.getError().getErrorCode()
        :error instanceof OAuth2AuthorizationException oauth?oauth.getError().getErrorCode():null;
    return SAFE_CODES.contains(code==null?"":code)?code:"unknown";
  }

  @Override
  public void onAuthenticationFailure(HttpServletRequest request,HttpServletResponse response,
      AuthenticationException exception)throws IOException {
    String outerCode=safeCode(exception),causeCode=outerCode;
    Throwable root=exception;
    String transport="",httpStatus="none";
    Set<Throwable> visited=Collections.newSetFromMap(new IdentityHashMap<>());
    for(Throwable cause=exception;cause!=null&&visited.size()<12&&visited.add(cause);cause=cause.getCause()) {
      root=cause;
      String code=safeCode(cause);
      if(!"unknown".equals(code))causeCode=code;
      if(cause instanceof SocketTimeoutException)transport="network_timeout";
      else if(cause instanceof SSLException)transport="tls_failure";
      else if(cause instanceof UnknownHostException)transport="dns_failure";
      else if(cause instanceof ConnectException)transport="connection_failure";
      if(cause instanceof RestClientResponseException http)httpStatus=Integer.toString(http.getStatusCode().value());
    }
    String reason=reason(causeCode,transport);
    // Never log Throwable/message/description/URI/body: they can contain credentials,
    // codes, tokens, claims, email addresses or the complete provider response.
    log.warn("Google OAuth login failed: exception={} oauthError={} causeException={} causeOAuthError={} reason={} httpStatus={}",
        exception.getClass().getSimpleName(),outerCode,root.getClass().getSimpleName(),causeCode,reason,httpStatus);
    response.setHeader("Cache-Control","no-store");
    response.sendRedirect(request.getContextPath()+"/login?google_error="+pageReason(reason));
  }

  private static String reason(String code,String transport) {
    return switch(code) {
      case "invalid_client","unauthorized_client" -> "client_authentication_rejected";
      case "authorization_request_not_found","invalid_state_parameter" -> "authorization_session_mismatch";
      case "invalid_grant","authorization_code_missing","invalid_redirect_uri" -> "authorization_code_rejected";
      case "invalid_id_token","invalid_nonce","invalid_issuer","invalid_audience","invalid_token",
          "missing_signature_verifier" -> "id_token_validation_failed";
      case "google_identity" -> "google_identity_unverified_or_invalid";
      case "google_role","account_locked" -> "account_not_allowed";
      case "google_email_conflict" -> "account_email_conflict";
      case "google_registration_conflict" -> "account_registration_conflict";
      case "access_denied" -> "authorization_denied";
      case "invalid_token_response" -> transport.isEmpty()?"token_exchange_failed":transport;
      case "invalid_user_info_response" -> transport.isEmpty()?"userinfo_request_failed":transport;
      default -> transport.isEmpty()?"authentication_failed":transport;
    };
  }

  private static String pageReason(String reason) {
    return switch(reason) {
      case "client_authentication_rejected" -> "credentials";
      case "authorization_session_mismatch","authorization_code_rejected" -> "session";
      case "id_token_validation_failed","google_identity_unverified_or_invalid" -> "identity";
      case "account_email_conflict" -> "email_conflict";
      case "account_not_allowed" -> "account_restricted";
      case "account_registration_conflict" -> "registration_conflict";
      case "network_timeout","tls_failure","dns_failure","connection_failure" -> "unavailable";
      case "authorization_denied" -> "cancelled";
      default -> "failed";
    };
  }
}
