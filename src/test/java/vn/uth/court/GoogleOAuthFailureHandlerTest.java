package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.OAuth2Error;

@ExtendWith(OutputCaptureExtension.class)
class GoogleOAuthFailureHandlerTest {
  private static final String SENSITIVE="test-secret-token-code-email@example.test";
  private MockHttpServletResponse fail(OAuth2AuthenticationException error)throws Exception {
    var request=new MockHttpServletRequest();request.setContextPath("/san-nha");
    request.setQueryString("code="+SENSITIVE+"&state="+SENSITIVE);
    var response=new MockHttpServletResponse();
    new GoogleOAuthFailureHandler().onAuthenticationFailure(request,response,error);
    assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
    assertThat(response.getRedirectedUrl()).doesNotContain(SENSITIVE);
    return response;
  }
  private OAuth2AuthenticationException error(String code){
    return new OAuth2AuthenticationException(new OAuth2Error(code,SENSITIVE,"https://example.test/?code="+SENSITIVE),SENSITIVE);
  }
  @Test void nestedInvalidClientIsIdentifiedWithoutLoggingProviderPayload(CapturedOutput output)throws Exception {
    var nested=new OAuth2AuthorizationException(new OAuth2Error("invalid_client",SENSITIVE,null));
    var response=fail(new OAuth2AuthenticationException(new OAuth2Error("invalid_token_response"),SENSITIVE,nested));
    assertThat(response.getRedirectedUrl()).isEqualTo("/san-nha/login?google_error=credentials");
    assertThat(output.getOut()).contains("exception=OAuth2AuthenticationException","oauthError=invalid_token_response",
        "causeException=OAuth2AuthorizationException","causeOAuthError=invalid_client","reason=client_authentication_rejected")
        .doesNotContain(SENSITIVE);
  }
  @Test void sessionAndStateFailuresRemainFailures(CapturedOutput output)throws Exception {
    for(String code:java.util.List.of("authorization_request_not_found","invalid_state_parameter"))
      assertThat(fail(error(code)).getRedirectedUrl()).isEqualTo("/san-nha/login?google_error=session");
    assertThat(output.getOut()).contains("reason=authorization_session_mismatch").doesNotContain(SENSITIVE);
  }
  @Test void accountConflictNeverBecomesAutomaticAccountLinking(CapturedOutput output)throws Exception {
    assertThat(fail(error("google_email_conflict")).getRedirectedUrl()).endsWith("google_error=email_conflict");
    assertThat(output.getOut()).contains("reason=account_email_conflict").doesNotContain(SENSITIVE);
  }
  @Test void roleLockAndUnverifiedIdentityAreClassified(CapturedOutput output)throws Exception {
    for(String code:java.util.List.of("account_locked","google_role"))
      assertThat(fail(error(code)).getRedirectedUrl()).endsWith("google_error=account_restricted");
    for(String code:java.util.List.of("google_identity","invalid_id_token","invalid_nonce"))
      assertThat(fail(error(code)).getRedirectedUrl()).endsWith("google_error=identity");
    assertThat(output.getOut()).doesNotContain(SENSITIVE);
  }
  @Test void networkFailureDoesNotDumpTheThrowable(CapturedOutput output)throws Exception {
    var timeout=new java.net.SocketTimeoutException(SENSITIVE);
    var response=fail(new OAuth2AuthenticationException(new OAuth2Error("invalid_token_response"),SENSITIVE,timeout));
    assertThat(response.getRedirectedUrl()).endsWith("google_error=unavailable");
    assertThat(output.getOut()).contains("causeException=SocketTimeoutException","reason=network_timeout").doesNotContain(SENSITIVE);
  }
  @Test void arbitraryProviderErrorCodeCannotInjectSecretsIntoLogs(CapturedOutput output)throws Exception {
    assertThat(fail(error("arbitrary-"+SENSITIVE)).getRedirectedUrl()).endsWith("google_error=failed");
    assertThat(output.getOut()).contains("oauthError=unknown","reason=authentication_failed").doesNotContain(SENSITIVE);
  }
  @Test void codeRejectionAndCancellationHaveSafeMessages(CapturedOutput output)throws Exception {
    assertThat(fail(error("invalid_grant")).getRedirectedUrl()).endsWith("google_error=session");
    assertThat(fail(error("access_denied")).getRedirectedUrl()).endsWith("google_error=cancelled");
    assertThat(output.getOut()).doesNotContain(SENSITIVE);
  }
  @Test void databaseRegistrationConflictIsNotAClientSecretError(CapturedOutput output)throws Exception {
    assertThat(fail(error("google_registration_conflict")).getRedirectedUrl()).endsWith("google_error=registration_conflict");
    assertThat(output.getOut()).contains("reason=account_registration_conflict").doesNotContain(SENSITIVE);
  }
}
