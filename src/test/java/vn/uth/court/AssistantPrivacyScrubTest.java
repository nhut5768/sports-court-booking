package vn.uth.court;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Email/số điện thoại khách tự gõ không được tới nhà cung cấp AI, nhưng ngày, giờ, giá, khu vực phải giữ nguyên. */
class AssistantPrivacyScrubTest {
  @ParameterizedTest
  @ValueSource(strings = {
      "Gọi mình 0912 - 345 - 678 nhé", "sdt 0912  345  678", "số 0912_345_678", "liên hệ (0912) 345.678",
      "０９１２３４５６７８ là số mình", "+84 912 345 678", "+84912345678"})
  void phoneNumbersWrittenWithSeparatorsOrFullWidthDigitsAreHidden(String text) {
    String safe = AssistantSearchService.safeMessage(text);
    assertThat(safe).doesNotContainPattern("345\\D*678").doesNotContain("912");
    assertThat(safe).containsAnyOf("[ẩn điện thoại]", "[ẩn dãy số riêng]");
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "email minh@gmail.com nhé", "email minh @ gmail . com", "minh at gmail dot com", "minh (at) yahoo (dot) com",
      "minh a còng gmail chấm com", "minh.tran@cong-ty.vn", "minh at congty dot vn"})
  void emailsWrittenWithSpacesOrWordsAreHidden(String text) {
    String safe = AssistantSearchService.safeMessage(text);
    assertThat(safe).contains("[ẩn email]").doesNotContainIgnoringCase("minh").doesNotContainIgnoringCase("gmail");
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "Tìm sân cầu lông at Thủ Đức tối mai 18-20h", "Ngày 10/12/2026 từ 18-20h, giá dưới 150.000",
      "Sân 7 người ở Quận 7, 2 sân", "badminton court at 7pm", "Chấm điểm sân nào cao nhất ở Gò Vấp?"})
  void dateTimePriceAndAreaAreKept(String text) {
    assertThat(AssistantSearchService.safeMessage(text)).isEqualTo(text);
  }

  @org.junit.jupiter.api.Test
  void questionsAboutOtpOrPasswordsReachTheAssistantButTheSecretsDoNot() {
    for (String ask : java.util.List.of("Quên mật khẩu thì làm sao?", "Tôi không nhận được mã OTP", "Mã OTP có hiệu lực bao lâu", "Đổi mật khẩu ở đâu", "mật khẩu mới là gì?", "Đăng nhập Google có cần mật khẩu không")) {
      org.junit.jupiter.api.Assertions.assertEquals(ask, AssistantSearchService.safeMessage(ask));
    }
    for (String secret : java.util.List.of("OTP 123456", "mã otp của tôi là 482913", "mật khẩu của tôi là hoa", "mật khẩu: sunflower", "password=abc", "Quên mật khẩu, mật khẩu cũ là Abc12345?", "mật khẩu private-fixture", "api key là sk-abc", "token xyz")) {
      org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> AssistantSearchService.safeMessage(secret), secret);
    }
  }

  @org.junit.jupiter.api.Test
  void adversarialLongInputIsScrubbedQuickly() {
    for (String bad : java.util.List.of("a".repeat(999), "a ".repeat(499), "0 ".repeat(499), "x@".repeat(499), "a at b dot ".repeat(90))) {
      org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofMillis(500), () -> AssistantSearchService.safeMessage(bad));
    }
  }

  @org.junit.jupiter.api.Test
  void theSentenceAfterAnEmailIsKept() {
    assertThat(AssistantSearchService.safeMessage("email minh@gmail.com. Mai tôi đá 18h"))
        .isEqualTo("email [ẩn email]. Mai tôi đá 18h");
  }
}
