package vn.uth.court;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Tài khoản còn chờ OTP email chỉ mở được trang xác thực và tài nguyên tĩnh (kể cả URL có mã phiên bản). */
class AccountSessionFilterPathTest {
  @Test void onlyEmailVerificationTermsLogoutAndStaticAssetsStayOpen() {
    for (String open : new String[] {"/email/verify", "/email/send", "/email/confirm", "/terms/owners", "/logout", "/favicon.ico",
        "/css/platform-0123456789abcdef0123456789abcdef.css", "/vendor/san-nha-ui.js", "/images/icon-96.png", "/fonts/barlow.woff2"}) {
      assertThat(AccountSessionFilter.openBeforeEmailOtp(open)).as(open).isTrue();
    }
    for (String closed : new String[] {"/", "/bookings", "/owner", "/api/assistant/messages", "/email/other", "/cssx/a.css", "/favicon.png"}) {
      assertThat(AccountSessionFilter.openBeforeEmailOtp(closed)).as(closed).isFalse();
    }
  }
}
