package vn.uth.court;

import static org.assertj.core.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

/** File checks that run before anything is stored. */
class OwnerDocumentServiceTest {
  static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0};
  static final byte[] WEBP = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 0};

  static MockMultipartFile file(byte[] bytes) {
    return new MockMultipartFile("f", "a.bin", "application/octet-stream", bytes);
  }

  @Test
  void detectsImagesAndPdfByContentNotByName() {
    assertThat(OwnerDocumentService.validate("ID_FRONT", file(JPEG))).isEqualTo("image/jpeg");
    assertThat(OwnerDocumentService.validate("ID_BACK", file(TestOwnerDocuments.PNG))).isEqualTo("image/png");
    assertThat(OwnerDocumentService.validate("ID_BACK", file(WEBP))).isEqualTo("image/webp");
    assertThat(OwnerDocumentService.validate("BUSINESS_LICENSE", file(TestOwnerDocuments.PDF))).isEqualTo("application/pdf");
  }

  @Test
  void rejectsWrongKindMissingOversizedAndUnknownFiles() {
    assertThatThrownBy(() -> OwnerDocumentService.validate("PASSPORT", file(JPEG))).hasMessageContaining("Loại giấy tờ");
    assertThatThrownBy(() -> OwnerDocumentService.validate("ID_FRONT", null)).hasMessageContaining("Chưa chọn tệp CCCD mặt trước");
    assertThatThrownBy(() -> OwnerDocumentService.validate("ID_FRONT", file(new byte[0]))).hasMessageContaining("Chưa chọn tệp");
    byte[] big = new byte[(int) OwnerDocumentService.MAX_BYTES + 1];
    System.arraycopy(JPEG, 0, big, 0, JPEG.length);
    assertThatThrownBy(() -> OwnerDocumentService.validate("ID_FRONT", file(big))).hasMessageContaining("4 MB");
    assertThatThrownBy(() -> OwnerDocumentService.validate("ID_FRONT", file(TestOwnerDocuments.PDF)))
        .hasMessageContaining("ảnh chụp JPEG, PNG hoặc WEBP");
    assertThatThrownBy(() -> OwnerDocumentService.validate("BUSINESS_LICENSE", file("hello world!".getBytes())))
        .hasMessageContaining("hoặc tệp PDF");
    assertThatThrownBy(() -> OwnerDocumentService.validate("ID_BACK", file(new byte[] {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'E'})))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> OwnerDocumentService.validate("ID_BACK", file(new byte[] {(byte) 0xFF, (byte) 0xD8})))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void unreadableUploadIsReportedAsBadInput() {
    MockMultipartFile broken = new MockMultipartFile("f", "a.jpg", "image/jpeg", JPEG) {
      @Override
      public InputStream getInputStream() throws IOException {
        throw new IOException("gone");
      }
    };
    assertThatThrownBy(() -> OwnerDocumentService.validate("ID_FRONT", broken)).hasMessageContaining("Không đọc được");
  }

  @Test
  void safeNameKeepsOnlyAShortBaseName() {
    assertThat(OwnerDocumentService.safeName(null)).isNull();
    assertThat(OwnerDocumentService.safeName("C:\\Users\\a\\cccd.jpg")).isEqualTo("cccd.jpg");
    assertThat(OwnerDocumentService.safeName("dir/\"<x>\".png")).isEqualTo("x.png");
    assertThat(OwnerDocumentService.safeName("folder/")).isNull();
    assertThat(OwnerDocumentService.safeName("a".repeat(130) + ".pdf")).hasSize(120).endsWith(".pdf");
  }

  @Test
  void servedFileComparesByContent() {
    var a = new OwnerDocumentService.File("image/png", new byte[] {1, 2}, "x.png");
    var b = new OwnerDocumentService.File("image/png", new byte[] {1, 2}, "x.png");
    var c = new OwnerDocumentService.File("image/png", new byte[] {1, 3}, "x.png");
    assertThat(a).isEqualTo(b).hasSameHashCodeAs(b).isNotEqualTo(c).isNotEqualTo("x.png");
    assertThat(a.toString()).isEqualTo("File[image/png, 2 bytes, x.png]");
    assertThat(new OwnerDocumentService.File("image/png", null, "x.png").toString()).contains("0 bytes");
  }

  @Test
  void summaryKnowsItsLabelAndPdf() {
    var pdf = new OwnerDocumentService.Summary("BUSINESS_LICENSE", "application/pdf", "gp.pdf", 10, null);
    var odd = new OwnerDocumentService.Summary("OTHER", "image/png", "x.png", 10, null);
    assertThat(pdf.label()).isEqualTo("Giấy phép kinh doanh");
    assertThat(pdf.pdf()).isTrue();
    assertThat(odd.label()).isEqualTo("OTHER");
    assertThat(odd.pdf()).isFalse();
  }
}
