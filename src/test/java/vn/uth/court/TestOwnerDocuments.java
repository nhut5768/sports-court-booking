package vn.uth.court;

import java.util.HashMap;
import java.util.Map;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.multipart.MultipartFile;

/** Small valid verification files for tests that register or approve a new owner. */
final class TestOwnerDocuments {
  private TestOwnerDocuments() {}

  static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};
  static final byte[] PDF = "%PDF-1.4\n%test licence\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

  static MockMultipartFile front() { return new MockMultipartFile("idFront", "cccd-truoc.png", "image/png", PNG); }
  static MockMultipartFile back() { return new MockMultipartFile("idBack", "cccd-sau.png", "image/png", PNG); }
  static MockMultipartFile license() { return new MockMultipartFile("businessLicense", "giay-phep.pdf", "application/pdf", PDF); }

  static Map<String, MultipartFile> files() {
    Map<String, MultipartFile> m = new HashMap<>();
    m.put(OwnerDocumentService.ID_FRONT, front());
    m.put(OwnerDocumentService.ID_BACK, back());
    m.put(OwnerDocumentService.LICENSE, license());
    return m;
  }

  /** POST /register/owner with all three files attached; add the form fields with .param(...). */
  static MockMultipartHttpServletRequestBuilder signup() {
    return MockMvcRequestBuilders.multipart("/register/owner").file(front()).file(back()).file(license());
  }
}
